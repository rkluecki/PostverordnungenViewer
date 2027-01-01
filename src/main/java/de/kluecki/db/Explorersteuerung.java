package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * ORD-R04b.6: Auswahlverdrahtung des Quellenexplorers (Hefte, Hefteinträge, Inhaltseinheiten, Abschnitte,
 * Typfilter, Rückwärtssynchronisierung). Das Hauptfenster liefert Datenquelle und Dokumentseite über zwei schmale
 * Schnittstellen; dadurch ist dieselbe Verdrahtung ohne Datenbank und Bilddateien prüfbar.
 * Alle Methoden laufen im FX-Thread.
 */
final class Explorersteuerung implements AutoCloseable {

    /** Lesende Datenquelle; wird im Hintergrund aufgerufen. */
    interface Quellen {
        default List<Heft> hefte(int bandId) throws Exception {
            throw new IllegalStateException("Heftliste nicht verfügbar.");
        }

        List<HeftEintrag> hefteintraege(int heftId) throws Exception;

        List<InhaltTabellenEintrag> inhalte(int heftEintragId) throws Exception;

        List<InhaltTabellenEintrag> abschnitte(int inhaltseinheitId) throws Exception;
    }

    /** Dokumentseite des Hauptfensters. */
    interface Dokument {
        int seitenzahl();

        /** Aktuelle Seite, 1-basiert; 0 = keine. */
        int aktuelleSeite();

        /** Zeigt die Seite an; die Seitenmeldung kommt wie beim Blättern über {@link #markiereDokumentseite()}. */
        void zeigeSeite(int seite);

        /** Kontextpfad, Navigationsanzeige und Ausgabeaktionen nachführen. */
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

    /**
     * ORD-SUCHE.02: Ziel eines Suchtreffers über stabile IDs. Bei Inhaltseinheit und Abschnitt werden die Ebenen
     * nacheinander geladen und gewählt; gesprungen wird erst am Ziel.
     */
    private record Suchauswahl(int heftId, int heftEintragId, Integer inhaltId, Integer abschnittId,
                               Runnable fehlt, boolean struktur) {
        boolean tiefer() {
            return inhaltId != null;
        }
    }

    /** ORD-040.2: Auswahl vor einem Neuladen, die über ihre ID ohne Seitensprung wiederhergestellt wird. */
    private record Wiederwahl(Integer inhalt, boolean inhaltAusdruecklich,
                              Integer abschnitt, boolean abschnittAusdruecklich) {
    }

    private final QuellenAuswahl auswahl;
    private final BooleanProperty synchron;
    private final TableView<Heft> hefte;
    private final TableView<HeftEintrag> eintraege;
    private final TableView<InhaltTabellenEintrag> inhalte;
    private final TableView<InhaltTabellenEintrag> abschnitte;
    private final ComboBox<String> typfilter;
    private final Quellen quellen;

    Quellen quellen() {
        return quellen;
    }
    private final Dokument dokument;
    private final List<HeftEintrag> eintragsliste = new ArrayList<>();
    private final Ladecache<HeftEintrag> heftCache = new Ladecache<>();
    private final Ladecache<InhaltTabellenEintrag> inhaltCache = new Ladecache<>();
    private final Ladecache<InhaltTabellenEintrag> abschnittCache = new Ladecache<>();
    private final Leseauftraege eintraegeLader = new Leseauftraege(Platform::runLater, "Hefteinträge");
    private final Leseauftraege inhalteLader = new Leseauftraege(Platform::runLater, "Inhaltseinheiten");
    private final Leseauftraege abschnitteLader = new Leseauftraege(Platform::runLater, "Abschnitte");
    private final Leseauftraege zielPruefung = new Leseauftraege(Platform::runLater, "Strukturziel");
    private Suchauswahl gesuchterTreffer;
    private Vorgang vorgang = Vorgang.NUTZER;
    /** ORD-NAV-04 (R2): Zeilenwahl über das Kontextmenü „Begrenzen“ springt nicht selbst. */
    private boolean sprungUnterdrueckt;
    private boolean geschlossen;
    /** ORD-NAV-04 Schritt 1: eigener Zustand, getrennt von Auswahl und Synchronisierung (NAV-03, 2.1). */
    private final Navigationsbegrenzung begrenzung = new Navigationsbegrenzung();
    private final javafx.beans.property.IntegerProperty begrenzungsstand = new javafx.beans.property.SimpleIntegerProperty();
    private final javafx.beans.value.ChangeListener<String> filterListener;
    private final javafx.beans.value.ChangeListener<Boolean> synchronListener;

    Explorersteuerung(QuellenAuswahl auswahl, BooleanProperty synchron, TableView<Heft> hefte,
                      TableView<HeftEintrag> eintraege, TableView<InhaltTabellenEintrag> inhalte,
                      TableView<InhaltTabellenEintrag> abschnitte, ComboBox<String> typfilter, Quellen quellen, Dokument dokument) {
        this.auswahl = auswahl;
        this.synchron = synchron;
        this.hefte = hefte;
        this.eintraege = eintraege;
        this.inhalte = inhalte;
        this.abschnitte = abschnitte;
        this.typfilter = typfilter;
        this.quellen = quellen;
        this.dokument = dokument;

        Listenzustand.setze(hefte, Listenzustand.keineAuswahl("Bitte einen Band wählen."));
        Listenzustand.setze(eintraege, Listenzustand.keineAuswahl("Bitte ein Heft wählen."));
        Listenzustand.setze(inhalte, Listenzustand.keineAuswahl("Bitte einen Hefteintrag wählen."));
        Listenzustand.setze(abschnitte, Listenzustand.keineAuswahl("Bitte eine Inhaltseinheit wählen."));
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
        begrenzung.beobachte(aenderung -> begrenzungsstand.set(begrenzungsstand.get() + 1));

        hefte.setRowFactory(tabelle -> {
            TableRow<Heft> zeile = new TableRow<>();
            // ORD-125: erneuter Klick auf das gewählte Heft führt ohne Seitensprung zur Heftebene zurück
            zeile.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
                if (e.getButton() != MouseButton.PRIMARY || e.getClickCount() != 1
                        || zeile.isEmpty() || !zeile.isSelected()) return;
                auswahl.sperreSeitenabgleich();
                auswahl.bestaetige(QuellenAuswahl.Ebene.HEFT);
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
            if (steuert(ursprung) && neu != null) springeZuSeite(neu.getSeiteVon());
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
            var ursprung = ursprung(gesuchterTreffer != null && id != null && id.equals(gesuchterTreffer.inhaltId()));
            if (!auswahl.waehle(QuellenAuswahl.Ebene.INHALT, id, ursprung)) return;
            if (steuert(ursprung) && neu != null && neu.getSeiteVon() != null) springeZuSeite(neu.getSeiteVon());
            ladeAbschnitte(neu, null);
            dokument.auswahlGeaendert();
        });

        abschnitte.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {
            if (geschlossen || vorgang == Vorgang.LISTENAUSTAUSCH) return;
            Integer id = neu == null ? null : neu.getInhaltseinheitId();
            var ursprung = ursprung(gesuchterTreffer != null && id != null && id.equals(gesuchterTreffer.abschnittId()));
            if (!auswahl.waehle(QuellenAuswahl.Ebene.ABSCHNITT, id, ursprung)) return;
            if (steuert(ursprung) && neu != null && neu.getSeiteVon() != null) springeZuSeite(neu.getSeiteVon());
            dokument.auswahlGeaendert();
        });

