package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * ORD-R04b.6: Auswahlverdrahtung des Quellenexplorers (Hefte, Hefteinträge, Inhaltseinheiten, Typfilter,
 * Rückwärtssynchronisierung). Das Hauptfenster liefert Datenquelle und Dokumentseite über zwei schmale
 * Schnittstellen; dadurch ist dieselbe Verdrahtung ohne Datenbank und Bilddateien prüfbar.
 * Alle Methoden laufen im FX-Thread.
 */
final class Explorersteuerung implements AutoCloseable {

    /** Lesende Datenquelle; wird im Hintergrund aufgerufen. */
    interface Quellen {
        List<HeftEintrag> hefteintraege(int heftId) throws Exception;

        List<InhaltTabellenEintrag> inhalte(int heftEintragId) throws Exception;
    }

    /** Dokumentseite des Hauptfensters. */
    interface Dokument {
        int seitenzahl();

        /** Aktuelle Seite, 1-basiert; 0 = keine. */
        int aktuelleSeite();

        /** Zeigt die Seite an; die Seitenmeldung kommt wie beim Blättern über {@link #markiereDokumentseite()}. */
        void zeigeSeite(int seite);

        /** Kontextpfad, Navigationsgrenzen und Ausgabeaktionen nachführen. */
        void auswahlGeaendert();

        void aktiviereAnsicht();
    }

    record Ausgaben(boolean heft, boolean heftEintrag, boolean inhalt) {
    }

    /**
     * Laufender Vorgang, an dem sich die Auswahl-Listener ausrichten (ORD-R04b.4 N2, ORD-R04b.6).
     * NUTZER: fachliche Auswahl mit Explorer- oder Suchursprung, steuert bei Synchronisierung das Dokument.
     * DOKUMENTMARKIERUNG: abgeleitete Markierung aus der Dokumentseite, fachlich wirksam, steuert nie.
     * LISTENAUSTAUSCH: Ersetzen der Listeninhalte; Zwischenereignisse sind fachlich bedeutungslos.
     */
    private enum Vorgang { NUTZER, DOKUMENTMARKIERUNG, LISTENAUSTAUSCH }

    private record Suchauswahl(int heftId, int heftEintragId) {
    }

    private final QuellenAuswahl auswahl;
    private final BooleanProperty synchron;
    private final TableView<Heft> hefte;
    private final TableView<HeftEintrag> eintraege;
    private final TableView<InhaltTabellenEintrag> inhalte;
    private final ComboBox<String> typfilter;
    private final Quellen quellen;
    private final Dokument dokument;
    private final List<HeftEintrag> eintragsliste = new ArrayList<>();
    private final Ladecache<HeftEintrag> heftCache = new Ladecache<>();
    private final Ladecache<InhaltTabellenEintrag> inhaltCache = new Ladecache<>();
    private final Leseauftraege eintraegeLader = new Leseauftraege(Platform::runLater, "Hefteinträge");
    private final Leseauftraege inhalteLader = new Leseauftraege(Platform::runLater, "Inhaltseinheiten");
    private Suchauswahl gesuchterTreffer;
    private Vorgang vorgang = Vorgang.NUTZER;
    private boolean geschlossen;
    private final javafx.beans.value.ChangeListener<String> filterListener;
    private final javafx.beans.value.ChangeListener<Boolean> synchronListener;

