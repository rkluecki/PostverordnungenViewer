package de.kluecki.db.UI;

import de.kluecki.db.InhaltTabellenEintrag;
import de.kluecki.db.Lesefehler;
import de.kluecki.db.UI.gestaltung.Datensatznavigation;
import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Fensterregeln;
import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.model.HeftEintrag;
import de.kluecki.db.model.Inhaltstyp;
import de.kluecki.db.repository.InhaltseinheitRepository;
import de.kluecki.db.repository.InhaltstypRepository;
import de.kluecki.db.repository.Seitenbereich;
import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibschutz;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.util.List;
import java.util.function.Function;
import java.util.function.IntConsumer;

/**
 * ORD-040.2: Erfassung der Abschnitte einer Inhaltseinheit. Nummern vergibt das Repository; angezeigt wird die
 * berechnete Form „3.2“. Nach jeder Änderung wird der gespeicherte Bestand neu gelesen und die Auswahl über die
 * Datenbank-ID gehalten. Jedes Fenster hat eigene Felder; es gibt keinen statischen Zustand.
 */
public final class AbschnitteWindow {

    /** Datenzugang und Berechtigungen des Fensters; dadurch ohne Datenbank prüfbar. */
    interface Dienst {
        List<InhaltTabellenEintrag> lade(int inhaltseinheitId);

        List<Inhaltstyp> typen();

        boolean istErlaubt(Schreibeinstieg einstieg);

        /** @return vergebene Nummer */
        int anlegen(int elternId, int heftEintragId, String titel, int typId, Seitenbereich seiten, String beschreibung);

        void aendern(InhaltTabellenEintrag abschnitt, int elternId, int heftEintragId, String titel, int typId,
                     Seitenbereich seiten, String beschreibung);

        void verschieben(InhaltTabellenEintrag abschnitt, int elternId, int heftEintragId, boolean nachOben);

        void loeschen(InhaltTabellenEintrag abschnitt, int elternId, int heftEintragId);
    }

    private static final String TITEL = "Abschnitte bearbeiten";
    private static final String VORGABETYP = "Abschnitt";

    private final Stage stage = new Stage();
    private final InhaltTabellenEintrag eltern;
    private final int elternId;
    private final int heftEintragId;
    private final Dienst dienst;
    private final IntConsumer geaendert;
    private final IntConsumer seiteAuswaehlen;

    private final TableView<InhaltTabellenEintrag> tabelle = new TableView<>();
    private final ObservableList<InhaltTabellenEintrag> daten = FXCollections.observableArrayList();
    private final TextField nummer = new TextField();
    private final TextField titel = new TextField();
    private final ComboBox<Inhaltstyp> typ = new ComboBox<>();
    private final TextField seiteVon = new TextField();
    private final TextField seiteBis = new TextField();
    private final TextArea beschreibung = new TextArea();
    private final Button nachOben = new Button("Nach oben");
    private final Button nachUnten = new Button("Nach unten");
    private final Button neu = new Button("Neu");
    private final Button loeschen = new Button("Löschen");
    private final Button speichern = new Button("Speichern");
    private final Datensatznavigation<InhaltTabellenEintrag> navigation;

    private List<Object> ausgang = List.of();
    /** Programmgesteuerte Auswahl: kein Schutzdialog, kein Seitensprung. */
    private boolean intern;
    private boolean geladen;
    private Runnable beiUnklar = () -> {};

    /**
     * @param geaendert erhält nach jeder gespeicherten Änderung die ID der Inhaltseinheit
     * @param seiteAuswaehlen erhält bei Auswahl eines Abschnitts dessen Anfangsseite
     */
    public static void open(Window besitzer, HeftEintrag heftEintrag, InhaltTabellenEintrag eltern,
                            IntConsumer geaendert, IntConsumer seiteAuswaehlen) {
        open(besitzer, heftEintrag, eltern, geaendert, seiteAuswaehlen, () -> {});
    }

    public static void open(Window besitzer, HeftEintrag heftEintrag, InhaltTabellenEintrag eltern,
                            IntConsumer geaendert, IntConsumer seiteAuswaehlen, Runnable beiUnklar) {
        var fenster = new AbschnitteWindow(besitzer, heftEintrag, eltern, produktiv(), geaendert, seiteAuswaehlen);
        fenster.beiUnklar = beiUnklar;
        fenster.stage.showAndWait();
    }