        bestaetigeBeiKlick(eintraege, QuellenAuswahl.Ebene.HEFTEINTRAG);
        bestaetigeBeiKlick(inhalte, QuellenAuswahl.Ebene.INHALT);
        bestaetigeBeiKlick(abschnitte, QuellenAuswahl.Ebene.ABSCHNITT);
        navigiereBeiDoppelklick(hefte, QuellenAuswahl.Ebene.HEFT,
                heft -> QuellenAuswahl.Bereich.aus(heft.getSeiteVon(), heft.getSeiteBis()));
        navigiereBeiDoppelklick(eintraege, QuellenAuswahl.Ebene.HEFTEINTRAG,
                eintrag -> QuellenAuswahl.Bereich.aus(eintrag.getSeiteVon(), eintrag.getSeiteBis()));
        navigiereBeiDoppelklick(inhalte, QuellenAuswahl.Ebene.INHALT,
                inhalt -> QuellenAuswahl.Bereich.aus(inhalt.getSeiteVon(), inhalt.getSeiteBis()));
        navigiereBeiDoppelklick(abschnitte, QuellenAuswahl.Ebene.ABSCHNITT, Explorersteuerung::bereichVon);

        // ORD-NAV-04 Schritt 8 (R2, R3, R4): Kontextmenü und Schloss in der Bezugszeile
        kontextmenue(hefte, QuellenAuswahl.Ebene.HEFT, "Auf dieses Heft begrenzen");
        kontextmenue(eintraege, QuellenAuswahl.Ebene.HEFTEINTRAG, "Auf diesen Hefteintrag begrenzen");
        kontextmenue(inhalte, QuellenAuswahl.Ebene.INHALT, "Auf diese Inhaltseinheit begrenzen");
        kontextmenue(abschnitte, QuellenAuswahl.Ebene.ABSCHNITT, "Auf diesen Abschnitt begrenzen");
        zeigeSchloss(hefte, QuellenAuswahl.Ebene.HEFT);
        zeigeSchloss(eintraege, QuellenAuswahl.Ebene.HEFTEINTRAG);
        zeigeSchloss(inhalte, QuellenAuswahl.Ebene.INHALT);
        zeigeSchloss(abschnitte, QuellenAuswahl.Ebene.ABSCHNITT);
    }

    private QuellenAuswahl.Ursprung ursprung(boolean suche) {
        if (vorgang == Vorgang.DOKUMENTMARKIERUNG) return QuellenAuswahl.Ursprung.DOKUMENT;
        return suche ? QuellenAuswahl.Ursprung.SUCHE : QuellenAuswahl.Ursprung.EXPLORER;
    }

    private boolean steuert(QuellenAuswahl.Ursprung ursprung) {
        return !sprungUnterdrueckt && (gesuchterTreffer == null || (!gesuchterTreffer.tiefer() && !gesuchterTreffer.struktur()))
                && QuellenAuswahl.steuertDokument(vorgang == Vorgang.NUTZER, synchron.get(), ursprung);
    }

    private void uebernehmeEintrag(HeftEintrag neu, QuellenAuswahl.Ursprung ursprung, boolean steuern) {
        Integer id = neu == null ? null : neu.getHeftEintragID();
        if (!auswahl.waehle(QuellenAuswahl.Ebene.HEFTEINTRAG, id, ursprung)) return;
        if (steuern && neu != null) springeZuSeite(neu.getSeiteVon());
        ladeInhalte(neu, null);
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
                        if (ebene.ordinal() < QuellenAuswahl.Ebene.INHALT.ordinal()) inhalte.getSelectionModel().clearSelection();
                        if (ebene != QuellenAuswahl.Ebene.ABSCHNITT) abschnitte.getSelectionModel().clearSelection();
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
     * noch Navigationsbegrenzung (R10: ein nur ausgeblendeter Bezug bleibt begrenzend).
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
        ladeInhalte(null, null);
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
                if (gesuchterTreffer != null && gesuchterTreffer.struktur()) gesuchterTreffer.fehlt().run();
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
        zielPruefung.verwerfe();
        if (heftEintrag == null) return;
        int id = heftEintrag.getHeftEintragID();
        inhaltCache.verwerfe(id);
        var bezug = begrenzung.bezug();
        if (bezug != null && bezug.ebene() == QuellenAuswahl.Ebene.INHALT && Objects.equals(inhaltsElternteil, id)) {
            // R9/R10 (P7): Begrenzung auf eine Inhaltseinheit dieses Hefteintrags folgt dem gespeicherten Stand
            try {
                aktualisiereBegrenzung(QuellenAuswahl.Ebene.INHALT, inhaltCache.neuLaden(id, () -> quellen.inhalte(id)));
            } catch (Exception fehler) {
                Lesefehler.melde("Inhaltseinheiten nach Speicherung", fehler);
            }
        }
        if (!Objects.equals(auswahl.heftEintrag(), id)) return;
        ladeInhalte(heftEintrag, wiederwahl());
    }

    private Wiederwahl wiederwahl() {
        return new Wiederwahl(auswahl.inhalt(), auswahl.geschuetzt(QuellenAuswahl.Ebene.INHALT),
                auswahl.abschnitt(), auswahl.geschuetzt(QuellenAuswahl.Ebene.ABSCHNITT));
    }

    /** ORD-040.2: Abschnitte einer Inhaltseinheit nach einer Bearbeitung neu laden; Begrenzung wie bei R9/R10. */
    void ladeAbschnitteNeu(int inhaltseinheitId) {
        zielPruefung.verwerfe();
        abschnittCache.verwerfe(inhaltseinheitId);
        var bezug = begrenzung.bezug();
        if (bezug != null && bezug.ebene() == QuellenAuswahl.Ebene.ABSCHNITT
                && Objects.equals(abschnittsElternteil, inhaltseinheitId)) {
            try {
                aktualisiereBegrenzung(QuellenAuswahl.Ebene.ABSCHNITT,
                        abschnittCache.neuLaden(inhaltseinheitId, () -> quellen.abschnitte(inhaltseinheitId)));
            } catch (Exception fehler) {
                Lesefehler.melde("Abschnitte nach Speicherung", fehler);
            }
        }
        if (!Objects.equals(auswahl.inhalt(), inhaltseinheitId)) return;
        ladeAbschnitte(inhalte.getSelectionModel().getSelectedItem(), wiederwahl());
    }

