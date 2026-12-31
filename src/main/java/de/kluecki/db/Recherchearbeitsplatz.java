package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Bereich;
import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Fensterregeln;
import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.UI.gestaltung.Meldungsstil;
import de.kluecki.db.UI.gestaltung.Stilklassen;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.UI.gestaltung.Symbole.Linie;
import de.kluecki.db.config.Config;
import de.kluecki.db.model.SeitenOCR;
import de.kluecki.db.repository.OcrSuchabbruch;
import de.kluecki.db.repository.QuelleRepository;
import de.kluecki.db.repository.RechercheRepository;
import de.kluecki.db.repository.SeitenOCRRepository;
import de.kluecki.recherche.Bestand;
import de.kluecki.recherche.Klasse;
import de.kluecki.recherche.Suchanfrage;
import de.kluecki.recherche.Suchassistent;
import de.kluecki.recherche.Suchkern;
import de.kluecki.recherche.Suchlauf;
import de.kluecki.recherche.Suchtext;
import de.kluecki.recherche.Treffer;
import de.kluecki.recherche.UngueltigeSuchanfrage;
import de.kluecki.recherche.Variantenverzeichnis;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Orientation;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * ORD-R05.2, ORD-SUCHE.02: nicht modaler Such- und Recherchearbeitsplatz (Einzelinstanz) mit gemeinsamer
 * Trefferliste für Hefteinträge, Inhaltseinheiten, Abschnitte und OCR-Text. Gesucht wird im Hintergrund mit dem
 * {@link Suchkern}; Treffer erscheinen, sobald ihr Band gelesen ist. Einfachklick zeigt Trefferkontext und
 * Originalseite, Doppelklick oder Eingabetaste springt im Hauptfenster zur Fundstelle (E6).
 */
final class Recherchearbeitsplatz implements AutoCloseable {

    static final String TITEL = "Ordinata – Such- und Recherchearbeitsplatz";
    static final int TREFFER_JE_SEITE = 1000;
    private static final String DATEI_FEHLT = "Für belegte Varianten bitte zuerst eine Variantendatei laden.";
    private static final String NOCH_KEINE_SUCHE = "Noch keine Suche gestartet.";

    /** Woher der Arbeitsplatz geöffnet wird; bestimmt nur die Vorauswahl der Suchquellen. */
    enum Einstieg { EINTRAEGE, VOLLTEXT }

    enum Suchbereich {
        BAND("aktueller Band"), GEBIET("Gebiet"), ALLE("alle Gebiete");

        final String text;

        Suchbereich(String text) {
            this.text = text;
        }

        @Override
        public String toString() {
            return text;
        }
    }

    /** Zustand und Sprungziele des Hauptfensters. */
    interface Kontext {
        String gebiet();

        int bandId();

        List<String> gebiete();

        /** Öffnet das Trefferziel über seine stabile Kennung; setzt nie eine Navigationsbegrenzung. */
        void oeffne(Treffer treffer, Suchkern kern, int fundstelle);
    }

    /** Lesende Zugriffe; im Betrieb die bestehenden Repositorys, in Tests Attrappen. */
    interface Suchdienst {
        Bestand bestand(OcrSuchabbruch abbruch);

        SeitenOCR ocrSeite(int bandId, String dateiname) throws Exception;

        List<File> bilder(String gebiet, int bandId) throws Exception;

        static Suchdienst produktiv() {
            var ocr = new SeitenOCRRepository();
            var quellen = new QuelleRepository();
            return new Suchdienst() {
                @Override
                public Bestand bestand(OcrSuchabbruch abbruch) {
                    return new RechercheRepository(abbruch);
                }

                @Override
                public SeitenOCR ocrSeite(int bandId, String dateiname) throws Exception {
                    return ocr.ladeOcrSeite(bandId, dateiname);
                }

                @Override
                public List<File> bilder(String gebiet, int bandId) throws Exception {
                    if (gebiet == null || gebiet.isBlank()) {
                        throw new IOException("Das Gebiet des Treffers ist nicht bekannt.");
                    }
                    return BildordnerAufloesung.fuerBand(Path.of(Config.getImageRootPath()), gebiet, bandId,
                            quellen.ladeBandNavigation(gebiet)).bilder();
                }
            };
        }
    }

    private final Stage haupt;
    private final Kontext kontext;
    private final Suchdienst dienst;
    private final Leseauftraege suchlauf = new Leseauftraege(Platform::runLater, "Recherche-Suche");
    private final Leseauftraege kontextlauf = new Leseauftraege(Platform::runLater, "Recherche-Kontext");
    private final Leseauftraege variantenlauf = new Leseauftraege(Platform::runLater, "Recherche-Varianten");
    private final Leseauftraege vorschaulauf = new Leseauftraege(Platform::runLater, "Recherche-Vorschau");
    private final Map<Integer, List<File>> bildlisten = new HashMap<>();
    private final ReadOnlyBooleanWrapper laeuft = new ReadOnlyBooleanWrapper();

    // Kopf
    private final TextField suchfeld = new TextField();
    private final MenuButton verknuepfen = new MenuButton("Verknüpfen");
    private final Button suchen = new Button("Suchen");
    private final Button abbrechen = new Button("Abbrechen");
    private final Button neueSuche = new Button("Neue Suche");
    private final MenuButton verlaufswahl = new MenuButton("Verlauf");
    private final Suchverlauf suchverlauf = new Suchverlauf();
    /** Einstellungen des angezeigten oder laufenden Suchlaufs, für den Suchverlauf. */
    private Suchverlauf.Einstellungen laufeinstellungen;
    private final Button hilfe = Symbole.taste(Linie.INFO, "Suchhilfe");
    private final Map<Treffer.Quelle, CheckBox> quellen = new EnumMap<>(Treffer.Quelle.class);
    private final ComboBox<Suchbereich> suchbereich = new ComboBox<>(
            FXCollections.observableArrayList(Suchbereich.values()));
    private final ComboBox<String> gebietswahl = new ComboBox<>();
    // Nur Benutzereingaben merken. Das Bandjahr ist nie ein Suchfilter.
    private String gemerktVon = "";
    private String gemerktBis = "";
    private final TextField jahrVon = jahresfeld("Jahr von");
    private final TextField jahrBis = jahresfeld("Jahr bis");
    private final CheckBox ganzesWort = new CheckBox("ganzes Wort");
    private final CheckBox vermutete = new CheckBox("vermutete Trennungen");
    private final CheckBox regulaer = new CheckBox("regulärer Ausdruck");
    private final CheckBox forschungsnotizen = new CheckBox("Forschungsnotizen");
    private final Label verstanden = new Label();
    private final ComboBox<Integer> toleranz = new ComboBox<>(FXCollections.observableArrayList(0, 1, 2, 3));
    private final CheckBox varianten = new CheckBox("belegte Varianten");
    private final Button variantendatei = new Button("Variantendatei …");
    private final MenuButton ortswahl = new MenuButton("Ort wählen");
    private final Label variantenstand = new Label("keine Variantendatei geladen");
    private final Label schreibhinweis = new Label();
    /** Nur für diese Sitzung geladen; Ordinata speichert weder Datei noch Ortsdaten. */
    private Variantenverzeichnis verzeichnis;
    /** Ausdrücklich gewählte OrtID je Suchwort in Vergleichsform. */
    private final Map<String, Integer> gewaehlteOrte = new HashMap<>();
    private final ProgressBar fortschritt = new ProgressBar();

    // Arbeitsbereiche
    private final TableView<Treffer> tabelle = new TableView<>();
    private final FlowPane herkunftsfilter = new FlowPane(0, 2);
    private final ToggleGroup filterwahl = new ToggleGroup();
    private final Bereich ergebnisse;
    private final Trefferkontext trefferkontext = new Trefferkontext();
    private final Seitenvorschau vorschau;
    private final Bereich quelle;
    private final SplitPane flaechen;
    private final ToggleButton quelleSchalter = new ToggleButton("Originalquelle");
    private double[] teilerMitQuelle = {0.42, 0.68};

    // Statuszeile
    private final Label status = new Label();
    private final Button einzelheiten = new Button("Einzelheiten");
    private final Button erneut = new Button("Erneut versuchen");
    private final Button vorherigeTreffer = new Button("Vorherige Treffer");
    private final Button weitereTreffer = new Button("Weitere Treffer");
    private final Button imHauptfenster = new Button("Im Hauptfenster öffnen");

    private final BorderPane wurzel = new BorderPane();

    /** Angezeigter oder laufender Suchlauf; Filter und Blättern arbeiten nur auf diesen Treffern. */
    private Suchlauf.Auftrag auftrag;
    /** Suchbereich und Jahre des Auftrags für die Statuszeile. */
    private String umfang = "";
    private OcrSuchabbruch laufenderAbbruch;
    private Suchlauf.Fortschritt stand;
    private List<Treffer> treffer = new ArrayList<>();
    private Treffer.Quelle filter;
    private int seite;
    /** Zeilen werden nur neu geordnet; die Auswahl bleibt dieselbe. */
    private boolean ordnetNeu;
    private Treffer ausgewaehlt;
    private Stage fenster;
    private Rectangle2D lage;
    private boolean maximiert;
    private boolean beendet;
    private final InvalidationListener bildschirme;

    Recherchearbeitsplatz(Stage haupt, Kontext kontext, Suchdienst dienst) {
        this(haupt, kontext, dienst, new Seitenvorschau());
    }