    Explorersteuerung(QuellenAuswahl auswahl, BooleanProperty synchron, TableView<Heft> hefte,
                      TableView<HeftEintrag> eintraege, TableView<InhaltTabellenEintrag> inhalte,
                      ComboBox<String> typfilter, Quellen quellen, Dokument dokument) {
        this.auswahl = auswahl;
        this.synchron = synchron;
        this.hefte = hefte;
        this.eintraege = eintraege;
        this.inhalte = inhalte;
        this.typfilter = typfilter;
        this.quellen = quellen;
        this.dokument = dokument;

        Listenzustand.setze(hefte, Listenzustand.keineAuswahl("Bitte einen Band wählen."));
        Listenzustand.setze(eintraege, Listenzustand.keineAuswahl("Bitte ein Heft wählen."));
        Listenzustand.setze(inhalte, Listenzustand.keineAuswahl("Bitte einen Hefteintrag wählen."));
        // Wertänderung statt onAction: die Aktion feuert JavaFX nur über den Skin der ComboBox.
        filterListener = (obs, alt, neu) -> wendeTypfilterAn();
        synchronListener = (obs, alt, neu) -> {
            if (neu) {
                auswahl.erlaubeSeitenabgleich();
                markiereDokumentseite();
            }
        };
        typfilter.valueProperty().addListener(filterListener);
        synchron.addListener(synchronListener);

        hefte.setRowFactory(tabelle -> {
            TableRow<Heft> zeile = new TableRow<>();
            // ORD-125: erneuter Klick auf das gewählte Heft führt ohne Seitensprung zur Heftebene zurück
            zeile.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
                if (e.getButton() != MouseButton.PRIMARY || e.getClickCount() != 1
                        || zeile.isEmpty() || !zeile.isSelected()) return;
                auswahl.sperreSeitenabgleich();
                auswahl.bestaetige(QuellenAuswahl.Ebene.HEFT);
                Heft heft = zeile.getItem();
                if (synchron.get()) auswahl.begrenze(QuellenAuswahl.Ebene.HEFT,
                        QuellenAuswahl.Bereich.aus(heft.getSeiteVon(), heft.getSeiteBis()));
                eintraege.getSelectionModel().clearSelection();
                inhalte.getSelectionModel().clearSelection();
                dokument.auswahlGeaendert();
            });
            return zeile;
        });

        hefte.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {
            if (geschlossen || vorgang == Vorgang.LISTENAUSTAUSCH) return;
            Integer id = neu == null ? null : neu.getHeftID();
            boolean suche = gesuchterTreffer != null && Objects.equals(id, gesuchterTreffer.heftId());
            if (!suche) gesuchterTreffer = null;
            var ursprung = ursprung(suche);
            if (!auswahl.waehle(QuellenAuswahl.Ebene.HEFT, id, ursprung)) return;
            if (steuert(ursprung)) {
                auswahl.begrenze(QuellenAuswahl.Ebene.HEFT, neu == null ? null
                        : QuellenAuswahl.Bereich.aus(neu.getSeiteVon(), neu.getSeiteBis()));
                if (neu != null) springeZuSeite(neu.getSeiteVon());
            }
            ladeHefteintraege(neu);
            dokument.auswahlGeaendert();
        });

        eintraege.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {
            if (geschlossen || vorgang == Vorgang.LISTENAUSTAUSCH) return;
            Integer id = neu == null ? null : neu.getHeftEintragID();
            var ursprung = ursprung(gesuchterTreffer != null && Objects.equals(id, gesuchterTreffer.heftEintragId()));
            uebernehmeEintrag(neu, ursprung, steuert(ursprung));
        });

        inhalte.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {
            if (geschlossen || vorgang == Vorgang.LISTENAUSTAUSCH) return;
            Integer id = neu == null ? null : neu.getInhaltseinheitId();
            var ursprung = ursprung(false);
            if (!auswahl.waehle(QuellenAuswahl.Ebene.INHALT, id, ursprung)) return;
            if (steuert(ursprung)) {
                auswahl.begrenze(QuellenAuswahl.Ebene.INHALT, neu == null ? null
                        : QuellenAuswahl.Bereich.aus(neu.getSeiteVon(), neu.getSeiteBis()));
                if (neu != null && neu.getSeiteVon() != null) springeZuSeite(neu.getSeiteVon());
            }
            dokument.auswahlGeaendert();
        });

        bestaetigeBeiKlick(eintraege, QuellenAuswahl.Ebene.HEFTEINTRAG);
        bestaetigeBeiKlick(inhalte, QuellenAuswahl.Ebene.INHALT);
        navigiereBeiDoppelklick(hefte, QuellenAuswahl.Ebene.HEFT,
                heft -> QuellenAuswahl.Bereich.aus(heft.getSeiteVon(), heft.getSeiteBis()));
        navigiereBeiDoppelklick(eintraege, QuellenAuswahl.Ebene.HEFTEINTRAG,
                eintrag -> QuellenAuswahl.Bereich.aus(eintrag.getSeiteVon(), eintrag.getSeiteBis()));
        navigiereBeiDoppelklick(inhalte, QuellenAuswahl.Ebene.INHALT,
                inhalt -> QuellenAuswahl.Bereich.aus(inhalt.getSeiteVon(), inhalt.getSeiteBis()));
    }

    private QuellenAuswahl.Ursprung ursprung(boolean suche) {
        if (vorgang == Vorgang.DOKUMENTMARKIERUNG) return QuellenAuswahl.Ursprung.DOKUMENT;
        return suche ? QuellenAuswahl.Ursprung.SUCHE : QuellenAuswahl.Ursprung.EXPLORER;
    }

    private boolean steuert(QuellenAuswahl.Ursprung ursprung) {
        return QuellenAuswahl.steuertDokument(vorgang == Vorgang.NUTZER, synchron.get(), ursprung);
    }

    private void uebernehmeEintrag(HeftEintrag neu, QuellenAuswahl.Ursprung ursprung, boolean steuern) {
        Integer id = neu == null ? null : neu.getHeftEintragID();
        if (!auswahl.waehle(QuellenAuswahl.Ebene.HEFTEINTRAG, id, ursprung)) return;
        if (steuern) {
            auswahl.begrenze(QuellenAuswahl.Ebene.HEFTEINTRAG, neu == null ? null
                    : QuellenAuswahl.Bereich.aus(neu.getSeiteVon(), neu.getSeiteBis()));
            if (neu != null) springeZuSeite(neu.getSeiteVon());
        }
        ladeInhalte(neu);
        dokument.auswahlGeaendert();
    }

    /** Zwischenereignisse beim Ersetzen von Listeninhalten bleiben fachlich wirkungslos. */
    private void tauscheAus(Runnable aenderung) {
        Vorgang vorher = vorgang;
        vorgang = Vorgang.LISTENAUSTAUSCH;
        try {
            aenderung.run();
        } finally {
            vorgang = vorher;
        }
    }

    /**
     * ORD-R04b.4 (F1): Ein Klick auf eine bereits markierte Zeile ändert die Auswahl nicht,
     * macht sie aber zur ausdrücklichen Nutzerauswahl.
     */
    private void bestaetigeBeiKlick(TableView<?> tabelle, QuellenAuswahl.Ebene ebene) {
        tabelle.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            for (Node knoten = e.getPickResult().getIntersectedNode(); knoten != null && knoten != tabelle;
                 knoten = knoten.getParent()) {
                if (knoten instanceof TableRow<?> zeile) {
                    if (!zeile.isEmpty() && zeile.isSelected()) auswahl.bestaetige(ebene);
                    return;
                }
            }
        });
    }

    /** Ausdrücklicher Sprung auf der angeklickten Ebene, auch bei entkoppelter Dokumentansicht. */
    private <T> void navigiereBeiDoppelklick(TableView<T> tabelle, QuellenAuswahl.Ebene ebene,
                                           java.util.function.Function<T, QuellenAuswahl.Bereich> seitenbereich) {
        tabelle.addEventFilter(MouseEvent.MOUSE_CLICKED, e -> {
            if (geschlossen || vorgang != Vorgang.NUTZER || e.getButton() != MouseButton.PRIMARY
                    || e.getClickCount() != 2 || !e.isStillSincePress()
                    || e.isControlDown() || e.isShiftDown() || e.isAltDown() || e.isMetaDown()) return;
            T gewaehlt = tabelle.getSelectionModel().getSelectedItem();
            if (gewaehlt == null) return;
            for (Node knoten = e.getPickResult().getIntersectedNode(); knoten != null && knoten != tabelle;
                 knoten = knoten.getParent()) {
                if (knoten instanceof TableRow<?> zeile) {
                    if (zeile.getTableView() == tabelle && zeile.getItem() == gewaehlt) {
                        var bereich = seitenbereich.apply(gewaehlt);
                        if (bereich == null || bereich.von() > dokument.seitenzahl()) return;
                        if (ebene == QuellenAuswahl.Ebene.HEFT) eintraege.getSelectionModel().clearSelection();
                        if (ebene != QuellenAuswahl.Ebene.INHALT) inhalte.getSelectionModel().clearSelection();
                        springeZurAuswahl(ebene, bereich);
                        dokument.auswahlGeaendert();
                        dokument.aktiviereAnsicht();
                        e.consume();
                    }
                    return;
                }
            }
        });
    }

    // ---------------------------------------------------------------- Typfilter

    private void aktualisiereTypfilter() {
        List<String> typen = new ArrayList<>();
        typen.add("Alle");
        eintragsliste.stream().map(HeftEintrag::getTypBezeichnung)
                .filter(Objects::nonNull).filter(bezeichnung -> !bezeichnung.isBlank())
                .distinct().sorted().forEach(typen::add);
        String ausgewaehlt = typfilter.getValue();
        if (!typfilter.getItems().equals(typen)) typfilter.getItems().setAll(typen);
        typfilter.getSelectionModel().select(typen.contains(ausgewaehlt) ? ausgewaehlt : "Alle");
    }

    /**
     * ORD-R04b.6: Der Filterwechsel ist ein zusammenhängender Auswahlvorgang. Eine weiterhin sichtbare
     * Auswahl bleibt über ihre stabile ID erhalten, samt Inhaltsliste und ausdrücklichem Schutz.
     * Eine tatsächlich ausgefilterte Auswahl wird abgewählt; wie bisher steuert der Filter weder Seite
     * noch Navigationsgrenze.
     */
    void wendeTypfilterAn() {
        if (vorgang == Vorgang.LISTENAUSTAUSCH || geschlossen) return;
        String filter = typfilter.getValue();
        List<HeftEintrag> gefiltert = filter == null || filter.equals("Alle")
                ? List.copyOf(eintragsliste) : eintragsliste.stream()
                .filter(e -> filter.equals(e.getTypBezeichnung())).toList();
        if (eintraege.getItems().equals(gefiltert)) return;
        Integer gewaehlt = auswahl.heftEintrag();
        HeftEintrag bleibt = gewaehlt == null ? null : gefiltert.stream()
                .filter(e -> e.getHeftEintragID() == gewaehlt).findFirst().orElse(null);
        tauscheAus(() -> {
            eintraege.getItems().setAll(gefiltert);
            if (bleibt != null) eintraege.getSelectionModel().select(bleibt);
            else eintraege.getSelectionModel().clearSelection();
        });
        if (gewaehlt != null && bleibt == null) {
            uebernehmeEintrag(null, QuellenAuswahl.Ursprung.EXPLORER, false);
        }
    }

    // ---------------------------------------------------------------- Laden

    private void ladeHefteintraege(Heft heft) {
        eintraegeLader.verwerfe();
        eintragsliste.clear();
        eintraege.getItems().clear();
        ladeInhalte(null);
        if (heft == null) {
            gesuchterTreffer = null;
            Listenzustand.setze(eintraege, Listenzustand.keineAuswahl("Bitte ein Heft wählen."));
            return;
        }
        aktualisiereTypfilter();
        Listenzustand.setze(eintraege, Listenzustand.laedt("Hefteinträge werden geladen …"));
        int id = heft.getHeftID();
        var vorhanden = heftCache.vorhanden(id);
        if (vorhanden != null) {
            zeigeGeladeneHefteintraege(vorhanden);
        } else {
            eintraegeLader.lade(pruefe -> quellen.hefteintraege(id), liste -> {
                if (!Objects.equals(auswahl.heft(), id)) return;
                heftCache.merke(id, liste);
                zeigeGeladeneHefteintraege(liste);
            }, fehler -> {
                gesuchterTreffer = null;
                Listenzustand.setze(eintraege, Listenzustand.fehler("Hefteinträge konnten nicht geladen werden.",
                        () -> ladeHefteintraege(heft)));
            });
        }
    }

    private void zeigeGeladeneHefteintraege(List<HeftEintrag> liste) {
        Listenzustand.setze(eintraege, Listenzustand.leer("Keine Hefteinträge vorhanden."));
        eintragsliste.clear();
        eintragsliste.addAll(liste);
        aktualisiereTypfilter();
        wendeTypfilterAn();
        if (gesuchterTreffer != null) waehleGesuchtenHeftEintrag();
        else markiereDokumentseite();
    }

    /** Inhaltseinheiten des gewählten Hefteintrags nach einer Bearbeitung neu laden. */
    void ladeInhalteNeu(HeftEintrag heftEintrag) {
        if (heftEintrag == null || !Objects.equals(auswahl.heftEintrag(), heftEintrag.getHeftEintragID())) return;
        inhaltCache.verwerfe(heftEintrag.getHeftEintragID());
        ladeInhalte(heftEintrag);
    }

    private void ladeInhalte(HeftEintrag eintrag) {
        inhalteLader.verwerfe();
        inhalte.getItems().clear();
        if (eintrag == null) {
            Listenzustand.setze(inhalte, Listenzustand.keineAuswahl("Bitte einen Hefteintrag wählen."));
            return;
        }
        Listenzustand.setze(inhalte, Listenzustand.laedt("Inhaltseinheiten werden geladen …"));
        int id = eintrag.getHeftEintragID();
        var vorhanden = inhaltCache.vorhanden(id);
        if (vorhanden != null) {
            zeigeGeladeneInhalte(vorhanden);
        } else {
            inhalteLader.lade(pruefe -> quellen.inhalte(id), liste -> {
                if (!Objects.equals(auswahl.heftEintrag(), id)) return;
                inhaltCache.merke(id, liste);
                zeigeGeladeneInhalte(liste);
            }, fehler -> Listenzustand.setze(inhalte,
                    Listenzustand.fehler("Inhaltseinheiten konnten nicht geladen werden.",
                            () -> ladeInhalteNeu(eintrag))));
        }
    }

    private void zeigeGeladeneInhalte(List<InhaltTabellenEintrag> liste) {
        Listenzustand.setze(inhalte, Listenzustand.leer("Keine Inhaltseinheiten vorhanden."));
        inhalte.getItems().setAll(liste);
        markiereDokumentseite();
        dokument.auswahlGeaendert();
    }

    /**
     * Lädt die Hefteinträge nach einer Speicherung neu (ORD-R04b.4 N1) und zeigt den gespeicherten Eintrag.
     * Ein neuer Eintrag wird wie eine Explorerwahl gewählt; ein bereits gewählter bleibt ohne Seitensprung
     * gewählt, seine Grenze folgt dem gespeicherten Bereich.
     *
     * @throws Exception Lesefehler; der Zwischenspeicher ist dann verworfen
     */
    void ladeNachSpeicherung(int heftId, int eintragId) throws Exception {
        heftCache.verwerfe(heftId);
        if (!Objects.equals(auswahl.heft(), heftId)) return;
        eintraegeLader.verwerfe();
        gesuchterTreffer = null;
        List<HeftEintrag> liste;
        try {
            liste = heftCache.neuLaden(heftId, () -> quellen.hefteintraege(heftId));
        } catch (Exception fehler) {
            Listenzustand.setze(eintraege, Listenzustand.fehler("Hefteinträge konnten nicht neu geladen werden.",
                    () -> ladeHefteintraege(hefte.getSelectionModel().getSelectedItem())));
            throw fehler;
        }
        Listenzustand.setze(eintraege, Listenzustand.leer("Keine Hefteinträge vorhanden."));
        eintragsliste.clear();
        eintragsliste.addAll(liste);

        HeftEintrag gespeichert = liste.stream()
                .filter(e -> e.getHeftEintragID() == eintragId).findFirst().orElse(null);
        boolean bereitsGewaehlt = Objects.equals(auswahl.heftEintrag(), eintragId);
        tauscheAus(() -> {
            aktualisiereTypfilter();
            if (bereitsGewaehlt && gespeichert != null && !Objects.equals("Alle", typfilter.getValue())
                    && !Objects.equals(typfilter.getValue(), gespeichert.getTypBezeichnung())) {
                // Der gerade gespeicherte, gewählte Eintrag soll auch nach einer Typänderung sichtbar bleiben.
                typfilter.getSelectionModel().selectFirst();
            }
        });
        wendeTypfilterAn();
        if (gespeichert == null || !eintraege.getItems().contains(gespeichert)) return;

        if (bereitsGewaehlt) {
            auswahl.bestaetige(QuellenAuswahl.Ebene.HEFTEINTRAG);
            if (synchron.get()) {
                auswahl.aktualisiereGrenze(QuellenAuswahl.Ebene.HEFTEINTRAG,
                        QuellenAuswahl.Bereich.aus(gespeichert.getSeiteVon(), gespeichert.getSeiteBis()));
            }
            dokument.auswahlGeaendert();
        } else {
            eintraege.getSelectionModel().select(gespeichert);
            eintraege.scrollTo(gespeichert);
        }
    }

    // ---------------------------------------------------------------- Rückwärtssynchronisierung

    /** Markiert die zur Dokumentseite passenden Zeilen (ORD-126, F1-Schutz aus ORD-R04b.4). */
    void markiereDokumentseite() {
        Integer seite = auswahl.seite();
        if (geschlossen || !synchron.get() || vorgang != Vorgang.NUTZER || seite == null
                || gesuchterTreffer != null || !auswahl.seitenabgleich()) return;
        vorgang = Vorgang.DOKUMENTMARKIERUNG;
        try {
            Heft heft = QuellenAuswahl.markierungsziel(hefte.getItems(), hefte.getSelectionModel().getSelectedItem(),
                    auswahl.geschuetzt(QuellenAuswahl.Ebene.HEFT), seite, Heft::getSeiteVon, Heft::getSeiteBis);
            markiereZeile(hefte, heft);
            if (heft == null) return;
            HeftEintrag eintrag = QuellenAuswahl.markierungsziel(eintragsliste,
                    eintraege.getSelectionModel().getSelectedItem(),
                    auswahl.geschuetzt(QuellenAuswahl.Ebene.HEFTEINTRAG), seite,
                    HeftEintrag::getSeiteVon, HeftEintrag::getSeiteBis);
            if (!eintraege.getItems().contains(eintrag)) eintrag = null;
            markiereZeile(eintraege, eintrag);
            if (eintrag == null) return;
            markiereZeile(inhalte, QuellenAuswahl.markierungsziel(inhalte.getItems(),
                    inhalte.getSelectionModel().getSelectedItem(),
                    auswahl.geschuetzt(QuellenAuswahl.Ebene.INHALT), seite,
                    InhaltTabellenEintrag::getSeiteVon, InhaltTabellenEintrag::getSeiteBis));
        } finally {
            vorgang = Vorgang.NUTZER;
        }
    }

    private static <T> void markiereZeile(TableView<T> tabelle, T zeile) {
        if (zeile == null) tabelle.getSelectionModel().clearSelection();
        else if (tabelle.getSelectionModel().getSelectedItem() != zeile) {
            tabelle.getSelectionModel().select(zeile);
            tabelle.scrollTo(zeile);
        }
    }

    private void springeZuSeite(int seite) {
        if (seite < 1 || seite > dokument.seitenzahl()) return;
        auswahl.seiteAuswahl(seite);
        if (seite == dokument.aktuelleSeite()) return;
        dokument.zeigeSeite(seite);
    }

    // ---------------------------------------------------------------- Aufrufe des Hauptfensters

    /** „Im Hauptfenster öffnen“: ausdrücklicher Sprung zur gewählten tiefsten Ebene. */
    void zumDokument() {
        var inhalt = inhalte.getSelectionModel().getSelectedItem();
        var eintrag = eintraege.getSelectionModel().getSelectedItem();
        var heft = hefte.getSelectionModel().getSelectedItem();
        if (inhalt != null && inhalt.getSeiteVon() != null && inhalt.getSeiteVon() > 0) {
            springeZurAuswahl(QuellenAuswahl.Ebene.INHALT,
                    QuellenAuswahl.Bereich.aus(inhalt.getSeiteVon(), inhalt.getSeiteBis()));
        } else if (eintrag != null && eintrag.getSeiteVon() > 0) {
            springeZurAuswahl(QuellenAuswahl.Ebene.HEFTEINTRAG,
                    QuellenAuswahl.Bereich.aus(eintrag.getSeiteVon(), eintrag.getSeiteBis()));
        } else if (heft != null) {
            springeZurAuswahl(QuellenAuswahl.Ebene.HEFT,
                    QuellenAuswahl.Bereich.aus(heft.getSeiteVon(), heft.getSeiteBis()));
        } else {
            auswahl.begrenze(QuellenAuswahl.Ebene.HEFT, null);
        }
        dokument.auswahlGeaendert();
        dokument.aktiviereAnsicht();
    }

    private void springeZurAuswahl(QuellenAuswahl.Ebene ebene, QuellenAuswahl.Bereich bereich) {
        auswahl.begrenze(QuellenAuswahl.Ebene.HEFT, null);
        auswahl.begrenze(ebene, bereich);
        auswahl.bestaetige(ebene);
        if (bereich != null) springeZuSeite(bereich.von());
    }

    /** Suchtreffer: Heft wählen und den Hefteintrag nach dem Laden auswählen. */
    void waehleSuchtreffer(int heftId, int heftEintragId) {
        gesuchterTreffer = new Suchauswahl(heftId, heftEintragId);
        for (Heft heft : hefte.getItems()) {
            if (heft.getHeftID() == heftId) {
                hefte.getSelectionModel().select(heft);
                hefte.scrollTo(heft);
                break;
            }
        }
        if (!Objects.equals(auswahl.heft(), heftId)) {
            gesuchterTreffer = null;
        } else if (!eintraegeLader.laedt()) {
            waehleGesuchtenHeftEintrag();
        }
    }

    private void waehleGesuchtenHeftEintrag() {
        Suchauswahl treffer = gesuchterTreffer;
        if (treffer == null || !Objects.equals(auswahl.heft(), treffer.heftId())) return;
        try {
            typfilter.getSelectionModel().selectFirst();
            wendeTypfilterAn();
            HeftEintrag aktuell = eintraege.getSelectionModel().getSelectedItem();
            if (aktuell != null && aktuell.getHeftEintragID() == treffer.heftEintragId()) {
                auswahl.bestaetige(QuellenAuswahl.Ebene.HEFTEINTRAG);
                auswahl.begrenze(QuellenAuswahl.Ebene.HEFTEINTRAG,
                        QuellenAuswahl.Bereich.aus(aktuell.getSeiteVon(), aktuell.getSeiteBis()));
                springeZuSeite(aktuell.getSeiteVon());
                auswahl.sperreSeitenabgleich();
                dokument.auswahlGeaendert();
            } else {
                for (HeftEintrag eintrag : eintraege.getItems()) {
                    if (eintrag.getHeftEintragID() == treffer.heftEintragId()) {
                        eintraege.getSelectionModel().select(eintrag);
                        eintraege.scrollTo(eintrag);
                        break;
                    }
                }
            }
        } finally {
            gesuchterTreffer = null;
        }
    }

    /** Freie Navigation im ganzen Band: fachliche Auswahl unterhalb des Bandes aufheben. */
    void waehleBandebene() {
        auswahl.begrenze(QuellenAuswahl.Ebene.HEFT, null);
        auswahl.waehle(QuellenAuswahl.Ebene.HEFT, null, QuellenAuswahl.Ursprung.DOKUMENT);
        ladeHefteintraege(null);
        inhalte.getSelectionModel().clearSelection();
        eintraege.getSelectionModel().clearSelection();
        hefte.getSelectionModel().clearSelection();
        dokument.auswahlGeaendert();
    }

    /** Bandwechsel: Listen, Zwischenspeicher und laufende Leseaufträge verwerfen. */
    void leere() {
        auswahl.begrenze(QuellenAuswahl.Ebene.HEFT, null);
        heftCache.leere();
        inhaltCache.leere();
        eintraegeLader.verwerfe();
        inhalteLader.verwerfe();
        gesuchterTreffer = null;
        Listenzustand.setze(hefte, Listenzustand.keineAuswahl("Bitte einen Band wählen."));
        Listenzustand.setze(eintraege, Listenzustand.keineAuswahl("Bitte ein Heft wählen."));
        Listenzustand.setze(inhalte, Listenzustand.keineAuswahl("Bitte einen Hefteintrag wählen."));
        hefte.getSelectionModel().clearSelection();
        eintraege.getSelectionModel().clearSelection();
        inhalte.getSelectionModel().clearSelection();
        hefte.getItems().clear();
        eintragsliste.clear();
        eintraege.getItems().clear();
        inhalte.getItems().clear();
    }

    /** Kontextpfad unterhalb von Gebiet und Band; nur fachlich gewählte Ebenen. */
    List<String> kontextteile() {
        List<String> teile = new ArrayList<>();
        Heft heft = hefte.getSelectionModel().getSelectedItem();
        if (auswahl.heft() != null && heft != null) teile.add("Heft " + heft.getHeftNummer());
        HeftEintrag eintrag = eintraege.getSelectionModel().getSelectedItem();
        if (auswahl.heftEintrag() != null && eintrag != null && eintrag.getTitel() != null) teile.add(eintrag.getTitel());
        InhaltTabellenEintrag inhalt = inhalte.getSelectionModel().getSelectedItem();
        if (auswahl.inhalt() != null && inhalt != null && inhalt.getTitel() != null) teile.add(inhalt.getTitel());
        return teile;
    }

    /** Grundlage der Druck-, PDF- und Bearbeitungsaktionen des Hauptfensters. */
    Ausgaben ausgaben() {
        return new Ausgaben(hefte.getSelectionModel().getSelectedItem() != null,
                eintraege.getSelectionModel().getSelectedItem() != null,
                inhalte.getSelectionModel().getSelectedItem() != null);
    }

    /** Läuft noch ein Leseauftrag für Hefteinträge oder Inhaltseinheiten? */
    boolean laedt() {
        return eintraegeLader.laedt() || inhalteLader.laedt();
    }

    @Override
    public void close() {
        if (geschlossen) return;
        geschlossen = true;
        synchron.removeListener(synchronListener);
        typfilter.valueProperty().removeListener(filterListener);
        heftCache.leere();
        inhaltCache.leere();
        eintraegeLader.close();
        inhalteLader.close();
    }
}