    AbschnitteWindow(Window besitzer, HeftEintrag heftEintrag, InhaltTabellenEintrag eltern, Dienst dienst,
                     IntConsumer geaendert, IntConsumer seiteAuswaehlen) {
        this.eltern = eltern;
        this.elternId = eltern.getInhaltseinheitId();
        this.heftEintragId = heftEintrag.getHeftEintragID();
        this.dienst = dienst;
        this.geaendert = geaendert;
        this.seiteAuswaehlen = seiteAuswaehlen;

        HilfeKontext.setze(stage, Hilfeziel.H11_6);
        stage.setTitle(TITEL);
        stage.initModality(Modality.APPLICATION_MODAL);
        if (besitzer != null) stage.initOwner(besitzer);

        Label kopf = new Label("Inhaltseinheit " + eltern.getNrAnzeige() + " – " + eltern.getTitel());
        kopf.getStyleClass().add("ord-fenstertitel");
        kopf.setWrapText(true);
        Label herkunft = new Label("Hefteintrag: " + heftEintrag.getTitel());
        herkunft.setWrapText(true);
        VBox oben = new VBox(6, kopf, herkunft, new Label("Seiten: " + eltern.getSeite()));
        oben.setPadding(new Insets(10));

        baueTabelle();
        navigation = new Datensatznavigation<>(tabelle::getItems, tabelle.getSelectionModel()::getSelectedItem, ziel -> {
            tabelle.getSelectionModel().select(ziel);
            tabelle.scrollTo(ziel);
        }, () -> true);   // der Schutz ungespeicherter Eingaben sitzt an der Auswahl

        Label liste = new Label("Abschnitte");
        liste.getStyleClass().add("ord-feldtitel");
        Dialogbausteine.aktion(nachOben, Symbole.Linie.CHEVRON_UP, false);
        Dialogbausteine.aktion(nachUnten, Symbole.Linie.CHEVRON_DOWN, false);
        VBox links = new VBox(8, liste, tabelle, Dialogbausteine.aktionsleiste(nachOben, nachUnten));
        links.setPadding(new Insets(10, 12, 12, 12));
        VBox.setVgrow(tabelle, Priority.ALWAYS);

        SplitPane mitte = new SplitPane(links, baueFormular());
        mitte.setDividerPositions(0.5);
        BorderPane wurzel = new BorderPane(mitte);
        wurzel.setTop(oben);
        Scene szene = new Scene(wurzel, 1100, 700);
        szene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
                e.consume();
            }
        });
        stage.setOnCloseRequest(e -> {
            if (!wechselErlaubt()) e.consume();
        });
        stage.setScene(szene);
        Fensterregeln.platziereStartfenster(stage, 1100, 700, 760, 500);

        neu.setOnAction(e -> {
            if (!wechselErlaubt()) return;
            waehle(null);
            Platform.runLater(titel::requestFocus);
        });
        speichern.setOnAction(e -> speichere());
        loeschen.setOnAction(e -> loesche());
        nachOben.setOnAction(e -> verschiebe(true));
        nachUnten.setOnAction(e -> verschiebe(false));
        lade(null);
    }

    Stage fenster() {
        return stage;
    }

    // ---------------------------------------------------------------- Aufbau

    private void baueTabelle() {
        tabelle.setItems(daten);
        tabelle.getColumns().addAll(List.of(
                spalte("Nr.", 60, a -> a.getNrAnzeige(eltern)),
                spalte("Titel", 220, InhaltTabellenEintrag::getTitel),
                spalte("Seiten", 80, InhaltTabellenEintrag::getSeite),
                spalte("Typ", 120, a -> a.getTyp() == null ? "" : a.getTyp().getBezeichnung())));
        Dialogbausteine.tabelle(tabelle);
        tabelle.setRowFactory(t -> {
            TableRow<InhaltTabellenEintrag> zeile = new TableRow<>();
            zeile.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !zeile.isEmpty()) titel.requestFocus();
            });
            return zeile;
        });
        tabelle.getSelectionModel().selectedItemProperty().addListener((obs, alt, gewaehlt) -> {
            if (intern) return;
            if (!wechselErlaubt()) {
                // Erst nach dem laufenden Auswahlwechsel zurücknehmen: JavaFX meldet ihn sonst ein zweites Mal
                intern = true;
                Platform.runLater(() -> markiere(alt));
                return;
            }
            zeige(gewaehlt);
            if (gewaehlt != null && gewaehlt.getSeiteVon() != null && seiteAuswaehlen != null) {
                seiteAuswaehlen.accept(gewaehlt.getSeiteVon());
            }
        });
    }

    private static TableColumn<InhaltTabellenEintrag, String> spalte(String text, double breite,
                                                                    Function<InhaltTabellenEintrag, String> wert) {
        TableColumn<InhaltTabellenEintrag, String> spalte = new TableColumn<>(text);
        spalte.setPrefWidth(breite);
        spalte.setSortable(false);   // die Reihenfolge ist fachlich und wird über „Nach oben/unten“ geändert
        spalte.setCellValueFactory(z -> new ReadOnlyStringWrapper(wert.apply(z.getValue())));
        return spalte;
    }

    private BorderPane baueFormular() {
        Label details = new Label("Details");
        details.getStyleClass().add("ord-feldtitel");
        nummer.setEditable(false);
        nummer.setFocusTraversable(false);
        nummer.setTooltip(new Tooltip("Wird automatisch vergeben. Die Reihenfolge ändern Sie mit „Nach oben“ und „Nach unten“."));
        seiteBis.setTooltip(new Tooltip("Leer lassen, wenn der Abschnitt genau eine Seite umfasst."));
        beschreibung.setPrefHeight(120);
        beschreibung.setWrapText(true);
        titel.setOnAction(e -> typ.requestFocus());
        seiteVon.setOnAction(e -> seiteBis.requestFocus());
        seiteBis.setOnAction(e -> beschreibung.requestFocus());

        VBox formular = new VBox(6, details,
                feld("Nummer (automatisch)", nummer), nummer,
                feld("Titel *", titel), titel,
                feld("Typ *", typ), typ,
                feld("Seite von *", seiteVon), seiteVon,
                feld("Seite bis (leer = einzelne Seite)", seiteBis), seiteBis,
                feld("Beschreibung", beschreibung), beschreibung);
        formular.getStyleClass().add("ord-formular");
        ScrollPane rollen = new ScrollPane(formular);
        rollen.setFitToWidth(true);

        Dialogbausteine.aktion(neu, Symbole.Linie.PLUS, false);
        Dialogbausteine.aktion(loeschen, Symbole.Linie.TRASH_2, false);
        Dialogbausteine.aktion(speichern, Symbole.Linie.SAVE, true);
        return new BorderPane(rollen, navigation.leiste(), null,
                Dialogbausteine.bearbeitungsleiste(neu, loeschen, speichern), null);
    }

    private static Label feld(String text, javafx.scene.Node ziel) {
        Label label = new Label(text);
        label.setLabelFor(ziel);
        return label;
    }

    // ---------------------------------------------------------------- Bestand und Auswahl

    /** Liest Typen und Abschnitte; die Auswahl folgt der ID. Bei Lesefehler bleibt die Erfassung gesperrt. */
    private void lade(Integer auswahlId) {
        intern = true;
        try {
            if (typ.getItems().isEmpty()) typ.getItems().setAll(dienst.typen());
            daten.setAll(dienst.lade(elternId));
            geladen = true;
            Listenzustand.setze(tabelle, Listenzustand.leer("Keine Abschnitte vorhanden."));
        } catch (RuntimeException fehler) {
            daten.clear();   // keine veralteten Zeilen nach fehlgeschlagenem Lesen
            geladen = false;
            Listenzustand.setze(tabelle, Listenzustand.fehler("Die Abschnitte konnten nicht geladen werden.\n"
                    + Lesefehler.alsAusnahme("Abschnitte", fehler).getMessage(), () -> {
                        if (wechselErlaubt()) lade(auswahlId);
                    }));
        } finally {
            intern = false;
        }
        waehle(auswahlId == null ? null : daten.stream()
                .filter(a -> auswahlId.equals(a.getInhaltseinheitId())).findFirst().orElse(null));
    }

    private void markiere(InhaltTabellenEintrag abschnitt) {
        intern = true;
        try {
            if (abschnitt == null) tabelle.getSelectionModel().clearSelection();
            else tabelle.getSelectionModel().select(abschnitt);
        } finally {
            intern = false;
        }
        aktualisiereTasten();
    }

    private void waehle(InhaltTabellenEintrag abschnitt) {
        markiere(abschnitt);
        zeige(abschnitt);
    }

    /** Füllt das Formular; null = neuer Abschnitt. */
    private void zeige(InhaltTabellenEintrag abschnitt) {
        nummer.setText(eltern.getNrAnzeige() + "." + (abschnitt == null ? naechsteNummer() : abschnitt.getNrAnzeige()));
        titel.setText(abschnitt == null ? "" : text(abschnitt.getTitel()));
        typ.setValue(abschnitt == null
                ? typ.getItems().stream().filter(t -> VORGABETYP.equals(t.getBezeichnung())).findFirst().orElse(null)
                : gespeicherterTyp(abschnitt.getTyp()));
        seiteVon.setText(abschnitt == null ? "" : zahl(abschnitt.getSeiteVon()));
        seiteBis.setText(abschnitt == null ? "" : zahl(abschnitt.getSeiteBis()));
        beschreibung.setText(abschnitt == null ? "" : text(abschnitt.getBeschreibung()));
        ausgang = stand();
        aktualisiereTasten();
    }

    private Inhaltstyp gespeicherterTyp(Inhaltstyp gespeichert) {
        return gespeichert == null ? null : typ.getItems().stream()
                .filter(t -> t.getInhaltstypID() == gespeichert.getInhaltstypID()).findFirst().orElse(gespeichert);
    }

    private int naechsteNummer() {
        return daten.stream().map(InhaltTabellenEintrag::getLfdNrWert).filter(java.util.Objects::nonNull)
                .mapToInt(Integer::intValue).max().orElse(0) + 1;
    }

    private static String text(String wert) {
        return wert == null ? "" : wert;
    }

    private static String zahl(Integer wert) {
        return wert == null ? "" : String.valueOf(wert);
    }

    private void aktualisiereTasten() {
        titel.setDisable(!geladen);
        typ.setDisable(!geladen);
        seiteVon.setDisable(!geladen);
        seiteBis.setDisable(!geladen);
        beschreibung.setDisable(!geladen);
        InhaltTabellenEintrag abschnitt = tabelle.getSelectionModel().getSelectedItem();
        int index = daten.indexOf(abschnitt);
        boolean aendern = dienst.istErlaubt(Schreibeinstieg.INHALT_AENDERN);
        neu.setDisable(!geladen);
        speichern.setDisable(!geladen || !(abschnitt == null ? dienst.istErlaubt(Schreibeinstieg.INHALT_ANLEGEN) : aendern));
        loeschen.setDisable(abschnitt == null || !dienst.istErlaubt(Schreibeinstieg.INHALT_LOESCHEN));
        nachOben.setDisable(!aendern || index <= 0);
        nachUnten.setDisable(!aendern || index < 0 || index >= daten.size() - 1);
        navigation.aktualisiere();
    }

    // ---------------------------------------------------------------- Schutz ungespeicherter Eingaben

    private List<Object> stand() {
        return Datensatznavigation.stand(titel, typ, seiteVon, seiteBis, beschreibung);
    }

    private boolean wechselErlaubt() {
        return ausgang.equals(stand()) || Datensatznavigation.verwerfen(stage);
    }

    // ---------------------------------------------------------------- Aktionen

    private void speichere() {
        InhaltTabellenEintrag abschnitt = tabelle.getSelectionModel().getSelectedItem();
        String neuerTitel = titel.getText().trim();
        Seitenbereich seiten;
        try {
            if (neuerTitel.isEmpty()) throw new IllegalArgumentException("Bitte einen Titel eingeben.");
            if (typ.getValue() == null) throw new IllegalArgumentException("Bitte einen Typ auswählen.");
            seiten = InhaltseinheitenWindow.eingabebereich(seiteVon.getText().trim(), seiteBis.getText().trim(),
                    new Seitenbereich(eltern.getSeiteVon(), eltern.getSeiteBis()), "der Inhaltseinheit");
            pruefeUeberschneidung(abschnitt, seiten);
        } catch (IllegalArgumentException fehler) {
            Alert hinweis = new Alert(Alert.AlertType.WARNING, fehler.getMessage());
            hinweis.initOwner(stage);
            hinweis.setTitle("Eingabe prüfen");
            hinweis.setHeaderText(null);
            hinweis.showAndWait();
            return;
        }
        int typId = typ.getValue().getInhaltstypID();
        String text = beschreibung.getText().trim();
        boolean gespeichert = schreibe("Abschnitt speichern", () -> {
            if (abschnitt == null) dienst.anlegen(elternId, heftEintragId, neuerTitel, typId, seiten, text);
            else dienst.aendern(abschnitt, elternId, heftEintragId, neuerTitel, typId, seiten, text);
        }, abschnitt == null ? null : abschnitt.getInhaltseinheitId());
        if (gespeichert && abschnitt == null) Platform.runLater(titel::requestFocus);
    }

    /** Wie im Repository: gemeinsame Grenzseite und mehrere Abschnitte auf einer Einzelseite sind zulässig. */
    private void pruefeUeberschneidung(InhaltTabellenEintrag eigener, Seitenbereich seiten) {
        for (InhaltTabellenEintrag a : daten) {
            if (a != eigener && a.getSeiteVon() != null
                    && seiten.ueberschneidet(new Seitenbereich(a.getSeiteVon(), a.getSeiteBis()))) {
                throw new IllegalArgumentException("Der Seitenbereich überschneidet sich mit Abschnitt "
                        + a.getNrAnzeige(eltern) + " (Seiten " + a.getSeite() + ").");
            }
        }
    }

    private void verschiebe(boolean hoch) {
        InhaltTabellenEintrag abschnitt = tabelle.getSelectionModel().getSelectedItem();
        if (abschnitt == null || !wechselErlaubt()) return;
        zeige(abschnitt);   // verworfene Eingaben zurücksetzen
        schreibe("Reihenfolge ändern", () -> dienst.verschieben(abschnitt, elternId, heftEintragId, hoch),
                abschnitt.getInhaltseinheitId());
    }

    private void loesche() {
        InhaltTabellenEintrag abschnitt = tabelle.getSelectionModel().getSelectedItem();
        if (abschnitt == null) return;
        ButtonType ja = new ButtonType("Löschen");
        Alert frage = new Alert(Alert.AlertType.CONFIRMATION, "Abschnitt " + abschnitt.getNrAnzeige(eltern) + " „"
                + abschnitt.getTitel() + "“ wirklich löschen?", ButtonType.CANCEL, ja);
        frage.initOwner(stage);
        frage.setTitle("Abschnitt löschen");
        frage.setHeaderText(null);
        ((Button) frage.getDialogPane().lookupButton(ButtonType.CANCEL)).setText("Abbrechen");
        HilfeKontext.setze(frage, Hilfeziel.H11_6);
        if (frage.showAndWait().filter(ja::equals).isEmpty()) return;
        schreibe("Abschnitt löschen", () -> dienst.loeschen(abschnitt, elternId, heftEintragId), null);
    }

    /** Führt eine Änderung aus; Liste und Formular folgen erst dem nachweislich gespeicherten Stand (ORD-021). */
    private boolean schreibe(String vorgang, Runnable aenderung, Integer auswahlId) {
        try {
            aenderung.run();
        } catch (RuntimeException fehler) {
            SchreibfehlerAnzeige.zeige(stage, vorgang, fehler);
            if (!SchreibfehlerAnzeige.istGespeichert(fehler)) {
                if (SpeicherAusgang.von(fehler) == SpeicherAusgang.UNKLAR) beiUnklar.run();
                return false;
            }
        }
        lade(auswahlId);
        if (geaendert != null) geaendert.accept(elternId);
        return true;
    }

    private static Dienst produktiv() {
        var bestand = new InhaltseinheitRepository();
        return new Dienst() {
            @Override
            public List<InhaltTabellenEintrag> lade(int inhaltseinheitId) {
                return bestand.findAbschnitte(inhaltseinheitId);
            }

            @Override
            public List<Inhaltstyp> typen() {
                return new InhaltstypRepository().findAllInhaltstypen();
            }

            @Override
            public boolean istErlaubt(Schreibeinstieg einstieg) {
                return Schreibschutz.istErlaubt(einstieg);
            }

            @Override
            public int anlegen(int elternId, int heftEintragId, String titel, int typId, Seitenbereich seiten,
                               String beschreibung) {
                return bestand.insertAbschnitt(elternId, heftEintragId, titel, typId, seiten.von(), seiten.bis(),
                        beschreibung);
            }

            @Override
            public void aendern(InhaltTabellenEintrag abschnitt, int elternId, int heftEintragId, String titel,
                                int typId, Seitenbereich seiten, String beschreibung) {
                bestand.updateAbschnitt(abschnitt.getInhaltseinheitId(), elternId, heftEintragId,
                        abschnitt.getLfdNrWert(), titel, typId, seiten.von(), seiten.bis(), beschreibung);
            }

            @Override
            public void verschieben(InhaltTabellenEintrag abschnitt, int elternId, int heftEintragId, boolean nachOben) {
                bestand.verschiebeAbschnitt(abschnitt.getInhaltseinheitId(), elternId, heftEintragId,
                        abschnitt.getLfdNrWert(), nachOben);
            }

            @Override
            public void loeschen(InhaltTabellenEintrag abschnitt, int elternId, int heftEintragId) {
                bestand.deleteAbschnitt(abschnitt.getInhaltseinheitId(), elternId, heftEintragId,
                        abschnitt.getLfdNrWert());
            }
        };
    }
}
