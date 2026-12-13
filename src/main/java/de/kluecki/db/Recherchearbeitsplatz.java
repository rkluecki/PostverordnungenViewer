package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Bereich;
import de.kluecki.db.UI.gestaltung.Fensterregeln;
import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.UI.gestaltung.Meldungsstil;
import de.kluecki.db.UI.gestaltung.Stilklassen;
import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.UI.gestaltung.Symbole.Linie;
import de.kluecki.db.config.Config;
import de.kluecki.db.model.HeftEintrag;
import de.kluecki.db.model.SeitenOCR;
import de.kluecki.db.model.SeitenOCRSuchtreffer;
import de.kluecki.db.repository.HeftEintragRepository;
import de.kluecki.db.repository.OcrSuchabbruch;
import de.kluecki.db.repository.QuelleRepository;
import de.kluecki.db.repository.SeitenOCRRepository;
import de.kluecki.ocr.OcrSuche;
import de.kluecki.ocr.Trefferpositionen;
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
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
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
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * ORD-R05.2: nicht modaler Such- und Recherchearbeitsplatz (Einzelinstanz). Ersetzt die bisherigen Dialoge
 * {@code HeftEintragSucheDialog} und {@code OcrSucheDialog}; deren Suchlogik bleibt unverändert
 * (Repositorys, {@link OcrSuche}). Einfachklick zeigt Trefferkontext und Originalseite, Doppelklick oder
 * Eingabetaste springt im Hauptfenster zur Fundstelle (E6).
 */
final class Recherchearbeitsplatz implements AutoCloseable {

    static final String TITEL = "Ordinata – Such- und Recherchearbeitsplatz";

    enum Register {
        TITEL("Titel"), VOLLTEXT("Volltext (OCR)");

        final String text;

        Register(String text) {
            this.text = text;
        }
    }

    enum Titelbereich {
        GEBIET("gewähltes Gebiet"), BAND("aktueller Band"), ALLE("alle Gebiete");

        final String text;

        Titelbereich(String text) {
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

        String bandAnzeige();

        Integer jahr();

        List<String> gebiete();

        void oeffneTitel(HeftEintrag eintrag);

        void oeffneVolltext(SeitenOCRSuchtreffer treffer, int fundstelle);
    }

    /** Lesende Zugriffe; im Betrieb die bestehenden Repositorys, in Tests Attrappen. */
    interface Suchdienst {
        List<HeftEintrag> titel(String text, Titelbereich bereich, String gebiet, int bandId) throws Exception;

        SeitenOCRRepository.Trefferblock volltext(OcrSuche.Anfrage anfrage, int bandId, String gebiet,
                                                  String bandAnzeige, OcrSuchabbruch abbruch) throws Exception;

        SeitenOCR ocrSeite(int bandId, String dateiname) throws Exception;

        List<File> bilder(String gebiet, int bandId) throws Exception;