    private void aktualisiereBegrenzung(QuellenAuswahl.Ebene ebene, List<InhaltTabellenEintrag> liste) {
        var bezug = begrenzung.bezug();
        if (bezug == null || bezug.ebene() != ebene) return;
        InhaltTabellenEintrag inhalt = liste.stream().filter(i -> i.getInhaltseinheitId() == bezug.id())
                .findFirst().orElse(null);
        begrenzung.aktualisiere(ebene, bezug.id(), inhalt == null ? null : bezeichnung(inhalt),
                inhalt == null ? null : QuellenAuswahl.Bereich.aus(inhalt.getSeiteVon(), inhalt.getSeiteBis()));
    }

    private void ladeInhalte(HeftEintrag eintrag, Wiederwahl vorher) {
        inhalteLader.verwerfe();
        inhalte.getItems().clear();
        ladeAbschnitte(null, null);
        if (eintrag == null) {
            Listenzustand.setze(inhalte, Listenzustand.keineAuswahl("Bitte einen Hefteintrag wählen."));
            return;
        }
        Listenzustand.setze(inhalte, Listenzustand.laedt("Inhaltseinheiten werden geladen …"));
        int id = eintrag.getHeftEintragID();
        var vorhanden = inhaltCache.vorhanden(id);
        if (vorhanden != null) {
            zeigeGeladeneInhalte(vorhanden, vorher);
        } else {
            inhalteLader.lade(pruefe -> quellen.inhalte(id), liste -> {
                if (!Objects.equals(auswahl.heftEintrag(), id)) return;
                inhaltCache.merke(id, liste);
                zeigeGeladeneInhalte(liste, vorher);
            }, fehler -> {
                Listenzustand.setze(inhalte, Listenzustand.fehler("Inhaltseinheiten konnten nicht geladen werden.",
                        () -> ladeInhalte(eintrag, vorher)));
                if (gesuchterTreffer != null) beendeTreffersuche(eintrag.getSeiteVon(), true);
            });
        }
    }

    private void zeigeGeladeneInhalte(List<InhaltTabellenEintrag> liste, Wiederwahl vorher) {
        Listenzustand.setze(inhalte, Listenzustand.leer("Keine Inhaltseinheiten vorhanden."));
        if (Objects.equals(inhaltsElternteil, auswahl.heftEintrag())) aktualisiereBegrenzung(QuellenAuswahl.Ebene.INHALT, liste);
        inhalte.getItems().setAll(liste);
        if (vorher != null) {
            var zeile = waehleWieder(inhalte, QuellenAuswahl.Ebene.INHALT, vorher.inhalt(), vorher.inhaltAusdruecklich());
            if (zeile != null) ladeAbschnitte(zeile, vorher);
        }
        if (gesuchterTreffer != null && gesuchterTreffer.tiefer()) waehleGesuchtenInhalt();
        markiereDokumentseite();
        dokument.auswahlGeaendert();
    }

    private void ladeAbschnitte(InhaltTabellenEintrag inhalt, Wiederwahl vorher) {
        abschnitteLader.verwerfe();
        abschnitte.getItems().clear();
        if (inhalt == null || inhalt.getInhaltseinheitId() == null) {
            Listenzustand.setze(abschnitte, Listenzustand.keineAuswahl("Bitte eine Inhaltseinheit wählen."));
            return;
        }
        Listenzustand.setze(abschnitte, Listenzustand.laedt("Abschnitte werden geladen …"));
        int id = inhalt.getInhaltseinheitId();
        var vorhanden = abschnittCache.vorhanden(id);
        if (vorhanden != null) {
            zeigeGeladeneAbschnitte(vorhanden, vorher);
        } else {
            abschnitteLader.lade(pruefe -> quellen.abschnitte(id), liste -> {
                if (!Objects.equals(auswahl.inhalt(), id)) return;
                abschnittCache.merke(id, liste);
                zeigeGeladeneAbschnitte(liste, vorher);
            }, fehler -> {
                Listenzustand.setze(abschnitte, Listenzustand.fehler("Abschnitte konnten nicht geladen werden.",
                        () -> ladeAbschnitte(inhalt, vorher)));
                if (gesuchterTreffer != null) beendeTreffersuche(inhalt.getSeiteVon(), true);
            });
        }
    }

    private void zeigeGeladeneAbschnitte(List<InhaltTabellenEintrag> liste, Wiederwahl vorher) {
        Listenzustand.setze(abschnitte, Listenzustand.leer("Keine Abschnitte vorhanden."));
        if (Objects.equals(abschnittsElternteil, auswahl.inhalt())) {
            aktualisiereBegrenzung(QuellenAuswahl.Ebene.ABSCHNITT, liste);
        }
        abschnitte.getItems().setAll(liste);
        if (vorher != null) {
            waehleWieder(abschnitte, QuellenAuswahl.Ebene.ABSCHNITT, vorher.abschnitt(), vorher.abschnittAusdruecklich());
        }
        if (gesuchterTreffer != null && gesuchterTreffer.abschnittId() != null) waehleGesuchtenAbschnitt();
        markiereDokumentseite();
        dokument.auswahlGeaendert();
    }

    /** Stellt eine Auswahl nach dem Neuladen über ihre ID wieder her: kein Seitensprung, Auswahlschutz wie zuvor. */
    private InhaltTabellenEintrag waehleWieder(TableView<InhaltTabellenEintrag> tabelle, QuellenAuswahl.Ebene ebene,
                                               Integer id, boolean ausdruecklich) {
        var zeile = id == null ? null : tabelle.getItems().stream()
                .filter(z -> id.equals(z.getInhaltseinheitId())).findFirst().orElse(null);
        if (zeile == null) return null;
        auswahl.waehle(ebene, id, ausdruecklich ? QuellenAuswahl.Ursprung.EXPLORER : QuellenAuswahl.Ursprung.DOKUMENT);
        tauscheAus(() -> tabelle.getSelectionModel().select(zeile));
        return zeile;
    }