    Recherchearbeitsplatz(Stage haupt, Kontext kontext, Suchdienst dienst, Seitenvorschau vorschau) {
        this.haupt = haupt;
        this.kontext = kontext;
        this.dienst = dienst;
        this.vorschau = vorschau;

        // ---------------------------------------------------------------- Kopf
        suchfeld.setPromptText("Suchbegriff, z. B. Lahr Prinzbach oder \"Lahr nach Biberach\"");
        suchfeld.setAccessibleText("Suchbegriff");
        HBox.setHgrow(suchfeld, Priority.ALWAYS);
        suchfeld.setMinWidth(160);
        suchfeld.setOnAction(e -> {
            if (!suchen.isDisabled()) {
                starteSuche();
            }
        });
        suchfeld.textProperty().addListener((obs, alt, neu) -> zeigeVerstanden());
        fuelleVerknuepfungen();
        suchen.getStyleClass().add(Stilklassen.PRIMAER);
        suchen.setDefaultButton(false);
        Symbole.beschrifte(suchen, Linie.SEARCH, "Suche starten");
        suchen.disableProperty().bind(suchfeld.textProperty().map(t -> t == null || t.isBlank()).orElse(true));
        suchen.setOnAction(e -> starteSuche());
        Symbole.beschrifte(abbrechen, Linie.X, "Laufende Suche abbrechen, gefundene Treffer behalten");
        abbrechen.disableProperty().bind(laeuft.not());
        abbrechen.setOnAction(e -> brecheAb());
        Symbole.beschrifte(neueSuche, Linie.ROTATE_CCW, "Suchbegriff, Ergebnisse und Auswahl zurücksetzen");
        neueSuche.setOnAction(e -> neueSuche());
        Symbole.beschrifte(verlaufswahl, Linie.LIST, "Letzte " + Suchverlauf.MAX_EINTRAEGE
                + " Suchanfragen mit ihren Einstellungen wieder einsetzen oder löschen");
        fuelleVerlauf();
        hilfe.setOnAction(e -> zeigeSuchhilfe(fenster));
        for (var taste : List.of(verknuepfen, suchen, abbrechen, neueSuche, verlaufswahl)) {
            taste.setMinWidth(Region.USE_PREF_SIZE);
        }
        HBox zeile = new HBox(8, suchfeld, verknuepfen, suchen, abbrechen, neueSuche, verlaufswahl, hilfe);
        zeile.getStyleClass().add("ord-suchzeile");

        HBox bereichszeile = optionszeile(feldtitel("Suchen in"));
        for (Treffer.Quelle q : Treffer.Quelle.values()) {
            CheckBox wahl = new CheckBox(q.text());
            wahl.setSelected(true);
            wahl.setMinWidth(Region.USE_PREF_SIZE);
            quellen.put(q, wahl);
            bereichszeile.getChildren().add(wahl);
        }
        suchbereich.setValue(Suchbereich.BAND);
        suchbereich.valueProperty().addListener((obs, alt, neu) -> aktualisiereBereich());
        gebietswahl.setAccessibleText("Gebiet");
        bereichszeile.getChildren().addAll(feldtitel("Bereich"), suchbereich, gebietswahl,
                feldtitel("Jahr von"), jahrVon, feldtitel("bis"), jahrBis);
        aktualisiereBereich();

        ganzesWort.setTooltip(new Tooltip("Nur vollständige Wörter; ohne Häkchen auch Wortteile"));
        vermutete.setSelected(true);
        vermutete.setTooltip(new Tooltip("Auch Wörter, die am Zeilenende ohne Trennstrich geteilt sein könnten. "
                + "„Trennung vermutet“ kann auch zwei unabhängige Wörter verbinden. "
                + "Wörter mit weniger als sechs Buchstaben werden ohne Trennstrich nicht zusammengefügt."));
        forschungsnotizen.setTooltip(new Tooltip("Auch eigene Forschungsnotizen der Hefteinträge durchsuchen; "
                + "sie stammen nicht aus der Quelle."));
        ganzesWort.selectedProperty().addListener((obs, alt, neu) -> zeigeVerstanden());
        verstanden.setMinWidth(0);
        verstanden.getStyleClass().add(Stilklassen.HINWEIS);
        HBox.setHgrow(verstanden, Priority.ALWAYS);
        for (CheckBox wahl : List.of(ganzesWort, vermutete, forschungsnotizen, regulaer)) {
            wahl.setMinWidth(Region.USE_PREF_SIZE);
        }
        HBox wortzeile = optionszeile(ganzesWort, vermutete, forschungsnotizen, regulaer, verstanden);
        HBox schreibzeile = baueSchreibzeile();
        regulaer.setTooltip(new Tooltip("Für Geübte: Die ganze Eingabe ist ein regulärer Ausdruck. Verknüpfungen, "
                + "ganzes Wort, Trennungen, Abweichungen und Varianten wirken dann nicht."));
        regulaer.selectedProperty().addListener((obs, alt, neu) -> zeigeVerstanden());
        for (Node n : List.of(verknuepfen, ganzesWort, vermutete, toleranz, varianten, variantendatei, ortswahl)) {
            n.disableProperty().bind(regulaer.selectedProperty());
        }

        fortschritt.getStyleClass().add("ord-suchfortschritt");
        fortschritt.setMaxWidth(Double.MAX_VALUE);
        fortschritt.setAccessibleText("Suchfortschritt");
        fortschritt.visibleProperty().bind(laeuft);
        VBox kopf = new VBox(4, zeile, bereichszeile, wortzeile, schreibzeile, schreibhinweis, fortschritt);
        kopf.getStyleClass().add("ord-suchkopf");

        // ---------------------------------------------------------------- Arbeitsbereiche
        baueTabelle();
        herkunftsfilter.getStyleClass().add("ord-registerwahl");
        filterwahl.selectedToggleProperty().addListener((obs, alt, neu) -> {
            if (neu == null && alt != null && filterwahl.getToggles().contains(alt)) {
                filterwahl.selectToggle(alt);   // immer genau ein Filter
            } else if (neu != null && neu.getUserData() != (filter == null ? "alle" : filter)) {
                filter = neu.getUserData() instanceof Treffer.Quelle q ? q : null;
                seite = 0;
                zeigeSeite();
            }
        });
        VBox liste = new VBox(4, herkunftsfilter, tabelle);
        VBox.setVgrow(tabelle, Priority.ALWAYS);
        herkunftsfilter.managedProperty().bind(herkunftsfilter.visibleProperty());
        herkunftsfilter.setVisible(false);
        ergebnisse = bereich("Suchergebnisse", Linie.LIST, liste);
        Bereich kontextbereich = bereich("Trefferkontext", Linie.FILE_TEXT, trefferkontext);
        quelle = bereich("Originalquelle", Linie.BOOK_OPEN, vorschau);
        Button einklappen = Symbole.taste(Linie.X, "Originalquelle einklappen");
        einklappen.setOnAction(e -> quelleSchalter.setSelected(false));
        quelle.kopfRechts(einklappen);
        flaechen = new SplitPane(ergebnisse, kontextbereich, quelle);
        flaechen.getStyleClass().add("ord-recherche-flaechen");
        flaechen.setDividerPositions(teilerMitQuelle);
        for (Node flaeche : flaechen.getItems()) {
            ((Region) flaeche).setMinWidth(220);
        }
        ergebnisse.setMinWidth(380);   // Herkunft, Fundort und Suchgrund bleiben auch im schmalen Fenster sichtbar
        quelleSchalter.setSelected(true);
        Symbole.beschrifte(quelleSchalter, Linie.BOOK_OPEN, "Originalquelle ein- oder ausklappen");
        quelleSchalter.selectedProperty().addListener((obs, alt, sichtbar) -> zeigeQuelle(sichtbar));

        // ---------------------------------------------------------------- Statuszeile
        status.setMinWidth(0);
        status.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(status, Priority.ALWAYS);
        Symbole.beschrifte(einzelheiten, Linie.INFO, "Sucheinstellungen, nicht lesbare Bände und Seiten ohne OCR-Text anzeigen");
        Symbole.beschrifte(erneut, Linie.REFRESH_CW, "Dieselbe Suche noch einmal vollständig ausführen");
        for (Button taste : List.of(einzelheiten, erneut)) {
            taste.managedProperty().bind(taste.visibleProperty());
            taste.setVisible(false);
        }
        erneut.setOnAction(e -> {
            if (auftrag != null) {
                suche(auftrag);
            }
        });
        Symbole.beschrifte(vorherigeTreffer, Linie.CHEVRON_LEFT, "Vorherige " + TREFFER_JE_SEITE + " Treffer anzeigen");
        Symbole.beschrifte(weitereTreffer, Linie.CHEVRON_RIGHT, "Nächste " + TREFFER_JE_SEITE + " Treffer anzeigen");
        weitereTreffer.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
        vorherigeTreffer.setOnAction(e -> blaettere(-1));
        weitereTreffer.setOnAction(e -> blaettere(1));
        Symbole.beschrifte(imHauptfenster, Linie.BOOK_OPEN, "Ausgewählten Treffer im Hauptfenster öffnen (Doppelklick)");
        imHauptfenster.setDisable(true);
        imHauptfenster.setOnAction(e -> oeffneAuswahl());
        ToolBar statuszeile = new ToolBar(status, einzelheiten, erneut, vorherigeTreffer, weitereTreffer,
                quelleSchalter, imHauptfenster);
        statuszeile.getStyleClass().add("ord-recherche-status");

        wurzel.getStyleClass().add("ord-recherche");
        wurzel.setTop(kopf);
        wurzel.setCenter(flaechen);
        wurzel.setBottom(statuszeile);
        leereErgebnis(Listenzustand.keineAuswahl(NOCH_KEINE_SUCHE));
        setzeStatus(NOCH_KEINE_SUCHE, Meldungsstil.Art.NEUTRAL);

        this.bildschirme = ignoriert -> {
            if (fenster != null && fenster.isShowing()
                    && Screen.getScreensForRectangle(fenster.getX(), fenster.getY(),
                    fenster.getWidth(), fenster.getHeight()).isEmpty()) {
                boolean warMaximiert = fenster.isMaximized();
                fenster.setMaximized(false);
                ExplorerFenster.platziere(fenster, lage, haupt);
                fenster.setMaximized(warMaximiert);
            }
        };
        Screen.getScreens().addListener(bildschirme);
    }

    // ---------------------------------------------------------------- Fenster