        static Suchdienst produktiv() {
            var titel = new HeftEintragRepository();
            var ocr = new SeitenOCRRepository();
            var quellen = new QuelleRepository();
            return new Suchdienst() {
                @Override
                public List<HeftEintrag> titel(String text, Titelbereich bereich, String gebiet, int bandId)
                        throws Exception {
                    return switch (bereich) {
                        case BAND -> titel.findByTitelContainsAndBandId(text, bandId);
                        case ALLE -> titel.findByTitelContains(text);
                        case GEBIET -> titel.findByTitelContainsAndGebiet(text, gebiet);
                    };
                }

                @Override
                public SeitenOCRRepository.Trefferblock volltext(OcrSuche.Anfrage anfrage, int bandId, String gebiet,
                                                                 String bandAnzeige, OcrSuchabbruch abbruch) {
                    return OcrSuche.suche(ocr, anfrage, bandId, gebiet, bandAnzeige, abbruch);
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
    private final Leseauftraege vorschaulauf = new Leseauftraege(Platform::runLater, "Recherche-Vorschau");
    private final Map<Integer, List<File>> bildlisten = new HashMap<>();
    private final ReadOnlyBooleanWrapper laeuft = new ReadOnlyBooleanWrapper();

    // Kopf
    private final ToggleGroup registerwahl = new ToggleGroup();
    private final Map<Register, ToggleButton> registertasten = new java.util.EnumMap<>(Register.class);
    private final TextField suchfeld = new TextField();
    private final Button suchen = new Button("Suchen");
    private final Button abbrechen = new Button("Abbrechen");
    private final Button neueSuche = new Button("Neue Suche");
    private final ProgressIndicator ladering = new ProgressIndicator();
    private final Button hilfe = Symbole.taste(Linie.INFO, "Suchhilfe");
    private final ComboBox<Titelbereich> titelbereich = new ComboBox<>(
            FXCollections.observableArrayList(Titelbereich.values()));
    private final ComboBox<String> titelgebiet = new ComboBox<>();
    private final ComboBox<String> suchart = new ComboBox<>(FXCollections.observableArrayList(OcrSuche.SUCHARTEN));
    private final ComboBox<String> ocrbereich = new ComboBox<>(FXCollections.observableArrayList(OcrSuche.BEREICHE));
    // Nur Benutzereingaben merken. Das Bandjahr ist nie ein Suchfilter.
    private String gemerktVon = "";
    private String gemerktBis = "";
    private final TextField jahrVon = jahresfeld("Jahr von");
    private final TextField jahrBis = jahresfeld("Jahr bis");
    private final ToolBar optionen = new ToolBar();
    private final List<Node> titeloptionen;
    private final List<Node> ocroptionen;

    // Arbeitsbereiche
    private final TableView<HeftEintrag> titeltreffer = new TableView<>();
    private final TableView<SeitenOCRSuchtreffer> ocrtreffer = new TableView<>();
    private final Bereich ergebnisse;
    private final Trefferkontext trefferkontext = new Trefferkontext();
    private final Seitenvorschau vorschau;
    private final Bereich quelle;
    private final SplitPane flaechen;
    private final ToggleButton quelleSchalter = new ToggleButton("Originalquelle");
    private double[] teilerMitQuelle = {0.36, 0.66};

    // Statuszeile
    private final Label status = new Label();
    private final Button vorherigeTreffer = new Button("Vorherige Treffer");
    private final Button weitereTreffer = new Button("Weitere Treffer");
    private final Button imHauptfenster = new Button("Im Hauptfenster öffnen");
    private final Map<Register, String[]> statustexte = new java.util.EnumMap<>(Register.class);

    private final BorderPane wurzel = new BorderPane();
    private Register register = Register.VOLLTEXT;
    private OcrSuchabbruch laufendeOcrSuche;
    private OcrSuche.Anfrage angezeigteOcrSuche;
    private OcrSuchkontext ocrSuchkontext;

    private record OcrSuchkontext(int bandId, String gebiet, String bandAnzeige) {}
    /** Suchtext der angezeigten Titeltreffer (für die Markierung im Kontext). */
    private String titelbegriff;
    private Object ausgewaehlt;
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
        HBox register = new HBox(0);
        register.getStyleClass().add("ord-registerwahl");
        for (Register r : Register.values()) {
            ToggleButton taste = new ToggleButton(r.text);
            taste.getStyleClass().add(Stilklassen.SEGMENT);
            taste.setToggleGroup(registerwahl);
            taste.setUserData(r);
            taste.setMinWidth(Region.USE_PREF_SIZE);
            registertasten.put(r, taste);
            register.getChildren().add(taste);
        }
        registerwahl.selectedToggleProperty().addListener((obs, alt, neu) -> {
            if (neu == null) {
                registerwahl.selectToggle(alt);   // immer genau ein Register
            } else {
                wechsleRegister((Register) neu.getUserData());
            }
        });
        suchfeld.setPromptText("Suchbegriff");
        suchfeld.setAccessibleText("Suchbegriff");
        HBox.setHgrow(suchfeld, Priority.ALWAYS);
        suchfeld.setMinWidth(160);
        suchfeld.setOnAction(e -> {
            if (!suchen.isDisabled()) {
                starteSuche();
            }
        });
        suchen.getStyleClass().add(Stilklassen.PRIMAER);
        suchen.setDefaultButton(false);
        Symbole.beschrifte(suchen, Linie.SEARCH, "Suche starten");
        suchen.disableProperty().bind(suchfeld.textProperty().map(t -> t == null || t.isBlank()).orElse(true));
        suchen.setOnAction(e -> starteSuche());
        Symbole.beschrifte(abbrechen, Linie.X, "Laufende Suche abbrechen");
        abbrechen.disableProperty().bind(laeuft.not());
        abbrechen.setOnAction(e -> brecheAb());
        Symbole.beschrifte(neueSuche, Linie.ROTATE_CCW, "Suchbegriff, Ergebnisse und Auswahl zurücksetzen");
        neueSuche.setOnAction(e -> neueSuche());
        ladering.getStyleClass().add("ord-ladering");
        ladering.setFocusTraversable(false);
        ladering.visibleProperty().bind(laeuft);
        ladering.managedProperty().bind(laeuft);
        ladering.setAccessibleText("Suche läuft");
        hilfe.setOnAction(e -> zeigeSuchhilfe(fenster));
        for (Button taste : List.of(suchen, abbrechen, neueSuche)) {
            taste.setMinWidth(Region.USE_PREF_SIZE);
        }
        HBox zeile = new HBox(8, register, suchfeld, suchen, abbrechen, neueSuche, ladering, hilfe);
        zeile.getStyleClass().add("ord-suchzeile");

        titelbereich.setValue(Titelbereich.GEBIET);
        titelbereich.valueProperty().addListener((obs, alt, neu) -> {
            if (neu == Titelbereich.BAND) {
                titelgebiet.setValue(kontext.gebiet());
            }
            titelgebiet.setDisable(neu != Titelbereich.GEBIET);
        });
        suchart.setValue("enthält");
        ocrbereich.setValue(OcrSuche.BAND);
        aktualisiereJahrbereich();
        ocrbereich.valueProperty().addListener((obs, alt, neu) -> aktualisiereJahrbereich());
        titeloptionen = List.of(feldtitel("Bereich"), titelbereich, feldtitel("Gebiet"), titelgebiet,
                hinweis("Titel oder Nro; Suchtext gilt als normaler Text"));
        ocroptionen = List.of(feldtitel("Suchart"), suchart, feldtitel("Bereich"), ocrbereich,
                feldtitel("Jahr von"), jahrVon, feldtitel("bis"), jahrBis);
        optionen.getStyleClass().add("ord-suchoptionen");
        VBox kopf = new VBox(4, zeile, optionen);
        kopf.getStyleClass().add("ord-suchkopf");

        // ---------------------------------------------------------------- Arbeitsbereiche
        baueTiteltabelle();
        baueOcrtabelle();
        StackPane tabellen = new StackPane(titeltreffer, ocrtreffer);
        ergebnisse = bereich("Suchergebnisse", Linie.LIST, tabellen);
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
        quelleSchalter.setSelected(true);
        Symbole.beschrifte(quelleSchalter, Linie.BOOK_OPEN, "Originalquelle ein- oder ausklappen");
        quelleSchalter.selectedProperty().addListener((obs, alt, sichtbar) -> zeigeQuelle(sichtbar));

        // ---------------------------------------------------------------- Statuszeile
        status.setMinWidth(0);
        status.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(status, Priority.ALWAYS);
        Symbole.beschrifte(vorherigeTreffer, Linie.CHEVRON_LEFT, "Vorherigen Trefferblock laden");
        Symbole.beschrifte(weitereTreffer, Linie.CHEVRON_RIGHT, "Nächsten Trefferblock laden");
        weitereTreffer.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
        vorherigeTreffer.setDisable(true);
        weitereTreffer.setDisable(true);
        vorherigeTreffer.setOnAction(e -> {
            if (angezeigteOcrSuche != null && !angezeigteOcrSuche.vorherige().isEmpty()) {
                sucheVolltext(angezeigteOcrSuche.zurueck(OcrSuche.TREFFER_PRO_SEITE), ocrSuchkontext);
            }
        });
        weitereTreffer.setOnAction(e -> {
            if (angezeigteOcrSuche != null) {
                sucheVolltext(angezeigteOcrSuche.weiter(OcrSuche.TREFFER_PRO_SEITE), ocrSuchkontext);
            }
        });
        Symbole.beschrifte(imHauptfenster, Linie.BOOK_OPEN, "Ausgewählten Treffer im Hauptfenster öffnen (Doppelklick)");
        imHauptfenster.setDisable(true);
        imHauptfenster.setOnAction(e -> oeffneAuswahl());
        ToolBar statuszeile = new ToolBar(status, vorherigeTreffer, weitereTreffer, quelleSchalter, imHauptfenster);
        statuszeile.getStyleClass().add("ord-recherche-status");
        HBox.setHgrow(status, Priority.ALWAYS);

        wurzel.getStyleClass().add("ord-recherche");
        wurzel.setTop(kopf);
        wurzel.setCenter(flaechen);
        wurzel.setBottom(statuszeile);

        statustexte.put(Register.TITEL, new String[] {"Noch keine Suche gestartet.", Meldungsstil.Art.NEUTRAL.name()});
        statustexte.put(Register.VOLLTEXT, new String[] {"Noch keine Suche gestartet.", Meldungsstil.Art.NEUTRAL.name()});
        Listenzustand.setze(titeltreffer, Listenzustand.keineAuswahl("Noch keine Suche gestartet."));
        Listenzustand.setze(ocrtreffer, Listenzustand.keineAuswahl("Noch keine Suche gestartet."));
        registertasten.get(Register.VOLLTEXT).setSelected(true);
        wechsleRegister(Register.VOLLTEXT);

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

    /** Zeigt den Arbeitsplatz im gewünschten Register; ein vorhandenes Fenster wird nur nach vorn geholt. */
    void zeige(Register ziel) {
        if (beendet) {
            return;
        }
        registertasten.get(ziel).setSelected(true);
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
            de.kluecki.db.UI.HilfeKontext.setze(fenster, () -> register == Register.TITEL ? de.kluecki.db.UI.Hilfeziel.H06 : de.kluecki.db.UI.Hilfeziel.H07); // ORD-R10.4.5b: aktives Register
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
        if (ausgewaehlt == null && aktiveTabelle().getSelectionModel().getSelectedItem() != null) {
            zeigeTreffer(aktiveTabelle().getSelectionModel().getSelectedItem());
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
        if (fenster != null) {
            fenster.setOnHiding(null);
            fenster.close();
            fenster.setScene(null);
            fenster = null;
        }
    }

    private void verwerfeLaeufe() {
        suchlauf.verwerfe();
        kontextlauf.verwerfe();
        vorschaulauf.verwerfe();
        if (laufendeOcrSuche != null) {
            laufendeOcrSuche.abbrechen();
            laufendeOcrSuche = null;
        }
        if (laeuft.get()) {
            laeuft.set(false);
            setzeTabellenzustand(register, Listenzustand.keineAuswahl("Suche abgebrochen."));
            setzeStatus(register, "Suche abgebrochen.", Meldungsstil.Art.WARNUNG);
        }
    }

    // ---------------------------------------------------------------- Register und Optionen

    private void wechsleRegister(Register ziel) {
        if (laeuft.get() && ziel != register) {
            brecheAb();
        }
        register = ziel;
        titeltreffer.setVisible(ziel == Register.TITEL);
        ocrtreffer.setVisible(ziel == Register.VOLLTEXT);
        optionen.getItems().setAll(ziel == Register.TITEL ? titeloptionen : ocroptionen);
        vorherigeTreffer.setVisible(ziel == Register.VOLLTEXT);
        vorherigeTreffer.setManaged(ziel == Register.VOLLTEXT);
        weitereTreffer.setVisible(ziel == Register.VOLLTEXT);
        weitereTreffer.setManaged(ziel == Register.VOLLTEXT);
        TableView<?> tabelle = ziel == Register.TITEL ? titeltreffer : ocrtreffer;
        ergebnisse.setAnzahl(tabelle.getItems().isEmpty() ? null : tabelle.getItems().size());
        String[] text = statustexte.get(ziel);
        if (text != null) {
            Meldungsstil.zeige(status, Meldungsstil.Art.valueOf(text[1]), text[0]);
        }
        Object auswahl = tabelle.getSelectionModel().getSelectedItem();
        if (auswahl == null) {
            leereAuswahl();
        } else {
            zeigeTreffer(auswahl);
        }
    }

    private void aktualisiereGebiete() {
        List<String> gebiete;
        try {
            gebiete = kontext.gebiete();
        } catch (RuntimeException fehler) {
            gebiete = List.of();
        }
        String gewaehlt = titelgebiet.getValue();
        titelgebiet.getItems().setAll(gebiete == null ? List.of() : gebiete);
        String aktuell = kontext.gebiet();
        titelgebiet.setValue(gewaehlt != null && titelgebiet.getItems().contains(gewaehlt) ? gewaehlt : aktuell);
    }

    private void aktualisiereJahrbereich() {
        boolean aktiv = OcrSuche.mitJahrbereich(ocrbereich.getValue());
        if (!aktiv) {
            gemerktVon = jahrVon.getText();
            gemerktBis = jahrBis.getText();
            jahrVon.clear();
            jahrBis.clear();
        } else if (jahrVon.isDisable()) {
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

    private void starteSuche() {
        String begriff = suchfeld.getText() == null ? "" : suchfeld.getText().trim();
        if (begriff.isBlank()) {
            return;
        }
        if (register == Register.TITEL) {
            sucheTitel(suchfeld.getText());
        } else {
            starteVolltextsuche(begriff);
        }
    }

    private void sucheTitel(String text) {
        if (titelgebiet.getItems().isEmpty()) {
            aktualisiereGebiete();
        }
        Titelbereich bereich = titelbereich.getValue();
        int bandId = kontext.bandId();
        String gebiet = bereich == Titelbereich.GEBIET ? titelgebiet.getValue() : kontext.gebiet();
        if (bereich == Titelbereich.BAND && bandId <= 0) {
            setzeStatus(Register.TITEL, "Bitte zuerst im Hauptfenster einen Band auswählen.", Meldungsstil.Art.WARNUNG);
            return;
        }
        if (bereich == Titelbereich.GEBIET && (gebiet == null || gebiet.isBlank())) {
            setzeStatus(Register.TITEL, "Bitte ein Gebiet wählen.", Meldungsstil.Art.WARNUNG);
            return;
        }
        String beschreibung = "„" + text.trim() + "“ | Bereich: " + bereich.text
                + (bereich == Titelbereich.GEBIET ? " (" + gebiet + ")" : "");
        beginneLauf(Register.TITEL, "Titelsuche läuft: " + beschreibung);
        suchlauf.lade(pruefe -> {
                    List<HeftEintrag> liste = new ArrayList<>(dienst.titel(text, bereich, gebiet, bandId));
                    pruefe.run();
                    liste.sort(TITELORDNUNG);
                    return liste;
                },
                liste -> {
                    beendeLauf();
                    titelbegriff = text.trim();
                    titeltreffer.getItems().setAll(liste);
                    Listenzustand.setze(titeltreffer, Listenzustand.leer("Keine Treffer für " + beschreibung + "."));
                    ergebnisseAnzeigen(Register.TITEL, liste.size());
                    setzeStatus(Register.TITEL, (liste.isEmpty() ? "Keine Treffer für " : liste.size() + " Treffer für ")
                            + beschreibung, Meldungsstil.Art.NEUTRAL);
                    if (!liste.isEmpty()) {
                        titeltreffer.getSelectionModel().selectFirst();
                        titeltreffer.scrollTo(0);
                    }
                },
                fehler -> {
                    beendeLauf();
                    // ORD-085: Fehler nie als leere Trefferliste
                    RuntimeException meldung = Lesefehler.alsAusnahme("Titelsuche", fehler);
                    boolean abgebrochen = meldung instanceof CancellationException;
                    String text2 = abgebrochen ? "Titelsuche abgebrochen." : "Titelsuche fehlgeschlagen: " + meldung.getMessage();
                    setzeTabellenzustand(Register.TITEL, abgebrochen ? Listenzustand.keineAuswahl(text2)
                            : Listenzustand.fehler(text2, () -> sucheTitel(text)));
                    setzeStatus(Register.TITEL, text2, abgebrochen ? Meldungsstil.Art.WARNUNG : Meldungsstil.Art.FEHLER);
                });
    }

    /** Bisherige Reihenfolge der Titelsuche: Band, Heft, Seite. */
    static final Comparator<HeftEintrag> TITELORDNUNG = Comparator
            .comparing((HeftEintrag e) -> Objects.requireNonNullElse(e.getBandJahrAnzeige(), ""))
            .thenComparing(e -> Objects.requireNonNullElse(e.getHeftNummerAnzeige(), ""))
            .thenComparingInt(HeftEintrag::getSeiteVon);

    private void starteVolltextsuche(String begriff) {
        String von = jahrVon.getText().trim();
        String bis = jahrBis.getText().trim();
        String bereich = ocrbereich.getValue();
        boolean jahre = OcrSuche.mitJahrbereich(bereich);
        if (jahre && ((!von.isEmpty() && von.length() != 4) || (!bis.isEmpty() && bis.length() != 4))) {
            setzeStatus(Register.VOLLTEXT, "Jahresangaben müssen leer oder vierstellig sein.", Meldungsstil.Art.WARNUNG);
            jahrVon.requestFocus();
            return;
        }
        Integer jv = !jahre || von.isEmpty() ? null : Integer.valueOf(von);
        Integer jb = !jahre || bis.isEmpty() ? null : Integer.valueOf(bis);
        if (jv != null && jb != null && jv > jb) {
            setzeStatus(Register.VOLLTEXT, "„Jahr von“ darf nicht größer als „Jahr bis“ sein.", Meldungsstil.Art.WARNUNG);
            jahrVon.requestFocus();
            return;
        }
        String art = suchart.getValue();
        if (OcrSuche.zuVieleSuchteile(begriff, art)) {
            setzeStatus(Register.VOLLTEXT, OcrSuche.GRENZHINWEIS, Meldungsstil.Art.WARNUNG);
            return;
        }
        if (OcrSuche.BAND.equals(bereich) && kontext.bandId() <= 0) {
            setzeStatus(Register.VOLLTEXT, "Bitte zuerst im Hauptfenster einen Band auswählen.", Meldungsstil.Art.WARNUNG);
            return;
        }
        if (OcrSuche.GEBIET.equals(bereich) && (kontext.gebiet() == null || kontext.gebiet().isBlank())) {
            setzeStatus(Register.VOLLTEXT, "Bitte zuerst im Hauptfenster ein Gebiet auswählen.", Meldungsstil.Art.WARNUNG);
            return;
        }
        var suchkontext = new OcrSuchkontext(kontext.bandId(), kontext.gebiet(), kontext.bandAnzeige());
        sucheVolltext(OcrSuche.Anfrage.erste(begriff, art, bereich, jv, jb), suchkontext);
    }

    private void sucheVolltext(OcrSuche.Anfrage anfrage, OcrSuchkontext suchkontext) {
        beginneLauf(Register.VOLLTEXT, "Suche läuft: " + anfrage.begriff());
        angezeigteOcrSuche = null;
        vorherigeTreffer.setDisable(true);
        weitereTreffer.setDisable(true);
        if (laufendeOcrSuche != null) {
            laufendeOcrSuche.abbrechen();   // wie bisher: eine neue Suche beendet die laufende SQL-Anweisung
        }
        var abbruch = new OcrSuchabbruch();
        laufendeOcrSuche = abbruch;
        suchlauf.lade(pruefe -> dienst.volltext(anfrage, suchkontext.bandId(), suchkontext.gebiet(),
                        suchkontext.bandAnzeige(), abbruch),
                block -> {
                    laufendeOcrSuche = null;
                    beendeLauf();
                    // ORD-REST-04 (ORD-008): Fortsetzung über gefilterte Treffer, nicht über SQL-Zeilen
                    ocrSuchkontext = suchkontext;
                    angezeigteOcrSuche = anfrage.mitErgebnis(block.naechstePosition());
                    ocrtreffer.getItems().setAll(block.treffer());
                    Listenzustand.setze(ocrtreffer, Listenzustand.leer(anfrage.status(0)));
                    ergebnisseAnzeigen(Register.VOLLTEXT, block.treffer().size());
                    vorherigeTreffer.setDisable(anfrage.vorherige().isEmpty());
                    weitereTreffer.setDisable(!block.weitere());
                    setzeStatus(Register.VOLLTEXT, anfrage.status(block.treffer().size()), Meldungsstil.Art.NEUTRAL);
                    if (!block.treffer().isEmpty()) {
                        ocrtreffer.getSelectionModel().selectFirst();
                        ocrtreffer.scrollTo(0);
                    }
                },
                fehler -> {
                    laufendeOcrSuche = null;
                    beendeLauf();
                    String text = "Suche fehlgeschlagen (kein Suchergebnis): " + anfrage.begriff()
                            + " – " + fehler.getMessage();
                    setzeTabellenzustand(Register.VOLLTEXT, Listenzustand.fehler(text, () -> sucheVolltext(anfrage, suchkontext)));
                    setzeStatus(Register.VOLLTEXT, text, Meldungsstil.Art.FEHLER);
                });
    }

    private void beginneLauf(Register ziel, String meldung) {
        laeuft.set(true);
        TableView<?> tabelle = ziel == Register.TITEL ? titeltreffer : ocrtreffer;
        tabelle.getItems().clear();
        ergebnisse.setAnzahl(null);
        Listenzustand.setze(tabelle, Listenzustand.laedt("Suche läuft …"));
        setzeStatus(ziel, meldung, Meldungsstil.Art.INFO);
        leereAuswahl();
    }

    private void beendeLauf() {
        laeuft.set(false);
    }

    private void brecheAb() {
        if (!laeuft.get()) {
            return;
        }
        suchlauf.verwerfe();
        if (laufendeOcrSuche != null) {
            laufendeOcrSuche.abbrechen();
            laufendeOcrSuche = null;
        }
        laeuft.set(false);
        setzeTabellenzustand(register, Listenzustand.keineAuswahl("Suche abgebrochen."));
        setzeStatus(register, "Suche abgebrochen.", Meldungsstil.Art.WARNUNG);
    }

    void neueSuche() {
        brecheAb();
        suchfeld.clear();
        TableView<?> tabelle = register == Register.TITEL ? titeltreffer : ocrtreffer;
        tabelle.getItems().clear();
        Listenzustand.setze(tabelle, Listenzustand.keineAuswahl("Noch keine Suche gestartet."));
        ergebnisse.setAnzahl(null);
        if (register == Register.VOLLTEXT) {
            angezeigteOcrSuche = null;
            vorherigeTreffer.setDisable(true);
            weitereTreffer.setDisable(true);
        }
        setzeStatus(register, "Noch keine Suche gestartet.", Meldungsstil.Art.NEUTRAL);
        leereAuswahl();
        suchfeld.requestFocus();
    }

    private void setzeTabellenzustand(Register ziel, Node platzhalter) {
        TableView<?> tabelle = ziel == Register.TITEL ? titeltreffer : ocrtreffer;
        tabelle.getItems().clear();
        Listenzustand.setze(tabelle, platzhalter);
        if (ziel == register) {
            ergebnisse.setAnzahl(null);
        }
    }

    private void ergebnisseAnzeigen(Register ziel, int anzahl) {
        if (ziel == register) {
            ergebnisse.setAnzahl(anzahl);
        }
    }

    private void setzeStatus(Register ziel, String text, Meldungsstil.Art art) {
        statustexte.put(ziel, new String[] {text, art.name()});
        if (ziel == register) {
            Meldungsstil.zeige(status, art, text);
        }
    }

    // ---------------------------------------------------------------- Treffer: Kontext und Originalquelle

    private void zeigeTreffer(Object treffer) {
        ausgewaehlt = treffer;
        imHauptfenster.setDisable(treffer == null);
        kontextlauf.verwerfe();
        vorschaulauf.verwerfe();
        if (treffer instanceof HeftEintrag eintrag) {
            zeigeTitelkontext(eintrag);
            ladeVorschau(treffer, eintrag.getGebietAnzeige(), eintrag.getBandID(),
                    bilder -> eintrag.getSeiteVon() - 1);
        } else if (treffer instanceof SeitenOCRSuchtreffer ocr) {
            ladeVolltextkontext(ocr);
            ladeVorschau(treffer, ocr.getGebiet(), ocr.getBandID(), bilder -> positionVon(bilder, ocr.getDateiname()));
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

    private void zeigeTitelkontext(HeftEintrag eintrag) {
        String titel = Objects.requireNonNullElse(eintrag.getTitel(), "");
        StringBuilder text = new StringBuilder(titel).append("\n");
        String suchbegriff = titelbegriff;
        List<Trefferpositionen.Fundstelle> stellen = new ArrayList<>(
                Trefferpositionen.ermittle(titel, suchbegriff, "enthält"));
        if (eintrag.getNro() != null && !eintrag.getNro().isBlank()) {
            text.append("\nNro: ");
            int start = text.length();
            text.append(eintrag.getNro());
            if (suchbegriff != null && eintrag.getNro().trim().equalsIgnoreCase(suchbegriff.trim())) {
                stellen.add(new Trefferpositionen.Fundstelle(start, eintrag.getNro().length()));
            }
        }
        if (eintrag.getDatum() != null) {
            text.append("\nDatum: ").append(eintrag.getDatum().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")));
        }
        text.append("\nSeiten: ").append(seiten(eintrag));
        if (eintrag.getBemerkung() != null && !eintrag.getBemerkung().isBlank()) {
            text.append("\nBemerkung: ").append(eintrag.getBemerkung());
        }
        trefferkontext.zeige(titelpfad(eintrag), "Hefteintrag (Titeltreffer)", text.toString(), stellen, false);
    }


    private void ladeVolltextkontext(SeitenOCRSuchtreffer treffer) {
        trefferkontext.laedt("OCR-Text wird geladen …");
        kontextlauf.lade(pruefe -> Objects.requireNonNull(dienst.ocrSeite(treffer.getBandID(), treffer.getDateiname()),
                        "Für diese Seite ist kein OCR-Text gespeichert."),
                seite -> {
                    if (ausgewaehlt != treffer) {
                        return;
                    }
                    boolean original = "Original-OCR".equals(treffer.getTrefferArt())
                            || seite.getOcrTextKorrigiert() == null || seite.getOcrTextKorrigiert().isBlank();
                    String text = original ? seite.getOcrText() : seite.getOcrTextKorrigiert();
                    trefferkontext.zeige(ocrpfad(treffer), original ? "Original-OCR" : "Korrigierte Fassung",
                            text, Trefferpositionen.ermittle(text, treffer.getSuchbegriff(), treffer.getSuchart()), true);
                },
                fehler -> {
                    if (ausgewaehlt == treffer) {
                        trefferkontext.fehler("Der OCR-Text konnte nicht geladen werden: "
                                + Lesefehler.alsAusnahme("OCR-Text", fehler).getMessage());
                    }
                });
    }

    private void ladeVorschau(Object treffer, String gebiet, int bandId, Function<List<File>, Integer> position) {
        List<File> bekannt = bildlisten.get(bandId);
        if (bekannt != null) {
            vorschau.zeige(bekannt, position.apply(bekannt));
            return;
        }
        vorschau.laedt("Bildordner wird ermittelt …");
        vorschaulauf.lade(pruefe -> List.copyOf(dienst.bilder(gebiet, bandId)),
                bilder -> {
                    bildlisten.put(bandId, bilder);
                    if (ausgewaehlt == treffer) {
                        vorschau.zeige(bilder, position.apply(bilder));
                    }
                },
                fehler -> {
                    if (ausgewaehlt == treffer) {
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
        Object treffer = aktiveTabelle().getSelectionModel().getSelectedItem();
        if (treffer == null) {
            return;
        }
        if (haupt != null) {
            Fensterregeln.aktiviereHauptfenster(haupt);
        }
        if (treffer instanceof HeftEintrag eintrag) {
            kontext.oeffneTitel(eintrag);
        } else if (treffer instanceof SeitenOCRSuchtreffer ocrTreffer) {
            kontext.oeffneVolltext(ocrTreffer, trefferkontext.aktuelleFundstelle());
        }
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

    // ---------------------------------------------------------------- Tabellen

    private void baueTiteltabelle() {
        titeltreffer.getColumns().setAll(List.of(
                spalte("Gebiet", 90, HeftEintrag::getGebietAnzeige),
                spalte("Band/Jahr", 90, HeftEintrag::getBandJahrAnzeige),
                spalte("Heft", 56, HeftEintrag::getHeftNummerAnzeige),
                spalte("Nro", 56, HeftEintrag::getNro),
                spalte("Seiten", 70, Recherchearbeitsplatz::seiten),
                mitTooltip(spalte("Titel", 260, HeftEintrag::getTitel))));
        richteTabelleEin(titeltreffer);
    }

    private void baueOcrtabelle() {
        ocrtreffer.getColumns().setAll(List.of(
                spalte("Gebiet", 90, SeitenOCRSuchtreffer::getGebiet),
                spalte("Band", 90, SeitenOCRSuchtreffer::getBandAnzeige),
                spalte("Seite", 56, SeitenOCRSuchtreffer::getLogischeSeite),
                spalte("Datei", 100, SeitenOCRSuchtreffer::getDateiname),
                spalte("Trefferart", 120, SeitenOCRSuchtreffer::getTrefferArt),
                mitTooltip(spalte("Textausschnitt", 300, SeitenOCRSuchtreffer::getTextAusschnitt))));
        richteTabelleEin(ocrtreffer);
    }

    private <T> void richteTabelleEin(TableView<T> tabelle) {
        tabelle.getStyleClass().add(Stilklassen.TABELLE);
        tabelle.setFixedCellSize(28);
        tabelle.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tabelle.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {
            if (tabelle != aktiveTabelle()) {
                return;   // Auswahländerungen im verdeckten Register wirken erst beim Wechsel
            }
            if (neu == null) {
                leereAuswahl();
            } else {
                zeigeTreffer(neu);
            }
        });
        tabelle.setRowFactory(tv -> {
            TableRow<T> zeile = new TableRow<>();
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

    private TableView<?> aktiveTabelle() {
        return register == Register.TITEL ? titeltreffer : ocrtreffer;
    }

    private static <T> TableColumn<T, String> spalte(String titel, double breite, Function<T, String> wert) {
        TableColumn<T, String> spalte = new TableColumn<>(titel);
        spalte.setCellValueFactory(daten -> new SimpleStringProperty(
                Objects.requireNonNullElse(wert.apply(daten.getValue()), "")));
        spalte.setPrefWidth(breite);
        spalte.setMinWidth(40);
        return spalte;
    }

    private static <T> TableColumn<T, String> mitTooltip(TableColumn<T, String> spalte) {
        spalte.setCellFactory(s -> new TableCell<>() {
            @Override
            protected void updateItem(String text, boolean leer) {
                super.updateItem(text, leer);
                setText(leer ? null : text);
                setTooltip(leer || text == null || text.isBlank() ? null : new Tooltip(text));
            }
        });
        return spalte;
    }

    private static String seiten(HeftEintrag eintrag) {
        Integer bis = eintrag.getSeiteBis();
        return bis == null || bis == eintrag.getSeiteVon()
                ? String.valueOf(eintrag.getSeiteVon()) : eintrag.getSeiteVon() + "–" + bis;
    }

    private static String titelpfad(HeftEintrag eintrag) {
        return String.join(" › ", teile(eintrag.getGebietAnzeige(), eintrag.getBandJahrAnzeige(),
                eintrag.getHeftNummerAnzeige() == null ? null : "Heft " + eintrag.getHeftNummerAnzeige(),
                "S. " + seiten(eintrag)));
    }

    private static String ocrpfad(SeitenOCRSuchtreffer treffer) {
        return String.join(" › ", teile(treffer.getGebiet(), treffer.getBandAnzeige(),
                treffer.getLogischeSeite() == null ? null : "Seite " + treffer.getLogischeSeite(),
                treffer.getDateiname()));
    }

    private static List<String> teile(String... werte) {
        List<String> teile = new ArrayList<>();
        for (String wert : werte) {
            if (wert != null && !wert.isBlank()) {
                teile.add(wert);
            }
        }
        return teile;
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

    private static Label hinweis(String text) {
        Label label = new Label(text);
        label.getStyleClass().add(Stilklassen.HINWEIS);
        return label;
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
        Label kontext = new Label("Recherchearbeitsplatz · Suchbereiche, Jahrbereich, Sucharten und Trefferanzeige",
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

    Button suchtaste() {
        return suchen;
    }

    Button imHauptfensterTaste() {
        return imHauptfenster;
    }

    Button abbruchtaste() {
        return abbrechen;
    }

    ProgressIndicator ladering() {
        return ladering;
    }

    ReadOnlyBooleanProperty laeuftProperty() {
        return laeuft.getReadOnlyProperty();
    }

    TableView<HeftEintrag> titeltreffer() {
        return titeltreffer;
    }

    TableView<SeitenOCRSuchtreffer> ocrtreffer() {
        return ocrtreffer;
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

    ComboBox<String> suchart() {
        return suchart;
    }

    ComboBox<String> ocrbereich() {
        return ocrbereich;
    }

    ComboBox<Titelbereich> titelbereich() {
        return titelbereich;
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

    void waehleRegister(Register ziel) {
        registertasten.get(ziel).setSelected(true);
    }

}