    /**
     * Lädt die Hefteinträge nach einer Speicherung neu (ORD-R04b.4 N1) und zeigt den gespeicherten Eintrag.
     * Ein neuer Eintrag wird wie eine Explorerwahl gewählt; ein bereits gewählter bleibt ohne Seitensprung
     * gewählt. ORD-NAV-04 (R9, F4/F5): Eine Begrenzung auf den gespeicherten Eintrag folgt seinem Bereich,
     * unabhängig von Synchronisierung, Auswahl und Typfilter; andere Begrenzungen bleiben unverändert.
     *
     * @throws Exception Lesefehler; der Zwischenspeicher ist dann verworfen
     */
    void ladeNachSpeicherung(int heftId, int eintragId) throws Exception {
        zielPruefung.verwerfe();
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
        begrenzung.aktualisiere(QuellenAuswahl.Ebene.HEFTEINTRAG, eintragId,
                gespeichert == null ? null : bezeichnung(gespeichert),
                gespeichert == null ? null : QuellenAuswahl.Bereich.aus(gespeichert.getSeiteVon(), gespeichert.getSeiteBis()));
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
            dokument.auswahlGeaendert();
        } else {
            // ORD-NAV-04 (F1, Ereignismatrix): der neue Eintrag wird gewählt, die Seite bleibt (AK2, AK3)
            sprungUnterdrueckt = true;
            try {
                eintraege.getSelectionModel().select(gespeichert);
            } finally {
                sprungUnterdrueckt = false;
            }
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
            if (markiereInhaltszeile(inhalte, QuellenAuswahl.Ebene.INHALT, seite)) {
                markiereInhaltszeile(abschnitte, QuellenAuswahl.Ebene.ABSCHNITT, seite);
            }
        } finally {
            vorgang = Vorgang.NUTZER;
        }
    }

    private boolean markiereInhaltszeile(TableView<InhaltTabellenEintrag> tabelle, QuellenAuswahl.Ebene ebene, int seite) {
        var ziel = QuellenAuswahl.markierungsziel(tabelle.getItems(), tabelle.getSelectionModel().getSelectedItem(),
                auswahl.geschuetzt(ebene), seite,
                InhaltTabellenEintrag::getSeiteVon, InhaltTabellenEintrag::getSeiteBis);
        markiereZeile(tabelle, ziel);
        return ziel != null;
    }

    private static <T> void markiereZeile(TableView<T> tabelle, T zeile) {
        if (zeile == null) tabelle.getSelectionModel().clearSelection();
        else if (tabelle.getSelectionModel().getSelectedItem() != zeile) {
            tabelle.getSelectionModel().select(zeile);
            tabelle.scrollTo(zeile);
        }
    }

    /** Explorersprung (NAV-03, 4): R6 vor dem Seitenwechsel, danach wie bisher. */
    private void springeZuSeite(int seite) {
        if (seite < 1 || seite > dokument.seitenzahl()) return;
        begrenzung.vorSprung(seite, Navigationsbegrenzung.Sprungart.EXPLORERSPRUNG);
        auswahl.seiteAuswahl(seite);
        if (seite == dokument.aktuelleSeite()) return;
        dokument.zeigeSeite(seite);
    }

    // ---------------------------------------------------------------- Aufrufe des Hauptfensters

    record Strukturziel(int band, int heft, Integer eintrag, Integer inhalt, Integer abschnitt) {
        Strukturziel kind(int id) {
            if (eintrag == null) return new Strukturziel(band, heft, id, null, null);
            if (inhalt == null) return new Strukturziel(band, heft, eintrag, id, null);
            return new Strukturziel(band, heft, eintrag, inhalt, id);
        }
    }

    void zurStrukturseite(Strukturziel ziel, Runnable fehlt) {
        zielPruefung.verwerfe();
        if (geschlossen || !Objects.equals(auswahl.band(), ziel.band())) {
            fehlt.run();
            return;
        }
        // Erst den ganzen ID-Pfad samt Zielseite prüfen. Die bestehende Auswahl
        // bleibt auch bei fehlenden Zeilen oder Lesefehlern unangetastet.
        Heft gefunden = hefte.getItems().stream().filter(h -> h.getHeftID() == ziel.heft()).findFirst().orElse(null);
        if (gefunden == null) {
            fehlt.run();
            return;
        }
        Integer seite = gefunden.getSeiteVon();
        if (ziel.eintrag() != null) {
            var liste = pruefliste(heftCache, ziel.heft(), quellen::hefteintraege, ziel, fehlt);
            if (liste == null) return;
            var eintrag = liste.stream().filter(e -> e.getHeftEintragID() == ziel.eintrag()).findFirst().orElse(null);
            if (eintrag == null) { fehlt.run(); return; }
            seite = eintrag.getSeiteVon();
            if (ziel.inhalt() != null) {
                var zeilen = pruefliste(inhaltCache, ziel.eintrag(), quellen::inhalte, ziel, fehlt);
                if (zeilen == null) return;
                var inhalt = zeilen.stream().filter(i -> ziel.inhalt().equals(i.getInhaltseinheitId())).findFirst().orElse(null);
                if (inhalt == null) { fehlt.run(); return; }
                seite = inhalt.getSeiteVon();
                if (ziel.abschnitt() != null) {
                    var teile = pruefliste(abschnittCache, ziel.inhalt(), quellen::abschnitte, ziel, fehlt);
                    if (teile == null) return;
                    seite = teile.stream().filter(a -> ziel.abschnitt().equals(a.getInhaltseinheitId()))
                            .findFirst().map(InhaltTabellenEintrag::getSeiteVon).orElse(null);
                }
            }
        }
        if (seite == null || seite < 1 || seite > dokument.seitenzahl()) {
            fehlt.run();
            return;
        }
        if (ziel.eintrag() != null) {
            waehlePfad(new Suchauswahl(ziel.heft(), ziel.eintrag(), ziel.inhalt(), ziel.abschnitt(), fehlt, true));
            return;
        }
        gesuchterTreffer = null;
        for (Heft heft : hefte.getItems()) {
            if (heft.getHeftID() != ziel.heft()) continue;
            sprungUnterdrueckt = true;
            try {
                hefte.getSelectionModel().select(heft);
                hefte.scrollTo(heft);
                eintraege.getSelectionModel().clearSelection();
                auswahl.bestaetige(QuellenAuswahl.Ebene.HEFT);
            } finally {
                sprungUnterdrueckt = false;
            }
            zeigeStrukturziel(heft.getSeiteVon(), fehlt);
            return;
        }
        fehlt.run();
    }

    private interface Pruefleser<T> { List<T> lade(int id) throws Exception; }

    private <T> List<T> pruefliste(Ladecache<T> cache, int id, Pruefleser<T> leser,
                                    Strukturziel ziel, Runnable fehlt) {
        var liste = cache.vorhanden(id);
        if (liste == null) {
            zielPruefung.lade(pruefe -> List.copyOf(leser.lade(id)), gelesen -> {
                cache.merke(id, gelesen);
                zurStrukturseite(ziel, fehlt);
            }, fehler -> fehlt.run());
        }
        return liste;
    }

    private void zeigeStrukturziel(Integer seite, Runnable fehlt) {
        if (seite == null || seite < 1 || seite > dokument.seitenzahl()) {
            fehlt.run();
            return;
        }
        springeZuSeite(seite);
        auswahl.sperreSeitenabgleich();
        dokument.auswahlGeaendert();
        dokument.aktiviereAnsicht();
    }

    /** „Im Hauptfenster öffnen“: ausdrücklicher Sprung zur gewählten tiefsten Ebene. */
    void zumDokument() {
        var abschnitt = abschnitte.getSelectionModel().getSelectedItem();
        var inhalt = inhalte.getSelectionModel().getSelectedItem();
        var eintrag = eintraege.getSelectionModel().getSelectedItem();
        var heft = hefte.getSelectionModel().getSelectedItem();
        if (abschnitt != null && bereichVon(abschnitt) != null) {
            springeZurAuswahl(QuellenAuswahl.Ebene.ABSCHNITT, bereichVon(abschnitt));
        } else if (inhalt != null && inhalt.getSeiteVon() != null && inhalt.getSeiteVon() > 0) {
            springeZurAuswahl(QuellenAuswahl.Ebene.INHALT,
                    QuellenAuswahl.Bereich.aus(inhalt.getSeiteVon(), inhalt.getSeiteBis()));
        } else if (eintrag != null && eintrag.getSeiteVon() > 0) {
            springeZurAuswahl(QuellenAuswahl.Ebene.HEFTEINTRAG,
                    QuellenAuswahl.Bereich.aus(eintrag.getSeiteVon(), eintrag.getSeiteBis()));
        } else if (heft != null) {
            springeZurAuswahl(QuellenAuswahl.Ebene.HEFT,
                    QuellenAuswahl.Bereich.aus(heft.getSeiteVon(), heft.getSeiteBis()));
        }   // ORD-NAV-04 (U13): ohne Auswahl wirkungslos; eine Begrenzung hebt nur R3 auf
        dokument.auswahlGeaendert();
        dokument.aktiviereAnsicht();
    }

    private void springeZurAuswahl(QuellenAuswahl.Ebene ebene, QuellenAuswahl.Bereich bereich) {
        auswahl.bestaetige(ebene);
        if (bereich != null) springeZuSeite(bereich.von());
    }

    /** Suchtreffer: Heft wählen und den Hefteintrag nach dem Laden auswählen. */
    void waehleSuchtreffer(int heftId, int heftEintragId) {
        waehleSuchtreffer(heftId, heftEintragId, null, null, () -> { });
    }

    /**
     * ORD-SUCHE.02: Suchtreffer auf Hefteintrag, Inhaltseinheit oder Abschnitt. Setzt nie eine Begrenzung.
     *
     * @param fehlt wird gerufen, wenn das Ziel nicht mehr vorhanden oder nicht lesbar ist; dann bleibt die
     *              nächsthöhere gefundene Ebene gewählt
     */
    void waehleSuchtreffer(int heftId, int heftEintragId, Integer inhaltId, Integer abschnittId, Runnable fehlt) {
        waehlePfad(new Suchauswahl(heftId, heftEintragId, inhaltId, abschnittId, fehlt, false));
    }

    private void waehlePfad(Suchauswahl ziel) {
        zielPruefung.verwerfe();
        gesuchterTreffer = ziel;
        int heftId = ziel.heftId();
        for (Heft heft : hefte.getItems()) {
            if (heft.getHeftID() == heftId) {
                hefte.getSelectionModel().select(heft);
                hefte.scrollTo(heft);
                break;
            }
        }
        if (!Objects.equals(auswahl.heft(), heftId)) {
            gesuchterTreffer = null;
            ziel.fehlt().run();
        } else if (gesuchterTreffer != null && !eintraegeLader.laedt()) {
            if (ziel.struktur() && eintragsliste.isEmpty()) {
                // Nach einem früheren Lesefehler ist dasselbe Heft noch ausgewählt.
                // Dadurch fehlt der Auswahlwechsel, der sonst die geprüfte Liste übernimmt.
                zeigeGeladeneHefteintraege(heftCache.vorhanden(heftId));
            } else waehleGesuchtenHeftEintrag();
        }
    }

    /** Der Sprung zu einem Suchtreffer ist noch nicht abgeschlossen. */
    boolean suchtTreffer() {
        return gesuchterTreffer != null;
    }

    private void waehleGesuchtenHeftEintrag() {
        Suchauswahl treffer = gesuchterTreffer;
        if (treffer == null || !Objects.equals(auswahl.heft(), treffer.heftId())) return;
        if (eintragsliste.stream().noneMatch(e -> e.getHeftEintragID() == treffer.heftEintragId())) {
            var heft = hefte.getSelectionModel().getSelectedItem();
            beendeTreffersuche(treffer.tiefer() && heft != null ? heft.getSeiteVon() : null, true);
            return;
        }
        try {
            typfilter.getSelectionModel().selectFirst();
            wendeTypfilterAn();
            HeftEintrag aktuell = eintraege.getSelectionModel().getSelectedItem();
            if (aktuell != null && aktuell.getHeftEintragID() == treffer.heftEintragId()) {
                auswahl.bestaetige(QuellenAuswahl.Ebene.HEFTEINTRAG);
                if (treffer.tiefer()) {
                    if (!inhalteLader.laedt()) {
                        if (treffer.struktur() && inhalte.getItems().isEmpty()) {
                            zeigeGeladeneInhalte(inhaltCache.vorhanden(treffer.heftEintragId()), null);
                        } else waehleGesuchtenInhalt();
                    }
                    return;
                }
                inhalte.getSelectionModel().clearSelection();   // ORD-SUCHE.02a: Ziel ist der Hefteintrag selbst
                if (treffer.struktur()) {
                    beendeTreffersuche(aktuell.getSeiteVon(), false);
                    return;
                }
                springeZuSeite(aktuell.getSeiteVon());
                auswahl.sperreSeitenabgleich();
                dokument.auswahlGeaendert();
            } else {
                for (HeftEintrag eintrag : eintraege.getItems()) {
                    if (eintrag.getHeftEintragID() == treffer.heftEintragId()) {
                        eintraege.getSelectionModel().select(eintrag);
                        eintraege.scrollTo(eintrag);
                        if (treffer.struktur() && !treffer.tiefer()) beendeTreffersuche(eintrag.getSeiteVon(), false);
                        break;
                    }
                }
            }
        } finally {
            if (!treffer.tiefer()) gesuchterTreffer = null;
        }
    }

    private void waehleGesuchtenInhalt() {
        Suchauswahl treffer = gesuchterTreffer;
        if (!Objects.equals(auswahl.heftEintrag(), treffer.heftEintragId())) return;
        var zeile = zeileMit(inhalte, treffer.inhaltId());
        if (zeile == null) {
            var eintrag = eintraege.getSelectionModel().getSelectedItem();
            beendeTreffersuche(eintrag == null ? null : eintrag.getSeiteVon(), true);
            return;
        }
        inhalte.scrollTo(zeile);
        boolean bereitsGewaehlt = Objects.equals(auswahl.inhalt(), treffer.inhaltId());
        if (bereitsGewaehlt) auswahl.bestaetige(QuellenAuswahl.Ebene.INHALT);
        else inhalte.getSelectionModel().select(zeile);   // lädt die Abschnitte; das Abschnittsziel folgt danach
        if (treffer.abschnittId() == null) {
            abschnitte.getSelectionModel().clearSelection();
            beendeTreffersuche(zeile.getSeiteVon(), false);
        } else if (bereitsGewaehlt && !abschnitteLader.laedt()) {
            if (treffer.struktur() && abschnitte.getItems().isEmpty()) {
                zeigeGeladeneAbschnitte(abschnittCache.vorhanden(treffer.inhaltId()), null);
            } else waehleGesuchtenAbschnitt();
        }
    }

    private void waehleGesuchtenAbschnitt() {
        Suchauswahl treffer = gesuchterTreffer;
        if (!Objects.equals(auswahl.inhalt(), treffer.inhaltId())) return;
        var zeile = zeileMit(abschnitte, treffer.abschnittId());
        if (zeile == null) {
            var inhalt = inhalte.getSelectionModel().getSelectedItem();
            beendeTreffersuche(inhalt == null ? null : inhalt.getSeiteVon(), true);
            return;
        }
        abschnitte.scrollTo(zeile);
        if (Objects.equals(auswahl.abschnitt(), treffer.abschnittId())) auswahl.bestaetige(QuellenAuswahl.Ebene.ABSCHNITT);
        else abschnitte.getSelectionModel().select(zeile);
        beendeTreffersuche(zeile.getSeiteVon(), false);
    }

    private static InhaltTabellenEintrag zeileMit(TableView<InhaltTabellenEintrag> tabelle, Integer id) {
        return tabelle.getItems().stream().filter(z -> id.equals(z.getInhaltseinheitId())).findFirst().orElse(null);
    }

    /** Schließt den Sprung ab: einmaliger Seitenwechsel, danach bleibt die gewählte Ebene bestehen. */
    private void beendeTreffersuche(Integer seite, boolean fehlt) {
        Suchauswahl treffer = gesuchterTreffer;
        gesuchterTreffer = null;
        if (treffer.struktur()) {
            zeigeStrukturziel(fehlt ? null : seite, treffer.fehlt());
            return;
        }
        if (seite != null) springeZuSeite(seite);
        auswahl.sperreSeitenabgleich();
        dokument.auswahlGeaendert();
        if (fehlt) treffer.fehlt().run();
    }

    /**
     * ORD-NAV-04 (K6, ersetzt {@code waehleBandebene}): vor einem Sprung von außen auf {@code seite} bleibt die
     * Auswahl bis zur tiefsten Ebene erhalten, deren Bereich die Seite enthält; tiefere oder nicht passende Ebenen
     * entfallen. Die Begrenzung bleibt hier unberührt (R6 regelt der Sprungweg).
     */
    void behalteAuswahlFuer(int seite) {
        Heft heft = hefte.getSelectionModel().getSelectedItem();
        HeftEintrag eintrag = eintraege.getSelectionModel().getSelectedItem();
        InhaltTabellenEintrag inhalt = inhalte.getSelectionModel().getSelectedItem();
        InhaltTabellenEintrag abschnitt = abschnitte.getSelectionModel().getSelectedItem();
        gesuchterTreffer = null;
        if (auswahl.heft() != null && (heft == null || !enthaelt(heft.getSeiteVon(), heft.getSeiteBis(), seite))) {
            waehleAb(QuellenAuswahl.Ebene.HEFT);
        } else if (auswahl.heftEintrag() != null
                && (eintrag == null || !enthaelt(eintrag.getSeiteVon(), eintrag.getSeiteBis(), seite))) {
            waehleAb(QuellenAuswahl.Ebene.HEFTEINTRAG);
        } else if (auswahl.inhalt() != null
                && (inhalt == null || !enthaelt(inhalt.getSeiteVon(), inhalt.getSeiteBis(), seite))) {
            waehleAb(QuellenAuswahl.Ebene.INHALT);
        } else if (auswahl.abschnitt() != null
                && (abschnitt == null || !enthaelt(abschnitt.getSeiteVon(), abschnitt.getSeiteBis(), seite))) {
            waehleAb(QuellenAuswahl.Ebene.ABSCHNITT);
        }
        dokument.auswahlGeaendert();
    }

    private static boolean enthaelt(Integer von, Integer bis, int seite) {
        var bereich = QuellenAuswahl.Bereich.aus(von, bis);
        return bereich != null && bereich.enthaelt(seite);
    }

    /** Programmgesteuerte Abwahl einer Ebene samt tieferer Ebenen (keine Nutzerwahl, kein Sprung). */
    private void waehleAb(QuellenAuswahl.Ebene ebene) {
        auswahl.waehle(ebene, null, QuellenAuswahl.Ursprung.DOKUMENT);
        tauscheAus(() -> {
            abschnitte.getSelectionModel().clearSelection();
            if (ebene != QuellenAuswahl.Ebene.ABSCHNITT) inhalte.getSelectionModel().clearSelection();
            if (ebene.ordinal() < QuellenAuswahl.Ebene.INHALT.ordinal()) eintraege.getSelectionModel().clearSelection();
            if (ebene == QuellenAuswahl.Ebene.HEFT) hefte.getSelectionModel().clearSelection();
        });
        if (ebene == QuellenAuswahl.Ebene.HEFT) ladeHefteintraege(null);
        else if (ebene == QuellenAuswahl.Ebene.HEFTEINTRAG) ladeInhalte(null, null);
        else if (ebene == QuellenAuswahl.Ebene.INHALT) ladeAbschnitte(null, null);
    }

    /**
     * ORD-NAV-04 Schritt 5 (H5, U3–U5): die Heftliste nach „Heft erfassen“, „Heft ändern“ oder „Heft löschen“ neu
     * setzen. {@code auswahlBehalten}: das gewählte Heft bleibt (über seine ID) ohne Seitensprung gewählt, auch mit
     * Eintrags- und Inhaltsauswahl; sonst oder wenn es fehlt, wird es programmgesteuert abgewählt (F1).
     * R9/R10: Eine Begrenzung auf ein Heft folgt seinem gespeicherten Bereich oder entfällt mit dem Heft.
     */
    void ladeHefteNeu(List<Heft> liste, boolean auswahlBehalten) {
        zielPruefung.verwerfe();
        Integer gewaehlt = auswahl.heft();
        Heft bleibt = !auswahlBehalten || gewaehlt == null ? null
                : liste.stream().filter(h -> h.getHeftID() == gewaehlt).findFirst().orElse(null);
        if (gewaehlt != null && bleibt == null) waehleAb(QuellenAuswahl.Ebene.HEFT);
        tauscheAus(() -> {
            hefte.getItems().setAll(liste);
            if (bleibt != null) hefte.getSelectionModel().select(bleibt);
            else hefte.getSelectionModel().clearSelection();
        });
        var bezug = begrenzung.bezug();
        if (bezug != null && bezug.ebene() == QuellenAuswahl.Ebene.HEFT) {
            Heft heft = liste.stream().filter(h -> h.getHeftID() == bezug.id()).findFirst().orElse(null);
            begrenzung.aktualisiere(QuellenAuswahl.Ebene.HEFT, bezug.id(), heft == null ? null : bezeichnung(heft),
                    heft == null ? null : QuellenAuswahl.Bereich.aus(heft.getSeiteVon(), heft.getSeiteBis()));
        }
        dokument.auswahlGeaendert();
    }

    /**
     * ORD-VIS-01g.1 (N1): Eine Änderung des Seitenmappings kann die Bereiche aller Ebenen des Bandes verschieben.
     * Alle Zwischenspeicher verfallen, das Heft wird ohne Seitensprung abgewählt. Eine Begrenzung auf ein Heft
     * folgt dem neuen Bereich (R9); auf tieferen Ebenen entfällt sie, weil ihr Bereich nicht mehr gesichert ist.
     */
    void seitenbereicheGeaendert(List<Heft> liste) {
        heftCache.leere();
        inhaltCache.leere();
        abschnittCache.leere();
        var bezug = begrenzung.bezug();
        if (bezug != null && bezug.ebene() != QuellenAuswahl.Ebene.HEFT) hebeBegrenzungAuf();
        ladeHefteNeu(liste, false);
    }

    // ---------------------------------------------------------------- Navigationsbegrenzung (ORD-NAV-04)

    Navigationsbegrenzung begrenzung() {
        return begrenzung;
    }

    /** R2: Bezug für Schaltfläche und Strg+B ist die tiefste gewählte Ebene mit gültigem Bereich. */
    boolean kannBegrenzen() {
        return begrenzbareAuswahl() != null;
    }

    private Runnable begrenzbareAuswahl() {
        InhaltTabellenEintrag abschnitt = auswahl.abschnitt() == null ? null
                : abschnitte.getSelectionModel().getSelectedItem();
        if (abschnitt != null && bereichVon(abschnitt) != null) {
            return () -> begrenzeAuf(QuellenAuswahl.Ebene.ABSCHNITT, abschnitt);
        }
        InhaltTabellenEintrag inhalt = auswahl.inhalt() == null ? null : inhalte.getSelectionModel().getSelectedItem();
        if (inhalt != null && QuellenAuswahl.Bereich.aus(inhalt.getSeiteVon(), inhalt.getSeiteBis()) != null) {
            return () -> begrenzeAuf(QuellenAuswahl.Ebene.INHALT, inhalt);
        }
        HeftEintrag eintrag = auswahl.heftEintrag() == null ? null : eintraege.getSelectionModel().getSelectedItem();
        if (eintrag != null && QuellenAuswahl.Bereich.aus(eintrag.getSeiteVon(), eintrag.getSeiteBis()) != null) {
            return () -> begrenzeAuf(QuellenAuswahl.Ebene.HEFTEINTRAG, eintrag);
        }
        Heft heft = auswahl.heft() == null ? null : hefte.getSelectionModel().getSelectedItem();
        if (heft != null && QuellenAuswahl.Bereich.aus(heft.getSeiteVon(), heft.getSeiteBis()) != null) {
            return () -> begrenzeAuf(QuellenAuswahl.Ebene.HEFT, heft);
        }
        return null;
    }

    /** „Auf Auswahl begrenzen“ (R2). @return ob eine Begrenzung gesetzt wurde */
    boolean begrenzeAufAuswahl() {
        Runnable setzen = begrenzbareAuswahl();
        if (setzen == null) return false;
        setzen.run();
        return true;
    }

    /** Strg+B (R2, R3): hebt eine aktive Begrenzung immer auf, sonst begrenzt es auf die Auswahl. */
    boolean schalteBegrenzung() {
        if (begrenzung.hebeAuf(Navigationsbegrenzung.Grund.NUTZER)) return true;
        return begrenzeAufAuswahl();
    }

    /** R3: Aufheben ändert weder Auswahl noch Seite noch Synchronisierung. */
    boolean hebeBegrenzungAuf() {
        return begrenzung.hebeAuf(Navigationsbegrenzung.Grund.NUTZER);
    }

    /**
     * R2: Begrenzung auf eine Zeile setzen. Liegt die aktuelle Seite außerhalb, führt die Ansicht zur Anfangsseite;
     * Auswahl und Synchronisierung bleiben unverändert (T3).
     */
    void begrenzeAuf(QuellenAuswahl.Ebene ebene, Object zeile) {
        QuellenAuswahl.Bereich bereich;
        int id;
        String text;
        switch (zeile) {
            case Heft h -> { bereich = QuellenAuswahl.Bereich.aus(h.getSeiteVon(), h.getSeiteBis()); id = h.getHeftID(); text = bezeichnung(h); }
            case HeftEintrag e -> { bereich = QuellenAuswahl.Bereich.aus(e.getSeiteVon(), e.getSeiteBis()); id = e.getHeftEintragID(); text = bezeichnung(e); }
            case InhaltTabellenEintrag i -> { bereich = QuellenAuswahl.Bereich.aus(i.getSeiteVon(), i.getSeiteBis()); id = i.getInhaltseinheitId(); text = bezeichnung(i); }
            default -> throw new IllegalArgumentException("Keine Explorerzeile: " + zeile);
        }
        if (bereich == null) return;
        if (ebene == QuellenAuswahl.Ebene.INHALT) inhaltsElternteil = auswahl.heftEintrag();
        if (ebene == QuellenAuswahl.Ebene.ABSCHNITT) abschnittsElternteil = auswahl.inhalt();
        begrenzung.setze(ebene, id, text, bereich);
        int seite = dokument.aktuelleSeite();
        if (seite > 0 && !bereich.enthaelt(seite) && bereich.von() <= dokument.seitenzahl()) springeZuSeite(bereich.von());
        dokument.auswahlGeaendert();
    }

    /** Hefteintrag, zu dem eine Begrenzung auf eine Inhaltseinheit gehört (für R9/R10 beim Neuladen). */
    private Integer inhaltsElternteil;
    /** Inhaltseinheit, zu der eine Begrenzung auf einen Abschnitt gehört. */
    private Integer abschnittsElternteil;

    static String bezeichnung(Heft heft) {
        return "Heft " + heft.getHeftNummer();
    }

    static String bezeichnung(HeftEintrag eintrag) {
        String titel = eintrag.getTitel();
        return "Hefteintrag „" + (titel == null || titel.isBlank() ? "ohne Titel" : titel) + "“";
    }

    static String bezeichnung(InhaltTabellenEintrag inhalt) {
        String titel = inhalt.getTitel();
        return (inhalt.getElternId() == null ? "Inhaltseinheit „" : "Abschnitt „") + (titel == null || titel.isBlank() ? "ohne Titel" : titel) + "“";
    }

    /**
     * K2 (S2): Liegt die aktuelle Seite außerhalb der tiefsten gewählten Einheit, wird das dauerhaft benannt,
     * z. B. „Seite 9 liegt außerhalb von Heft I (S. 1–6)“; sonst {@code null}.
     */
    String ausserhalbHinweis() {
        int seite = dokument.aktuelleSeite();
        if (seite <= 0) return null;
        String einheit = null;
        QuellenAuswahl.Bereich bereich = null;
        InhaltTabellenEintrag abschnitt = abschnitte.getSelectionModel().getSelectedItem();
        InhaltTabellenEintrag inhalt = inhalte.getSelectionModel().getSelectedItem();
        HeftEintrag eintrag = eintraege.getSelectionModel().getSelectedItem();
        Heft heft = hefte.getSelectionModel().getSelectedItem();
        if (auswahl.abschnitt() != null && abschnitt != null) {
            einheit = bezeichnung(abschnitt);
            bereich = bereichVon(abschnitt);
        } else if (auswahl.inhalt() != null && inhalt != null) {
            einheit = bezeichnung(inhalt);
            bereich = QuellenAuswahl.Bereich.aus(inhalt.getSeiteVon(), inhalt.getSeiteBis());
        } else if (auswahl.heftEintrag() != null && eintrag != null) {
            einheit = bezeichnung(eintrag);
            bereich = QuellenAuswahl.Bereich.aus(eintrag.getSeiteVon(), eintrag.getSeiteBis());
        } else if (auswahl.heft() != null && heft != null) {
            einheit = bezeichnung(heft);
            bereich = QuellenAuswahl.Bereich.aus(heft.getSeiteVon(), heft.getSeiteBis());
        }
        if (bereich == null || bereich.enthaelt(seite)) return null;
        return "Seite " + seite + " liegt außerhalb von " + einheit + " (" + Navigationsbegrenzung.kurz(bereich) + ")";
    }

    private <T> void kontextmenue(TableView<T> tabelle, QuellenAuswahl.Ebene ebene, String text) {
        MenuItem begrenzen = new MenuItem(text);
        MenuItem aufheben = new MenuItem("Begrenzung aufheben");
        begrenzen.setOnAction(e -> {
            T zeile = tabelle.getSelectionModel().getSelectedItem();
            if (zeile != null) begrenzeAuf(ebene, zeile);
        });
        aufheben.setOnAction(e -> hebeBegrenzungAuf());
        ContextMenu menue = new ContextMenu(begrenzen, aufheben);
        menue.setOnShowing(e -> {
            T zeile = tabelle.getSelectionModel().getSelectedItem();
            begrenzen.setDisable(zeile == null || bereichVon(zeile) == null);
            aufheben.setDisable(!begrenzung.aktiv());
        });
        tabelle.setContextMenu(menue);
    }

    private static QuellenAuswahl.Bereich bereichVon(Object zeile) {
        return switch (zeile) {
            case Heft h -> QuellenAuswahl.Bereich.aus(h.getSeiteVon(), h.getSeiteBis());
            case HeftEintrag e -> QuellenAuswahl.Bereich.aus(e.getSeiteVon(), e.getSeiteBis());
            case InhaltTabellenEintrag i -> QuellenAuswahl.Bereich.aus(i.getSeiteVon(), i.getSeiteBis());
            default -> null;
        };
    }

    private static int idVon(Object zeile) {
        return switch (zeile) {
            case Heft h -> h.getHeftID();
            case HeftEintrag e -> e.getHeftEintragID();
            case InhaltTabellenEintrag i -> i.getInhaltseinheitId();
            default -> -1;
        };
    }

    /** R4: Lucide „lock“ in der Bezugszeile (erste Spalte), ohne eigenen Zeilenhintergrund. */
    @SuppressWarnings("unchecked")
    private <T> void zeigeSchloss(TableView<T> tabelle, QuellenAuswahl.Ebene ebene) {
        if (tabelle.getColumns().isEmpty()) return;
        TableColumn<T, Object> spalte = (TableColumn<T, Object>) tabelle.getColumns().getFirst();
        var basis = spalte.getCellFactory();
        spalte.setCellFactory(col -> {
            TableCell<T, Object> zelle = basis.call(col);
            Runnable nachfuehren = () -> {
                int index = zelle.getIndex();
                T zeile = zelle.isEmpty() || index < 0 || index >= tabelle.getItems().size()
                        ? null : tabelle.getItems().get(index);
                boolean bezug = zeile != null && begrenzung.betrifft(ebene, idVon(zeile));
                if (bezug && !(zelle.getGraphic() != null && zelle.getGraphic().getStyleClass().contains(SCHLOSS))) {
                    var schloss = de.kluecki.db.UI.gestaltung.Symbole.linie(de.kluecki.db.UI.gestaltung.Symbole.Linie.LOCK);
                    schloss.getStyleClass().add(SCHLOSS);
                    zelle.setGraphic(schloss);
                    zelle.setAccessibleHelp("Navigation ist auf diese Zeile begrenzt");
                } else if (!bezug && zelle.getGraphic() != null && zelle.getGraphic().getStyleClass().contains(SCHLOSS)) {
                    zelle.setGraphic(null);
                    zelle.setAccessibleHelp(null);
                }
            };
            zelle.indexProperty().addListener((o, a, n) -> nachfuehren.run());
            zelle.itemProperty().addListener((o, a, n) -> nachfuehren.run());
            zelle.emptyProperty().addListener((o, a, n) -> nachfuehren.run());
            // starke Referenz an der Zelle, schwacher Beobachter an der Steuerung (Zellen werden wiederverwendet)
            javafx.beans.value.ChangeListener<Number> beobachter = (o, a, n) -> nachfuehren.run();
            zelle.getProperties().put(SCHLOSS, beobachter);
            begrenzungsstand.addListener(new javafx.beans.value.WeakChangeListener<>(beobachter));
            return zelle;
        });
    }

    static final String SCHLOSS = "ord-begrenzung-schloss";

    /** Bandwechsel: Listen, Zwischenspeicher und laufende Leseaufträge verwerfen. */
    void leere() {
        zielPruefung.verwerfe();
        begrenzung.hebeAuf(Navigationsbegrenzung.Grund.BANDWECHSEL);   // R13
        heftCache.leere();
        inhaltCache.leere();
        abschnittCache.leere();
        eintraegeLader.verwerfe();
        inhalteLader.verwerfe();
        abschnitteLader.verwerfe();
        gesuchterTreffer = null;
        Listenzustand.setze(hefte, Listenzustand.keineAuswahl("Bitte einen Band wählen."));
        Listenzustand.setze(eintraege, Listenzustand.keineAuswahl("Bitte ein Heft wählen."));
        Listenzustand.setze(inhalte, Listenzustand.keineAuswahl("Bitte einen Hefteintrag wählen."));
        Listenzustand.setze(abschnitte, Listenzustand.keineAuswahl("Bitte eine Inhaltseinheit wählen."));
        hefte.getSelectionModel().clearSelection();
        eintraege.getSelectionModel().clearSelection();
        inhalte.getSelectionModel().clearSelection();
        abschnitte.getSelectionModel().clearSelection();
        hefte.getItems().clear();
        eintragsliste.clear();
        eintraege.getItems().clear();
        inhalte.getItems().clear();
        abschnitte.getItems().clear();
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
        InhaltTabellenEintrag abschnitt = abschnitte.getSelectionModel().getSelectedItem();
        if (auswahl.abschnitt() != null && abschnitt != null && abschnitt.getTitel() != null) {
            teile.add(abschnitt.getTitel());
        }
        return teile;
    }

    /** Grundlage der Druck-, PDF- und Bearbeitungsaktionen des Hauptfensters. */
    Ausgaben ausgaben() {
        return new Ausgaben(hefte.getSelectionModel().getSelectedItem() != null,
                eintraege.getSelectionModel().getSelectedItem() != null,
                inhalte.getSelectionModel().getSelectedItem() != null);
    }

    /** Läuft noch ein Leseauftrag für Hefteinträge, Inhaltseinheiten oder Abschnitte? */
    boolean laedt() {
        return zielPruefung.laedt() || eintraegeLader.laedt() || inhalteLader.laedt() || abschnitteLader.laedt();
    }

    @Override
    public void close() {
        zielPruefung.close();
        if (geschlossen) return;
        geschlossen = true;
        synchron.removeListener(synchronListener);
        typfilter.valueProperty().removeListener(filterListener);
        heftCache.leere();
        inhaltCache.leere();
        abschnittCache.leere();
        eintraegeLader.close();
        inhalteLader.close();
        abschnitteLader.close();
    }
}