    /** Zeigt den Arbeitsplatz; ein vorhandenes Fenster wird nur nach vorn geholt. */
    void zeige(Einstieg einstieg) {
        if (beendet) {
            return;
        }
        for (Treffer.Quelle q : Treffer.Quelle.values()) {
            if (q == Treffer.Quelle.OCR) {
                quellen.get(q).setSelected(einstieg == Einstieg.VOLLTEXT);
            } else if (einstieg == Einstieg.EINTRAEGE) {
                quellen.get(q).setSelected(true);
            }
        }
        if (fenster != null && fenster.isShowing()) {
            if (fenster.isIconified()) {
                fenster.setIconified(false);
            }
            fenster.toFront();
            suchfeld.requestFocus();
            return;
        }
        if (fenster == null) {
            fenster = new Stage();
            de.kluecki.db.UI.HilfeKontext.setze(fenster, () -> quellen.get(Treffer.Quelle.OCR).isSelected() ? de.kluecki.db.UI.Hilfeziel.H07 : de.kluecki.db.UI.Hilfeziel.H06); // ORD-R10.4.5b
            fenster.setTitle(TITEL);
            if (haupt != null) {
                fenster.getIcons().setAll(haupt.getIcons());
            }
            Scene szene = new Scene(wurzel, 1200, 720);
            szene.getAccelerators().put(new KeyCodeCombination(KeyCode.F, KeyCombination.SHORTCUT_DOWN),
                    suchfeld::requestFocus);
            fenster.setScene(szene);
            double[] mindest = Fensterregeln.zulaessigeMindestgroesse(900, 540);
            fenster.setMinWidth(mindest[0]);
            fenster.setMinHeight(mindest[1]);
            InvalidationListener merke = ignoriert -> Platform.runLater(() -> {
                if (fenster != null && fenster.isShowing() && !fenster.isMaximized() && !fenster.isIconified()) {
                    lage = ExplorerFenster.rechteck(fenster);
                }
            });
            fenster.xProperty().addListener(merke);
            fenster.yProperty().addListener(merke);
            fenster.widthProperty().addListener(merke);
            fenster.heightProperty().addListener(merke);
            fenster.setOnHiding(e -> {
                erfasseLage();
                brecheAb();
                if (kontextlauf.laedt() || vorschaulauf.laedt() || vorschau.laedtBild()) {
                    leereAuswahl();
                }
                verwerfeLaeufe();
            });
        }
        aktualisiereGebiete();
        fenster.setMaximized(false);
        ExplorerFenster.platziere(fenster, lage != null ? lage : standardlage(), haupt);
        fenster.setMaximized(maximiert);
        fenster.show();
        if (ausgewaehlt == null && tabelle.getSelectionModel().getSelectedItem() != null) {
            zeigeTreffer(tabelle.getSelectionModel().getSelectedItem());
        }
        fenster.toFront();
        suchfeld.requestFocus();
    }

    private Rectangle2D standardlage() {
        Rectangle2D bereich = Screen.getPrimary().getVisualBounds();
        if (haupt != null) {
            var bildschirm = Screen.getScreensForRectangle(haupt.getX(), haupt.getY(),
                    Math.max(1, haupt.getWidth()), Math.max(1, haupt.getHeight()));
            if (!bildschirm.isEmpty()) {
                bereich = bildschirm.get(0).getVisualBounds();
            }
        }
        double breite = Math.min(1280, bereich.getWidth() - 40);
        double hoehe = Math.min(760, bereich.getHeight() - 40);
        return new Rectangle2D(bereich.getMinX() + (bereich.getWidth() - breite) / 2,
                bereich.getMinY() + (bereich.getHeight() - hoehe) / 2, breite, hoehe);
    }

    /** Lage beim Beenden festhalten (E5: Position, Größe und damit Bildschirm). */
    void merkeLage() {
        if (fenster != null && fenster.isShowing() && !fenster.isIconified()) {
            erfasseLage();
        }
    }

    private void erfasseLage() {
        maximiert = fenster.isMaximized();
        if (!maximiert && !fenster.isIconified()) {
            lage = ExplorerFenster.rechteck(fenster);
        }
    }

    void ladeLage(Rectangle2D gespeichert, boolean warMaximiert) {
        lage = gespeichert;
        maximiert = warMaximiert;
    }

    Rectangle2D lage() {
        return lage;
    }

    boolean maximiert() {
        return maximiert;
    }

    @Override
    public void close() {
        if (beendet) {
            return;
        }
        beendet = true;
        Screen.getScreens().removeListener(bildschirme);
        verwerfeLaeufe();
        suchlauf.close();
        kontextlauf.close();
        vorschaulauf.close();
        variantenlauf.close();
        if (fenster != null) {
            fenster.setOnHiding(null);
            fenster.close();
            fenster.setScene(null);
            fenster = null;
        }
    }

    private void verwerfeLaeufe() {
        brecheAb();
        suchlauf.verwerfe();
        kontextlauf.verwerfe();
        vorschaulauf.verwerfe();
    }

    // ---------------------------------------------------------------- Kopf: Verknüpfungen und Optionen

    private void fuelleVerknuepfungen() {
        Symbole.beschrifte(verknuepfen, Linie.PLUS, "Verknüpfung oder Platzhalter in das Suchfeld einfügen");
        record Baustein(String titel, String davor, String danach) {
        }
        for (Baustein b : new Baustein[] {
                new Baustein("ODER – eines von beiden", " ODER ", ""),
                new Baustein("NICHT – ausschließen", " NICHT ", ""),
                new Baustein("Klammern ( )", "(", ")"),
                new Baustein("Wortfolge \"…\"", "\"", "\""), null,
                new Baustein("NAHE/2 – höchstens 2 Wörter dazwischen", " NAHE/2 ", ""),
                new Baustein("NAHE/5 – höchstens 5 Wörter dazwischen", " NAHE/5 ", ""),
                new Baustein("NAHE/10 – höchstens 10 Wörter dazwischen", " NAHE/10 ", ""), null,
                new Baustein("* – beliebig viele Zeichen im Wort", "*", ""),
                new Baustein("? – genau ein Zeichen", "?", "")}) {
            if (b == null) {
                verknuepfen.getItems().add(new SeparatorMenuItem());
                continue;
            }
            MenuItem eintrag = new MenuItem(b.titel());
            eintrag.setOnAction(e -> {
                var auswahl = suchfeld.getSelection();
                String text = suchfeld.getSelectedText();
                suchfeld.replaceText(auswahl, b.danach().isEmpty() ? b.davor() : b.davor() + text + b.danach());
                int cursor = auswahl.getStart() + b.davor().length() + (b.danach().isEmpty() ? 0 : text.length());
                suchfeld.requestFocus();
                suchfeld.positionCaret(cursor);
            });
            verknuepfen.getItems().add(eintrag);
        }
    }

    /** Zeigt eine verknüpfte Anfrage so, wie sie verstanden wird; Fehler erst beim Start, nicht beim Tippen. */
    private void zeigeVerstanden() {
        String text = "";
        try {
            var anfrage = liesAnfrage();
            text = anfrage.verstanden().contains(" ") ? "Verstanden als: " + anfrage.verstanden() : "";
        } catch (UngueltigeSuchanfrage unvollstaendig) {
            // Eingabe noch nicht vollständig
        }
        Meldungsstil.zeige(verstanden, Meldungsstil.Art.NEUTRAL, text);
        verstanden.setTooltip(text.isEmpty() ? null : new Tooltip(text));
        zeigeSchreibhinweis();
    }

    private Suchanfrage liesAnfrage() {
        return regulaer.isSelected() ? Suchanfrage.regulaer(suchfeld.getText())
                : Suchanfrage.lies(suchfeld.getText(), optionen());
    }

    private Suchanfrage.Optionen optionen() {
        return new Suchanfrage.Optionen(ganzesWort.isSelected(), vermutete.isSelected(), toleranz.getValue(),
                varianten.isSelected() && verzeichnis != null
                        ? new Suchanfrage.Variantenwahl(verzeichnis, gewaehlteOrte) : null);
    }

    // ---------------------------------------------------------------- Schreibung: Toleranz und belegte Varianten

    private HBox baueSchreibzeile() {
        toleranz.setValue(0);
        toleranz.setAccessibleText("Erlaubte Abweichungen je Wort");
        toleranz.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(Integer n) {
                return n == null || n == 0 ? "keine" : n == 1 ? "1 Buchstabe" : "bis " + n + " Buchstaben";
            }

            @Override
            public Integer fromString(String text) {
                throw new UnsupportedOperationException();
            }
        });
        toleranz.setTooltip(new Tooltip("Abweichungen je Wort: ein ersetzter, fehlender oder zusätzlicher Buchstabe. "
                + "1 ab 4, 2 ab 7 und 3 ab 11 Buchstaben. Solche Treffer heißen „Näherung“ und sind kein Beleg."));
        toleranz.valueProperty().addListener((obs, alt, neu) -> zeigeVerstanden());
        varianten.setTooltip(new Tooltip("Andere Schreibweisen desselben Orts mitsuchen, die in der Variantendatei "
                + "mit Quelle nachgewiesen sind"));
        varianten.selectedProperty().addListener((obs, alt, neu) -> zeigeVerstanden());
        Symbole.beschrifte(variantendatei, Linie.FILE_TEXT, "Export der Ortsnamenvarianten aus Itinerarium für diese Sitzung laden");
        variantendatei.setOnAction(e -> {
            FileChooser wahl = new FileChooser();
            wahl.setTitle("Variantendatei auswählen");
            wahl.getExtensionFilters().add(new FileChooser.ExtensionFilter("Ortsnamenvarianten (*.tsv)", "*.tsv"));
            File datei = wahl.showOpenDialog(fenster);
            if (datei != null) {
                ladeVarianten(datei.toPath());
            }
        });
        ortswahl.setTooltip(new Tooltip("Festlegen, welcher Ort gemeint ist"));
        ortswahl.managedProperty().bind(ortswahl.visibleProperty());
        ortswahl.setVisible(false);
        variantenstand.setMinWidth(0);
        variantenstand.getStyleClass().add(Stilklassen.HINWEIS);
        HBox.setHgrow(variantenstand, Priority.ALWAYS);
        schreibhinweis.setMinWidth(0);
        schreibhinweis.setWrapText(true);
        schreibhinweis.setMaxHeight(64);   // bei vielen Suchwörtern gekürzt, vollständig im Tooltip und unter „Einzelheiten“
        schreibhinweis.managedProperty().bind(schreibhinweis.visibleProperty());
        schreibhinweis.setVisible(false);
        for (Region r : List.of(varianten, variantendatei, ortswahl, toleranz)) {
            r.setMinWidth(Region.USE_PREF_SIZE);
        }
        return optionszeile(feldtitel("Abweichungen je Wort"), toleranz, varianten, ortswahl, variantendatei, variantenstand);
    }

    /** Eine fehlerhafte Datei ersetzt die bisherige nicht. */
    void ladeVarianten(Path datei) {
        variantenlauf.lade(pruefe -> Variantenverzeichnis.lies(datei), neu -> {
            verzeichnis = neu;
            gewaehlteOrte.clear();
            var s = neu.stand();
            String text = s.kurz() + " · " + zahl(s.varianten()) + " belegte Schreibweisen"
                    + (s.abgewiesen().isEmpty() ? "" : ", " + zahl(s.abgewiesen().size()) + " nicht verwendbar");
            Meldungsstil.zeige(variantenstand, Meldungsstil.Art.NEUTRAL, text);
            variantenstand.setTooltip(new Tooltip(variantenstandAusfuehrlich(s)));
            zeigeVerstanden();
            if (status.getText().equals(DATEI_FEHLT)) {
                setzeStatus("Variantendatei geladen.", Meldungsstil.Art.NEUTRAL);
            }
        }, fehler -> {
            String text = "Variantendatei nicht übernommen: " + (fehler instanceof java.nio.file.NoSuchFileException
                    ? "Die Datei ist nicht vorhanden." : fehler.getMessage())
                    + (verzeichnis == null ? "" : " Die bisherige Datei bleibt in Gebrauch.");
            Meldungsstil.zeige(variantenstand, Meldungsstil.Art.FEHLER, text);
            variantenstand.setTooltip(new Tooltip(text));
        });
    }

    private static String variantenstandAusfuehrlich(Variantenverzeichnis.Stand s) {
        StringBuilder t = new StringBuilder("Variantendatei: " + s.datei() + "\nHerkunft: " + s.kurz()
                + "\nPrüfsumme (SHA-256): " + s.pruefsumme() + "\nInhalt: " + zahl(s.orte()) + " Orte, "
                + zahl(s.varianten()) + " belegte Schreibweisen");
        if (!s.abgewiesen().isEmpty()) {
            t.append("\nNicht verwendet:");
            s.abgewiesen().stream().limit(20).forEach(a -> t.append("\n• ").append(a));
            if (s.abgewiesen().size() > 20) {
                t.append("\n• und ").append(zahl(s.abgewiesen().size() - 20)).append(" weitere");
            }
        }
        return t.toString();
    }

    /** Herabgesetzte Toleranz und Ortszuordnung sind schon vor der Suche sichtbar. */
    private void zeigeSchreibhinweis() {
        List<String> teile = new ArrayList<>();
        boolean achtung = false;
        List<Variantenverzeichnis.Deutung> waehlbar = List.of();
        if (varianten.isSelected() && verzeichnis == null && !regulaer.isSelected()) {
            teile.add("Für belegte Varianten bitte eine Variantendatei laden.");
            achtung = true;
        }
        try {
            var anfrage = liesAnfrage();
            if (!anfrage.toleranzhinweis().isEmpty()) {
                teile.add(anfrage.toleranzhinweis());
                achtung = true;
            }
            for (var d : anfrage.deutungen()) {
                teile.add(deutungstext(d));
                achtung |= d.offen() || !d.mehrdeutige().isEmpty();
            }
            waehlbar = anfrage.deutungen().stream().filter(Variantenverzeichnis.Deutung::wahlMoeglich).toList();
        } catch (UngueltigeSuchanfrage unvollstaendig) {
            // Eingabe noch nicht vollständig
        }
        fuelleOrtswahl(waehlbar);
        String text = String.join(" · ", teile);
        Meldungsstil.zeige(schreibhinweis, achtung ? Meldungsstil.Art.WARNUNG : Meldungsstil.Art.NEUTRAL, text);
        schreibhinweis.setVisible(!text.isEmpty());
        schreibhinweis.setTooltip(text.isEmpty() ? null : new Tooltip(text));
    }

    private static String deutungstext(Variantenverzeichnis.Deutung d) {
        String wort = "„" + d.suchwort() + "“";
        if (d.offen()) {
            return wort + " ist nicht eindeutig einem Ort zugeordnet: bitte Ort wählen, sonst keine Varianten";
        }
        if (d.ort() == null) {
            return wort + ": keine belegten Varianten verzeichnet";
        }
        return wort + " = " + d.ort().anzeige() + (d.verwendet().isEmpty() ? ": keine weitere Schreibweise"
                : ": auch " + String.join(", ", d.verwendet().stream()
                        .map(Variantenverzeichnis.Schreibweise::text).toList()))
                + (d.mehrdeutige().isEmpty() ? "" : "; mehrdeutig und erst nach Ortswahl gesucht: "
                        + String.join(", ", d.mehrdeutige()));
    }

    private void fuelleOrtswahl(List<Variantenverzeichnis.Deutung> waehlbar) {
        List<MenuItem> eintraege = new ArrayList<>();
        for (var d : waehlbar) {
            if (!eintraege.isEmpty()) {
                eintraege.add(new SeparatorMenuItem());
            }
            MenuItem titel = new MenuItem("„" + d.suchwort() + "“ bezeichnet:");
            titel.setDisable(true);
            eintraege.add(titel);
            for (var ort : d.orte()) {
                eintraege.add(ortseintrag(ort.anzeige(), d.gewaehlt() && ort.equals(d.ort()), d.schluessel(), ort.id()));
            }
            eintraege.add(ortseintrag("ohne ausdrückliche Wahl", !d.gewaehlt(), d.schluessel(), null));
        }
        ortswahl.getItems().setAll(eintraege);
        ortswahl.setVisible(!eintraege.isEmpty());
    }

    private RadioMenuItem ortseintrag(String text, boolean gewaehlt, String schluessel, Integer ortId) {
        RadioMenuItem eintrag = new RadioMenuItem(text);
        eintrag.setSelected(gewaehlt);
        eintrag.setOnAction(e -> {
            if (ortId == null) {
                gewaehlteOrte.remove(schluessel);
            } else {
                gewaehlteOrte.put(schluessel, ortId);
            }
            zeigeVerstanden();
        });
        return eintrag;
    }

    private void aktualisiereGebiete() {
        List<String> gebiete;
        try {
            gebiete = kontext.gebiete();
        } catch (RuntimeException fehler) {
            gebiete = List.of();
        }
        String gewaehlt = gebietswahl.getValue();
        gebietswahl.getItems().setAll(gebiete == null ? List.of() : gebiete);
        gebietswahl.setValue(gewaehlt != null && gebietswahl.getItems().contains(gewaehlt) ? gewaehlt : kontext.gebiet());
    }

    private void aktualisiereBereich() {
        Suchbereich wert = suchbereich.getValue();
        gebietswahl.setDisable(wert != Suchbereich.GEBIET);
        if (wert == Suchbereich.GEBIET && gebietswahl.getItems().isEmpty()) {
            aktualisiereGebiete();
        }
        boolean aktiv = wert != Suchbereich.BAND;
        if (!aktiv && !jahrVon.isDisable()) {
            gemerktVon = jahrVon.getText();
            gemerktBis = jahrBis.getText();
            jahrVon.clear();
            jahrBis.clear();
        } else if (aktiv && jahrVon.isDisable()) {
            jahrVon.setText(gemerktVon);
            jahrBis.setText(gemerktBis);
        }
        jahrVon.setDisable(!aktiv);
        jahrBis.setDisable(!aktiv);
        String grund = aktiv ? null : "Beim aktuellen Band legt der Band den Zeitraum fest.";
        for (TextField feld : List.of(jahrVon, jahrBis)) {
            feld.setTooltip(grund == null ? null : new Tooltip(grund));
        }
    }

    // ---------------------------------------------------------------- Suche

    /** Prüft alle Eingaben, bevor etwas gelesen wird; ein angezeigtes Ergebnis bleibt bei Fehleingaben stehen. */
    private void starteSuche() {
        Suchanfrage anfrage;
        try {
            anfrage = liesAnfrage();
        } catch (UngueltigeSuchanfrage fehler) {
            Meldungsstil.zeige(verstanden, Meldungsstil.Art.WARNUNG, fehler.getMessage());
            verstanden.setTooltip(new Tooltip(fehler.getMessage()));
            weiseZurueck("Suche nicht gestartet: " + fehler.getMessage(), suchfeld);
            return;
        }
        if (varianten.isSelected() && verzeichnis == null && !regulaer.isSelected()) {
            weiseZurueck(DATEI_FEHLT, variantendatei);
            return;
        }
        Set<Treffer.Quelle> gewaehlt = EnumSet.noneOf(Treffer.Quelle.class);
        quellen.forEach((q, wahl) -> {
            if (wahl.isSelected()) {
                gewaehlt.add(q);
            }
        });
        if (gewaehlt.isEmpty()) {
            weiseZurueck("Bitte mindestens eine Suchquelle auswählen.", quellen.get(Treffer.Quelle.HEFTEINTRAEGE));
            return;
        }
        Suchbereich bereich = suchbereich.getValue();
        boolean jahre = bereich != Suchbereich.BAND;
        String von = jahre ? jahrVon.getText().trim() : "";
        String bis = jahre ? jahrBis.getText().trim() : "";
        if (!von.isEmpty() && von.length() != 4 || !bis.isEmpty() && bis.length() != 4) {
            weiseZurueck("Jahresangaben müssen leer oder vierstellig sein.", jahrVon);
            return;
        }
        Integer jv = von.isEmpty() ? null : Integer.valueOf(von);
        Integer jb = bis.isEmpty() ? null : Integer.valueOf(bis);
        if (jv != null && jb != null && jv > jb) {
            weiseZurueck("„Jahr von“ darf nicht größer als „Jahr bis“ sein.", jahrVon);
            return;
        }
        int bandId = kontext.bandId();
        String gebiet = gebietswahl.getValue();
        if (bereich == Suchbereich.BAND && bandId <= 0) {
            weiseZurueck("Bitte zuerst im Hauptfenster einen Band auswählen.", suchbereich);
            return;
        }
        if (bereich == Suchbereich.GEBIET && (gebiet == null || gebiet.isBlank())) {
            weiseZurueck("Bitte ein Gebiet wählen.", gebietswahl);
            return;
        }
        Predicate<Bestand.Band> auswahl = switch (bereich) {
            case BAND -> b -> b.id() == bandId;
            case GEBIET -> b -> gebiet.strip().equalsIgnoreCase(Objects.requireNonNullElse(b.gebiet(), "").strip())
                    && SeitenOCRRepository.imJahrbereich(b.jahr(), b.jahrVon(), b.jahrBis(), jv, jb);
            case ALLE -> b -> SeitenOCRRepository.imJahrbereich(b.jahr(), b.jahrVon(), b.jahrBis(), jv, jb);
        };
        umfang = switch (bereich) {
            case BAND -> "aktueller Band";
            case GEBIET -> gebiet;
            case ALLE -> "alle Gebiete";
        } + (jv == null && jb == null ? "" : ", Jahre " + (jv == null ? "…" : jv) + "–" + (jb == null ? "…" : jb))
                + (anfrage.optionen().toleranz() == 0 ? "" : ", Abweichungen je Wort bis " + anfrage.optionen().toleranz())
                + (anfrage.optionen().varianten() == null ? "" : ", mit belegten Varianten")
                + (anfrage.istRegulaer() ? ", regulärer Ausdruck" : "");
        laufeinstellungen = einstellungen(gewaehlt, bereich, gebiet, von, bis);
        suche(new Suchlauf.Auftrag(new Suchkern(anfrage), gewaehlt, auswahl, forschungsnotizen.isSelected(),
                bandId > 0 ? bandId : null));
    }

    // ---------------------------------------------------------------- Suchverlauf (ORD-172)

    void verbindeSuchverlauf(List<Suchverlauf.Eintrag> gespeichert,
                             Predicate<List<Suchverlauf.Eintrag>> ablage) {
        suchverlauf.verbinde(gespeichert, ablage);
        fuelleVerlauf();
    }

    private Suchverlauf.Einstellungen einstellungen(Set<Treffer.Quelle> gewaehlt, Suchbereich bereich, String gebiet,
                                                    String von, String bis) {
        boolean mitVarianten = varianten.isSelected() && !regulaer.isSelected();
        return new Suchverlauf.Einstellungen(suchfeld.getText().strip(), regulaer.isSelected(), gewaehlt, bereich,
                bereich == Suchbereich.GEBIET ? gebiet : "", von, bis, ganzesWort.isSelected(), vermutete.isSelected(),
                forschungsnotizen.isSelected(), toleranz.getValue(), varianten.isSelected(),
                mitVarianten ? verzeichnis.stand().pruefsumme() : "", mitVarianten ? gewaehlteOrte : Map.of());
    }

    private void ergaenzeVerlauf(String ergebnis) {
        suchverlauf.ergaenze(laufeinstellungen, ergebnis);
        fuelleVerlauf();
    }

    private void fuelleVerlauf() {
        List<MenuItem> eintraege = new ArrayList<>();
        var liste = suchverlauf.eintraege();
        verlaufswahl.setDisable(liste.isEmpty());
        if (!liste.isEmpty()) {
            // zweite Ebene statt Rückfrage: ein einzelner Fehlklick löscht nichts
            MenuItem loeschen = new MenuItem("Alle Einträge endgültig löschen");
            loeschen.setOnAction(e -> loescheVerlauf());
            eintraege.add(new javafx.scene.control.Menu("Verlauf löschen", Symbole.linie(Linie.TRASH_2), loeschen));
            eintraege.add(new SeparatorMenuItem());
        }
        for (var x : liste) {
            MenuItem eintrag = new MenuItem(verlaufstext(x));
            eintrag.setMnemonicParsing(false);   // Unterstriche gehören zur Anfrage
            eintrag.setOnAction(e -> uebernimm(x.einstellungen()));
            eintraege.add(eintrag);
        }
        verlaufswahl.getItems().setAll(eintraege);
    }

    private void loescheVerlauf() {
        boolean gespeichert = suchverlauf.loesche();
        fuelleVerlauf();
        if (!gespeichert) {
            weiseZurueck("Suchverlauf geleert, aber die gespeicherte Fassung ließ sich nicht löschen. "
                    + "Ordinata versucht es beim Beenden erneut.", suchfeld);
        } else if (!laeuft.get()) {
            setzeStatus("Suchverlauf gelöscht.", Meldungsstil.Art.NEUTRAL);
        }
    }

    static String verlaufstext(Suchverlauf.Eintrag x) {
        var e = x.einstellungen();
        List<String> teile = new ArrayList<>();
        teile.add(e.eingabe().length() > 60 ? e.eingabe().substring(0, 60) + " …" : e.eingabe());
        teile.add(e.bereich() == Suchbereich.GEBIET ? e.gebiet() : e.bereich().text);
        if (!e.von().isEmpty() || !e.bis().isEmpty()) {
            teile.add((e.von().isEmpty() ? "…" : e.von()) + "–" + (e.bis().isEmpty() ? "…" : e.bis()));
        }
        if (e.quellen().size() < Treffer.Quelle.values().length) {
            teile.add(String.join(", ", e.quellen().stream().sorted().map(Treffer.Quelle::text).toList()));
        }
        if (e.regulaer()) {
            teile.add("regulärer Ausdruck");
        } else {
            if (e.ganzesWort()) teile.add("ganzes Wort");
            if (!e.vermutete()) teile.add("ohne vermutete Trennungen");
            if (e.toleranz() > 0) teile.add("Abweichungen bis " + e.toleranz());
            if (e.varianten()) teile.add("belegte Varianten");
        }
        if (e.notizen()) teile.add("mit Forschungsnotizen");
        teile.add(x.ergebnis());
        teile.add(x.zeit().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")));
        return String.join(" · ", teile);
    }

    /** Setzt die Einstellungen ein, ohne zu suchen; ein angezeigtes Ergebnis bleibt bis zur nächsten Suche. */
    private void uebernimm(Suchverlauf.Einstellungen e) {
        suchfeld.setText(e.eingabe());
        regulaer.setSelected(e.regulaer());
        quellen.forEach((q, wahl) -> wahl.setSelected(e.quellen().contains(q)));
        suchbereich.setValue(e.bereich());
        ganzesWort.setSelected(e.ganzesWort());
        vermutete.setSelected(e.vermutete());
        forschungsnotizen.setSelected(e.notizen());
        toleranz.setValue(e.toleranz());
        varianten.setSelected(e.varianten());
        String hinweis = "";
        if (e.bereich() == Suchbereich.BAND) {
            hinweis = " Gesucht wird im jetzt geöffneten Band.";
        } else {
            jahrVon.setText(e.von());
            jahrBis.setText(e.bis());
        }
        if (e.bereich() == Suchbereich.GEBIET) {
            aktualisiereGebiete();
            boolean vorhanden = gebietswahl.getItems().contains(e.gebiet());
            gebietswahl.setValue(vorhanden ? e.gebiet() : null);
            hinweis = vorhanden ? "" : " Das Gebiet „" + e.gebiet() + "“ gibt es nicht mehr; bitte neu wählen.";
        }
        if (e.varianten() && !e.regulaer()) {
            gewaehlteOrte.clear();
            if (verzeichnis != null && verzeichnis.stand().pruefsumme().equals(e.variantendatei())) {
                gewaehlteOrte.putAll(e.orte());
            } else {
                hinweis += " Damals galt eine andere Variantendatei; das Ergebnis kann abweichen.";
            }
        }
        zeigeVerstanden();
        weiseZurueck("Suchanfrage aus dem Verlauf eingesetzt. „Suchen“ startet sie." + hinweis, suchfeld);
    }

    private void weiseZurueck(String meldung, Node ziel) {
        if (!laeuft.get()) {
            setzeStatus(meldung, Meldungsstil.Art.WARNUNG);
        }
        ziel.requestFocus();
    }

    private void suche(Suchlauf.Auftrag neu) {
        beendeLaufendeAnweisung();
        auftrag = neu;
        stand = null;
        laeuft.set(true);
        suchverlauf.merke(laufeinstellungen, Suchverlauf.NICHT_BEENDET);
        fuelleVerlauf();
        fortschritt.setProgress(ProgressIndicator.INDETERMINATE_PROGRESS);
        leereErgebnis(Listenzustand.laedt("Suche läuft …"));
        setzeStatus("Suche läuft: " + neu.kern().anfrage().eingabe() + " · " + umfang, Meldungsstil.Art.INFO);
        var abbruch = new OcrSuchabbruch();
        laufenderAbbruch = abbruch;
        suchlauf.lade(pruefe -> {
                    try (Bestand bestand = dienst.bestand(abbruch)) {
                        return Suchlauf.starte(bestand, neu, pruefe, f -> Platform.runLater(() -> {
                            if (laufenderAbbruch == abbruch) {
                                zeigeFortschritt(f);
                            }
                        }));
                    }
                },
                this::zeigeErgebnis,
                fehler -> {
                    beendeLauf();
                    ergaenzeVerlauf("fehlgeschlagen");
                    // ORD-085: Fehler nie als leere Trefferliste
                    String text = "Suche fehlgeschlagen (kein Suchergebnis): "
                            + Lesefehler.alsAusnahme("Suche", fehler).getMessage();
                    leereErgebnis(Listenzustand.fehler(text, () -> suche(neu)));
                    erneut.setVisible(true);
                    setzeStatus(text, Meldungsstil.Art.FEHLER);
                });
    }

    private void zeigeFortschritt(Suchlauf.Fortschritt f) {
        stand = f;
        if (f.baendeGesamt() > 0) {
            fortschritt.setProgress((double) f.baende() / f.baendeGesamt());
        }
        treffer.addAll(f.neue());
        if (!f.neue().isEmpty()) {
            aktualisiereFilter();
            // Während des Laufs nur anhängen: gezeigte Zeilen bleiben, wo sie sind
            int frei = TREFFER_JE_SEITE - tabelle.getItems().size();
            if (seite == 0 && frei > 0) {
                tabelle.getItems().addAll(f.neue().stream().filter(this::imFilter).limit(frei).toList());
            }
            aktualisiereBlaettern();
        }
        setzeStatus((f.baendeGesamt() > 0 ? "Band " + zahl(f.baende()) + " von " + zahl(f.baendeGesamt()) + " · "
                : "Suche läuft · ") + (treffer.isEmpty() ? "bisher keine Treffer" : trefferzahl() + " bisher")
                + (f.seiten() > 0 ? " · " + zahl(f.seiten()) + " Seiten durchsucht" : ""), Meldungsstil.Art.INFO);
    }

    private void zeigeErgebnis(Suchlauf.Ergebnis e) {
        beendeLauf();
        treffer = new ArrayList<>(e.treffer());
        ordneNeu();
        ergaenzeVerlauf(trefferzahl() + (e.vollstaendig() ? "" : ", unvollständig"));
        boolean mitOcr = auftrag.quellen().contains(Treffer.Quelle.OCR);
        String gelesen = (mitOcr ? " · " + zahl(e.seiten()) + " Seiten durchsucht"
                + (e.ohneOcr() > 0 ? ", " + zahl(e.ohneOcr()) + " ohne OCR-Text" : "") : "") + " · " + umfang;
        if (e.vollstaendig()) {
            setzeStatus((treffer.isEmpty() ? "Keine Treffer" : trefferzahl()) + gelesen, Meldungsstil.Art.NEUTRAL);
            Listenzustand.setze(tabelle, e.assistent() == null ? Listenzustand.leer(keineTreffer())
                    : nulltreffer(e.assistent()));
        } else {
            long stellen = e.fehler().stream().map(Suchlauf.Lesefehler::was).distinct().count();
            boolean nurBaende = e.fehler().stream().allMatch(Suchlauf.Lesefehler::band);
            String was = (stellen == 1 ? e.fehler().getFirst().was()
                    : zahl((int) stellen) + (nurBaende ? " Bände" : " Teile des Suchbestands"))
                    + (auftrag.kern().anfrage().istRegulaer() ? " nicht vollständig durchsucht" : " nicht lesbar");
            String text = was + " – Ergebnis unvollständig";
            setzeStatus(text + " · " + (treffer.isEmpty() ? "bisher keine Treffer" : trefferzahl()) + gelesen,
                    Meldungsstil.Art.WARNUNG);
            Listenzustand.setze(tabelle, Listenzustand.fehler(text, () -> suche(auftrag)));
            erneut.setVisible(true);
        }
        Suchanfrage anfrage = auftrag.kern().anfrage();
        einzelheiten.setVisible(!e.vollstaendig() || !e.luecken().isEmpty() || anfrage.optionen().toleranz() > 0
                || anfrage.optionen().varianten() != null);
        einzelheiten.setOnAction(a -> zeigeEinzelheiten(fenster, einzelheiten(e, anfrage)));
        waehleErstenOhneAuswahl();
    }

    private String keineTreffer() {
        return "Keine Treffer für " + auftrag.kern().anfrage().eingabe() + ".";
    }

    /** ORD-174: Vorschläge stehen nie in der Trefferliste; erst die Auswahl startet eine neue Suche. */
    private Node nulltreffer(Suchassistent.Befund befund) {
        VBox inhalt = new VBox(8, new Label(keineTreffer()));
        inhalt.getStyleClass().addAll("ord-listenzustand", "ord-suchassistent");
        if (befund.alleEinzelnVorhanden()) {
            inhalt.getChildren().add(umbrechend("Alle gesuchten Wörter kommen im durchsuchten Bestand vor, "
                    + "aber nicht in der verlangten Verbindung."));
        }
        for (var v : befund.jeSuchwort()) {
            inhalt.getChildren().add(umbrechend("Ähnlich zu „" + v.suchwort() + "“ steht im durchsuchten Bestand:"));
            FlowPane tasten = new FlowPane(6, 6);
            tasten.setAlignment(javafx.geometry.Pos.CENTER);
            for (var vorschlag : v.liste()) {
                Button taste = new Button(vorschlag.wort() + " (" + zahl(vorschlag.vorkommen()) + ")");
                taste.getStyleClass().add("ord-suchvorschlag");
                String stelle = vorschlag.vorkommen() == 1 ? "1 Seite oder Eintrag"
                        : zahl(vorschlag.vorkommen()) + " Seiten oder Einträge";
                taste.setTooltip(new Tooltip(stelle + ", " + vorschlag.abweichungen()
                        + (vorschlag.abweichungen() == 1 ? " Abweichung" : " Abweichungen")
                        + ". Neu suchen mit: " + vorschlag.neueAnfrage()));
                taste.setOnAction(a -> {
                    suchfeld.setText(vorschlag.neueAnfrage());
                    starteSuche();
                });
                tasten.getChildren().add(taste);
            }
            inhalt.getChildren().add(tasten);
            if (v.weitere() > 0) {
                inhalt.getChildren().add(umbrechend(zahl(v.weitere()) + " weitere ähnliche Schreibungen nicht gezeigt."));
            }
        }
        if (!befund.jeSuchwort().isEmpty()) {
            Label hinweis = umbrechend("Vorschläge sind keine Treffer. In Klammern: Zahl der Seiten und Einträge. "
                    + "Ein Klick startet eine neue Suche.");
            hinweis.getStyleClass().add(Stilklassen.HINWEIS);
            inhalt.getChildren().add(hinweis);
        }
        ScrollPane rollen = new ScrollPane(inhalt);
        rollen.setFitToWidth(true);
        rollen.setFitToHeight(true);
        rollen.getStyleClass().add("ord-suchassistent-rollen");
        return rollen;
    }

    private static Label umbrechend(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        label.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        return label;
    }

    private void beendeLauf() {
        laeuft.set(false);
        laufenderAbbruch = null;
    }

    private void beendeLaufendeAnweisung() {
        if (laufenderAbbruch != null) {
            laufenderAbbruch.abbrechen();   // beendet die laufende SQL-Anweisung
            laufenderAbbruch = null;
        }
    }

    /** Abbruch behält die gefundenen Treffer und sagt, dass sie nicht vollständig sind. */
    private void brecheAb() {
        if (!laeuft.get()) {
            return;
        }
        suchlauf.verwerfe();
        beendeLaufendeAnweisung();
        laeuft.set(false);
        treffer.sort(Treffer.ORDNUNG);
        ordneNeu();
        ergaenzeVerlauf(trefferzahl() + ", abgebrochen");
        String wo = stand == null || stand.baendeGesamt() == 0 ? "Abgebrochen"
                : "Abgebrochen nach Band " + zahl(stand.baende()) + " von " + zahl(stand.baendeGesamt());
        Listenzustand.setze(tabelle, Listenzustand.keineAuswahl(wo + " – Ergebnis unvollständig"));
        setzeStatus(wo + " – Ergebnis unvollständig · " + (treffer.isEmpty() ? "bisher keine Treffer" : trefferzahl()),
                Meldungsstil.Art.WARNUNG);
        erneut.setVisible(true);
        waehleErstenOhneAuswahl();
    }

    void neueSuche() {
        brecheAb();
        auftrag = null;
        suchfeld.clear();
        leereErgebnis(Listenzustand.keineAuswahl(NOCH_KEINE_SUCHE));
        setzeStatus(NOCH_KEINE_SUCHE, Meldungsstil.Art.NEUTRAL);
        suchfeld.requestFocus();
    }

    // ---------------------------------------------------------------- Trefferliste

    private void leereErgebnis(Node platzhalter) {
        treffer = new ArrayList<>();
        filter = null;
        seite = 0;
        herkunftsfilter.setVisible(false);
        einzelheiten.setVisible(false);
        erneut.setVisible(false);
        tabelle.getItems().clear();
        Listenzustand.setze(tabelle, platzhalter);
        ergebnisse.setAnzahl(null);
        aktualisiereBlaettern();
        leereAuswahl();
    }

    private boolean imFilter(Treffer t) {
        return filter == null || t.herkunft().quelle() == filter;
    }

    private List<Treffer> gefiltert() {
        return filter == null ? treffer : treffer.stream().filter(this::imFilter).toList();
    }

    /** Sortierte Liste übernehmen; ein gewählter Treffer bleibt gewählt, auch wenn er auf eine andere Seite rückt. */
    private void ordneNeu() {
        int stelle = ausgewaehlt == null ? -1 : gefiltert().indexOf(ausgewaehlt);
        seite = Math.max(0, stelle) / TREFFER_JE_SEITE;
        aktualisiereFilter();
        zeigeSeite();
    }

    private void zeigeSeite() {
        List<Treffer> alle = gefiltert();
        int von = Math.min(seite * TREFFER_JE_SEITE, alle.size());
        List<Treffer> zeilen = alle.subList(von, Math.min(von + TREFFER_JE_SEITE, alle.size()));
        Treffer bleibt = zeilen.contains(ausgewaehlt) ? ausgewaehlt : null;
        ordnetNeu = true;
        try {
            tabelle.getItems().setAll(zeilen);
            if (bleibt == null) {
                tabelle.getSelectionModel().clearSelection();
            } else {
                tabelle.getSelectionModel().select(bleibt);
                tabelle.scrollTo(bleibt);
            }
        } finally {
            ordnetNeu = false;
        }
        if (bleibt == null) {
            leereAuswahl();
            if (!zeilen.isEmpty()) {
                tabelle.scrollTo(0);
            }
        }
        aktualisiereBlaettern();
    }

    private void waehleErstenOhneAuswahl() {
        if (ausgewaehlt == null && !tabelle.getItems().isEmpty()) {
            tabelle.getSelectionModel().selectFirst();
        }
    }

    private void blaettere(int richtung) {
        seite += richtung;
        zeigeSeite();
        waehleErstenOhneAuswahl();
    }

    private void aktualisiereBlaettern() {
        int anzahl = filter == null ? treffer.size() : (int) treffer.stream().filter(this::imFilter).count();
        boolean mehrere = anzahl > TREFFER_JE_SEITE;
        for (Button taste : List.of(vorherigeTreffer, weitereTreffer)) {
            taste.setVisible(mehrere);
            taste.setManaged(mehrere);
        }
        vorherigeTreffer.setDisable(seite == 0);
        weitereTreffer.setDisable((seite + 1) * TREFFER_JE_SEITE >= anzahl);
        if (mehrere) {
            ergebnisse.setTitel("Suchergebnisse " + zahl(seite * TREFFER_JE_SEITE + 1) + "–"
                    + zahl(Math.min((seite + 1) * TREFFER_JE_SEITE, anzahl)) + " von");
        } else {
            ergebnisse.setTitel("Suchergebnisse");
        }
        ergebnisse.setAnzahl(treffer.isEmpty() ? null : anzahl);
    }

    /** Filter nach Suchquelle mit Trefferzahlen; wirkt nur auf die vorhandenen Treffer. */
    private void aktualisiereFilter() {
        Map<Treffer.Quelle, Integer> anzahl = new EnumMap<>(Treffer.Quelle.class);
        treffer.forEach(t -> anzahl.merge(t.herkunft().quelle(), 1, Integer::sum));
        herkunftsfilter.setVisible(!treffer.isEmpty() && auftrag.quellen().size() > 1);
        if (filterwahl.getToggles().size() != auftrag.quellen().size() + 1 || filterwahl.getToggles().stream().skip(1)
                .anyMatch(t -> !auftrag.quellen().contains((Treffer.Quelle) t.getUserData()))) {
            filterwahl.getToggles().clear();
            herkunftsfilter.getChildren().clear();
            herkunftsfilter.getChildren().add(filtertaste("alle"));
            auftrag.quellen().forEach(q -> herkunftsfilter.getChildren().add(filtertaste(q)));
        }
        for (var t : filterwahl.getToggles()) {
            Treffer.Quelle q = t.getUserData() instanceof Treffer.Quelle wert ? wert : null;
            ((ToggleButton) t).setText((q == null ? "Alle " + zahl(treffer.size())
                    : q.text() + " " + zahl(anzahl.getOrDefault(q, 0))));
            if (q == filter && !t.isSelected()) {
                t.setSelected(true);
            }
        }
    }

    private ToggleButton filtertaste(Object wert) {
        ToggleButton taste = new ToggleButton();
        taste.getStyleClass().add(Stilklassen.SEGMENT);
        taste.setUserData(wert);
        taste.setMinWidth(Region.USE_PREF_SIZE);
        taste.setToggleGroup(filterwahl);
        return taste;
    }

    private String trefferzahl() {
        long belegt = treffer.stream().filter(t -> t.klasse() == Klasse.VARIANTE).count();
        long aehnlich = treffer.stream().filter(t -> t.klasse() == Klasse.NAEHERUNG).count();
        List<String> davon = new ArrayList<>();
        if (belegt > 0) {
            davon.add("belegte Varianten: " + zahl((int) belegt));
        }
        if (aehnlich > 0) {
            davon.add("Näherungen: " + zahl((int) aehnlich));
        }
        return zahl(treffer.size()) + " Treffer" + (davon.isEmpty() ? "" : " (davon " + String.join(", ", davon) + ")");
    }

    private static String zahl(int wert) {
        return String.format(Locale.GERMANY, "%,d", wert);
    }

    private void setzeStatus(String text, Meldungsstil.Art art) {
        Meldungsstil.zeige(status, art, text);
        status.setTooltip(new Tooltip(text));
    }

    private void baueTabelle() {
        tabelle.getColumns().setAll(List.of(
                spalte("Herkunft", 104, 104, t -> t.herkunft().text()),
                mitTooltip(spalte("Fundort", 140, 90, Treffer::fundort)),
                mitTooltip(spalte("Suchgrund", 150, 104, Treffer::suchgrund)),
                mitTooltip(spalte("Text", 240, 60, Treffer::ausschnitt))));
        tabelle.getColumns().forEach(s -> s.setSortable(false));   // sonst sortierte der Spaltenkopf nur die gezeigte Seite
        tabelle.getStyleClass().addAll(Stilklassen.TABELLE, "ord-trefferliste");
        tabelle.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tabelle.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {
            if (ordnetNeu) {
                return;
            }
            if (neu == null) {
                leereAuswahl();
            } else {
                zeigeTreffer(neu);
            }
        });
        tabelle.setRowFactory(tv -> {
            TableRow<Treffer> zeile = new TableRow<>();
            zeile.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && !zeile.isEmpty()
                        && zeile.getItem() == ausgewaehlt) {
                    oeffneAuswahl();
                }
            });
            return zeile;
        });
        tabelle.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER && tabelle.getSelectionModel().getSelectedItem() != null) {
                oeffneAuswahl();
                e.consume();
            }
        });
    }

    // ---------------------------------------------------------------- Treffer: Kontext und Originalquelle

    private void zeigeTreffer(Treffer neu) {
        ausgewaehlt = neu;
        imHauptfenster.setDisable(false);
        kontextlauf.verwerfe();
        vorschaulauf.verwerfe();
        if (neu.eintrag() != null) {
            var text = neu.eintrag().suchtext(auftrag.mitForschungsnotizen());
            var wertung = neu.eintragsauswertung(auftrag.kern(), text);
            trefferkontext.zeige(neu.fundort(), neu.herkunft().text(), text.text(),
                    wertung == null ? List.of() : wertung.stellen(),
                    wertung == null ? 0 : wertung.massgeblich(), false);
            ladeVorschau(neu, bilder -> neu.eintrag().seiteVon() - 1);
        } else {
            ladeVolltextkontext(neu);
            ladeVorschau(neu, bilder -> positionVon(bilder, neu.seite().dateiname()));
        }
    }

    private void leereAuswahl() {
        ausgewaehlt = null;
        imHauptfenster.setDisable(true);
        kontextlauf.verwerfe();
        vorschaulauf.verwerfe();
        trefferkontext.leer("Treffer auswählen, um den Kontext zu sehen.");
        vorschau.leer("Treffer auswählen, um die Originalseite zu sehen.");
    }

    private void ladeVolltextkontext(Treffer ziel) {
        Suchkern kern = auftrag.kern();
        trefferkontext.laedt("OCR-Text wird geladen …");
        kontextlauf.lade(pruefe -> Objects.requireNonNull(dienst.ocrSeite(ziel.band().id(), ziel.seite().dateiname()),
                        "Für diese Seite ist kein OCR-Text gespeichert."),
                seitentext -> {
                    if (ausgewaehlt != ziel) {
                        return;
                    }
                    String text = Suchtext.einheitlicheZeilenenden(ziel.herkunft() == Treffer.Herkunft.OCR_KORRIGIERT
                            ? seitentext.getOcrTextKorrigiert() : seitentext.getOcrText());
                    var wertung = ziel.ocrAuswertung(kern, seitentext.getOcrText(), seitentext.getOcrTextKorrigiert());
                    trefferkontext.zeige(ziel.fundort() + " · " + ziel.seite().dateiname(), ziel.herkunft().text(),
                            text, wertung == null ? List.of() : wertung.stellen(),
                            wertung == null ? 0 : wertung.massgeblich(), true);
                },
                fehler -> {
                    if (ausgewaehlt == ziel) {
                        trefferkontext.fehler("Der OCR-Text konnte nicht geladen werden: "
                                + Lesefehler.alsAusnahme("OCR-Text", fehler).getMessage());
                    }
                });
    }

    private void ladeVorschau(Treffer ziel, Function<List<File>, Integer> position) {
        int bandId = ziel.band().id();
        List<File> bekannt = bildlisten.get(bandId);
        if (bekannt != null) {
            vorschau.zeige(bekannt, position.apply(bekannt));
            return;
        }
        vorschau.laedt("Bildordner wird ermittelt …");
        vorschaulauf.lade(pruefe -> List.copyOf(dienst.bilder(ziel.band().gebiet(), bandId)),
                bilder -> {
                    bildlisten.put(bandId, bilder);
                    if (ausgewaehlt == ziel) {
                        vorschau.zeige(bilder, position.apply(bilder));
                    }
                },
                fehler -> {
                    if (ausgewaehlt == ziel) {
                        vorschau.fehler("Die Originalseite ist nicht verfügbar: " + fehler.getMessage());
                    }
                });
    }

    /** Stabile Seitenidentität für Volltexttreffer: Dateiname in der Bildliste des Bandes (wie im Hauptfenster). */
    static int positionVon(List<File> bilder, String dateiname) {
        for (int i = 0; i < bilder.size(); i++) {
            if (bilder.get(i).getName().equalsIgnoreCase(dateiname)) {
                return i;
            }
        }
        return -1;
    }

    private void oeffneAuswahl() {
        if (ausgewaehlt == null) {
            return;
        }
        if (haupt != null) {
            Fensterregeln.aktiviereHauptfenster(haupt);
        }
        kontext.oeffne(ausgewaehlt, auftrag.kern(), Math.max(0, trefferkontext.aktuelleFundstelle()));
    }

    private void zeigeQuelle(boolean sichtbar) {
        boolean vorhanden = flaechen.getItems().contains(quelle);
        if (sichtbar && !vorhanden) {
            flaechen.getItems().add(quelle);
            flaechen.setDividerPositions(teilerMitQuelle);
        } else if (!sichtbar && vorhanden) {
            teilerMitQuelle = flaechen.getDividerPositions();
            double erster = teilerMitQuelle.length > 0 ? teilerMitQuelle[0] : 0.5;
            flaechen.getItems().remove(quelle);
            flaechen.setDividerPositions(Math.min(0.6, erster / Math.max(0.1, teilerMitQuelle.length > 1
                    ? teilerMitQuelle[1] : 1)));
        }
    }

    private static <T> TableColumn<T, String> spalte(String titel, double breite, double mindestens, Function<T, String> wert) {
        TableColumn<T, String> spalte = new TableColumn<>(titel);
        spalte.setCellValueFactory(daten -> new SimpleStringProperty(
                Objects.requireNonNullElse(wert.apply(daten.getValue()), "")));
        spalte.setPrefWidth(breite);
        spalte.setMinWidth(mindestens);
        return spalte;
    }

    private static <T> TableColumn<T, String> mitTooltip(TableColumn<T, String> spalte) {
        spalte.setCellFactory(s -> new TableCell<>() {
            @Override
            protected void updateItem(String text, boolean leer) {
                super.updateItem(text, leer);
                setText(leer ? null : text);
                setWrapText(true);
                setTooltip(leer || text == null || text.isBlank() ? null : new Tooltip(text));
            }
        });
        return spalte;
    }

    // ---------------------------------------------------------------- Bausteine

    private static Bereich bereich(String titel, Linie symbol, Node inhalt) {
        Bereich bereich = new Bereich(titel, inhalt);
        var zeichen = Symbole.linie(symbol);
        zeichen.getStyleClass().add("ord-helles-symbol");
        bereich.getKopf().getChildren().addFirst(zeichen);
        bereich.setMinSize(0, 0);
        return bereich;
    }

    private static Label feldtitel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add(Stilklassen.FELDTITEL);
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }

    private static HBox optionszeile(Node... inhalt) {
        HBox zeile = new HBox(8, inhalt);
        zeile.getStyleClass().addAll("ord-suchzeile", "ord-suchoptionen");
        return zeile;
    }

    private static TextField jahresfeld(String text) {
        TextField feld = new TextField();
        feld.setPromptText(text);
        feld.setAccessibleText(text);
        feld.setPrefColumnCount(4);
        feld.setTextFormatter(new TextFormatter<>(aenderung ->
                aenderung.getControlNewText().matches("\\d{0,4}") ? aenderung : null));
        return feld;
    }

    /** Bestehende Suchhilfe (Text aus dem bisherigen OCR-Suchdialog, an Arbeitsplatz und E4 angepasst). */
    static void zeigeSuchhilfe(Window besitzer) {
        Stage dialog = new Stage();
        dialog.setTitle("Hilfe zur Suche");
        de.kluecki.db.UI.HilfeKontext.ausnehmen(dialog); // ORD-R10.4.5b: eigenständige Suchhilfe, kein F1
        if (besitzer != null) {
            dialog.initOwner(besitzer);
        }
        dialog.initModality(Modality.WINDOW_MODAL);
        // ORD-R10.4.5bc.2: Aufbau wie die Kurzhilfe (Kopf, Lesebereich, Aktions- und Statusleiste)
        Label titel = new Label("Hilfe zur Suche", Symbole.linie(Symbole.Linie.CIRCLE_HELP));
        titel.getStyleClass().add("ord-hilfe-titel");
        Label kontext = new Label("Recherchearbeitsplatz · Suchquellen, Suchformen, Trennungen und Trefferanzeige",
                Symbole.linie(Symbole.Linie.MAP_PIN));
        kontext.getStyleClass().add("ord-hilfe-kontext");
        kontext.setWrapText(true);
        VBox kopf = new VBox(4, titel, kontext);
        kopf.getStyleClass().add("ord-hilfe-kopfbereich");
        VBox text = de.kluecki.db.UI.SuchhilfeDarstellung.inhalt(suchhilfetext());
        javafx.scene.layout.StackPane mitte = new javafx.scene.layout.StackPane(text);
        mitte.setAlignment(javafx.geometry.Pos.TOP_CENTER);
        mitte.getStyleClass().add("ord-suchhilfe-flaeche");
        ScrollPane rollen = new ScrollPane(mitte);
        rollen.setFitToWidth(true);
        rollen.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        rollen.getStyleClass().add("ord-hilfe-lesebereich");
        Button schliessen = new Button("Schließen");
        Dialogbausteine.aktion(schliessen, Symbole.Linie.X, false);
        schliessen.setDefaultButton(true);
        schliessen.setCancelButton(true);
        schliessen.setOnAction(e -> dialog.close());
        HBox status = new HBox(new Label("Eigenständige Suchhilfe des Recherchearbeitsplatzes"));
        status.getStyleClass().add("ord-statusleiste");
        BorderPane inhalt = new BorderPane(rollen);
        inhalt.setTop(kopf);
        inhalt.setBottom(new VBox(Dialogbausteine.aktionsleiste(schliessen), status));
        inhalt.getStyleClass().addAll("ord-hilfe", "ord-suchhilfe");
        dialog.setScene(new Scene(inhalt, 860, 720));
        Fensterregeln.platziereStartfenster(dialog, 860, 720, 480, 360);
        dialog.show();
    }

    static String suchhilfetext() {
        try (var eingabe = Recherchearbeitsplatz.class.getResourceAsStream("/hilfe/suchhilfe.txt")) {
            return new String(Objects.requireNonNull(eingabe, "Suchhilfe fehlt").readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException fehler) {
            throw new java.io.UncheckedIOException(fehler);
        }
    }

    /** Einstellungen, nicht lesbare Teile und Seiten ohne OCR-Text des letzten Laufs. */
    private static void zeigeEinzelheiten(Window besitzer, String inhaltstext) {
        Stage dialog = new Stage();
        dialog.setTitle("Einzelheiten zum Suchlauf");
        de.kluecki.db.UI.HilfeKontext.ausnehmen(dialog);
        if (besitzer != null) {
            dialog.initOwner(besitzer);
        }
        dialog.initModality(Modality.WINDOW_MODAL);
        TextArea text = new TextArea(inhaltstext);
        text.setEditable(false);
        text.setWrapText(true);
        Button schliessen = new Button("Schließen");
        Dialogbausteine.aktion(schliessen, Symbole.Linie.X, false);
        schliessen.setDefaultButton(true);
        schliessen.setCancelButton(true);
        schliessen.setOnAction(a -> dialog.close());
        BorderPane inhalt = new BorderPane(text);
        inhalt.setBottom(Dialogbausteine.aktionsleiste(schliessen));
        inhalt.getStyleClass().add("ord-fachfenster");
        dialog.setScene(new Scene(inhalt, 620, 420));
        Fensterregeln.platziereStartfenster(dialog, 620, 420, 360, 240);
        dialog.show();
    }

    static String einzelheiten(Suchlauf.Ergebnis e, Suchanfrage anfrage) {
        StringBuilder t = new StringBuilder();
        if (anfrage.optionen().toleranz() > 0) {
            t.append("Abweichungen je Wort: bis ").append(anfrage.optionen().toleranz()).append('\n');
            if (!anfrage.toleranzhinweis().isEmpty()) {
                t.append(anfrage.toleranzhinweis()).append('\n');
            }
            t.append('\n');
        }
        if (anfrage.optionen().varianten() != null) {
            anfrage.deutungen().forEach(d -> t.append("• ").append(deutungstext(d)).append('\n'));
            t.append(variantenstandAusfuehrlich(anfrage.optionen().varianten().verzeichnis().stand())).append("\n\n");
        }
        if (!e.fehler().isEmpty()) {
            t.append("Nicht oder nicht vollständig gelesen:\n");
            e.fehler().forEach(f -> t.append("• ").append(f.was()).append(": ").append(f.grund()).append('\n'));
            t.append('\n');
        }
        if (!e.luecken().isEmpty()) {
            t.append("Seiten ohne OCR-Text; dort kann die Suche nichts finden:\n");
            e.luecken().forEach(l -> t.append("• ").append(l).append('\n'));
        }
        return t.toString().strip();
    }

    // ---------------------------------------------------------------- Prüfzugriffe (Tests)

    BorderPane wurzel() {
        return wurzel;
    }

    Stage fenster() {
        return fenster;
    }

    TextField suchfeld() {
        return suchfeld;
    }

    MenuButton verknuepfen() {
        return verknuepfen;
    }

    Button suchtaste() {
        return suchen;
    }

    Button imHauptfensterTaste() {
        return imHauptfenster;
    }

    Button abbruchtaste() {
        return abbrechen;
    }

    Button erneutTaste() {
        return erneut;
    }

    Button einzelheitenTaste() {
        return einzelheiten;
    }

    ProgressBar fortschritt() {
        return fortschritt;
    }

    ReadOnlyBooleanProperty laeuftProperty() {
        return laeuft.getReadOnlyProperty();
    }

    TableView<Treffer> tabelle() {
        return tabelle;
    }

    ToggleGroup filterwahl() {
        return filterwahl;
    }

    Trefferkontext trefferkontext() {
        return trefferkontext;
    }

    Seitenvorschau vorschau() {
        return vorschau;
    }

    Label status() {
        return status;
    }

    Label verstanden() {
        return verstanden;
    }

    CheckBox quelle(Treffer.Quelle q) {
        return quellen.get(q);
    }

    ComboBox<Integer> toleranz() {
        return toleranz;
    }

    CheckBox varianten() {
        return varianten;
    }

    MenuButton ortswahl() {
        return ortswahl;
    }

    Label variantenstand() {
        return variantenstand;
    }

    Label schreibhinweis() {
        return schreibhinweis;
    }

    CheckBox regulaer() {
        return regulaer;
    }

    CheckBox vermutete() {
        return vermutete;
    }

    CheckBox forschungsnotizen() {
        return forschungsnotizen;
    }

    MenuButton verlaufswahl() {
        return verlaufswahl;
    }

    Suchverlauf suchverlauf() {
        return suchverlauf;
    }

    CheckBox ganzesWort() {
        return ganzesWort;
    }

    ComboBox<Suchbereich> suchbereich() {
        return suchbereich;
    }

    ComboBox<String> gebietswahl() {
        return gebietswahl;
    }

    TextField jahrVon() {
        return jahrVon;
    }

    TextField jahrBis() {
        return jahrBis;
    }

    ToggleButton quelleSchalter() {
        return quelleSchalter;
    }

    SplitPane flaechen() {
        return flaechen;
    }

    Button vorherigeTreffer() {
        return vorherigeTreffer;
    }

    Button weitereTreffer() {
        return weitereTreffer;
    }
}
