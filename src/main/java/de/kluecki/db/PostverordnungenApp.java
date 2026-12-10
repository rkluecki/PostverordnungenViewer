/*
 * Hauptklasse der Anwendung Postverordnungen.
 *
 * Zweck:
 * - Startet die JavaFX-Anwendung
 * - baut Hauptfenster, Navigation und Dokumentansicht auf
 * - verbindet UI, Bildanzeige und fachliche Auswahl
 *
 * Aktueller Stand:
 * - Die UI arbeitet noch überwiegend mit der Altstruktur
 *   rund um Veroeffentlichung und VerordnungBetreff.
 * - Die neue Zielstruktur mit HeftEintrag ist fachlich und
 *   technisch bereits vorbereitet, aber noch nicht vollständig
 *   in die Oberfläche integriert.
 *
 * Fachliche Zielstruktur:
 * Heft -> HeftEintrag -> Inhaltseinheit
 *
 * Wichtige Hinweise:
 * - Diese Klasse enthält aktuell Alt- und Neulogik parallel.
 * - Deshalb keine vorschnellen Umbauten in einem Schritt.
 * - Änderungen nur klein, lokal und in lauffähigem Zustand.
 *
 * Später:
 * - UI schrittweise stärker auf Heft und HeftEintrag ausrichten
 * - Verantwortlichkeiten nach und nach aus dieser Klasse auslagern
 */

package de.kluecki.db;

import de.kluecki.AppResourcePaths;
import de.kluecki.db.UI.DocumentViewerWindow;
import de.kluecki.db.UI.HilfeDialog;
import de.kluecki.db.UI.HilfeEditorDialog;
import de.kluecki.db.UI.InhaltseinheitenWindow;
import de.kluecki.db.UI.OrdinataOcrKontrolleDialog;
import de.kluecki.db.UI.SchreibfehlerAnzeige;
import de.kluecki.db.UI.SpeicherAusgang;
import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.UI.gestaltung.Meldungsstil;
import de.kluecki.db.UI.gestaltung.Stilklassen;
import de.kluecki.db.model.*;
import de.kluecki.db.print.PrintPdfService;
import de.kluecki.db.repository.*;
import de.kluecki.ocr.OcrSucheDialog;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.stage.Modality;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.*;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.layout.GridPane;
import javafx.scene.control.DatePicker;
import de.kluecki.db.config.Config;
import java.util.function.Consumer;
import de.kluecki.ocr.OcrDownloadDialog;
import de.kluecki.ocr.OcrFreigabeAblauf;
import de.kluecki.ocr.OcrPruefungDialog;
import de.kluecki.db.model.SeitenOCRSuchtreffer;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import de.kluecki.db.core.AppInfo;
import de.kluecki.ordinata.security.Betriebsmodus;
import de.kluecki.ordinata.security.SchreibFehler;
import de.kluecki.ordinata.security.SchreibSperre;
import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibschutz;
import de.kluecki.ordinata.security.Schreibvorgang;
import de.kluecki.ordinata.security.SicherheitsAusnahme;
import de.kluecki.ordinata.security.SicherheitsKonfiguration;
import de.kluecki.ordinata.security.SicherheitsKontext;
import de.kluecki.ordinata.security.SicherheitsStart;
import javafx.util.Duration;
import javafx.stage.FileChooser;


public class PostverordnungenApp extends Application {

    // Navigation links
    private ComboBox<String> gebietListView;
    private ComboBox<BandNavigationEintrag> bandAuswahl;
    private HBox ansichtsschalter;
    private final QuellenAuswahl quellenAuswahl = new QuellenAuswahl();
    private final Leseauftraege gebietsOrdnerLader = new Leseauftraege(Platform::runLater, "Gebietsordner");
    private final Leseauftraege eintraegeLader = new Leseauftraege(Platform::runLater, "Hefteinträge");
    private final Leseauftraege inhalteLader = new Leseauftraege(Platform::runLater, "Inhaltseinheiten");
    private final List<Button> spruengeZurueck = new ArrayList<>();
    private final List<Button> spruengeWeiter = new ArrayList<>();
    private Label kontextpfad;
    private String angezeigteLogischeSeite;
    private Suchauswahl gesuchterTreffer;

    private record Suchauswahl(int heftId, int heftEintragId) {
    }
    private TableView<Heft> heftListView;

    // Dokumentanzeige / Bild
    private ImageView imageView;
    private ScrollPane imageScrollPane;
    private Image currentImage;

    // OCR-Anzeige zur aktuellen Seite
    private TextArea txtOcrText;
    private Label lblOcrInfo;
    private Label lblOcrTrefferInfo;

    private Button btnOcrTrefferZurueck;
    private Button btnOcrTrefferWeiter;

    private String aktuellerOcrSuchbegriff;
    private final List<Integer> aktuelleOcrTrefferPositionen = new ArrayList<>();
    private final List<Integer> aktuelleOcrTrefferLaengen = new ArrayList<>();
    private int aktuellerOcrTrefferIndex = -1;

    // Bildnavigation
    private final List<Path> aktuelleBildliste = new ArrayList<>();
    private int aktuellerBildIndex = -1;

    // Anzeigezustand Bild
    private double zoomFactor = 1.0;
    private boolean fitToWindow = true;
    private double rotationAngle = 0;

    // Buttons Bildnavigation
    private Button btnErsteSeite;
    private Button btnZurueck;
    private Button btnWeiter;
    private Button btnLetzteSeite;

    // Statusanzeige / UI-Labels
    private Label lblSeitenstand;
    private TextField txtSeiteDirekt;
    private Label lblBandTitel;
    private Label lblSeitenmarkierung;
    private Label lblAktuellerInhalt;
    private Label lblForschungsnotiz;
    private Label statusLabel;

    // Aktuelle fachliche Auswahl (Navigation)
    private String aktuellesGebiet;
    private String aktuellesBand;
    private BandNavigationEintrag aktuellerBandNavigationEintrag;
    private Integer markierteStartSeite = null;
    private Integer markierteEndeSeite = null;

    // Drucken
    private Button btnHeftDrucken;
    private Button btnHeftPdf;

    private Button btnHeftEintragDrucken;
    private Button btnHeftEintragPdf;

    private Button btnInhaltPrint;
    private Button btnInhaltPdf;

    private Button btnHeftAendern;
    private Button btnHeftLoeschen;
    private Button btnHeftEintragAendern;
    private Button btnInhaltseinheiten;

    // Tabellen / Detailansichten
    // Neue Zielstruktur
    private TableView<HeftEintrag> tblHeftEintraege; // neue Zielstruktur

    private TableView<InhaltTabellenEintrag> lstInhalteDetail;

    // Repository Zugriff (Datenbank)
    private HeftEintragRepository heftEintragRepository; // neue Struktur
    private HeftRepository heftRepository;
    private QuelleRepository quelleRepository;  // Basisstruktur
    private final SeitenMappingRepository seitenMappingRepository = new SeitenMappingRepository();
    private final SeitenOCRRepository seitenOCRRepository = new SeitenOCRRepository();
    private SeitenOCR aktuelleSeitenOCR;

    // Sonstiges
    private List<String> gebieteCache = null;
    private List<HeftEintrag> aktuelleHeftEintragListe = new ArrayList<>();
    private ComboBox<String> cmbTypFilter;
    /** ORD-DATA-01b.4: anwendungsweit hoechstens ein Grundmapping-Auftrag. */
    private final GrundmappingSteuerung grundmappingSteuerung = new GrundmappingSteuerung();

    private final Leseauftraege gebietsLader = new Leseauftraege(Platform::runLater, "Gebiets- und Bandauswahl");
    private final PauseTransition statusPause = new PauseTransition(Duration.seconds(3));
    private boolean navigationSynchron;

    private record BandVorschau(List<Heft> hefte, List<File> bilder, Image bild,
                                SeitenMappingRepository.MappingAnzeige mapping, SeitenOCR ocr,
                                String ocrMehrdeutig) {
    }



    private enum MappingStatus {
        NICHT_VORHANDEN,
        VOLLSTAENDIG,
        UNVOLLSTAENDIG
    }


    // ORD-R03: Die frueheren STYLE_*-Konstanten sind durch Style-Klassen in /css/ordinata.css
    // ersetzt (ord-statusleiste, ord-navigation, ord-navigation-titel, ord-dokumentbereich,
    // ord-dokumentkopf, ord-werkzeugleiste, ord-ocr-bereich; Menueleiste und Fensterhintergrund global).

    // ORD-R03: Fachliche Typfarben der HeftEintraege als Style-Klassen (Zellen werden wiederverwendet).
    private static final List<String> TYP_STILKLASSEN = List.of(
            "ord-typ-verordnung", "ord-typ-bekanntmachung", "ord-typ-dienstanweisung",
            "ord-typ-tarif", "ord-typ-kursaenderung");

    private static final List<String> MAPPING_ZEILENKLASSEN =
            List.of(Stilklassen.ZEILE_FEHLER, Stilklassen.ZEILE_AKTUELL);

    @Override
    public void start(Stage stage) {
        // ORD-R03: zentrales Stylesheet fuer alle Fenster und Dialoge (vor dem ersten Fenster)
        Gestaltung.installiere();
        installiereFehlerbehandlung();
        installiereLesefehlerAnzeige();

        // ORD-SEC-01: Gepruefter Start. Ohne gueltige Konfiguration, Zugangsdaten,
        // bestaetigtes Datenbankziel und passende Rechte startet Ordinata nicht.
        try {
            SicherheitsStart.starteStandard();
        } catch (SicherheitsAusnahme ex) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle(AppInfo.NAME + " – Start abgebrochen");
            alert.setHeaderText("Der Ordinata Security Core hat den Start verweigert (" + ex.art() + ").");
            alert.setContentText(ex.getMessage()
                    + "\n\nEs wurden keine Daten verändert. Ein Rückfall auf eine andere Verbindung findet nicht statt.");
            alert.getDialogPane().setMinWidth(560);
            alert.showAndWait();
            Platform.exit();
            return;
        }

        zeigeSplashUndStarteDanach(stage);
    }

    @Override
    public void stop() {
        statusPause.stop();
        gebietsLader.close();
        gebietsOrdnerLader.close();
        eintraegeLader.close();
        inhalteLader.close();
    }

    private void zeigeSplashUndStarteDanach(Stage hauptStage) {

        Stage splashStage = new Stage();

        Image splashImage = new Image(
                AppResourcePaths.getStartbildPngPath().toUri().toString()
        );

        ImageView splashView = new ImageView(splashImage);
        splashView.setPreserveRatio(true);
        splashView.setFitWidth(680);

        StackPane bildFlaeche = new StackPane(splashView);
        bildFlaeche.setAlignment(javafx.geometry.Pos.CENTER);
        bildFlaeche.getStyleClass().add("ord-startbild-flaeche");

        StackPane splashRoot = new StackPane(bildFlaeche);
        splashRoot.setAlignment(javafx.geometry.Pos.CENTER);
        splashRoot.setPadding(new Insets(10));
        splashRoot.getStyleClass().add("ord-startbild");

        Scene splashScene = new Scene(splashRoot, 700, 700);

        splashStage.setScene(splashScene);
        splashStage.initStyle(javafx.stage.StageStyle.UNDECORATED);
        splashStage.centerOnScreen();
        splashStage.show();

        PauseTransition pause = new PauseTransition(Duration.seconds(3));
        pause.setOnFinished(e -> {
            splashStage.close();
            starteHauptfenster(hauptStage);
        });
        pause.play();
    }

    private void starteHauptfenster(Stage stage) {

        // ORD-SEC-01a.3 (E4): Die Repositories halten keine Verbindung mehr; jede Methode oeffnet
        // eine gepruefte Verbindung und schliesst sie wieder. Die Erreichbarkeit der Datenbank hat
        // bereits SicherheitsStart mit einer vollstaendig geprueften Verbindung bestaetigt.
        heftEintragRepository = new HeftEintragRepository();
        heftRepository = new HeftRepository();

        quelleRepository = new QuelleRepository();

        BorderPane root = new BorderPane();

        MenuBar menue = createMenuBar();
        HBox statusleiste = createStatusBar();
        root.setBottom(statusleiste);

        gebietListView = new ComboBox<>();



        heftListView = Quellenexplorer.tabelle(
                Quellenexplorer.spalte("Heft", 145, heft -> "Heft " + heft.getHeftNummer()),
                Quellenexplorer.spalte("Seiten", 75, heft -> seitenbereich(heft.getSeiteVon(), heft.getSeiteBis())));

        VBox imageToolbar = createImageToolbar();
        HBox bildNavigation = createImageNavigationBar();

        lblBandTitel = new Label("Kein Band gewählt");

        lblSeitenmarkierung = new Label("Keine Seitenmarkierung");
        lblSeitenmarkierung.getStyleClass().add("ord-kontextangabe");

        lblAktuellerInhalt = new Label("Kein Inhaltseintrag auf dieser Seite");
        lblAktuellerInhalt.getStyleClass().add("ord-kontextangabe");

        lblForschungsnotiz = new Label("");
        lblForschungsnotiz.getStyleClass().add("ord-kontextangabe");

        tblHeftEintraege = createHeftEintraegeTable();


        lstInhalteDetail = Quellenexplorer.tabelle(
                Quellenexplorer.spalte("Nr.", 52, InhaltTabellenEintrag::getNrAnzeige),
                Quellenexplorer.spalte("Titel", 180, InhaltTabellenEintrag::getTitel),
                Quellenexplorer.spalte("Seiten", 70, InhaltTabellenEintrag::getSeite));

        lstInhalteDetail.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {
            Integer id = neu == null ? null : neu.getInhaltseinheitId();
            if (!quellenAuswahl.waehle(QuellenAuswahl.Ebene.INHALT, id, QuellenAuswahl.Ursprung.EXPLORER)) {
                return;
            }
            if (neu != null && neu.getSeiteVon() != null) springeZuSeite(neu.getSeiteVon());
            aktualisiereKontextpfad();
            setzeNavigationsgrenzen();
            updateOutputButtons();
        });

        currentImage = new Image(getClass().getResourceAsStream("/images/Ordinata_splash.png"));
        imageScrollPane = createImageViewer();

        BorderPane documentPane = createDocumentPane(imageToolbar, bildNavigation);

        ToggleButton explorerSchalter = new ToggleButton("Quellenexplorer");
        explorerSchalter.getStyleClass().add(Stilklassen.PRIMAER);
        Quellenexplorer explorer = createNavigationPane(() -> explorerSchalter.setSelected(false));
        SplitPane arbeitsbereich = Quellenexplorer.angedockt(documentPane, explorer, explorerSchalter);
        root.setTop(new VBox(menue, createQuellenkopf(explorerSchalter)));
        root.setCenter(arbeitsbereich);

        configureSelectionListeners();
        ladeGebietsauswahl();
        configureKeyboardNavigation(root);

        updateImageView();
        updateNavigationState();
        updateOutputButtons();

        Scene scene = new Scene(root);

        scene.getAccelerators().put(
                new KeyCodeCombination(KeyCode.F, KeyCombination.CONTROL_DOWN),
                this::oeffneOcrSucheDialog
        );

        stage.setMinWidth(740);
        stage.setMinHeight(440);
        stage.setMaximized(true);
        stage.setTitle(ModusHinweis.fenstertitel(SicherheitsKontext.aktuell().modus(),
                AppInfo.TITEL_MIT_VERSION, SicherheitsKontext.aktuell().modusAnzeige()));

        stage.getIcons().add(
                new Image(AppResourcePaths.getIconPngPath().toUri().toString())
        );

        stage.setScene(scene);

        // ORD-SEC-02b (ORD-032): kein Beenden waehrend laufender Schreibarbeiten oder PDF-Exporte.
        // Bereits gespeicherte OCR-Seiten bleiben erhalten; eine offene Transaktion wuerde beim
        // Abbruch verworfen und im Journal als offener Vorgang (Schreibsperre) sichtbar.
        stage.setOnCloseRequest(ereignis -> {
            List<String> laufend = new ArrayList<>(Schreibvorgang.laufendeArbeiten());
            if (de.kluecki.db.print.PrintPdfService.exportLaeuft()) {
                laufend.add("PDF-Export");
            }
            if (de.kluecki.db.print.Druckablauf.laeuft()) {
                laufend.add("Druck");
            }
            if (!laufend.isEmpty()) {
                ereignis.consume();
                Alert hinweis = new Alert(Alert.AlertType.WARNING);
                hinweis.initOwner(stage);
                hinweis.setTitle(AppInfo.NAME);
                hinweis.setHeaderText("Ordinata kann noch nicht beendet werden");
                hinweis.setContentText("Folgende Arbeiten laufen noch:\n- " + String.join("\n- ", laufend)
                        + "\n\nBitte deren Abschluss abwarten und danach erneut beenden.");
                hinweis.show();
            }
        });

        stage.show();
        WindowsTitelleiste.installiere(stage, statusleiste, statusLabel);

        List<String> sicherheitsWarnungen = SicherheitsKontext.aktuell().warnungen();
        if (!sicherheitsWarnungen.isEmpty()) {
            Alert warnung = new Alert(Alert.AlertType.WARNING);
            warnung.initOwner(stage);
            warnung.setTitle("Ordinata Security Core");
            warnung.setHeaderText("Hinweise aus der Startprüfung");
            warnung.setContentText(String.join("\n\n", sicherheitsWarnungen));
            warnung.show();
        }
    }

    private MenuBar createMenuBar() {
        MenuBar menuBar = new MenuBar();
        // ORD-R03: Gestaltung der Menueleiste global ueber .menu-bar in ordinata.css

        Menu menuDatei = new Menu("Datei");
        Menu menuBearbeiten = new Menu("Bearbeiten");
        Menu menuAnsicht = new Menu("Ansicht");
        Menu menuStammdaten = new Menu("Stammdaten");
        Menu menuSuche = new Menu("Suche");
        Menu menuOcr = new Menu("OCR");

        // ORD-REST-05a (Nutzerentscheidung 10.12.2026): interne Backupfunktion entfernt, gesperrter
        // Einstellungsdialog ausgeblendet; eine reine Konfigurationsanzeige ist fuer das Redesign vorgemerkt.

        MenuItem mnuHeftEintraegeSuchen = new MenuItem("HeftEinträge suchen...");

        mnuHeftEintraegeSuchen.setOnAction(e -> {

            String gewaehltesGebiet = gebietListView.getSelectionModel().getSelectedItem();

            if (gewaehltesGebiet == null || gewaehltesGebiet.isBlank()) {
                showAlert("Hinweis", "Bitte zuerst ein Gebiet auswählen.");
                return;
            }

            int bandId = 0;

            if (aktuellesBand != null && !aktuellesBand.isBlank()) {
                bandId = ermittleBandId(gewaehltesGebiet, aktuellesBand);

                if (bandId <= 0) {
                    showAlert("Fehler", "BandID konnte nicht ermittelt werden.");
                    return;
                }
            }

            Stage ownerStage = (Stage) menuBar.getScene().getWindow();

            de.kluecki.db.UI.HeftEintragSucheDialog.show(
                    ownerStage,
                    bandId,
                    gewaehltesGebiet,
                    aktuellesBand,
                    loadGebiete(),
                    heftEintrag -> {
                        if (heftEintrag != null) {
                            waehleKontextUndTrefferAus(heftEintrag);
                        }
                    }
            );
        });

        menuSuche.getItems().add(mnuHeftEintraegeSuchen);

        MenuItem mnuOcrTextSuchen = new MenuItem("OCR-Text suchen...");
        mnuOcrTextSuchen.setOnAction(e -> oeffneOcrSucheDialog());

        mnuOcrTextSuchen.setAccelerator(
                new KeyCodeCombination(KeyCode.F, KeyCombination.CONTROL_DOWN)
        );

        menuSuche.getItems().add(mnuOcrTextSuchen);

        MenuItem miOcrImport =
                new MenuItem("OCR aus Archiv herunterladen/importieren...");

        miOcrImport.setOnAction(e -> oeffneOcrDownloadDialog());

        MenuItem miOcrPruefen =
                new MenuItem("OCR-Import prüfen...");

        miOcrPruefen.setOnAction(e -> oeffneOcrPruefungDialog());

        MenuItem miOcrKontrollliste =
                new MenuItem("OCR-Kontrollliste...");

        miOcrKontrollliste.setOnAction(e -> {

            Stage ownerStage =
                    (Stage) menuBar.getScene().getWindow();

            OrdinataOcrKontrolleDialog.show(
                    ownerStage,
                    this::oeffneBandAusOcrKontrollliste
            );
        });

        menuOcr.getItems().addAll(
                miOcrImport,
                new SeparatorMenuItem(),
                miOcrPruefen,
                new SeparatorMenuItem(),
                miOcrKontrollliste
        );

        Menu menuHilfe = new Menu("Hilfe");

        MenuItem miKurzhilfe = new MenuItem("Kurzhilfe");
        miKurzhilfe.setOnAction(e -> {
            Stage stage = (Stage) menuBar.getScene().getWindow();
            HilfeDialog.show(stage);
        });

        MenuItem miHilfeBearbeiten = new MenuItem("Hilfe bearbeiten");
        miHilfeBearbeiten.setOnAction(e -> {
            if (!schreibenErlaubt(Schreibeinstieg.HILFE_BEARBEITEN)) {
                return;
            }
            Stage stage = (Stage) menuBar.getScene().getWindow();
            HilfeEditorDialog.show(stage);
        });

        MenuItem miUeber = new MenuItem("Über Ordinata");
        miUeber.setOnAction(e -> zeigeUeberDialog());

        menuHilfe.getItems().addAll(
                miKurzhilfe,
                miHilfeBearbeiten,
                new SeparatorMenuItem(),
                miUeber
        );

        MenuItem miBandJahrAnlegen = new MenuItem("Band/Jahr anlegen");
        miBandJahrAnlegen.setOnAction(e -> oeffneBandJahrDialog());

        MenuItem miBandJahrLoeschen = new MenuItem("Band/Jahr löschen");
        miBandJahrLoeschen.setOnAction(e -> oeffneBandJahrLoeschenDialog());

        MenuItem mnuGebiet = new MenuItem("Gebiet anlegen");
        mnuGebiet.setOnAction(e -> oeffneGebietDialog());

        MenuItem miGebietLoeschen = new MenuItem("Gebiet löschen");
        miGebietLoeschen.setOnAction(e -> oeffneGebietLoeschenDialog());

        MenuItem miSeitenmappingBearbeiten = new MenuItem("Seitenmapping bearbeiten");
        miSeitenmappingBearbeiten.setOnAction(e -> oeffneSeitenmappingDialog());

        miSeitenmappingBearbeiten.setAccelerator(
                new KeyCodeCombination(KeyCode.M, KeyCombination.CONTROL_DOWN)
        );

        menuStammdaten.getItems().add(miBandJahrAnlegen);
        menuStammdaten.getItems().add(miBandJahrLoeschen);
        menuStammdaten.getItems().add(mnuGebiet);
        // ORD-REST-05a: "Gebiet umbenennen" fuer 1.0 ausgeblendet (Sperre GEBIET_UMBENENNEN bleibt bestehen)
        menuStammdaten.getItems().add(miGebietLoeschen);
        menuStammdaten.getItems().add(new SeparatorMenuItem());
        menuStammdaten.getItems().add(miSeitenmappingBearbeiten);

        // ORD-SEC-01: Schreibende Menüpunkte im aktuellen Betriebsmodus sperren.
        sperreMenue(miOcrImport, Schreibeinstieg.OCR_IMPORT);
        sperreMenue(miHilfeBearbeiten, Schreibeinstieg.HILFE_BEARBEITEN);
        sperreMenue(miBandJahrAnlegen, Schreibeinstieg.BAND_ANLEGEN);
        sperreMenue(miBandJahrLoeschen, Schreibeinstieg.BAND_LOESCHEN);
        sperreMenue(mnuGebiet, Schreibeinstieg.GEBIET_ANLEGEN);
        sperreMenue(miGebietLoeschen, Schreibeinstieg.GEBIET_LOESCHEN);
        sperreMenue(miSeitenmappingBearbeiten, Schreibeinstieg.SEITENMAPPING_BEARBEITEN);

        MenuItem miSicherheitsstatus = new MenuItem("Sicherheitsstatus...");
        miSicherheitsstatus.setOnAction(e -> zeigeSicherheitsstatus());
        menuDatei.getItems().add(miSicherheitsstatus);

        menuBar.getMenus().addAll(
                menuDatei,
                menuStammdaten,
                menuSuche,
                menuOcr,
                menuHilfe);
        return menuBar;
    }

    private void oeffneBandAusOcrKontrollliste(
            OrdinataOcrKontrolle eintrag) {

        if (eintrag == null) {
            return;
        }

        Integer quelleId = eintrag.getQuelleID();

        if (quelleId == null || quelleId <= 0) {
            showAlert(
                    "OCR-Kontrollliste",
                    "Für diesen Kontrolllisteneintrag ist noch kein Ordinata-Band angelegt."
            );
            return;
        }

        String gebiet = eintrag.getGebietBezeichnung();

        if (gebiet == null || gebiet.isBlank()) {
            showAlert(
                    "OCR-Kontrollliste",
                    "Für diesen Kontrolllisteneintrag ist kein Gebiet angegeben."
            );
            return;
        }

        boolean bandGeoeffnet =
                waehleGebietUndBandAus(
                        gebiet,
                        quelleId
                );

        if (!bandGeoeffnet) {
            return;
        }

        Platform.runLater(() -> {

            if (aktuelleBildliste.isEmpty()) {
                showAlert(
                        "OCR-Kontrollliste",
                        "Für den ausgewählten Band wurden keine Bildseiten gefunden."
                );
                return;
            }

            wechsleAufBandEbeneFuerFreieNavigation();

            aktuellerBildIndex = 0;
            ladeAktuellesBild();

            zeigeStatusKurz(
                    "Band aus OCR-Kontrollliste geöffnet: "
                            + gebiet
                            + " – "
                            + eintrag.getBandJahrAnzeige()
                            + " / Seite 1"
            );
        });
    }

    private void oeffneOcrSucheDialog() {

        if (aktuellesGebiet == null || aktuellesGebiet.isBlank()
                || aktuellesBand == null || aktuellesBand.isBlank()) {

            showAlert("OCR-Suche", "Bitte zuerst ein Gebiet und ein Band auswählen.");
            return;
        }

        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            showAlert("OCR-Suche", "BandID konnte nicht ermittelt werden.");
            return;
        }

        Stage ownerStage = null;

        if (gebietListView != null && gebietListView.getScene() != null) {
            ownerStage = (Stage) gebietListView.getScene().getWindow();
        }

        String bandAnzeige = aktuellesGebiet + " – " + aktuellesBand;

        Integer aktuellesJahr = null;

        if (aktuellerBandNavigationEintrag != null) {
            aktuellesJahr = aktuellerBandNavigationEintrag.getJahr();
        }

        OcrSucheDialog.show(
                ownerStage,
                bandId,
                aktuellesGebiet,
                bandAnzeige,
                aktuellesJahr,
                treffer -> springeZuOcrSuchtreffer(treffer)
        );
    }

    private void springeZuOcrSuchtreffer(SeitenOCRSuchtreffer treffer) {

        if (treffer == null) {
            return;
        }

        String dateiname = treffer.getDateiname();

        if (dateiname == null || dateiname.isBlank()) {
            showAlert("OCR-Suche", "Der Suchtreffer enthält keinen Dateinamen.");
            return;
        }

        int aktuellerBandId = 0;

        if (aktuellesGebiet != null && !aktuellesGebiet.isBlank()
                && aktuellesBand != null && !aktuellesBand.isBlank()) {
            aktuellerBandId = ermittleBandId(aktuellesGebiet, aktuellesBand);
        }

        if (treffer.getBandID() > 0 && treffer.getBandID() != aktuellerBandId) {

            String zielGebiet = treffer.getGebiet();
            String zielBand = treffer.getBandAnzeige();

            if (zielGebiet == null || zielGebiet.isBlank()
                    || zielBand == null || zielBand.isBlank()) {

                showAlert(
                        "OCR-Suche",
                        "Der Treffer liegt in einem anderen Band, aber Gebiet oder Bandangabe fehlen."
                );
                return;
            }

            boolean gewechselt =
                    waehleGebietUndBandAus(
                            zielGebiet,
                            treffer.getBandID()
                    );

            if (!gewechselt) {
                return;
            }

            Platform.runLater(() -> springeZuOcrSuchtreffer(treffer));
            return;
        }

        Path bildPfad = findeBildPfadInAktuellerListe(dateiname);

        if (bildPfad == null) {
            showAlert(
                    "OCR-Suche",
                    "Die Bilddatei zum OCR-Treffer wurde in der aktuellen Bildliste nicht gefunden:\n"
                            + dateiname
            );
            return;
        }

        int index = aktuelleBildliste.indexOf(bildPfad);

        if (index < 0) {
            showAlert(
                    "OCR-Suche",
                    "Die Bilddatei wurde gefunden, konnte aber nicht in der Bildliste positioniert werden:\n"
                            + dateiname
            );
            return;
        }

        wechsleAufBandEbeneFuerFreieNavigation();

        aktuellerBildIndex = index;
        ladeAktuellesBild();

        Platform.runLater(() ->
                markiereSuchbegriffImOcrText(treffer.getSuchbegriff(), treffer.getSuchart())
        );

        zeigeStatusKurz(
                "OCR-Treffer geöffnet: "
                        + dateiname
                        + " / logische Seite "
                        + treffer.getLogischeSeite()
        );
    }

    private void markiereSuchbegriffImOcrText(String suchbegriff, String suchart) {

        aktuelleOcrTrefferPositionen.clear();
        aktuelleOcrTrefferLaengen.clear();
        aktuellerOcrTrefferIndex = -1;
        aktuellerOcrSuchbegriff = suchbegriff;

        if (btnOcrTrefferZurueck != null) {
            btnOcrTrefferZurueck.setDisable(true);
        }

        if (btnOcrTrefferWeiter != null) {
            btnOcrTrefferWeiter.setDisable(true);
        }

        if (txtOcrText == null || txtOcrText.getText() == null) {
            return;
        }

        if (suchbegriff == null || suchbegriff.isBlank()) {
            return;
        }

        String text = txtOcrText.getText();

        if (text.isBlank()) {
            return;
        }

        ermittleOcrTrefferPositionen(text, suchbegriff, suchart);

        if (aktuelleOcrTrefferPositionen.isEmpty()) {
            String meldung = "Suchbegriff wurde im angezeigten OCR-Text nicht gefunden: " + suchbegriff;

            if (lblOcrTrefferInfo != null) {
                lblOcrTrefferInfo.setText(meldung);
            }

            zeigeStatusKurz(meldung);
            return;
        }

        aktuellerOcrTrefferIndex = 0;
        markiereAktuellenOcrTreffer();
    }

    private void ermittleOcrTrefferPositionen(String text, String suchbegriff, String suchart) {

        aktuelleOcrTrefferPositionen.clear();

        if (text == null || text.isBlank()) {
            return;
        }

        if (suchbegriff == null || suchbegriff.isBlank()) {
            return;
        }

        if ("enthält alle Wörter".equals(suchart)) {
            ermittleOcrTrefferPositionenAlleWoerter(text, suchbegriff);
            return;
        }

        if ("exakt".equals(suchart)) {
            ermittleExakteOcrTrefferPositionen(text, suchbegriff);
            return;
        }

        if ("beginnt mit".equals(suchart)) {
            ermittleOcrTrefferPositionenWortBeginntMit(text, suchbegriff);
            return;
        }

        if ("endet mit".equals(suchart)) {
            ermittleOcrTrefferPositionenWortEndetMit(text, suchbegriff);
            return;
        }

        if ("Wildcard".equals(suchart)) {
            ermittleOcrTrefferPositionenWildcard(text, suchbegriff);
            return;
        }

        String textKlein = text.toLowerCase();
        String suchbegriffKlein = suchbegriff.toLowerCase();

        int position = 0;

        while (true) {
            position = textKlein.indexOf(suchbegriffKlein, position);

            if (position < 0) {
                break;
            }

            aktuelleOcrTrefferPositionen.add(position);
            aktuelleOcrTrefferLaengen.add(suchbegriff.length());

            position += suchbegriffKlein.length();
        }
    }

    private void ermittleOcrTrefferPositionenAlleWoerter(
            String text,
            String suchbegriffe
    ) {

        if (text == null || text.isBlank()) {
            return;
        }

        if (suchbegriffe == null || suchbegriffe.isBlank()) {
            return;
        }

        String textKlein = text.toLowerCase();

        Set<String> woerter = new LinkedHashSet<>(
                Arrays.asList(
                        suchbegriffe
                                .trim()
                                .toLowerCase()
                                .split("\\s+")
                )
        );

        List<int[]> fundstellen = new ArrayList<>();

        for (String wort : woerter) {

            int position = 0;

            while (true) {

                position = textKlein.indexOf(wort, position);

                if (position < 0) {
                    break;
                }

                fundstellen.add(
                        new int[] {
                                position,
                                wort.length()
                        }
                );

                position += wort.length();
            }
        }

        fundstellen.sort(
                Comparator.comparingInt(fundstelle -> fundstelle[0])
        );

        for (int[] fundstelle : fundstellen) {
            aktuelleOcrTrefferPositionen.add(fundstelle[0]);
            aktuelleOcrTrefferLaengen.add(fundstelle[1]);
        }
    }

    private void ermittleOcrTrefferPositionenWortBeginntMit(String text, String suchbegriff) {

        String regex = "(?<![\\p{L}\\p{N}])"
                + java.util.regex.Pattern.quote(suchbegriff);

        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                regex,
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE
        );

        java.util.regex.Matcher matcher = pattern.matcher(text);

        while (matcher.find()) {
            aktuelleOcrTrefferPositionen.add(matcher.start());
            aktuelleOcrTrefferLaengen.add(matcher.end() - matcher.start());
        }
    }

    private void ermittleOcrTrefferPositionenWortEndetMit(String text, String suchbegriff) {

        String regex = java.util.regex.Pattern.quote(suchbegriff)
                + "(?![\\p{L}\\p{N}])";

        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                regex,
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE
        );

        java.util.regex.Matcher matcher = pattern.matcher(text);

        while (matcher.find()) {
            aktuelleOcrTrefferPositionen.add(matcher.start());
            aktuelleOcrTrefferLaengen.add(matcher.end() - matcher.start());
        }
    }

    private void ermittleExakteOcrTrefferPositionen(String text, String suchbegriff) {

        String regex = "(?<![\\p{L}\\p{N}])"
                + java.util.regex.Pattern.quote(suchbegriff)
                + "(?![\\p{L}\\p{N}])";

        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                regex,
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE
        );

        java.util.regex.Matcher matcher = pattern.matcher(text);

        while (matcher.find()) {
            aktuelleOcrTrefferPositionen.add(matcher.start());
            aktuelleOcrTrefferLaengen.add(matcher.end() - matcher.start());
        }
    }

    private void ermittleOcrTrefferPositionenWildcard(String text, String wildcardMuster) {

        if (text == null || text.isBlank()) {
            return;
        }

        if (wildcardMuster == null || wildcardMuster.isBlank()) {
            return;
        }

        String regex = sqlLikeMusterZuRegexFuerTreffer(wildcardMuster);

        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                regex,
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE
        );

        java.util.regex.Matcher matcher = pattern.matcher(text);

        while (matcher.find()) {
            if (matcher.start() == matcher.end()) {
                continue;
            }

            aktuelleOcrTrefferPositionen.add(matcher.start());
            aktuelleOcrTrefferLaengen.add(matcher.end() - matcher.start());
        }
    }

    private String sqlLikeMusterZuRegexFuerTreffer(String muster) {

        StringBuilder regex = new StringBuilder();

        for (int i = 0; i < muster.length(); i++) {
            char zeichen = muster.charAt(i);

            if (zeichen == '%') {
                regex.append("[\\p{L}\\p{N}]*");
            } else if (zeichen == '_') {
                regex.append("[\\p{L}\\p{N}]");
            } else {
                regex.append(java.util.regex.Pattern.quote(String.valueOf(zeichen)));
            }
        }

        return regex.toString();
    }

    private void markiereAktuellenOcrTreffer() {

        if (txtOcrText == null || aktuellerOcrSuchbegriff == null) {
            return;
        }

        if (aktuelleOcrTrefferPositionen.isEmpty()) {
            return;
        }

        if (aktuellerOcrTrefferIndex < 0
                || aktuellerOcrTrefferIndex >= aktuelleOcrTrefferPositionen.size()) {
            return;
        }

        int position = aktuelleOcrTrefferPositionen.get(aktuellerOcrTrefferIndex);

        int laenge = aktuellerOcrSuchbegriff.length();

        if (aktuellerOcrTrefferIndex >= 0
                && aktuellerOcrTrefferIndex < aktuelleOcrTrefferLaengen.size()) {
            laenge = aktuelleOcrTrefferLaengen.get(aktuellerOcrTrefferIndex);
        }

        int ende = position + laenge;
        txtOcrText.requestFocus();
        txtOcrText.selectRange(position, ende);

        aktualisiereOcrTrefferAnzeige();
    }

    private void markiereNaechstenOcrTreffer() {

        if (aktuelleOcrTrefferPositionen.isEmpty()) {
            return;
        }

        aktuellerOcrTrefferIndex++;

        if (aktuellerOcrTrefferIndex >= aktuelleOcrTrefferPositionen.size()) {
            aktuellerOcrTrefferIndex = 0;
        }

        markiereAktuellenOcrTreffer();
    }

    private void markiereVorherigenOcrTreffer() {

        if (aktuelleOcrTrefferPositionen.isEmpty()) {
            return;
        }

        aktuellerOcrTrefferIndex--;

        if (aktuellerOcrTrefferIndex < 0) {
            aktuellerOcrTrefferIndex = aktuelleOcrTrefferPositionen.size() - 1;
        }

        markiereAktuellenOcrTreffer();
    }

    private void aktualisiereOcrTrefferAnzeige() {

        int anzahl = aktuelleOcrTrefferPositionen.size();

        boolean mehrereTreffer = anzahl > 1;

        if (btnOcrTrefferZurueck != null) {
            btnOcrTrefferZurueck.setDisable(!mehrereTreffer);
        }

        if (btnOcrTrefferWeiter != null) {
            btnOcrTrefferWeiter.setDisable(!mehrereTreffer);
        }

        String meldung;

        if (anzahl == 1) {
            meldung = "Suchbegriff markiert: "
                    + aktuellerOcrSuchbegriff
                    + " / 1 Treffer auf dieser Seite";
        } else {
            meldung = "Suchbegriff markiert: "
                    + aktuellerOcrSuchbegriff
                    + " / Treffer "
                    + (aktuellerOcrTrefferIndex + 1)
                    + " von "
                    + anzahl
                    + " auf dieser Seite";
        }

        if (lblOcrTrefferInfo != null) {
            lblOcrTrefferInfo.setText(meldung);
        }

        zeigeStatusKurz(meldung);
    }

    private int zaehleSuchbegriffImText(String text, String suchbegriff) {

        if (text == null || text.isBlank()) {
            return 0;
        }

        if (suchbegriff == null || suchbegriff.isBlank()) {
            return 0;
        }

        String textKlein = text.toLowerCase();
        String suchbegriffKlein = suchbegriff.toLowerCase();

        int anzahl = 0;
        int position = 0;

        while (true) {
            position = textKlein.indexOf(suchbegriffKlein, position);

            if (position < 0) {
                break;
            }

            anzahl++;
            position += suchbegriffKlein.length();
        }

        return anzahl;
    }

    /**
     * ORD-DATA-01b.11: gemeinsame Freigabepruefung aller Einstiege fuer OCR-Import, OCR-Download und OCR-Pruefung
     * (Menue, TXT-Import, Aktionen in den OCR-Dialogen): gesperrt, solange ein Grundmapping-Auftrag belegt ist.
     */
    private boolean ocrEinstiegFreigegeben(String titel) {
        if (grundmappingSteuerung.laeuft()) {
            showAlert(titel, "Das Grundmapping läuft noch.\n\nBitte warten, bis das Seitenmapping abgeschlossen ist.");
            return false;
        }
        return true;
    }

    /** ORD-DATA-01b.13: vorbereiteter TXT-Import (Ersetzen nur nach bestaetigter Rueckfrage). */
    private record OcrTxtImport(SeitenOCR ocr, boolean ersetzen) {
    }

    /**
     * ORD-DATA-01b.13: Vorbereitung des TXT-Imports mit allen Unterbrechungen (Dateiauswahl, Rueckfrage zur
     * Originalersetzung). Schreibt nichts; leer bei Abbruch oder Fehlermeldung.
     */
    private Optional<OcrTxtImport> bereiteOcrTxtImportVor(Stage ownerStage) {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("OCR-TXT-Datei auswählen");

        File ocrOrdner = new File(Config.getOcrPath());

        if (ocrOrdner.exists() && ocrOrdner.isDirectory()) {
            fileChooser.setInitialDirectory(ocrOrdner);
        }

        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Textdateien (*.txt)", "*.txt"));

        File ausgewaehlteDatei = fileChooser.showOpenDialog(ownerStage);

        if (ausgewaehlteDatei == null) {
            return Optional.empty();
        }

        String ocrText;
        try {
            ocrText = java.nio.file.Files.readString(
                    ausgewaehlteDatei.toPath(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            ex.printStackTrace();
            showAlert("OCR-Import", "Die TXT-Datei konnte nicht gelesen werden.\n\n" + ex.getMessage());
            return Optional.empty();
        }

        if (ocrText.isBlank()) {
            showAlert("OCR-Import", "Die ausgewählte TXT-Datei enthält keinen Text.");
            return Optional.empty();
        }

        String dateiname = getAktuellerDateinameAusListe();

        if (dateiname == null || dateiname.isBlank()) {
            showAlert("OCR-Import", "Es ist keine Bildseite ausgewählt.");
            return Optional.empty();
        }

        if (aktuellesGebiet == null || aktuellesGebiet.isBlank()
                || aktuellesBand == null || aktuellesBand.isBlank()) {
            showAlert("OCR-Import", "Bitte zuerst ein Gebiet und ein Band auswählen.");
            return Optional.empty();
        }

        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            showAlert("OCR-Import", "Die BandID konnte nicht ermittelt werden.");
            return Optional.empty();
        }

        SeitenOCR neuesOcr = new SeitenOCR();

        neuesOcr.setBandID(bandId);
        // ORD-SEC-02c.6f/6i: BildIndex und logische Seite nicht aus der Oberflaeche; das Repository
        // uebernimmt beide in der Schreibtransaktion aus dem eindeutigen Mapping-Eintrag.
        neuesOcr.setDateiname(dateiname);
        neuesOcr.setOcrText(ocrText);
        neuesOcr.setOcrQuelle("Extern");
        neuesOcr.setOcrFormat("TXT");

        // ORD-SEC-02c.6i: dieselbe Identitaetsregel wie Anzeige und Schreibpfad
        SeitenOCR vorhandenesOcr;
        try {
            vorhandenesOcr = seitenOCRRepository.findByBandIdAndDateiname(bandId, dateiname);
        } catch (SeitenOCRRepository.MehrdeutigeZuordnung mehrdeutig) {
            showAlert("OCR-Import", mehrdeutig.getMessage() + "\n\nEs wurde nichts gespeichert.");
            return Optional.empty();
        }

        boolean originalOcrVorhanden = vorhandenesOcr != null
                && vorhandenesOcr.getOcrText() != null
                && !vorhandenesOcr.getOcrText().isBlank();

        if (originalOcrVorhanden) {
            Alert bestaetigung = new Alert(Alert.AlertType.CONFIRMATION);

            bestaetigung.setTitle("OCR ersetzen");
            bestaetigung.setHeaderText("Für diese Seite ist bereits OCR vorhanden.");
            bestaetigung.setContentText(
                    "Soll das vorhandene Original-OCR wirklich "
                            + "durch die ausgewählte TXT-Datei ersetzt werden?"
                            + (vorhandenesOcr.getOcrTextKorrigiert() != null
                            && !vorhandenesOcr.getOcrTextKorrigiert().isBlank()
                            ? "\n\nDie vorhandene manuelle Korrektur bleibt erhalten und wird "
                            + "als überprüfungsbedürftig gekennzeichnet." : ""));

            Optional<ButtonType> ergebnis = bestaetigung.showAndWait();

            if (ergebnis.isEmpty() || ergebnis.get() != ButtonType.OK) {
                zeigeStatusKurz("OCR-Import wurde abgebrochen.");
                return Optional.empty();
            }
        }

        return Optional.of(new OcrTxtImport(neuesOcr, originalOcrVorhanden));
    }

    private void oeffneOcrDownloadDialog() {
        if (!schreibenErlaubt(Schreibeinstieg.OCR_DOWNLOAD)) {
            return;
        }

        if (!ocrEinstiegFreigegeben("OCR-Import")) {
            return;
        }

        if (aktuellesGebiet == null || aktuellesGebiet.isBlank()
                || aktuellesBand == null || aktuellesBand.isBlank()) {

            showAlert("OCR-Import", "Bitte zuerst ein Gebiet und ein Band auswählen.");
            return;
        }

        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            showAlert("OCR-Import", "BandID konnte nicht ermittelt werden.");
            return;
        }

        Stage ownerStage = null;

        if (gebietListView != null && gebietListView.getScene() != null) {
            ownerStage = (Stage) gebietListView.getScene().getWindow();
        }

        String bandAnzeige = aktuellesGebiet + " – " + aktuellesBand;

        OcrDownloadDialog.show(
                ownerStage,
                bandId,
                bandAnzeige,
                () -> ocrEinstiegFreigegeben("OCR-Import"),
                // ORD-DATA-01b.14: Start nur ueber die gemeinsame Auftragsfreigabe mit dem Grundmapping
                arbeit -> grundmappingSteuerung.starteOcrImport(arbeit, Platform::runLater,
                        r -> new Thread(r, "OCR-Import"), this::bewerteGrundmappingNeu)
        );
    }

    private void oeffneOcrPruefungDialog() {

        if (!ocrEinstiegFreigegeben("OCR-Prüfung")) {
            return;
        }

        if (aktuellesGebiet == null || aktuellesGebiet.isBlank()
                || aktuellesBand == null || aktuellesBand.isBlank()) {

            showAlert(
                    "OCR-Prüfung",
                    "Bitte zuerst ein Gebiet und ein Band auswählen."
            );
            return;
        }

        int bandId =
                ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            showAlert(
                    "OCR-Prüfung",
                    "BandID konnte nicht ermittelt werden."
            );
            return;
        }

        Stage ownerStage = null;

        if (gebietListView != null
                && gebietListView.getScene() != null) {

            ownerStage =
                    (Stage) gebietListView
                            .getScene()
                            .getWindow();
        }

        String bandAnzeige =
                aktuellesGebiet + " – " + aktuellesBand;

        OcrPruefungDialog.show(
                ownerStage,
                bandId,
                bandAnzeige,
                this::springeZuOcrPruefungEintrag,
                () -> ocrEinstiegFreigegeben("OCR-Prüfung")
        );
    }

    private void springeZuOcrPruefungEintrag(
            OcrPruefungEintrag eintrag
    ) {
        if (eintrag == null) {
            return;
        }

        String dateiname = eintrag.getDateiname();

        if (dateiname == null || dateiname.isBlank()) {
            showAlert(
                    "OCR-Prüfung",
                    "Der Prüftreffer enthält keinen Dateinamen."
            );
            return;
        }

        Path bildPfad =
                findeBildPfadInAktuellerListe(dateiname);

        if (bildPfad == null) {
            showAlert(
                    "OCR-Prüfung",
                    "Die Bilddatei wurde im ausgewählten Band nicht gefunden:\n"
                            + dateiname
            );
            return;
        }

        int bildIndex =
                aktuelleBildliste.indexOf(bildPfad);

        if (bildIndex < 0) {
            showAlert(
                    "OCR-Prüfung",
                    "Die Bilddatei konnte nicht in der Bildliste positioniert werden:\n"
                            + dateiname
            );
            return;
        }

        wechsleAufBandEbeneFuerFreieNavigation();

        aktuellerBildIndex = bildIndex;
        ladeAktuellesBild();

        zeigeStatusKurz(
                "OCR-Auffälligkeit geöffnet: "
                        + dateiname
                        + " / logische Seite "
                        + eintrag.getLogischeSeite()
        );
    }

    private void zeigeUeberDialog() {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Über " + AppInfo.NAME);
        alert.setHeaderText(AppInfo.TITEL);
        alert.setContentText(
                "Version " + AppInfo.VERSION + "\n\n" +
                        AppInfo.SUITE + "\n\n" +
                        AppInfo.COPYRIGHT + "\n\n" +
                        "Private Forschungs- und Sammlungssoftware."
        );

        alert.showAndWait();
    }

    private void oeffneBandJahrLoeschenDialog() {
        if (!schreibenErlaubt(Schreibeinstieg.BAND_LOESCHEN)) {
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Band/Jahr löschen");
        dialog.setHeaderText("Band/Jahr entfernen");

        ButtonType loeschenButtonType =
                new ButtonType("Löschen", ButtonBar.ButtonData.OK_DONE);
        ButtonType abbrechenButtonType =
                new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);

        dialog.getDialogPane().getButtonTypes().addAll(
                loeschenButtonType,
                abbrechenButtonType
        );

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20));

        ComboBox<String> cmbGebiet = new ComboBox<>();
        cmbGebiet.getItems().addAll(loadGebiete());
        cmbGebiet.setPrefWidth(220);

        ComboBox<BandNavigationEintrag> cmbBand = new ComboBox<>();
        cmbBand.setPrefWidth(220);

        cmbBand.setCellFactory(listView ->
                new ListCell<BandNavigationEintrag>() {

                    @Override
                    protected void updateItem(
                            BandNavigationEintrag eintrag,
                            boolean empty) {

                        super.updateItem(eintrag, empty);

                        if (empty || eintrag == null) {
                            setText(null);
                            return;
                        }

                        if (eintrag.istUnterband()) {
                            setText(
                                    "    "
                                            + eintrag.getJahr()
                                            + " → "
                                            + eintrag.getTitel()
                            );
                        } else {
                            setText(String.valueOf(eintrag.getJahr()));
                        }
                    }
                }
        );

        cmbBand.setButtonCell(
                new ListCell<BandNavigationEintrag>() {

                    @Override
                    protected void updateItem(
                            BandNavigationEintrag eintrag,
                            boolean empty) {

                        super.updateItem(eintrag, empty);

                        if (empty || eintrag == null) {
                            setText(null);
                            return;
                        }

                        if (eintrag.istUnterband()) {
                            setText(
                                    eintrag.getJahr()
                                            + " → "
                                            + eintrag.getTitel()
                            );
                        } else {
                            setText(String.valueOf(eintrag.getJahr()));
                        }
                    }
                }
        );

        cmbGebiet.setOnAction(e -> {
            String gebiet = cmbGebiet.getValue();

            cmbBand.getItems().clear();

            if (gebiet != null && !gebiet.isBlank()) {
                cmbBand.getItems().setAll(
                        quelleRepository.findBandNavigationByGebiet(gebiet)
                );
            }
        });

        grid.add(new Label("Gebiet:"), 0, 0);
        grid.add(cmbGebiet, 1, 0);

        grid.add(new Label("Band/Jahr:"), 0, 1);
        grid.add(cmbBand, 1, 1);

        dialog.getDialogPane().setContent(grid);

        Button btnLoeschen =
                (Button) dialog.getDialogPane().lookupButton(loeschenButtonType);

        btnLoeschen.addEventFilter(ActionEvent.ACTION, event -> {

            String gebiet = cmbGebiet.getValue();
            BandNavigationEintrag bandEintrag = cmbBand.getValue();

            if (gebiet == null) {
                showAlert("Fehler", "Bitte ein Gebiet auswählen.");
                event.consume();
                return;
            }

            if (bandEintrag == null) {
                showAlert("Fehler", "Bitte ein Band/Jahr auswählen.");
                event.consume();
                return;
            }

            int bandId = bandEintrag.getQuelleId();

            String band = bandEintrag.istUnterband()
                    ? bandEintrag.getTitel()
                    : String.valueOf(bandEintrag.getJahr());

            // ORD-SEC-02b (ORD-006): Vorpruefungen nur fuer verstaendliche Meldungen; der eigentliche
            // Schutz liegt in der Loeschanweisung (NOT EXISTS mit Sperre). Pruefungsfehler brechen ab.
            boolean hatUnterbaende;
            boolean hatHefte;
            try {
                hatUnterbaende = !bandEintrag.istUnterband() && quelleRepository.hatUnterbaende(bandId);
                hatHefte = heftRepository.hatHefteZuBand(bandId);
            } catch (RuntimeException pruefFehler) {
                SchreibfehlerAnzeige.zeige(null, "Band/Jahr löschen", pruefFehler);
                event.consume();
                return;
            }

            if (hatUnterbaende) {

                showAlert(
                        "Fehler",
                        "Der Hauptband kann nicht gelöscht werden, solange noch Unterbände vorhanden sind."
                );

                event.consume();
                return;
            }

            if (hatHefte) {
                showAlert("Fehler", "Band kann nicht gelöscht werden, solange noch Hefte existieren.");
                event.consume();
                return;
            }

            File bandDir;
            try {
                bandDir = bildordner(gebiet, bandEintrag).ordner().toFile();
            } catch (java.io.IOException e) {
                showAlert("Bildordner", e.getMessage());
                event.consume();
                return;
            }

            File[] inhalt = bandDir.listFiles();
            if (inhalt == null && !java.nio.file.Files.notExists(bandDir.toPath())) {
                showAlert("Bildordner", "Bandordner kann nicht sicher gelesen werden: " + bandDir);
                event.consume();
                return;
            }

            if (inhalt != null && inhalt.length > 0) {
                showAlert("Fehler", "Band kann nur gelöscht werden, wenn der Ordner leer ist.");
                event.consume();
                return;
            }

            // ORD-SEC-02b.1 (K1): uebergeordneter Vorgang vor der ersten Aenderung; DB und Dateisystem
            // sind nicht gemeinsam atomar, jeder Schritt wird vorab vermerkt.
            Schreibvorgang.Gesamtvorgang vorgang;
            try {
                vorgang = Schreibvorgang.Gesamtvorgang.eroeffne(Schreibeinstieg.BAND_LOESCHEN,
                        "Band QuelleID " + bandId + ", Ordner " + bandDir);
            } catch (RuntimeException ex) {
                SchreibfehlerAnzeige.zeige(null, "Band/Jahr löschen", ex);
                event.consume();
                return;
            }

            try (vorgang) {
                vorgang.schritt("1/2 Datenbank: Band QuelleID " + bandId + " loeschen");
                try {
                    quelleRepository.deleteBand(bandId);
                } catch (Exception dbFehler) {
                    vorgang.nachFehlerOhneAenderung(dbFehler, false);
                    throw dbFehler;
                }

                vorgang.schritt("2/2 Dateisystem: leeren Ordner entfernen: " + bandDir);
                if (bandDir.exists() && !bandDir.delete()) {
                    vorgang.inkonsistent("Band " + bandId + " in der DB geloescht, leerer Ordner nicht entfernt: "
                            + bandDir);
                    showAlert("Fehler", "Band wurde in der DB gelöscht, aber der (leere) Ordner konnte nicht "
                            + "gelöscht werden:\n" + bandDir + "\n\nVermerkt als Inkonsistenz " + vorgang.id()
                            + ". Weitere Schreibvorgänge sind bis zur Prüfung gesperrt.");
                    event.consume();
                    return;
                }
                vorgang.fertig("Band " + bandId + " in der DB geloescht, Ordner entfernt bzw. nicht vorhanden");

                ladeBandauswahl(gebiet);

                updateStatusLabel(
                        anzahlHauptbaende()
                );

                bandAuswahl.getSelectionModel().clearSelection();
                leereBandAnzeige();

                heftListView.getItems().clear();
                tblHeftEintraege.getItems().clear();
                lstInhalteDetail.getItems().clear();

                if (gebiet.equals(aktuellesGebiet) && band.equals(aktuellesBand)) {
                    aktuellesBand = null;
                    lblBandTitel.setText("Kein Band gewählt");
                    aktuelleBildliste.clear();
                    aktuellerBildIndex = -1;
                    currentImage = null;
                    imageView.setImage(null);
                    resetSeitenmarkierung();
                    updateNavigationState();
                }

                showAlert("Erfolg", "Band/Jahr wurde gelöscht.");

            } catch (Exception ex) {
                SchreibfehlerAnzeige.zeige(null, "Band/Jahr löschen", ex);
                event.consume();
            }
        });

        dialog.showAndWait();
    }

    private void oeffneGebietLoeschenDialog() {
        if (!schreibenErlaubt(Schreibeinstieg.GEBIET_LOESCHEN)) {
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Gebiet löschen");
        dialog.setHeaderText("Vorhandenes Gebiet löschen");

        ButtonType loeschenButtonType =
                new ButtonType("Löschen", ButtonBar.ButtonData.OK_DONE);
        ButtonType abbrechenButtonType =
                new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);

        dialog.getDialogPane().getButtonTypes().addAll(
                loeschenButtonType,
                abbrechenButtonType
        );

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20));

        ComboBox<String> cmbGebiet = new ComboBox<>();
        cmbGebiet.getItems().addAll(loadGebiete());
        cmbGebiet.setPrefWidth(220);

        grid.add(new Label("Gebiet:"), 0, 0);
        grid.add(cmbGebiet, 1, 0);

        dialog.getDialogPane().setContent(grid);

        Button btnLoeschen =
                (Button) dialog.getDialogPane().lookupButton(loeschenButtonType);

        btnLoeschen.addEventFilter(ActionEvent.ACTION, event -> {
            String gebiet = cmbGebiet.getValue();

            if (gebiet == null || gebiet.isBlank()) {
                showAlert("Fehler", "Bitte ein Gebiet auswählen.");
                event.consume();
                return;
            }

            boolean hatBaender;
            try {
                hatBaender = quelleRepository.hatBaenderZuGebiet(gebiet);
            } catch (RuntimeException pruefFehler) {
                // ORD-SEC-02b (ORD-006): ohne bestimmtes Pruefergebnis kein Loeschen
                SchreibfehlerAnzeige.zeige(null, "Gebiet löschen", pruefFehler);
                event.consume();
                return;
            }
            if (hatBaender) {
                showAlert("Fehler", "Gebiet kann nicht gelöscht werden, solange noch Band/Jahr-Daten in der DB vorhanden sind.");
                event.consume();
                return;
            }

            File rootDir = new File(Config.getImageRootPath());
            File gebietDir = new File(rootDir, gebiet);

            File[] inhalt = gebietDir.listFiles();

            if (inhalt != null && inhalt.length > 0) {
                showAlert("Fehler", "Gebiet kann nur gelöscht werden, wenn es leer ist.");
                event.consume();
                return;
            }

            // ORD-SEC-02b.1 (W1): persistenter Vorgang vor der Bestandsaenderung
            try (Schreibvorgang.Gesamtvorgang vorgang = Schreibvorgang.Gesamtvorgang.eroeffne(
                    Schreibeinstieg.GEBIET_LOESCHEN, "Gebiet " + gebiet + ", Ordner " + gebietDir)) {
                vorgang.schritt("Dateisystem: leeren Gebietsordner entfernen: " + gebietDir);
                if (!gebietDir.delete()) {
                    vorgang.zurueckgenommen("Ordner nicht entfernt (unveraendert vorhanden): " + gebietDir);
                    showAlert("Fehler", "Gebiet konnte nicht gelöscht werden.");
                    event.consume();
                    return;
                }
                vorgang.fertig("Gebietsordner entfernt: " + gebietDir);
            } catch (RuntimeException ex) {
                SchreibfehlerAnzeige.zeige(null, "Gebiet löschen", ex);
                event.consume();
                return;
            }

            invalidateGebieteCache();

            gebietListView.getItems().setAll(loadGebiete());
            gebietListView.getSelectionModel().clearSelection();
            bandAuswahl.getItems().clear();
            bandAuswahl.setDisable(true);

            bandAuswahl.getSelectionModel().clearSelection();
            aktuellerBandNavigationEintrag = null;
            heftListView.getItems().clear();
            tblHeftEintraege.getItems().clear();
            lstInhalteDetail.getItems().clear();
        });

        dialog.showAndWait();
    }

    /** ORD-REST-05a: fuer 1.0 ausgeblendet (kein Menueeintrag); Sperre GEBIET_UMBENENNEN bleibt bestehen. */
    @SuppressWarnings("unused")
    private void oeffneGebietUmbenennenDialog() {
        if (!schreibenErlaubt(Schreibeinstieg.GEBIET_UMBENENNEN)) {
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Gebiet umbenennen");
        dialog.setHeaderText("Vorhandenes Gebiet umbenennen");

        ButtonType speichernButtonType =
                new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
        ButtonType abbrechenButtonType =
                new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);

        dialog.getDialogPane().getButtonTypes().addAll(
                speichernButtonType,
                abbrechenButtonType
        );

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20));

        ComboBox<String> cmbGebiet = new ComboBox<>();
        cmbGebiet.getItems().addAll(loadGebiete());
        cmbGebiet.setPrefWidth(220);

        TextField txtNeuerName = new TextField();
        txtNeuerName.setPromptText("Neuer Gebietsname");

        grid.add(new Label("Gebiet:"), 0, 0);
        grid.add(cmbGebiet, 1, 0);

        grid.add(new Label("Neuer Name:"), 0, 1);
        grid.add(txtNeuerName, 1, 1);

        dialog.getDialogPane().setContent(grid);

        Button btnSpeichern =
                (Button) dialog.getDialogPane().lookupButton(speichernButtonType);

        btnSpeichern.addEventFilter(ActionEvent.ACTION, event -> {

            String altesGebiet = cmbGebiet.getValue();
            String neuerName = txtNeuerName.getText().trim();

            if (altesGebiet == null || altesGebiet.isBlank()) {
                showAlert("Fehler", "Bitte ein Gebiet auswählen.");
                event.consume();
                return;
            }

            if (neuerName.isBlank()) {
                showAlert("Fehler", "Bitte einen neuen Namen eingeben.");
                event.consume();
                return;
            }

            if (neuerName.matches(".*[\\\\/:*?\"<>|].*")) {
                showAlert("Fehler", "Der neue Name enthält ungültige Zeichen.");
                event.consume();
                return;
            }

            File rootDir = new File(Config.getImageRootPath());
            File alterOrdner = new File(rootDir, altesGebiet);
            File neuerOrdner = new File(rootDir, neuerName);

            if (neuerOrdner.exists()) {
                showAlert("Fehler", "Ein Gebiet mit diesem Namen existiert bereits.");
                event.consume();
                return;
            }

            if (!alterOrdner.renameTo(neuerOrdner)) {
                showAlert("Fehler", "Gebiet konnte nicht umbenannt werden.");
                event.consume();
                return;
            }

            invalidateGebieteCache();

            gebietListView.getItems().setAll(loadGebiete());
            waehleGebietSynchron(neuerName);

            gebietListView.requestFocus();
        });

        dialog.showAndWait();
    }

    private void oeffneGebietDialog() {
        if (!schreibenErlaubt(Schreibeinstieg.GEBIET_ANLEGEN)) {
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Gebiet anlegen");
        dialog.setHeaderText("Neues Gebiet erfassen");

        ButtonType speichernButtonType =
                new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
        ButtonType abbrechenButtonType =
                new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);

        dialog.getDialogPane().getButtonTypes().addAll(
                speichernButtonType,
                abbrechenButtonType
        );

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20));

        TextField txtGebiet = new TextField();
        txtGebiet.setPromptText("z.B. Preußen");

        grid.add(new Label("Gebiet:"), 0, 0);
        grid.add(txtGebiet, 1, 0);

        dialog.getDialogPane().setContent(grid);

        Button btnSpeichern =
                (Button) dialog.getDialogPane().lookupButton(speichernButtonType);

        btnSpeichern.addEventFilter(ActionEvent.ACTION, event -> {

            String gebiet = txtGebiet.getText().trim();

            if (gebiet.isBlank()) {
                showAlert("Fehler", "Bitte ein Gebiet eingeben.");
                event.consume();
                return;
            }

            if (gebiet.matches(".*[\\\\/:*?\"<>|].*")) {
                showAlert("Fehler", "Gebiet enthält ungültige Zeichen.");
                event.consume();
                return;
            }

            File rootDir = new File(Config.getImageRootPath());
            File gebietDir = new File(rootDir, gebiet);

            List<String> vorhandeneGebiete = loadGebiete();

            for (String g : vorhandeneGebiete) {
                if (g.equalsIgnoreCase(gebiet)) {
                    showAlert("Fehler", "Gebiet existiert bereits.");
                    event.consume();
                    return;
                }
            }

            // ORD-SEC-02b.1 (W1): persistenter Vorgang vor der Bestandsaenderung
            try (Schreibvorgang.Gesamtvorgang vorgang = Schreibvorgang.Gesamtvorgang.eroeffne(
                    Schreibeinstieg.GEBIET_ANLEGEN, "Gebiet " + gebiet + ", Ordner " + gebietDir)) {
                vorgang.schritt("Dateisystem: Gebietsordner anlegen: " + gebietDir);
                if (!gebietDir.mkdir()) {
                    vorgang.zurueckgenommen("Ordner nicht angelegt (keine Aenderung): " + gebietDir);
                    showAlert("Fehler", "Gebiet konnte nicht angelegt werden.");
                    event.consume();
                    return;
                }
                vorgang.fertig("Gebietsordner angelegt: " + gebietDir);
            } catch (RuntimeException ex) {
                SchreibfehlerAnzeige.zeige(null, "Gebiet anlegen", ex);
                event.consume();
                return;
            }

            invalidateGebieteCache();

            gebietListView.getItems().setAll(loadGebiete());
            waehleGebietSynchron(gebiet);

            gebietListView.requestFocus();

        });

        dialog.showAndWait();
    }

    private HBox createStatusBar() {
        statusLabel = new Label("0 Quellen geladen");
        statusLabel.setId("statusLabel");

        Label appInfoLabel = new Label(AppInfo.COPYRIGHT_KURZ);
        appInfoLabel.getStyleClass().add("ord-statusleiste-info");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // ORD-SEC-01 / ORD-SEC-02c.10: Modushinweis je Betriebsmodus (im Regelbetrieb ausgeblendet)
        Betriebsmodus modus = SicherheitsKontext.aktuell().modus();
        String zielAnzeige = SicherheitsKontext.aktuell().modusAnzeige();
        Label modusLabel = new Label(ModusHinweis.text(modus, zielAnzeige));
        modusLabel.setId("betriebsmodusLabel");
        modusLabel.setStyle(ModusHinweis.stil(modus));
        modusLabel.setTooltip(new Tooltip(ModusHinweis.tooltip(modus, zielAnzeige)));
        modusLabel.setOnMouseClicked(e -> zeigeSicherheitsstatus());
        modusLabel.setVisible(ModusHinweis.sichtbar(modus));
        modusLabel.setManaged(ModusHinweis.sichtbar(modus));

        HBox statusBar = new HBox(10, modusLabel, statusLabel, spacer, appInfoLabel);
        statusBar.setAlignment(Pos.CENTER_LEFT);

        statusBar.getStyleClass().add("ord-statusleiste");

        return statusBar;
    }

    private static String seitenbereich(int von, Integer bis) {
        if (von <= 0) return "";
        return bis == null || bis <= von ? Integer.toString(von) : von + "–" + bis;
    }

    private TableView<HeftEintrag> createHeftEintraegeTable() {
        TableView<HeftEintrag> table = new TableView<>();

        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPrefWidth(320);
        table.setPlaceholder(new Label("Keine HeftEinträge vorhanden"));

        // ORD-R03: frueherer Inline-Stil (12 px, Auswahl Office-Blau) war durch STYLE_NAV_LIST
        // ueberschrieben und damit unwirksam (ORD-R01 C2); Auswahlfarben jetzt zentral.

        table.setFixedCellSize(28);

        TableColumn<HeftEintrag, String> colNro = new TableColumn<>("Nro");

        colNro.setCellValueFactory(cellData ->
                new SimpleStringProperty(
                        cellData.getValue().getNro() != null
                                ? cellData.getValue().getNro()
                                : ""
                )
        );

        colNro.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);

                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                } else {
                    setText(item);
                    setTooltip(new Tooltip(item));
                }
            }
        });

        colNro.setPrefWidth(70);
        colNro.setSortable(false);

        TableColumn<HeftEintrag, String> colTyp = new TableColumn<>("Typ");

        colTyp.setCellValueFactory(cellData ->

                new SimpleStringProperty(

                        cellData.getValue().getTypBezeichnung() != null
                                ? cellData.getValue().getTypBezeichnung()
                                : ""

                )

        );

        colTyp.setPrefWidth(110);
        colTyp.setSortable(false);

        colTyp.setCellFactory(column -> new TableCell<>(){

            @Override
            protected void updateItem(String item, boolean empty){

                super.updateItem(item, empty);

                if(empty || item == null){

                    setText(null);
                    Stilklassen.wechsle(this, TYP_STILKLASSEN, null);

                    return;
                }

                setText(item);

                // ORD-R03: Typfarben als Style-Klassen (Werte unveraendert in ordinata.css)
                String typKlasse = switch(item){
                    case "Verordnung" -> "ord-typ-verordnung";
                    case "Bekanntmachung" -> "ord-typ-bekanntmachung";
                    case "Dienstanweisung" -> "ord-typ-dienstanweisung";
                    case "Tarif" -> "ord-typ-tarif";
                    case "Kursänderung" -> "ord-typ-kursaenderung";
                    default -> null;
                };
                Stilklassen.wechsle(this, TYP_STILKLASSEN, typKlasse);
            }
        });

        TableColumn<HeftEintrag, String> colTitel = new TableColumn<>("Titel");
        colTitel.setCellValueFactory(cellData ->
                new SimpleStringProperty(
                        cellData.getValue().getTitel() != null
                                ? cellData.getValue().getTitel()
                                : ""
                )
        );

        colTitel.setCellFactory(column -> new TableCell<>() {

            @Override
            protected void updateItem(String item, boolean empty) {

                super.updateItem(item, empty);

                if (empty || item == null || item.isBlank()) {
                    setText(null);
                    setTooltip(null);
                    return;
                }

                setText(item);
                setTooltip(new Tooltip(item));
            }
        });

        colTitel.setPrefWidth(180);

        TableColumn<HeftEintrag, String> colDatum = new TableColumn<>("Datum");
        colDatum.setCellValueFactory(cellData ->
                new SimpleStringProperty(
                        cellData.getValue().getDatum() != null
                                ? cellData.getValue().getDatum().toString()
                                : ""
                )
        );
        colDatum.setPrefWidth(90);
        colDatum.setSortable(false);

        TableColumn<HeftEintrag, String> colSeite = new TableColumn<>("Seite");
        colSeite.setCellValueFactory(cellData -> {
            HeftEintrag eintrag = cellData.getValue();
            return new SimpleStringProperty(seitenbereich(eintrag.getSeiteVon(), eintrag.getSeiteBis()));
        });
        colSeite.setPrefWidth(80);
        colSeite.setSortable(false);

        colNro.setPrefWidth(52);
        colTitel.setPrefWidth(150);
        colSeite.setPrefWidth(62);
        table.getColumns().addAll(colNro, colTitel, colSeite, colTyp, colDatum);

        table.setRowFactory(tv -> {
            TableRow<HeftEintrag> row = new TableRow<>();

            row.itemProperty().addListener((obs, oldItem, newItem) -> {
                if (newItem == null) {
                    row.setTooltip(null);
                    return;
                }

                String notiz = newItem.getForschungsnotiz();

                if (notiz != null && !notiz.isBlank()) {
                    row.setTooltip(new Tooltip(notiz));
                } else {
                    row.setTooltip(null);
                }
            });

            return row;
        });

        return table;
    }

    private void ladeBandauswahl(String gebiet) {
        gebietsLader.verwerfe();
        bandAuswahl.getSelectionModel().clearSelection();
        bandAuswahl.setValue(null);
        try {
            setzeBandauswahl(gebiet == null || gebiet.isBlank() ? List.of() : quelleRepository.ladeBandNavigation(gebiet));
        } catch (java.sql.SQLException | RuntimeException fehler) {
            zeigeBandauswahlFehler(gebiet, fehler);
        }
    }

    private void setzeBandauswahl(List<BandNavigationEintrag> alleBaende) {
        List<BandNavigationEintrag> geordnet = new ArrayList<>();
        Map<Integer, List<BandNavigationEintrag>> unterbaende = new HashMap<>();
        for (BandNavigationEintrag band : alleBaende) {
            if (band.istUnterband()) {
                unterbaende.computeIfAbsent(band.getParentQuelleId(), id -> new ArrayList<>()).add(band);
            }
        }
        for (BandNavigationEintrag band : alleBaende) {
            if (!band.istUnterband()) {
                geordnet.add(band);
                geordnet.addAll(unterbaende.getOrDefault(band.getQuelleId(), List.of()));
            }
        }
        bandAuswahl.getItems().setAll(geordnet);
        bandAuswahl.setDisable(geordnet.isEmpty());
        bandAuswahl.setPromptText(geordnet.isEmpty() ? "Keine Bände" : "Band wählen");
    }

    private int anzahlHauptbaende() {
        return (int) bandAuswahl.getItems().stream().filter(band -> !band.istUnterband()).count();
    }

    private boolean waehleBandNachQuelleId(int quelleId) {
        for (BandNavigationEintrag band : bandAuswahl.getItems()) {
            if (band.getQuelleId() == quelleId) {
                waehleBandSynchron(band);
                return true;
            }
        }
        return false;
    }

    private Quellenexplorer createNavigationPane(Runnable schliessen) {
        cmbTypFilter = new ComboBox<>();

        cmbTypFilter.getItems().add("Alle");

        cmbTypFilter.getSelectionModel().selectFirst();


        btnInhaltseinheiten = new Button("Bearbeiten");
        btnInhaltseinheiten.setTooltip(new Tooltip("Inhaltseinheiten des Hefteintrags bearbeiten"));
        btnInhaltseinheiten.setDisable(true);

        btnInhaltseinheiten.setOnAction(e -> {
            HeftEintrag heftEintrag = tblHeftEintraege.getSelectionModel().getSelectedItem();

            if (heftEintrag == null) {
                showAlert("Hinweis", "Bitte zuerst einen HeftEintrag auswählen.");
                return;
            }

            InhaltseinheitenWindow.open(heftEintrag, () -> {
                ladeInhalteZuHeftEintrag(heftEintrag);
                updateOutputButtons();
            }, seite -> {
                aktuellerBildIndex = seite - 1;
                ladeAktuellesBild();
            });
        });

        heftListView.setFixedCellSize(28);
        Listenzustand.setze(heftListView,
                Listenzustand.keineAuswahl("Bitte einen Band wählen."));
        Listenzustand.setze(tblHeftEintraege,
                Listenzustand.keineAuswahl("Bitte ein Heft wählen."));
        Listenzustand.setze(lstInhalteDetail,
                Listenzustand.keineAuswahl("Bitte einen Hefteintrag wählen."));

        cmbTypFilter.setOnAction(e -> wendeTypfilterAn());
        return new Quellenexplorer(heftListView, tblHeftEintraege, lstInhalteDetail,
                cmbTypFilter, btnInhaltseinheiten, schliessen);
    }

    private void aktualisiereTypfilter() {
        List<String> typen = new ArrayList<>();
        typen.add("Alle");
        aktuelleHeftEintragListe.stream().map(HeftEintrag::getTypBezeichnung)
                .filter(Objects::nonNull).filter(bezeichnung -> !bezeichnung.isBlank())
                .distinct().sorted().forEach(typen::add);
        String ausgewaehlt = cmbTypFilter.getValue();
        if (!cmbTypFilter.getItems().equals(typen)) cmbTypFilter.getItems().setAll(typen);
        cmbTypFilter.getSelectionModel().select(typen.contains(ausgewaehlt) ? ausgewaehlt : "Alle");
    }

    private void wendeTypfilterAn() {
        String filter = cmbTypFilter.getValue();
        List<HeftEintrag> gefiltert = filter == null || filter.equals("Alle")
                ? aktuelleHeftEintragListe : aktuelleHeftEintragListe.stream()
                .filter(e -> filter.equals(e.getTypBezeichnung())).toList();
        if (!tblHeftEintraege.getItems().equals(gefiltert)) {
            tblHeftEintraege.getItems().setAll(gefiltert);
        }
    }

    private HBox createQuellenkopf(ToggleButton explorerSchalter) {
        gebietListView.setPromptText("Gebiet wählen");
        gebietListView.setAccessibleText("Gebiet");
        gebietListView.setPrefWidth(145);
        bandAuswahl = new ComboBox<>();
        bandAuswahl.setPromptText("Band wählen");
        bandAuswahl.setAccessibleText("Jahr / Band");
        bandAuswahl.setPrefWidth(155);
        bandAuswahl.setCellFactory(liste -> neueBandzelle(true));
        bandAuswahl.setButtonCell(neueBandzelle(false));
        bandAuswahl.setDisable(true);
        bandAuswahl.setOnMouseClicked(e -> {
            if (bandAuswahl.getItems().isEmpty() && !gebietsLader.laedt() && aktuellesGebiet != null) {
                wechsleGebiet(aktuellesGebiet);
            }
        });
        kontextpfad = new Label();
        kontextpfad.setMinWidth(0);
        kontextpfad.setMaxWidth(Double.MAX_VALUE);
        Tooltip pfad = new Tooltip();
        pfad.textProperty().bind(kontextpfad.textProperty());
        kontextpfad.setTooltip(pfad);
        HBox.setHgrow(kontextpfad, Priority.ALWAYS);
        HBox kopf = new HBox(8, new Label("Gebiet"), gebietListView, new Label("Band"), bandAuswahl,
                explorerSchalter, kontextpfad, ansichtsschalter);
        kopf.getStyleClass().add("ord-quellenkopf");
        return kopf;
    }

    private static ListCell<BandNavigationEintrag> neueBandzelle(boolean einruecken) {
        return new ListCell<>() {
            @Override
            protected void updateItem(BandNavigationEintrag band, boolean leer) {
                super.updateItem(band, leer);
                if (leer || band == null) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                String titel = bandtitel(band);
                setText(einruecken && band.istUnterband() ? "↳ " + titel : titel);
                setTooltip(new Tooltip(titel));
            }
        };
    }

    private static String bandtitel(BandNavigationEintrag band) {
        return hatMehrjahreszeitraum(band) ? band.getJahrVon() + "–" + band.getJahrBis()
                : band.getAnzeigeText();
    }

    private void aktualisiereKontextpfad() {
        if (kontextpfad == null) return;
        List<String> teile = new ArrayList<>();
        if (quellenAuswahl.gebiet() != null) teile.add(quellenAuswahl.gebiet());
        if (quellenAuswahl.band() != null && bandAuswahl.getValue() != null) {
            teile.add(bandtitel(bandAuswahl.getValue()));
        }
        Heft heft = heftListView.getSelectionModel().getSelectedItem();
        if (quellenAuswahl.heft() != null && heft != null) teile.add("Heft " + heft.getHeftNummer());
        HeftEintrag eintrag = tblHeftEintraege.getSelectionModel().getSelectedItem();
        if (quellenAuswahl.heftEintrag() != null && eintrag != null && eintrag.getTitel() != null) teile.add(eintrag.getTitel());
        InhaltTabellenEintrag inhalt = lstInhalteDetail.getSelectionModel().getSelectedItem();
        if (quellenAuswahl.inhalt() != null && inhalt != null && inhalt.getTitel() != null) teile.add(inhalt.getTitel());
        kontextpfad.setText(String.join(" › ", teile));
    }

    private void ladeInhalteZuHeftEintrag(HeftEintrag heftEintrag) {
        if (heftEintrag == null || !Objects.equals(quellenAuswahl.heftEintrag(), heftEintrag.getHeftEintragID())) return;
        ladeInhalte(heftEintrag);
    }

    private void ladeInhalte(HeftEintrag eintrag) {
        inhalteLader.verwerfe();
        lstInhalteDetail.getItems().clear();
        if (eintrag == null) {
            Listenzustand.setze(lstInhalteDetail, Listenzustand.keineAuswahl("Bitte einen Hefteintrag wählen."));
            return;
        }
        Listenzustand.setze(lstInhalteDetail, Listenzustand.laedt("Inhaltseinheiten werden geladen …"));
        inhalteLader.lade(pruefe -> new InhaltseinheitRepository().findByHeftEintragId(eintrag.getHeftEintragID()),
                liste -> {
                    Listenzustand.setze(lstInhalteDetail, Listenzustand.leer("Keine Inhaltseinheiten vorhanden."));
                    lstInhalteDetail.getItems().setAll(liste);
                    updateOutputButtons();
                }, fehler -> Listenzustand.setze(lstInhalteDetail,
                        Listenzustand.fehler("Inhaltseinheiten konnten nicht geladen werden.",
                                () -> ladeInhalteZuHeftEintrag(eintrag))));
    }

    private void waehleHeftInListeAus(int heftId) {
        for (Heft heft : heftListView.getItems()) {
            if (heft.getHeftID() == heftId) {
                heftListView.getSelectionModel().select(heft);
                heftListView.scrollTo(heft);
                return;
            }
        }
    }

    private void waehleHeftEintragInTabelleAus(int heftEintragId) {
        for (HeftEintrag eintrag : tblHeftEintraege.getItems()) {
            if (eintrag.getHeftEintragID() == heftEintragId) {
                tblHeftEintraege.getSelectionModel().select(eintrag);
                tblHeftEintraege.scrollTo(eintrag);
                return;
            }
        }
    }

    private void waehleKontextUndTrefferAus(HeftEintrag heftEintrag) {
        if (heftEintrag == null) {
            return;
        }

        String zielGebiet = heftEintrag.getGebietAnzeige();
        int zielBandId = heftEintrag.getBandID();

        if (zielGebiet != null && !zielGebiet.isBlank()) {
            waehleGebietSynchron(zielGebiet);

        }

        if (zielBandId > 0) {

            boolean bandGefunden =
                    waehleBandNachQuelleId(zielBandId);

            if (!bandGefunden) {
                showAlert(
                        "HeftEintrag-Suche",
                        "Der zugehörige Band wurde in der Navigation nicht gefunden.\n\n"
                                + "BandID: "
                                + zielBandId
                );
                return;
            }
        }

        gesuchterTreffer = new Suchauswahl(heftEintrag.getHeftID(), heftEintrag.getHeftEintragID());
        waehleHeftInListeAus(heftEintrag.getHeftID());
        if (!Objects.equals(quellenAuswahl.heft(), heftEintrag.getHeftID())) {
            gesuchterTreffer = null;
        } else if (!eintraegeLader.laedt()) {
            waehleGesuchtenHeftEintrag();
        }
    }

    private void waehleGesuchtenHeftEintrag() {
        Suchauswahl treffer = gesuchterTreffer;
        if (treffer == null || !Objects.equals(quellenAuswahl.heft(), treffer.heftId())) return;
        try {
            cmbTypFilter.getSelectionModel().selectFirst();
            waehleHeftEintragInTabelleAus(treffer.heftEintragId());
        } finally {
            gesuchterTreffer = null;
        }
    }

    private boolean waehleGebietUndBandAus(
            String zielGebiet,
            int zielBandId) {

        if (zielGebiet == null || zielGebiet.isBlank()) {
            return false;
        }

        if (zielBandId <= 0) {
            return false;
        }

        if (!gebietListView.getItems().contains(zielGebiet)) {

            showAlert(
                    "OCR-Suche",
                    "Das Gebiet wurde in der Navigation nicht gefunden:\n"
                            + zielGebiet
            );

            return false;
        }

        waehleGebietSynchron(zielGebiet);


        boolean bandGefunden =
                waehleBandNachQuelleId(zielBandId);

        if (!bandGefunden) {

            showAlert(
                    "OCR-Suche",
                    "Der Band wurde in der Navigation nicht gefunden.\n\n"
                            + "BandID: "
                            + zielBandId
            );

            return false;
        }

        return true;
    }

    private BorderPane createDocumentPane(VBox imageToolbar, HBox bildNavigation) {
        BorderPane documentPane = new BorderPane();
        documentPane.getStyleClass().add("ord-dokumentbereich");

        VBox documentHeader = createDocumentHeader(imageToolbar);

        VBox ocrPane = createOcrPane();

        imageScrollPane.setMinSize(0, 0);
        ocrPane.setMinSize(0, 0);
        Dokumentansichten bildUndOcrPane = new Dokumentansichten(imageScrollPane, ocrPane);
        ansichtsschalter = bildUndOcrPane.schalter();

        documentPane.setMinSize(0, 0);
        documentPane.setTop(documentHeader);
        documentPane.setCenter(bildUndOcrPane);
        documentPane.setBottom(bildNavigation);
        return documentPane;
    }

    private VBox createDocumentHeader(VBox imageToolbar) {
        ToolBar kontext = new ToolBar(lblBandTitel, lblSeitenmarkierung, lblAktuellerInhalt, lblForschungsnotiz);
        kontext.getStyleClass().add("ord-kontextleiste");
        return new VBox(imageToolbar, kontext);
    }

    private static Separator senkrechterTrenner() {
        return new Separator(javafx.geometry.Orientation.VERTICAL);
    }

    private VBox createImageToolbar() {
        Button btnZoomIn = new Button("+");
        Button btnZoomOut = new Button("-");
        Button btnFit = new Button("Anpassen");
        Button btnRotateLeft = new Button("⟲");
        Button btnRotateRight = new Button("⟳");

        btnInhaltPdf = new Button("Inhalt PDF");
        btnInhaltPdf.setTooltip(new Tooltip("Ausgewählten Inhalt als PDF speichern"));
        btnInhaltPrint = new Button("Inhalt drucken");
        btnInhaltPrint.setTooltip(new Tooltip("Ausgewählten Inhalt drucken"));

        Button btnStartSeitenmarkierung = new Button("Startseite markieren");
        Button btnEndeSeitenmarkierung = new Button("Endseite markieren");
        Button btnHeftErfassen = new Button("Heft erfassen");
        btnHeftErfassen.setOnAction(e -> oeffneHeftDialog());

        btnHeftAendern = new Button("Heft ändern");
        btnHeftAendern.setOnAction(e -> heftAendern());

        btnHeftLoeschen = new Button("Heft löschen");
        btnHeftLoeschen.setOnAction(e -> heftLoeschen());

        Button btnHeftEintragErfassen = new Button("Heft Eintrag erfassen");
        btnHeftEintragErfassen.setOnAction(e -> oeffneHeftEintragDialog());
        btnHeftEintragAendern = new Button("Heft Eintrag ändern");
        btnHeftEintragAendern.setOnAction(e -> heftEintragAendern());

        btnHeftDrucken = new Button("Heft drucken");
        btnHeftDrucken.setOnAction(e -> printSelectedHeft());
        btnHeftPdf = new Button("Heft PDF");
        btnHeftPdf.setOnAction(e -> exportSelectedHeftToPdf());
        btnHeftDrucken.setDisable(true);
        btnHeftPdf.setDisable(true);
        btnHeftAendern.setDisable(true);
        btnHeftLoeschen.setDisable(true);

        btnHeftEintragDrucken = new Button("HeftEintrag drucken");
        btnHeftEintragDrucken.setOnAction(e -> printSelectedHeftEintrag());
        btnHeftEintragPdf = new Button("HeftEintrag PDF");
        btnHeftEintragPdf.setOnAction(e -> exportSelectedHeftEintragToPdf());
        btnHeftEintragDrucken.setDisable(true);
        btnHeftEintragPdf.setDisable(true);
        btnHeftEintragAendern.setDisable(true);

        // ORD-SEC-01: Erfassungsschaltflächen im aktuellen Betriebsmodus sperren
        btnHeftErfassen.setDisable(istGesperrt(Schreibeinstieg.HEFT_ANLEGEN));
        btnHeftEintragErfassen.setDisable(istGesperrt(Schreibeinstieg.HEFTEINTRAG_ANLEGEN));

        btnZoomIn.setOnAction(e -> {
            if (fitToWindow) {
                zoomFactor = calculateFitZoom();
                fitToWindow = false;
            }
            zoomFactor *= 1.25;
            updateImageView();
        });

        btnZoomOut.setOnAction(e -> {
            if (fitToWindow) {
                zoomFactor = calculateFitZoom();
                fitToWindow = false;
            }
            zoomFactor /= 1.25;
            updateImageView();
        });

        btnFit.setOnAction(e -> {
            fitToWindow = true;
            updateImageView();
        });

        btnRotateLeft.setOnAction(e -> {
            rotationAngle -= 90;
            updateImageView();
        });

        btnRotateRight.setOnAction(e -> {
            rotationAngle += 90;
            updateImageView();
        });

        btnStartSeitenmarkierung.setOnAction(e -> {
            if (aktuellerBildIndex < 0) return;
            markierteStartSeite = aktuellerBildIndex + 1;
            markierteEndeSeite = null;
            updateSeitenmarkierung();
        });

        btnEndeSeitenmarkierung.setOnAction(e -> {
            if (aktuellerBildIndex < 0) return;

            if (markierteStartSeite == null) {
                markierteStartSeite = aktuellerBildIndex + 1;
                markierteEndeSeite = aktuellerBildIndex + 1;
            } else {
                markierteEndeSeite = aktuellerBildIndex + 1;

                if (markierteEndeSeite < markierteStartSeite) {
                    int temp = markierteStartSeite;
                    markierteStartSeite = markierteEndeSeite;
                    markierteEndeSeite = temp;
                }
            }

            updateSeitenmarkierung();
        });

        btnInhaltPdf.setOnAction(e -> exportSelectedInhaltToPdf());
        btnInhaltPrint.setOnAction(e -> printSelectedInhalt());

        ToolBar werkzeuge = new ToolBar(btnZoomIn, btnZoomOut, btnFit,
                senkrechterTrenner(), btnRotateLeft, btnRotateRight, senkrechterTrenner(),
                aktionsgruppe("Markieren", btnStartSeitenmarkierung, btnEndeSeitenmarkierung),
                aktionsgruppe("Heft", btnHeftErfassen, btnHeftAendern, btnHeftLoeschen, btnHeftDrucken, btnHeftPdf),
                aktionsgruppe("Hefteintrag", btnHeftEintragErfassen, btnHeftEintragAendern,
                        btnHeftEintragDrucken, btnHeftEintragPdf),
                aktionsgruppe("Inhalt", btnInhaltPrint, btnInhaltPdf));
        werkzeuge.getStyleClass().add(Stilklassen.WERKZEUGLEISTE);
        return new VBox(werkzeuge);
    }

    private static MenuButton aktionsgruppe(String titel, Button... aktionen) {
        MenuButton gruppe = new MenuButton(titel);
        for (Button aktion : aktionen) {
            MenuItem eintrag = new MenuItem();
            eintrag.textProperty().bind(aktion.textProperty());
            eintrag.disableProperty().bind(aktion.disableProperty());
            eintrag.setOnAction(e -> aktion.fire());
            gruppe.getItems().add(eintrag);
        }
        return gruppe;
    }

    private void heftLoeschen() {
        if (!schreibenErlaubt(Schreibeinstieg.HEFT_LOESCHEN)) {
            return;
        }

        Heft heft = heftListView.getSelectionModel().getSelectedItem();

        if (heft == null) {
            showAlert("Hinweis", "Bitte zuerst ein Heft auswählen.");
            return;
        }

        boolean hatEintraege;
        try {
            hatEintraege = heftEintragRepository.hatEintraegeZuHeft(heft.getHeftID());
        } catch (RuntimeException pruefFehler) {
            // ORD-SEC-02b (ORD-006/022): ohne bestimmtes Pruefergebnis kein Loeschen
            SchreibfehlerAnzeige.zeige(null, "Heft löschen", pruefFehler);
            return;
        }
        if (hatEintraege) {
            showAlert("Fehler", "Heft kann nicht gelöscht werden, solange noch HeftEinträge vorhanden sind.");
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Heft löschen");
        confirm.setHeaderText(null);
        confirm.setContentText("Soll das ausgewählte Heft wirklich gelöscht werden?");

        Optional<ButtonType> result = confirm.showAndWait();

        if (result.isEmpty() || result.get() != ButtonType.OK) {
            return;
        }

        try {
            heftRepository.delete(heft.getHeftID());

            int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);
            heftListView.getItems().setAll(heftRepository.findByBand(bandId));
            heftListView.getSelectionModel().clearSelection();

            tblHeftEintraege.getItems().clear();
            lstInhalteDetail.getItems().clear();

            resetSeitenmarkierung();

            showAlert("Erfolg", "Heft wurde gelöscht.");

        } catch (Exception e) {
            SchreibfehlerAnzeige.zeige(null, "Heft löschen", e);
        }
    }

    private HBox createImageNavigationBar() {
        btnErsteSeite = new Button("⏮");
        btnZurueck = new Button("← Zurück");
        btnWeiter = new Button("Weiter →");
        btnLetzteSeite = new Button("⏭");

        lblSeitenstand = new Label("0 / 0");
        lblSeitenstand.setTooltip(new Tooltip("Klicken, um eine logische Seite einzugeben"));

        txtSeiteDirekt = new TextField();
        txtSeiteDirekt.setPrefWidth(60);
        txtSeiteDirekt.setVisible(false);
        txtSeiteDirekt.setManaged(false);

        lblSeitenstand.setOnMouseClicked(e -> {
            if (aktuelleBildliste.isEmpty()) return;

            txtSeiteDirekt.setText(angezeigteLogischeSeite);
            lblSeitenstand.setVisible(false);
            lblSeitenstand.setManaged(false);

            txtSeiteDirekt.setVisible(true);
            txtSeiteDirekt.setManaged(true);
            txtSeiteDirekt.requestFocus();
            txtSeiteDirekt.selectAll();
        });

        txtSeiteDirekt.setOnAction(e -> {
            String eingabe = txtSeiteDirekt.getText() != null
                    ? txtSeiteDirekt.getText().trim()
                    : "";

            int ziel = QuellenAuswahl.logischesSprungziel(eingabe, aktuelleBildliste, this::findeDateinameZuLogischerSeite);
            boolean gesprungen = ziel >= 0;
            if (gesprungen) {
                wechsleAufBandEbeneFuerFreieNavigation();
                aktuellerBildIndex = ziel;
                ladeAktuellesBild();
            }

            if (!gesprungen && !eingabe.isBlank()) {
                showAlert("Hinweis", "Seite '" + eingabe + "' wurde nicht gefunden.");
            }

            txtSeiteDirekt.setVisible(false);
            txtSeiteDirekt.setManaged(false);
            lblSeitenstand.setVisible(true);
            lblSeitenstand.setManaged(true);
        });

        Button minusZehn = sprungTaste(-10);
        Button minusFuenf = sprungTaste(-5);
        Button plusFuenf = sprungTaste(5);
        Button plusZehn = sprungTaste(10);
        btnErsteSeite.setAccessibleText("Erste Seite im Bereich");
        btnLetzteSeite.setAccessibleText("Letzte Seite im Bereich");
        txtSeiteDirekt.setAccessibleText("Logische Seite");
        btnZurueck.setOnAction(e -> zeigeVorherigesBild());
        btnWeiter.setOnAction(e -> zeigeNaechstesBild());

        btnErsteSeite.setOnAction(e -> springeImBereich(Integer.MIN_VALUE));
        btnLetzteSeite.setOnAction(e -> springeImBereich(Integer.MAX_VALUE));

        HBox bildNavigation = new HBox(6, btnErsteSeite, minusZehn, minusFuenf, btnZurueck,
                lblSeitenstand, txtSeiteDirekt, btnWeiter, plusFuenf, plusZehn, btnLetzteSeite);
        bildNavigation.getStyleClass().add("ord-seitennavigation");
        return bildNavigation;
    }

    private Button sprungTaste(int schritt) {
        Button taste = new Button((schritt < 0 ? "−" : "+") + Math.abs(schritt));
        taste.setAccessibleText(Math.abs(schritt) + (schritt < 0 ? " Seiten zurück" : " Seiten vor"));
        taste.setOnAction(e -> springeImBereich(schritt));
        (schritt < 0 ? spruengeZurueck : spruengeWeiter).add(taste);
        return taste;
    }

    private void springeImBereich(int schritt) {
        zeigeSeitenstandLabel();
        int ziel = QuellenAuswahl.sprungziel(aktuellerBildIndex, schritt, getAktiverBereichVon(),
                getAktiverBereichBis(), aktuelleBildliste.size());
        if (ziel >= 0 && ziel != aktuellerBildIndex) {
            aktuellerBildIndex = ziel;
            ladeAktuellesBild();
        }
    }

    private ScrollPane createImageViewer() {
        imageView = new ImageView(currentImage);
        imageView.setPreserveRatio(true);
        imageView.setSmooth(true);
        imageView.setCursor(javafx.scene.Cursor.HAND);

        Tooltip imageTooltip = new Tooltip("Doppelklick öffnet die Detailansicht");
        imageTooltip.setShowDelay(javafx.util.Duration.millis(200));
        Tooltip.install(imageView, imageTooltip);

        imageView.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) {
                openDocumentWindow();
            }
        });

        StackPane bildflaeche = new StackPane(new javafx.scene.Group(imageView));
        bildflaeche.getStyleClass().add("ord-bildflaeche");
        ScrollPane scrollPane = new ScrollPane(bildflaeche);
        bildflaeche.minWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> scrollPane.getViewportBounds().getWidth(), scrollPane.viewportBoundsProperty()));
        bildflaeche.minHeightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> scrollPane.getViewportBounds().getHeight(), scrollPane.viewportBoundsProperty()));
        scrollPane.setPannable(true);

        scrollPane.setOnScroll(event -> {
            if (event.getDeltaY() < 0) {
                zeigeNaechstesBild();
            } else if (event.getDeltaY() > 0) {
                zeigeVorherigesBild();
            }
        });

        scrollPane.viewportBoundsProperty().addListener((obs, oldBounds, newBounds) -> updateImageView());

        return scrollPane;
    }

    private VBox createOcrPane() {

        Label lblOcrTitel = new Label("OCR-Text zur Seite");
        lblOcrTitel.getStyleClass().add(Stilklassen.FELDTITEL);

        Button btnOcrKopieren = new Button("OCR kopieren");
        btnOcrKopieren.setTooltip(new Tooltip("OCR-Text der aktuellen Seite in die Zwischenablage kopieren"));

        Button btnOcrImportieren = new Button("OCR importieren...");
        btnOcrImportieren.setTooltip(
                new Tooltip("Extern erzeugten OCR-Text aus einer TXT-Datei übernehmen")
        );

        btnOcrImportieren.setDisable(istGesperrt(Schreibeinstieg.OCR_IMPORT));

        btnOcrImportieren.setOnAction(e -> {

            if (!schreibenErlaubt(Schreibeinstieg.OCR_IMPORT)
                    || !ocrEinstiegFreigegeben("OCR importieren")) {
                return;
            }

            Stage ownerStage =
                    (Stage) btnOcrImportieren
                            .getScene()
                            .getWindow();

            try {
                // ORD-DATA-01b.13: Dateiauswahl und Rueckfrage unterbrechen den Ablauf; die gemeinsame Freigabe
                // wird danach unmittelbar vor dem Schreiben erneut geprueft.
                Optional<OcrTxtImport> vorbereitet = OcrFreigabeAblauf.freigegebenNach(
                        () -> bereiteOcrTxtImportVor(ownerStage),
                        () -> ocrEinstiegFreigegeben("OCR importieren")
                );

                if (vorbereitet.isEmpty()) {
                    return;
                }

                SeitenOCR neuesOcr = vorbereitet.get().ocr();
                String dateiname = neuesOcr.getDateiname();

                if (vorbereitet.get().ersetzen()) {

                    // ORD-SEC-02b (E7): manuelle Korrektur bleibt erhalten und wird gekennzeichnet
                    boolean korrekturGekennzeichnet;
                    try {
                        korrekturGekennzeichnet = seitenOCRRepository.ersetzeOriginalOcr(neuesOcr);
                    } catch (RuntimeException schreibfehler) {
                        SchreibfehlerAnzeige.zeige(null, "OCR-Import", schreibfehler);
                        aktualisiereOcrAnzeige();
                        return;
                    }
                    aktualisiereOcrAnzeige();
                    zeigeStatusKurz("Original-OCR wurde ersetzt: " + dateiname
                            + (korrekturGekennzeichnet
                            ? " – vorhandene manuelle Korrektur erhalten, bitte pruefen." : ""));
                    zeigeSeitenabweichung(neuesOcr);

                } else {

                    SeitenOCRRepository.ImportErgebnis importErgebnis;
                    try {
                        importErgebnis = seitenOCRRepository.importiereTxt(neuesOcr);
                    } catch (RuntimeException schreibfehler) {
                        SchreibfehlerAnzeige.zeige(null, "OCR-Import", schreibfehler);
                        aktualisiereOcrAnzeige();
                        return;
                    }
                    aktualisiereOcrAnzeige();
                    zeigeStatusKurz(importErgebnis == SeitenOCRRepository.ImportErgebnis.ORIGINAL_BEHALTEN
                            ? "Vorhandenes OCR unveraendert beibehalten: " + dateiname
                            : "Externes OCR wurde gespeichert: " + dateiname);
                    zeigeSeitenabweichung(neuesOcr);
                }

            } catch (Exception ex) {
                ex.printStackTrace();

                showAlert(
                        "OCR-Import",
                        "Die TXT-Datei konnte nicht gelesen werden.\n\n"
                                + ex.getMessage()
                );
            }
        });

        Button btnOcrKorrigieren = new Button("Korrigierte Fassung bearbeiten...");
        btnOcrKorrigieren.setTooltip(new Tooltip("Korrigierte OCR-Fassung der aktuellen Seite bearbeiten"));
        btnOcrKorrigieren.setDisable(istGesperrt(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN));

        btnOcrTrefferZurueck = new Button("←");
        btnOcrTrefferWeiter = new Button("→");

        btnOcrTrefferZurueck.setMinWidth(34);
        btnOcrTrefferWeiter.setMinWidth(34);

        btnOcrTrefferZurueck.setPrefWidth(34);
        btnOcrTrefferWeiter.setPrefWidth(34);

        btnOcrTrefferZurueck.setDisable(true);
        btnOcrTrefferWeiter.setDisable(true);

        btnOcrTrefferZurueck.setTooltip(new Tooltip("Vorherigen Treffer auf dieser OCR-Seite markieren"));
        btnOcrTrefferWeiter.setTooltip(new Tooltip("Nächsten Treffer auf dieser OCR-Seite markieren"));

        btnOcrTrefferZurueck.setOnAction(e -> markiereVorherigenOcrTreffer());
        btnOcrTrefferWeiter.setOnAction(e -> markiereNaechstenOcrTreffer());

        btnOcrKopieren.setOnAction(e -> {

            if (txtOcrText == null || txtOcrText.getText() == null || txtOcrText.getText().isBlank()) {
                zeigeStatusKurz("Kein OCR-Text zum Kopieren vorhanden.");
                return;
            }

            ClipboardContent content = new ClipboardContent();
            content.putString(txtOcrText.getText());

            Clipboard.getSystemClipboard().setContent(content);

            zeigeStatusKurz("OCR-Text wurde in die Zwischenablage kopiert.");
        });

        btnOcrKorrigieren.setOnAction(e -> {

            if (aktuelleSeitenOCR == null || aktuelleSeitenOCR.getSeitenOCRID() <= 0) {
                zeigeStatusKurz("Keine OCR-Daten zum Bearbeiten vorhanden.");
                return;
            }

            zeigeOcrKorrekturDialog(aktuelleSeitenOCR);
        });

        lblOcrInfo = new Label("Keine OCR-Daten geladen");
        // ORD-R03: 11 px auf Mindestgroesse 12 px angehoben (Designhandbuch §3)
        lblOcrInfo.getStyleClass().addAll(Stilklassen.HINWEIS, Stilklassen.KURSIV);

        lblOcrTrefferInfo = new Label("");
        lblOcrTrefferInfo.getStyleClass().add("ord-treffer-info");

        txtOcrText = new TextArea();
        txtOcrText.setEditable(false);
        txtOcrText.setWrapText(true);
        txtOcrText.setPromptText("Für diese Seite ist noch kein OCR-Text vorhanden.");

        txtOcrText.getStyleClass().add(Stilklassen.OCR_TEXT);


        ToolBar ocrHeader = new ToolBar(
                btnOcrKopieren,
                btnOcrImportieren,
                btnOcrKorrigieren,
                btnOcrTrefferZurueck,
                btnOcrTrefferWeiter
        );



        ocrHeader.getStyleClass().add("ord-ocr-kopf");

        VBox ocrPane = new VBox(6, lblOcrTitel, lblOcrInfo, lblOcrTrefferInfo, txtOcrText, ocrHeader);
        ocrPane.setPadding(new Insets(8));
        ocrPane.setPrefWidth(560);


        VBox.setVgrow(txtOcrText, Priority.ALWAYS);

        ocrPane.getStyleClass().add("ord-ocr-bereich");

        return ocrPane;
    }

    private void zeigeOcrKorrekturDialog(SeitenOCR ocr) {
        if (!schreibenErlaubt(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN)) {
            return;
        }

        if (ocr == null || ocr.getSeitenOCRID() <= 0) {
            zeigeStatusKurz("Keine OCR-Daten zum Bearbeiten vorhanden.");
            return;
        }

        Stage dialog = new Stage();
        dialog.setTitle("OCR-Korrektur bearbeiten");
        dialog.initModality(Modality.APPLICATION_MODAL);

        Label lblOriginal = new Label("Original-OCR");
        lblOriginal.getStyleClass().add(Stilklassen.FELDTITEL);

        TextArea txtOriginal = new TextArea();
        txtOriginal.setEditable(false);
        txtOriginal.setWrapText(true);
        txtOriginal.setText(ocr.getOcrText() != null ? ocr.getOcrText() : "");
        txtOriginal.getStyleClass().add(Stilklassen.OCR_TEXT);

        Label lblKorrigiert = new Label("Korrigierte Fassung");
        lblKorrigiert.getStyleClass().add(Stilklassen.FELDTITEL);

        TextArea txtKorrigiert = new TextArea();
        txtKorrigiert.setWrapText(true);
        txtKorrigiert.setText(
                ocr.getOcrTextKorrigiert() != null && !ocr.getOcrTextKorrigiert().isBlank()
                        ? ocr.getOcrTextKorrigiert()
                        : (ocr.getOcrText() != null ? ocr.getOcrText() : "")
        );
        txtKorrigiert.getStyleClass().add(Stilklassen.OCR_TEXT);

        VBox originalBox = new VBox(5, lblOriginal, txtOriginal);
        VBox korrigiertBox = new VBox(5, lblKorrigiert, txtKorrigiert);

        HBox textBereich = new HBox(10, originalBox, korrigiertBox);

        originalBox.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        korrigiertBox.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        textBereich.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        HBox.setHgrow(originalBox, Priority.ALWAYS);
        HBox.setHgrow(korrigiertBox, Priority.ALWAYS);

        VBox.setVgrow(txtOriginal, Priority.ALWAYS);
        VBox.setVgrow(txtKorrigiert, Priority.ALWAYS);
        VBox.setVgrow(textBereich, Priority.ALWAYS);
        Button btnSpeichern = new Button("Speichern");
        Button btnAbbrechen = new Button("Abbrechen");

        btnSpeichern.setOnAction(e -> {
            // ORD-SEC-02b (ORD-020): Modell und Erfolgsmeldung erst nach nachgewiesener Speicherung;
            // bei Fehler bleibt der Dialog mit der ungespeicherten Fassung offen.
            String neueFassung = txtKorrigiert.getText();
            try {
                seitenOCRRepository.updateKorrigiertenText(ocr.getSeitenOCRID(), neueFassung);
            } catch (RuntimeException fehler) {
                SchreibfehlerAnzeige.zeige(dialog, "OCR-Korrektur", fehler);
                if (!SchreibfehlerAnzeige.istGespeichert(fehler)) {
                    return;
                }
            }

            ocr.setOcrTextKorrigiert(neueFassung);
            ocr.setOcrKorrekturStatus(neueFassung == null || neueFassung.isBlank() ? "leer" : "korrigiert");
            aktuelleSeitenOCR = ocr;

            aktualisiereOcrAnzeige();

            zeigeStatusKurz("Korrigierte OCR-Fassung wurde gespeichert.");
            dialog.close();
        });

        btnAbbrechen.setOnAction(e -> dialog.close());

        HBox buttonLeiste = new HBox(
                8,
                btnSpeichern,
                btnAbbrechen
        );
        buttonLeiste.setAlignment(Pos.CENTER_RIGHT);

        VBox root = new VBox(10, textBereich, buttonLeiste);
        root.setPadding(new Insets(10));
        root.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        Scene scene = new Scene(root, 1000, 650);
        dialog.setScene(scene);

        dialog.setOnShown(e -> {
            txtKorrigiert.requestFocus();
            txtKorrigiert.positionCaret(0);
        });

        dialog.showAndWait();
    }

    /** Aufrufer, die unmittelbar im Baum weiternavigieren, erhalten weiterhin den synchronen Ablauf. */
    private void waehleGebietSynchron(String gebiet) {
        boolean vorher = navigationSynchron;
        navigationSynchron = true;
        try {
            if (gebietsLader.laedt() && bandAuswahl.getItems().isEmpty()
                    && Objects.equals(gebiet, gebietListView.getSelectionModel().getSelectedItem())) {
                wechsleGebiet(gebiet);
            } else {
                gebietListView.getSelectionModel().select(gebiet);
            }
        } finally {
            navigationSynchron = vorher;
        }
    }

    private void wechsleGebiet(String gebiet) {
        gebietsLader.verwerfe();
        bandAuswahl.getSelectionModel().clearSelection();
        bandAuswahl.setValue(null);
        bandAuswahl.getItems().clear();
        bandAuswahl.setDisable(true);
        quellenAuswahl.waehle(QuellenAuswahl.Ebene.GEBIET, gebiet, QuellenAuswahl.Ursprung.KOPF);
        bandAuswahl.setPromptText(gebiet == null ? "Band wählen" : "Wird geladen …");
        aktuellesGebiet = gebiet;
        aktualisiereKontextpfad();
        resetSeitenmarkierung();
        leereBandAnzeige();
        if (gebiet == null) {
            updateStatusLabel(0);
        } else if (navigationSynchron) {
            ladeBandauswahl(gebiet);
        } else {
            statusLabel.setText("Gebiet wird geladen: " + gebiet);
            gebietsLader.lade(pruefe -> quelleRepository.ladeBandNavigation(gebiet), baende -> {
                setzeBandauswahl(baende);
                updateStatusLabel(anzahlHauptbaende());
                if (!bandAuswahl.getItems().isEmpty()) bandAuswahl.getSelectionModel().selectFirst();
            }, fehler -> zeigeBandauswahlFehler(gebiet, fehler));
        }
    }

    private void zeigeBandauswahlFehler(String gebiet, Throwable fehler) {
        Lesefehler.melde("Bände", fehler);
        bandAuswahl.getItems().clear();
        bandAuswahl.setPromptText("Laden fehlgeschlagen");
        bandAuswahl.setDisable(false);
        statusLabel.setText("Bände konnten nicht geladen werden.");
        Listenzustand.setze(heftListView, Listenzustand.fehler("Bände konnten nicht geladen werden.",
                () -> wechsleGebiet(gebiet)));
    }

    private BandVorschau ladeBandVorschau(String gebiet, BandNavigationEintrag band, Runnable pruefe)
            throws java.io.IOException, java.sql.SQLException {
        int bandId = band.getQuelleId();
        List<Heft> hefte = heftRepository.ladeHefte(bandId);
        pruefe.run();
        List<File> bilder = loadBilder(gebiet, band);
        pruefe.run();
        if (bilder.isEmpty()) {
            return new BandVorschau(hefte, bilder, null, null, null, null);
        }

        File ersteSeite = bilder.getFirst();
        Image bild;
        try (var eingabe = java.nio.file.Files.newInputStream(ersteSeite.toPath())) {
            bild = new Image(eingabe);
        }
        if (bild.isError()) {
            throw new java.io.IOException("Seitenbild konnte nicht gelesen werden: " + ersteSeite.getName(),
                    bild.getException());
        }
        pruefe.run();
        var mapping = seitenMappingRepository.ladeMappingAnzeige(bandId, ersteSeite.getName());
        pruefe.run();
        SeitenOCR ocr = null;
        String mehrdeutig = null;
        try {
            ocr = seitenOCRRepository.ladeOcrSeite(bandId, ersteSeite.getName());
        } catch (SeitenOCRRepository.MehrdeutigeZuordnung e) {
            mehrdeutig = e.getMessage();
        }
        return new BandVorschau(hefte, bilder, bild, mapping, ocr, mehrdeutig);
    }


    private void leereBandAnzeige() {
        statusPause.stop();
        quellenAuswahl.waehle(QuellenAuswahl.Ebene.BAND, null, QuellenAuswahl.Ursprung.KOPF);
        eintraegeLader.verwerfe();
        inhalteLader.verwerfe();
        gesuchterTreffer = null;
        Listenzustand.setze(heftListView, Listenzustand.keineAuswahl("Bitte einen Band wählen."));
        Listenzustand.setze(tblHeftEintraege, Listenzustand.keineAuswahl("Bitte ein Heft wählen."));
        Listenzustand.setze(lstInhalteDetail, Listenzustand.keineAuswahl("Bitte einen Hefteintrag wählen."));
        aktuellerBandNavigationEintrag = null;
        aktualisiereKontextpfad();

        heftListView.getSelectionModel().clearSelection();
        tblHeftEintraege.getSelectionModel().clearSelection();
        lstInhalteDetail.getSelectionModel().clearSelection();
        heftListView.getItems().clear();
        aktuelleHeftEintragListe.clear();
        tblHeftEintraege.getItems().clear();
        lstInhalteDetail.getItems().clear();

        aktuellesBand = null;
        aktuelleBildliste.clear();
        aktuellerBildIndex = -1;
        currentImage = null;
        imageView.setImage(null);
        lblBandTitel.setText("Kein Band gewählt");
        lblAktuellerInhalt.setText("Kein Inhaltseintrag auf dieser Seite");
        lblForschungsnotiz.setText("");
        updateNavigationState();

        updateOutputButtons();
        aktualisiereOcrAnzeige();
    }

    /** Bestehende Aufrufer können unmittelbar nach der Wahl zu Heft oder Seite weiternavigieren. */
    private void waehleBandSynchron(BandNavigationEintrag band) {
        boolean vorher = navigationSynchron;
        navigationSynchron = true;
        try {
            if (bandAuswahl.getValue() == band && aktuellerBandNavigationEintrag == null) {
                wechsleBand(band);
            } else {
                bandAuswahl.getSelectionModel().select(band);
            }
        } finally {
            navigationSynchron = vorher;
        }
    }

    private void wechsleBand(BandNavigationEintrag eintrag) {
        String gebiet = aktuellesGebiet;
        leereBandAnzeige();
        quellenAuswahl.waehle(QuellenAuswahl.Ebene.BAND, eintrag.getQuelleId(), QuellenAuswahl.Ursprung.KOPF);

        aktualisiereKontextpfad();
        Listenzustand.setze(heftListView, Listenzustand.laedt("Band wird geladen …"));
        String bandTitel = gebiet + " - " + eintrag.getJahr()
                + (eintrag.istUnterband() ? " - " + eintrag.getTitel() : "");
        lblBandTitel.setText(bandTitel);

        if (navigationSynchron) {
            gebietsLader.verwerfe();
            try {
                setzeBandAnzeige(eintrag, bandTitel, ladeBandVorschau(gebiet, eintrag, () -> {}));
            } catch (java.io.IOException | java.sql.SQLException e) {
                zeigeBandLadefehler(eintrag);
                Lesefehler.melde("Band", e);
            }
        } else {
            statusLabel.setText("Jahr/Band wird geladen: " + bandTitel);
            gebietsLader.lade(pruefe -> ladeBandVorschau(gebiet, eintrag, pruefe),
                    vorschau -> setzeBandAnzeige(eintrag, bandTitel, vorschau),
                    fehler -> {
                        Lesefehler.melde("Band", fehler);
                        zeigeBandLadefehler(eintrag);
                        statusLabel.setText("Jahr/Band konnte nicht geladen werden.");
                    });
        }
    }

    private void zeigeBandLadefehler(BandNavigationEintrag eintrag) {
        Listenzustand.setze(heftListView, Listenzustand.fehler("Band konnte nicht geladen werden.",
                () -> wechsleBand(eintrag)));
    }

    private void setzeBandAnzeige(BandNavigationEintrag eintrag, String anzeige, BandVorschau vorschau) {
        aktuellerBandNavigationEintrag = eintrag;
        aktuellesBand = eintrag.getAnzeigeText();
        lblAktuellerInhalt.setText("Kein HeftEintrag ausgewählt");
        int bandId = eintrag.getQuelleId();
        List<Heft> hefte = vorschau.hefte();
        Listenzustand.setze(heftListView, Listenzustand.leer("Keine Hefte vorhanden."));
        heftListView.getItems().setAll(hefte);

        List<File> bilder = vorschau.bilder();

        if (!bilder.isEmpty()) {

            for (File bild : bilder) {
                aktuelleBildliste.add(bild.toPath());
            }

            aktuellerBildIndex = 0;
            zeigeBild(vorschau.bild(), vorschau.mapping()::logischeSeite);
            leereOcrAnzeige();
            zeigeOcrSeite(bilder.getFirst().getName(), vorschau.ocr(), vorschau.ocrMehrdeutig());
            MappingStatus mappingStatus = mappingStatus(bilder.size(), vorschau.mapping().anzahl());

            if (mappingStatus == MappingStatus.NICHT_VORHANDEN
                    && istGesperrt(Schreibeinstieg.GRUNDMAPPING)) {

                // ORD-SEC-01: Kein automatisches Schreiben bei Bandauswahl im Modus NUR LESEN.
                SicherheitsKontext.aktuell().schreibSperre()
                        .protokolliereAbweisung(Schreibeinstieg.GRUNDMAPPING);
                zeigeStatusKurz(
                        bilder.size()
                                + " Bilder geladen: "
                                + anzeige
                                + " – Grundmapping fehlt (im Modus "
                                + SicherheitsKontext.aktuell().modus().anzeige()
                                + " nicht erstellt)"
                );

            } else if (mappingStatus == MappingStatus.NICHT_VORHANDEN && hatMehrjahreszeitraum(eintrag)) {
                zeigeStatusKurz("Grundmapping fehlt. Bitte die Ergaenzung im Seitenmapping-Dialog bestaetigen.");
            } else if (mappingStatus == MappingStatus.NICHT_VORHANDEN) {

                // ORD-DATA-01b.3: Band und Dateiliste gemeinsam beim Ausloesen erfassen
                boolean gestartet = starteInitialMappingImHintergrund(
                        GrundmappingAuftrag.erfasse(bandId, aktuelleBildliste),
                        () -> {
                            ladeAktuellesBild();

                            zeigeStatusKurz(
                                    bilder.size()
                                            + " Bilder geladen und Grundmapping erstellt: "
                                            + anzeige
                            );
                        }
                );
                if (!gestartet) {
                    // ORD-DATA-01b.4: anderer Auftrag laeuft; nach dessen Abschluss neu bewertet
                    zeigeStatusKurz(bilder.size() + " Bilder geladen: " + anzeige
                            + " – Grundmapping folgt nach Abschluss des laufenden Grundmappings");
                }

            } else {

                zeigeStatusKurz(
                        bilder.size()
                                + " Bilder geladen: "
                                + anzeige
                );
            }

        } else {

            aktualisiereOcrAnzeige();

            zeigeStatusKurz(
                    "Keine Bilder gefunden: "
                            + anzeige
            );
        }
    }

    private void configureSelectionListeners() {
        gebietListView.getSelectionModel().selectedItemProperty()
                .addListener((obs, alt, neu) -> wechsleGebiet(neu));
        bandAuswahl.valueProperty().addListener((obs, alt, neu) -> {
            if (neu != null) {
                wechsleBand(neu);
            } else if (alt != null) {
                gebietsLader.verwerfe();
                leereBandAnzeige();
            }
        });

        heftListView.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {
            Integer id = neu == null ? null : neu.getHeftID();
            boolean suche = gesuchterTreffer != null && Objects.equals(id, gesuchterTreffer.heftId());
            if (!suche) gesuchterTreffer = null;
            var ursprung = suche ? QuellenAuswahl.Ursprung.SUCHE : QuellenAuswahl.Ursprung.EXPLORER;
            if (!quellenAuswahl.waehle(QuellenAuswahl.Ebene.HEFT, id, ursprung)) return;

            ladeHefteintraege(neu);
            if (neu != null) springeZuSeite(neu.getSeiteVon());
            aktualisiereKontextpfad();
            setzeNavigationsgrenzen();
            updateOutputButtons();
        });

        tblHeftEintraege.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {
            Integer id = neu == null ? null : neu.getHeftEintragID();
            var ursprung = gesuchterTreffer != null && Objects.equals(id, gesuchterTreffer.heftEintragId())
                    ? QuellenAuswahl.Ursprung.SUCHE : QuellenAuswahl.Ursprung.EXPLORER;
            if (!quellenAuswahl.waehle(QuellenAuswahl.Ebene.HEFTEINTRAG, id, ursprung)) return;

            ladeInhalte(neu);
            if (neu != null) springeZuSeite(neu.getSeiteVon());
            String notiz = neu == null ? null : neu.getForschungsnotiz();
            lblForschungsnotiz.setText(notiz == null || notiz.isBlank() ? "" : "Notiz: " + notiz);
            lblAktuellerInhalt.setText(neu == null ? "Kein Hefteintrag ausgewählt" : "Hefteintrag: " + neu.getTitel());
            aktualisiereKontextpfad();
            setzeNavigationsgrenzen();
            updateOutputButtons();
        });
    }

    private void ladeHefteintraege(Heft heft) {
        eintraegeLader.verwerfe();
        aktuelleHeftEintragListe.clear();
        tblHeftEintraege.getItems().clear();
        ladeInhalte(null);
        lblForschungsnotiz.setText("");
        if (heft == null) {
            gesuchterTreffer = null;
            Listenzustand.setze(tblHeftEintraege, Listenzustand.keineAuswahl("Bitte ein Heft wählen."));
            return;
        }
        aktualisiereTypfilter();
        Listenzustand.setze(tblHeftEintraege, Listenzustand.laedt("Hefteinträge werden geladen …"));
        eintraegeLader.lade(pruefe -> heftEintragRepository.findByHeft(heft.getHeftID()), liste -> {
            Listenzustand.setze(tblHeftEintraege, Listenzustand.leer("Keine Hefteinträge vorhanden."));
            aktuelleHeftEintragListe.clear();
            aktuelleHeftEintragListe.addAll(liste);
            aktualisiereTypfilter();
            wendeTypfilterAn();
            waehleGesuchtenHeftEintrag();
        }, fehler -> {
            gesuchterTreffer = null;
            Listenzustand.setze(tblHeftEintraege, Listenzustand.fehler("Hefteinträge konnten nicht geladen werden.",
                    () -> ladeHefteintraege(heft)));
        });
    }

    private void springeZuSeite(int seite) {
        if (seite < 1 || seite > aktuelleBildliste.size() || seite == aktuellerBildIndex + 1) return;
        quellenAuswahl.waehle(QuellenAuswahl.Ebene.SEITE, seite, quellenAuswahl.ursprung());
        aktuellerBildIndex = seite - 1;
        ladeAktuellesBild();
    }

    private void wechsleAufBandEbeneFuerFreieNavigation() {
        quellenAuswahl.waehle(QuellenAuswahl.Ebene.HEFT, null, QuellenAuswahl.Ursprung.DOKUMENT);
        ladeHefteintraege(null);
        lstInhalteDetail.getSelectionModel().clearSelection();
        tblHeftEintraege.getSelectionModel().clearSelection();
        heftListView.getSelectionModel().clearSelection();

        lstInhalteDetail.getItems().clear();
        lblForschungsnotiz.setText("");
        lblAktuellerInhalt.setText("Kein HeftEintrag ausgewählt");

        aktualisiereKontextpfad();
        updateOutputButtons();
    }


    private int ermittleBandId(String gebiet, String band) {
        if (gebiet == null || gebiet.isBlank() || band == null || band.isBlank()) {
            return 0;
        }

        if (aktuellerBandNavigationEintrag != null
                && aktuellesGebiet != null
                && Objects.equals(aktuellesGebiet, gebiet)) {

            return aktuellerBandNavigationEintrag.getQuelleId();
        }

        return quelleRepository.findBandId(gebiet, band);
    }

    private void configureKeyboardNavigation(BorderPane root) {
        root.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getTarget() instanceof TextInputControl
                    || gebietListView.isFocused() || bandAuswahl.isFocused()
                    || heftListView.isFocused() || tblHeftEintraege.isFocused()
                    || lstInhalteDetail.isFocused() || cmbTypFilter.isFocused()) return;
            switch (event.getCode()) {
                case LEFT -> {
                    zeigeVorherigesBild();
                    event.consume();
                }
                case RIGHT -> {
                    zeigeNaechstesBild();
                    event.consume();
                }
            }
        });
    }

    private void openDocumentWindow() {
        if (currentImage == null) {
            showAlert("Hinweis", "Es ist kein Dokumentbild geladen.");
            return;
        }

        String titel = "Postverordnung";
        if (aktuellesGebiet != null && aktuellesBand != null) {
            titel = aktuellesGebiet + " – " + aktuellesBand;
        }

        String quelle = aktuellesGebiet != null ? aktuellesGebiet : "";
        String jahr = aktuellesBand != null ? aktuellesBand : "";
        String typ = "Seite " + (aktuellerBildIndex >= 0 ? (aktuellerBildIndex + 1) : "-");

        // PDF-Vorschlag: Gebiet, Band/Jahr und historische Seite laut Mapping (nicht die Bildposition)
        String logisch = ermittleLogischeSeiteZumAktuellenBild();
        String pdfVorschlag = (aktuellesGebiet != null && aktuellesBand != null)
                ? PrintPdfService.vorschlagsname(aktuellesGebiet, aktuellesBand,
                        PrintPdfService.seitenangabe(logisch, logisch), null)
                : null;

        DocumentViewerWindow.open(
                currentImage,
                titel,
                quelle,
                jahr,
                typ,
                pdfVorschlag
        );
    }

    private void resetSeitenmarkierung(){
        markierteStartSeite = null;
        markierteEndeSeite = null;
        updateSeitenmarkierung();;
    }

    private void updateSeitenmarkierung(){
        if (lblSeitenmarkierung == null) return;

        if (markierteStartSeite == null && markierteEndeSeite == null) {
            lblSeitenmarkierung.setText("Keine Seitenmarkierung");
        } else if (markierteStartSeite != null && markierteEndeSeite == null) {
            lblSeitenmarkierung.setText("Seitenmarkierung: Startseite " + markierteStartSeite);
        } else if (markierteStartSeite != null && markierteEndeSeite != null && markierteStartSeite.equals(markierteEndeSeite)) {
            lblSeitenmarkierung.setText("Seitenmarkierung: Seite " + markierteStartSeite);
        } else {
            lblSeitenmarkierung.setText(
                    "Seitenmarkierung: Seite " + markierteStartSeite + " bis " + markierteEndeSeite
            );
        }
    }

    private void updateOutputButtons() {

        boolean inhaltSelected =
                lstInhalteDetail.getSelectionModel().getSelectedItem() != null;

        btnInhaltPrint.setDisable(!inhaltSelected);
        btnInhaltPdf.setDisable(!inhaltSelected);

        boolean heftEintragSelected =
                tblHeftEintraege.getSelectionModel().getSelectedItem() != null;

        btnHeftEintragDrucken.setDisable(!heftEintragSelected);
        btnHeftEintragPdf.setDisable(!heftEintragSelected);

        btnHeftEintragAendern.setDisable(!heftEintragSelected
                || istGesperrt(Schreibeinstieg.HEFTEINTRAG_AENDERN));
        btnInhaltseinheiten.setDisable(!heftEintragSelected);

        boolean heftSelected =
                heftListView.getSelectionModel().getSelectedItem() != null;

        btnHeftDrucken.setDisable(!heftSelected);
        btnHeftPdf.setDisable(!heftSelected);

        btnHeftAendern.setDisable(!heftSelected || istGesperrt(Schreibeinstieg.HEFT_AENDERN));
        btnHeftLoeschen.setDisable(!heftSelected || istGesperrt(Schreibeinstieg.HEFT_LOESCHEN));
    }

    // ---------------------------------------------------------------
    // ORD-SEC-01: Anbindung an den Ordinata Security Core
    // ---------------------------------------------------------------

    /**
     * Prüft einen Schreibeinstieg. Ist er gesperrt, wird die Abweisung protokolliert,
     * ein Hinweis gezeigt und false geliefert. Es werden keine Daten verändert.
     */
    private boolean schreibenErlaubt(Schreibeinstieg einstieg) {
        SchreibSperre sperre = SicherheitsKontext.aktuell().schreibSperre();
        if (sperre.istErlaubt(einstieg)) {
            return true;
        }
        sperre.protokolliereAbweisung(einstieg);
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Schreibsperre");
        alert.setHeaderText("Betriebsmodus " + SicherheitsKontext.aktuell().modus().anzeige());
        alert.setContentText(sperre.meldung(einstieg));
        alert.showAndWait();
        return false;
    }

    private static boolean istGesperrt(Schreibeinstieg einstieg) {
        return !Schreibschutz.istErlaubt(einstieg);
    }

    private static void sperreMenue(MenuItem item, Schreibeinstieg einstieg) {
        if (istGesperrt(einstieg)) {
            item.setDisable(true);
        }
    }

    private void zeigeSicherheitsstatus() {
        SicherheitsKontext k = SicherheitsKontext.aktuell();
        SicherheitsKonfiguration c = k.konfiguration();
        String protokoll = k.protokoll().istVerfuegbar()
                ? k.protokoll().aktuelleDatei().toString()
                : "NICHT VERFÜGBAR (" + k.protokoll().grundNichtVerfuegbar() + ")";

        String text = "Betriebsmodus: " + k.modus().anzeige() + "\n"
                + "Server: " + k.identitaet().servername() + "\n"
                + "Datenbank: " + k.identitaet().datenbank()
                + " (database_guid " + k.identitaet().datenbankGuid() + ")\n"
                + "Anmeldung: " + k.identitaet().anmeldung() + "\n"
                + "Konfiguration: " + c.quelle() + "\n"
                + "Bildwurzel (nur lesen): " + c.bilderWurzel() + "\n"
                + "OCR-Wurzel (nur lesen): " + c.ocrWurzel() + "\n"
                + "Exportordner: " + c.exportWurzel() + "\n"
                + "Sicherheitsprotokoll: " + protokoll + "\n"
                + "Netzzugriff: " + (k.netzWaechter().istErlaubt() ? "erlaubt" : "gesperrt") + "\n\n"
                + "Hinweis: Der Anwendungsschutz ersetzt keine Dateirechte des Betriebssystems.";

        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Sicherheitsstatus");
        alert.setHeaderText("Ordinata Security Core");
        alert.setContentText(text);
        alert.getDialogPane().setMinWidth(620);
        alert.showAndWait();
    }

    /** ORD-REST-04 (ORD-085): sichtbare Anzeige zentral gemeldeter Lesefehler; hoechstens ein Hinweis zugleich. */
    private static final java.util.concurrent.atomic.AtomicBoolean LESEFEHLER_OFFEN =
            new java.util.concurrent.atomic.AtomicBoolean();

    private static void installiereLesefehlerAnzeige() {
        Lesefehler.setzeAnzeige(text -> {
            if (!LESEFEHLER_OFFEN.compareAndSet(false, true)) {
                return;   // weitere Folgefehler waehrend eines offenen Hinweises nur protokollieren
            }
            Runnable anzeigen = () -> {
                Alert alert = new Alert(Alert.AlertType.ERROR);
                alert.setTitle("Ordinata – Lesefehler");
                alert.setHeaderText("Daten konnten nicht vollständig gelesen werden");
                alert.setContentText(text);
                alert.getDialogPane().setMinWidth(560);
                alert.setOnHidden(e -> LESEFEHLER_OFFEN.set(false));
                alert.show();
            };
            if (Platform.isFxApplicationThread()) {
                anzeigen.run();
            } else {
                Platform.runLater(anzeigen);
            }
        });
    }

    /**
     * Zeigt Sperren des Security Core, die als ungefangene Ausnahme ankommen, als Hinweis an.
     * ORD-SEC-02b: Ungefangene Schreibfehler (SchreibFehler) werden als Fehlermeldung angezeigt und
     * protokolliert sind sie bereits durch Schreibvorgang; eine Erfolgsmeldung entsteht dadurch nie.
     */
    private static void installiereFehlerbehandlung() {
        Thread.setDefaultUncaughtExceptionHandler((thread, fehler) -> {
            if (de.kluecki.ordinata.security.SchreibFehler.findeIn(fehler) != null) {
                Runnable anzeigen = () -> {
                    Alert alert = new Alert(SchreibfehlerAnzeige.istGespeichert(fehler)
                            ? Alert.AlertType.WARNING : Alert.AlertType.ERROR);
                    alert.setTitle("Ordinata – Speichern");
                    alert.setHeaderText(SchreibfehlerAnzeige.istGespeichert(fehler)
                            ? "Gespeichert, Schreibjournal unvollständig" : "Vorgang nicht (sicher) gespeichert");
                    alert.setContentText(SchreibfehlerAnzeige.text(fehler));
                    alert.getDialogPane().setMinWidth(560);
                    alert.show();
                };
                if (Platform.isFxApplicationThread()) {
                    anzeigen.run();
                } else {
                    Platform.runLater(anzeigen);
                }
                return;
            }
            SicherheitsAusnahme sa = SicherheitsAusnahme.findeIn(fehler);
            if (sa == null) {
                fehler.printStackTrace();
                return;
            }
            Runnable anzeigen = () -> {
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Ordinata Security Core");
                alert.setHeaderText("Vorgang abgebrochen – es wurden keine Daten verändert");
                alert.setContentText(sa.getMessage());
                alert.show();
            };
            if (Platform.isFxApplicationThread()) {
                anzeigen.run();
            } else {
                Platform.runLater(anzeigen);
            }
        });
    }

    private void showAlert(String titel, String text) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(titel);
        alert.setHeaderText(null);
        alert.setContentText(text);
        alert.showAndWait();
    }

    private long logZeitStart(String name) {
        long start = System.currentTimeMillis();
        System.out.println("[ZEIT START] " + name);
        return start;
    }

    private void logZeitEnde(String name, long start) {
        long dauer = System.currentTimeMillis() - start;
        System.out.println("[ZEIT ENDE ] " + name + " -> " + dauer + " ms");
    }

    private void zeigeVorherigesBild() {
        springeImBereich(-1);
    }

    private void zeigeNaechstesBild() {
        springeImBereich(1);
    }

    private void ladeAktuellesBild() {
        Path bildPfad = getAktuellerBildPfadAusListe();

        if (bildPfad == null) {
            return;
        }

        zeigeBild(new Image(bildPfad.toUri().toString()), this::ermittleLogischeSeiteZumAktuellenDateinamen);
        aktualisiereOcrAnzeige();
    }

    private void zeigeBild(Image bild, java.util.function.Supplier<String> logischeSeite) {
        currentImage = bild;
        imageView.setImage(currentImage);
        updateImageView();
        updateNavigationState(logischeSeite);
        updateInhaltAnzeige(aktuellerBildIndex + 1);
    }

    private void leereOcrAnzeige() {

        if (lblOcrTrefferInfo != null) {
            lblOcrTrefferInfo.setText("");
        }

        aktuelleOcrTrefferPositionen.clear();
        aktuelleOcrTrefferLaengen.clear();
        aktuellerOcrTrefferIndex = -1;
        aktuellerOcrSuchbegriff = null;

        if (btnOcrTrefferZurueck != null) {
            btnOcrTrefferZurueck.setDisable(true);
        }

        if (btnOcrTrefferWeiter != null) {
            btnOcrTrefferWeiter.setDisable(true);
        }

        if (txtOcrText == null) {
            return;
        }

        txtOcrText.clear();
        aktuelleSeitenOCR = null;

        if (lblOcrInfo != null) {
            lblOcrInfo.setText("Keine OCR-Daten geladen");
        }

    }

    private void aktualisiereOcrAnzeige() {
        leereOcrAnzeige();
        if (txtOcrText == null) {
            return;
        }

        if (aktuellesGebiet == null || aktuellesBand == null) {
            txtOcrText.setPromptText("Kein Gebiet oder Band ausgewählt.");

            if (lblOcrInfo != null) {
                lblOcrInfo.setText("Kein Gebiet oder Band ausgewählt");
            }

            return;
        }

        String dateiname = getAktuellerDateinameAusListe();

        if (dateiname == null || dateiname.isBlank()) {
            txtOcrText.setPromptText("Keine Bilddatei ausgewählt.");

            if (lblOcrInfo != null) {
                lblOcrInfo.setText("Keine Bilddatei ausgewählt");
            }

            return;
        }

        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            txtOcrText.setPromptText("BandID konnte nicht ermittelt werden.");

            if (lblOcrInfo != null) {
                lblOcrInfo.setText("BandID konnte nicht ermittelt werden");
            }

            return;
        }

        try {
            zeigeOcrSeite(dateiname, seitenOCRRepository.findByBandIdAndDateiname(bandId, dateiname), null);
        } catch (SeitenOCRRepository.MehrdeutigeZuordnung mehrdeutig) {
            zeigeOcrSeite(dateiname, null, mehrdeutig.getMessage());
        }
    }

    private void zeigeOcrSeite(String dateiname, SeitenOCR ocr, String mehrdeutig) {
        if (mehrdeutig != null) {
            // ORD-SEC-02c.6i: keinen von mehreren Datensätzen anzeigen oder zur Korrektur anbieten.
            txtOcrText.setPromptText(mehrdeutig);
            if (lblOcrInfo != null) {
                lblOcrInfo.setText("OCR-Zuordnung mehrdeutig | " + dateiname);
            }
            return;
        }

        aktuelleSeitenOCR = ocr;

        if (ocr == null || ocr.getOcrText() == null || ocr.getOcrText().isBlank()) {
            txtOcrText.setPromptText("Für diese Seite ist noch kein OCR-Text vorhanden.");

            if (lblOcrInfo != null) {
                lblOcrInfo.setText("OCR nicht vorhanden | " + dateiname);
            }

            return;
        }

        boolean hatKorrigiertenText =
                ocr.getOcrTextKorrigiert() != null
                        && !ocr.getOcrTextKorrigiert().isBlank();

        String text = hatKorrigiertenText
                ? ocr.getOcrTextKorrigiert()
                : ocr.getOcrText();

        txtOcrText.setText(text);

        if (lblOcrInfo != null) {

            String quelle = ocr.getOcrQuelle() != null && !ocr.getOcrQuelle().isBlank()
                    ? ocr.getOcrQuelle()
                    : "Quelle unbekannt";

            String format = ocr.getOcrFormat() != null && !ocr.getOcrFormat().isBlank()
                    ? ocr.getOcrFormat()
                    : "Format unbekannt";

            String textArt = hatKorrigiertenText
                    ? (SeitenOCRRepository.STATUS_PRUEFEN.equals(ocr.getOcrKorrekturStatus())
                        ? "OCR korrigiert – Original ersetzt, Korrektur prüfen"
                        : "OCR korrigiert")
                    : "Original-OCR";

            lblOcrInfo.setText(
                    textArt + " | " + quelle +
                            " | " + format +
                            " | " + text.length() + " Zeichen"
            );
        }
    }

    private Path getAktuellerBildPfadAusListe() {
        if (aktuelleBildliste.isEmpty()) {
            return null;
        }

        if (aktuellerBildIndex < 0 || aktuellerBildIndex >= aktuelleBildliste.size()) {
            return null;
        }

        return aktuelleBildliste.get(aktuellerBildIndex);
    }

    private String ermittleLogischeSeiteZumAktuellenDateinamen() {

        String dateiname = getAktuellerDateinameAusListe();

        if (dateiname == null || dateiname.isBlank()) {
            return null;
        }

        return findeLogischeSeiteZuDateiname(dateiname);
    }

    private String findeDateinameZuLogischerSeite(String logischeSeite) {

        if (logischeSeite == null || logischeSeite.isBlank()) {
            return null;
        }

        if (aktuellesGebiet == null || aktuellesBand == null) {
            return null;
        }

        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            return null;
        }

        return seitenMappingRepository.findDateinameByBandIdAndLogischeSeite(
                bandId,
                logischeSeite
        );
    }

    private void updateNavigationState() {
        updateNavigationState(this::ermittleLogischeSeiteZumAktuellenDateinamen);
    }

    private void setzeNavigationsgrenzen() {
        int von = getAktiverBereichVon();
        int bis = getAktiverBereichBis();
        int anzahl = aktuelleBildliste.size();
        int vorher = QuellenAuswahl.sprungziel(aktuellerBildIndex, -1, von, bis, anzahl);
        int nachher = QuellenAuswahl.sprungziel(aktuellerBildIndex, 1, von, bis, anzahl);
        boolean zurueck = vorher >= 0 && vorher != aktuellerBildIndex;
        boolean weiter = nachher >= 0 && nachher != aktuellerBildIndex;
        if (btnZurueck != null) btnZurueck.setDisable(!zurueck);
        if (btnWeiter != null) btnWeiter.setDisable(!weiter);
        if (btnErsteSeite != null) btnErsteSeite.setDisable(!zurueck);
        if (btnLetzteSeite != null) btnLetzteSeite.setDisable(!weiter);
        spruengeZurueck.forEach(taste -> taste.setDisable(!zurueck));
        spruengeWeiter.forEach(taste -> taste.setDisable(!weiter));
    }

    private void updateNavigationState(java.util.function.Supplier<String> logischeSeitenangabe) {
        boolean hatBilder = !aktuelleBildliste.isEmpty();
        quellenAuswahl.waehle(QuellenAuswahl.Ebene.SEITE, hatBilder && aktuellerBildIndex >= 0
                ? aktuellerBildIndex + 1 : null, QuellenAuswahl.Ursprung.DOKUMENT);
        setzeNavigationsgrenzen();
        if (lblSeitenstand != null) {
            if (hatBilder && aktuellerBildIndex >= 0) {
                String text = (aktuellerBildIndex + 1) + " / " + aktuelleBildliste.size();

                String logischeSeite = angezeigteLogischeSeite = logischeSeitenangabe.get();

                if (logischeSeite != null && !logischeSeite.isBlank()) {
                    text += " | logisch: " + logischeSeite;
                }

                String dateiname = getAktuellerDateinameAusListe();
                if (dateiname != null && !dateiname.isBlank()) {
                    text += " | " + dateiname;
                }

                lblSeitenstand.setText(text);
            } else {
                angezeigteLogischeSeite = null;
                lblSeitenstand.setText("0 / 0");
            }
        }
    }

    private String getAktuellerDateinameAusListe() {
        Path bildPfad = getAktuellerBildPfadAusListe();

        if (bildPfad == null) {
            return null;
        }

        return bildPfad.getFileName().toString();
    }

    private Path findeBildPfadInAktuellerListe(String dateiname) {

        if (dateiname == null || dateiname.isBlank()) {
            return null;
        }

        for (Path path : aktuelleBildliste) {
            if (path != null && path.getFileName().toString().equalsIgnoreCase(dateiname)) {
                return path;
            }
        }

        return null;
    }

    private void updateImageView() {
        if (currentImage == null || imageView == null || imageScrollPane == null) {
            return;
        }

        imageView.setRotate(rotationAngle);

        if (fitToWindow) {
            double viewportWidth = imageScrollPane.getViewportBounds().getWidth();
            double viewportHeight = imageScrollPane.getViewportBounds().getHeight();

            if (viewportWidth <= 0 || viewportHeight <= 0) {
                return;
            }

            double imageWidth = currentImage.getWidth();
            double imageHeight = currentImage.getHeight();

            if (imageWidth <= 0 || imageHeight <= 0) return;
            boolean gedreht = Math.abs(rotationAngle % 180) == 90;
            double scaleX = viewportWidth / (gedreht ? imageHeight : imageWidth);
            double scaleY = viewportHeight / (gedreht ? imageWidth : imageHeight);
            double scale = Math.min(scaleX, scaleY);

            imageView.setFitWidth(imageWidth * scale);
            imageView.setFitHeight(imageHeight * scale);
        } else {
            imageView.setFitWidth(currentImage.getWidth() * zoomFactor);
            imageView.setFitHeight(currentImage.getHeight() * zoomFactor);
        }
    }

    private void ladeGebietsauswahl() {
        gebietListView.setPromptText("Wird geladen …");
        gebietListView.setDisable(true);
        gebietsOrdnerLader.lade(pruefe -> leseGebietsordner(), liste -> {
            gebieteCache = liste;
            Listenzustand.setze(heftListView, Listenzustand.keineAuswahl("Bitte einen Band wählen."));
            gebietListView.getItems().setAll(liste);
            gebietListView.setDisable(false);
            gebietListView.setPromptText(liste.isEmpty() ? "Keine Gebiete" : "Gebiet wählen");
            gebietListView.setOnMouseClicked(null);
        }, fehler -> {
            Lesefehler.melde("Gebietsordner", fehler);
            gebietListView.setPromptText("Laden fehlgeschlagen");
            gebietListView.setDisable(false);
            gebietListView.setOnMouseClicked(e -> ladeGebietsauswahl());
            Listenzustand.setze(heftListView, Listenzustand.fehler("Gebietsordner konnten nicht gelesen werden.",
                    this::ladeGebietsauswahl));
        });
    }

    private List<String> loadGebiete() {

        if (gebieteCache == null) {
            gebieteCache = loadGebieteFromFilesystem();
        }

        return gebieteCache;
    }

    private List<String> loadGebieteFromFilesystem() {
        try {
            return leseGebietsordner();
        } catch (java.io.IOException | RuntimeException fehler) {
            Lesefehler.melde("Gebietsordner", fehler);
            return List.of();
        }
    }

    private static List<String> leseGebietsordner() throws java.io.IOException {
        try (var ordner = java.nio.file.Files.list(Path.of(Config.getImageRootPath()))) {
            List<String> gebiete = new ArrayList<>();
            for (var eintraege = ordner.iterator(); eintraege.hasNext();) {
                Path eintrag = eintraege.next();
                if (java.nio.file.Files.readAttributes(eintrag, java.nio.file.attribute.BasicFileAttributes.class)
                        .isDirectory()) {
                    gebiete.add(eintrag.getFileName().toString());
                }
            }
            gebiete.sort(Comparator.naturalOrder());
            return gebiete;
        }
    }

    private void invalidateGebieteCache() {
        gebietsOrdnerLader.verwerfe();
        gebietListView.setDisable(false);
        gebieteCache = null;
    }

    private List<String> loadBaende(String gebiet) {
        return quelleRepository.findBandTitelByGebiet(gebiet);
    }

    private static boolean hatMehrjahreszeitraum(BandNavigationEintrag band) {
        return band != null && !band.istUnterband() && band.getJahrVon() != null
                && !band.getJahrVon().equals(band.getJahrBis());
    }

    private BildordnerAufloesung.Ergebnis bildordner(String gebiet, BandNavigationEintrag band)
            throws java.io.IOException {
        if (band == null) {
            throw new java.io.IOException("Kein eindeutig ausgewaehlter Band.");
        }
        BandNavigationEintrag hauptband = null;
        if (band.istUnterband()) {
            try {
                hauptband = quelleRepository.ladeBandNavigation(gebiet).stream()
                        .filter(e -> e.getQuelleId() == band.getParentQuelleId()).findFirst().orElse(null);
            } catch (java.sql.SQLException e) {
                throw new java.io.IOException("Hauptband konnte nicht gelesen werden.", e);
            }
        }
        return BildordnerAufloesung.ermittle(Path.of(Config.getImageRootPath()), gebiet, band, hauptband);
    }

    private List<File> loadBilder(String gebiet, BandNavigationEintrag band) throws java.io.IOException {
        return bildordner(gebiet, band).bilder();
    }

    private BildordnerAufloesung.Ergebnis pruefeMappingOrdner(String gebiet, BandNavigationEintrag band) {
        try {
            var aufloesung = bildordner(gebiet, band);
            if (!java.nio.file.Files.isDirectory(aufloesung.ordner())) {
                throw new java.io.IOException("Bildordner fehlt: " + aufloesung.ordner());
            }
            return aufloesung;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e.getMessage(), e);
        }
    }

    private PrintPdfService createPrintPdfService() {
        List<Path> seiten = List.copyOf(aktuelleBildliste);
        // ORD-REST-02: Der Druck erhaelt dieselbe Seitenliste (Vorpruefung, eigenes Laden mit Fehlererkennung).
        return new PrintPdfService(Config.getImageRootPath(), (gebiet, band, seite) ->
                seite < 1 || seite > seiten.size() ? null : new Image(seiten.get(seite - 1).toUri().toString()),
                seiten);
    }

    /**
     * Historische Seitenangabe fuer PDF-Dateinamen: Bildpositionen (1-basiert, wie SeiteVon/SeiteBis)
     * werden ueber das Seitenmapping in logische Seiten umgesetzt. Fehlt eine Zuordnung: null.
     */
    private String logischeSeitenangabe(Integer bildVon, Integer bildBis) {
        if (aktuellesGebiet == null || aktuellesBand == null || bildVon == null || bildBis == null
                || bildVon < 1 || bildBis < 1) {
            return null;
        }
        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);
        if (bandId <= 0) {
            return null;
        }
        return PrintPdfService.seitenangabe(
                seitenMappingRepository.findLogischeSeiteByBandIdAndBildIndex(bandId, bildVon),
                seitenMappingRepository.findLogischeSeiteByBandIdAndBildIndex(bandId, bildBis));
    }

    /**
     * ORD-DATA-01b.1: Nach TXT-Uebernahme oder Originalersetzung wird eine Abweichung der (unveraenderten)
     * Seitenzuordnung der OCR gegenueber dem Mapping sichtbar gemeldet; die Daten bleiben unveraendert.
     */
    private void zeigeSeitenabweichung(SeitenOCR ocr) {
        try {
            String hinweis = seitenOCRRepository.seitenabweichung(ocr.getBandID(), ocr.getDateiname());
            if (hinweis != null) {
                showAlert("OCR-Seitenzuordnung", ocr.getDateiname() + ":\n\n" + hinweis);
            }
        } catch (RuntimeException e) {
            showAlert("OCR-Seitenzuordnung", "Die Seitenzuordnung konnte nicht geprueft werden:\n\n" + e.getMessage());
        }
    }

    private void exportSelectedInhaltToPdf() {

        InhaltTabellenEintrag selected =
                lstInhalteDetail.getSelectionModel().getSelectedItem();

        if (selected == null) {
            showAlert("Hinweis", "Bitte zuerst einen Inhalt auswählen.");
            return;
        }

        PrintPdfService service = createPrintPdfService();
        service.exportRangeToPdf(
                aktuellesGebiet,
                aktuellesBand,
                selected.getSeiteVon(),
                selected.getSeiteBis(),
                selected.getTitel(),
                logischeSeitenangabe(selected.getSeiteVon(), selected.getSeiteBis())
        );
    }

    private void exportSelectedHeftToPdf() {

        Heft selected =
                heftListView.getSelectionModel().getSelectedItem();

        if (selected == null) {
            showAlert("Hinweis", "Bitte zuerst ein Heft auswählen.");
            return;
        }

        PrintPdfService service = createPrintPdfService();

        service.exportRangeToPdf(
                aktuellesGebiet,
                aktuellesBand,
                selected.getSeiteVon(),
                selected.getSeiteBis(),
                "Heft " + selected.getHeftNummer(),
                logischeSeitenangabe(selected.getSeiteVon(), selected.getSeiteBis())
        );

    }

    private void exportSelectedHeftEintragToPdf() {

        HeftEintrag selected =
                tblHeftEintraege.getSelectionModel().getSelectedItem();

        if (selected == null) {
            showAlert("Hinweis", "Bitte zuerst einen HeftEintrag auswählen.");
            return;
        }

        PrintPdfService service = createPrintPdfService();

        service.exportRangeToPdf(
                aktuellesGebiet,
                aktuellesBand,
                selected.getSeiteVon(),
                selected.getSeiteBis(),
                selected.getTitel(),
                logischeSeitenangabe(selected.getSeiteVon(), selected.getSeiteBis())
        );

    }

    private void printSelectedHeft() {

        Heft selected =
                heftListView.getSelectionModel().getSelectedItem();

        if (selected == null) {
            showAlert("Hinweis", "Bitte zuerst ein Heft auswählen.");
            return;
        }

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Druckmodus wählen");
        alert.setHeaderText("Wie soll das Heft gedruckt werden?");

        ButtonType btOriginalDruck = new ButtonType("Original (Farbe)");
        ButtonType btSparmodus = new ButtonType("Sparmodus");
        ButtonType btAbbrechen =
                new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);

        alert.getButtonTypes().setAll(
                btOriginalDruck,
                btSparmodus,
                btAbbrechen
        );

        Optional<ButtonType> result = alert.showAndWait();

        if (result.isEmpty() || result.get() == btAbbrechen) {
            return;
        }

        boolean sparmodus = result.get() == btSparmodus;

        PrintPdfService service = createPrintPdfService();

        service.printRange(
                aktuellesGebiet,
                aktuellesBand,
                selected.getSeiteVon(),
                selected.getSeiteBis(),
                "Heft " + selected.getHeftNummer(),
                sparmodus
        );

    }

    private void printSelectedInhalt() {

        InhaltTabellenEintrag selected =
                lstInhalteDetail.getSelectionModel().getSelectedItem();

        if (selected == null) {
            showAlert("Hinweis", "Bitte zuerst einen Inhalt auswählen.");
            return;
        }

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Druckmodus wählen");
        alert.setHeaderText("Wie soll der Inhalt gedruckt werden?");

        ButtonType btOriginalDruck = new ButtonType("Original (Farbe)");
        ButtonType btSparmodus = new ButtonType("Sparmodus");
        ButtonType btAbbrechen = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);

        alert.getButtonTypes().setAll(btOriginalDruck, btSparmodus, btAbbrechen);

        Optional<ButtonType> result = alert.showAndWait();

        if (result.isEmpty() || result.get() == btAbbrechen) {
            return;
        }

        boolean sparmodus = result.get() == btSparmodus;

        PrintPdfService service = createPrintPdfService();
        service.printRange(
                aktuellesGebiet,
                aktuellesBand,
                selected.getSeiteVon(),
                selected.getSeiteBis(),
                selected.getTitel(),
                sparmodus
        );
    }

    private void printSelectedHeftEintrag() {

        HeftEintrag selected =
                tblHeftEintraege.getSelectionModel().getSelectedItem();

        if (selected == null) {
            showAlert("Hinweis", "Bitte zuerst einen HeftEintrag auswählen.");
            return;
        }

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Druckmodus wählen");
        alert.setHeaderText("Wie soll der HeftEintrag gedruckt werden?");

        ButtonType btOriginalDruck = new ButtonType("Original (Farbe)");
        ButtonType btSparmodus = new ButtonType("Sparmodus");
        ButtonType btAbbrechen =
                new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);

        alert.getButtonTypes().setAll(
                btOriginalDruck,
                btSparmodus,
                btAbbrechen
        );

        Optional<ButtonType> result = alert.showAndWait();

        if (result.isEmpty() || result.get() == btAbbrechen) {
            return;
        }

        boolean sparmodus = result.get() == btSparmodus;

        PrintPdfService service = createPrintPdfService();

        service.printRange(
                aktuellesGebiet,
                aktuellesBand,
                selected.getSeiteVon(),
                selected.getSeiteBis(),
                selected.getTitel(),
                sparmodus
        );
    }

    private double calculateFitZoom() {
        if (currentImage == null || imageScrollPane == null) {
            return 1.0;
        }

        double viewportWidth = imageScrollPane.getViewportBounds().getWidth();
        double viewportHeight = imageScrollPane.getViewportBounds().getHeight();

        if (viewportWidth <= 0 || viewportHeight <= 0) {
            return 1.0;
        }

        double imageWidth = currentImage.getWidth();
        double imageHeight = currentImage.getHeight();

        boolean gedreht = Math.abs(rotationAngle % 180) == 90;
        double scaleX = viewportWidth / (gedreht ? imageHeight : imageWidth);
        double scaleY = viewportHeight / (gedreht ? imageWidth : imageHeight);

        return Math.min(scaleX, scaleY);
    }

    //  ********************************************************************************************
    //                             Hier sind alle Methoden für das Mapping
    //  ********************************************************************************************

    private MappingStatus pruefeMappingStatusFuerAktuellesBand() {

        if (aktuellesGebiet == null || aktuellesBand == null) {
            return MappingStatus.NICHT_VORHANDEN;
        }

        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            return MappingStatus.NICHT_VORHANDEN;
        }

        int anzahlBilder = aktuelleBildliste.size();
        return mappingStatus(anzahlBilder, seitenMappingRepository.countByBandId(bandId));
    }

    private static MappingStatus mappingStatus(int anzahlBilder, int anzahlMapping) {
        if (anzahlMapping == 0) {
            return MappingStatus.NICHT_VORHANDEN;
        }

        if (anzahlMapping == anzahlBilder) {
            return MappingStatus.VOLLSTAENDIG;
        }

        return MappingStatus.UNVOLLSTAENDIG;
    }

    /**
     * ORD-DATA-01b.3: unveraenderlicher Grundmapping-Auftrag. Band und Dateiliste werden beim Ausloesen gemeinsam
     * erfasst (Kopie); die Ausfuehrung greift nicht auf veraenderliche Auswahlzustaende der Oberflaeche zu.
     */
    record GrundmappingAuftrag(int bandId, List<String> dateinamen) {
        GrundmappingAuftrag {
            dateinamen = List.copyOf(dateinamen);
        }

        static GrundmappingAuftrag erfasse(int bandId, List<Path> bildliste) {
            return new GrundmappingAuftrag(bandId,
                    bildliste.stream().map(path -> path.getFileName().toString()).toList());
        }

        void ausfuehren(SeitenMappingRepository repository) {
            repository.initialisiereGrundmappingFuerBand(bandId, dateinamen);
        }

        /** Rueckmeldungen gehoeren nur dann zur Anzeige, wenn noch dasselbe Band ausgewaehlt ist. */
        boolean betrifft(int ausgewaehlteBandId) {
            return bandId > 0 && bandId == ausgewaehlteBandId;
        }
    }

    /** Aktuell ausgewaehltes Band (0, wenn keines). */
    private int ausgewaehlteBandId() {
        if (aktuellesGebiet == null || aktuellesGebiet.isBlank() || aktuellesBand == null || aktuellesBand.isBlank()) {
            return 0;
        }
        return ermittleBandId(aktuellesGebiet, aktuellesBand);
    }

    /**
     * ORD-DATA-01b.4: zentrale Steuerung fuer das automatische Grundmapping. Anwendungsweit laeuft hoechstens ein
     * Auftrag; eine weitere Anforderung wird nicht gestartet, sondern als Nachbewertung vorgemerkt. Freigegeben
     * wird erst nach dem tatsaechlichen Ende der Arbeit einschliesslich Abmeldung der Hintergrundarbeit, auf dem
     * Oberflaechen-Thread und vor den Rueckmeldungen; Erfolg, Fehler und Fortschritt tragen den ausloesenden
     * Auftrag. Keine Warteschlange: nach der Freigabe wird nur die dann aktuelle Auswahl neu bewertet.
     */
    static final class GrundmappingSteuerung {

        /** Rueckmeldungen eines Auftrags (Oberflaechen-Thread). */
        interface Rueckmeldung {
            void fortschritt(GrundmappingAuftrag auftrag, String text);

            void erfolg(GrundmappingAuftrag auftrag);

            void fehler(GrundmappingAuftrag auftrag, Throwable fehler);

            /** Waehrend des Laufs wurde ein weiterer Auftrag angefordert: aktuelle Auswahl neu bewerten. */
            void nachbewerten();
        }

        /** ORD-DATA-01b.14: Kennung eines laufenden OCR-Hintergrundimports im gemeinsamen Belegungsplatz. */
        static final class OcrImportKennung {
        }

        /**
         * ORD-DATA-01b.14: gemeinsame, verbindliche Auftragsfreigabe: anwendungsweit hoechstens ein Grundmapping-
         * oder OCR-Hintergrundauftrag ({@link GrundmappingAuftrag} oder {@link OcrImportKennung}).
         */
        private final java.util.concurrent.atomic.AtomicReference<Object> laufend =
                new java.util.concurrent.atomic.AtomicReference<>();
        private final java.util.concurrent.atomic.AtomicBoolean nachbewerten =
                new java.util.concurrent.atomic.AtomicBoolean();

        /** Ein Grundmapping-Auftrag belegt die Freigabe (Sperrbedingung der OCR-Einstiege). */
        boolean laeuft() {
            return laufend.get() instanceof GrundmappingAuftrag;
        }

        /** ORD-DATA-01b.14: irgendein Auftrag (Grundmapping oder OCR-Hintergrundimport) belegt die Freigabe. */
        boolean belegt() {
            return laufend.get() != null;
        }

        /**
         * Startet den Auftrag, wenn kein anderer laeuft (true); sonst wird eine Nachbewertung vorgemerkt (false).
         * Scheitert der Threadstart, wird sofort freigegeben und der Fehler weitergegeben.
         */
        boolean starte(GrundmappingAuftrag auftrag, java.util.function.Consumer<GrundmappingAuftrag> arbeit,
                       java.util.concurrent.Executor oberflaeche,
                       java.util.function.Function<Runnable, Thread> threadFabrik, Rueckmeldung rueckmeldung) {
            return belegeUndStarte(auftrag, "Grundmapping", true, () -> {
                oberflaeche.execute(() -> rueckmeldung.fortschritt(auftrag, "Grundmapping läuft ... "
                        + auftrag.dateinamen().size() + " Seiten werden vorbereitet. Bitte warten."));
                arbeit.accept(auftrag);
            }, oberflaeche, threadFabrik, fehler -> {
                if (fehler == null) {
                    rueckmeldung.erfolg(auftrag);
                } else {
                    rueckmeldung.fehler(auftrag, fehler);
                }
            }, rueckmeldung::nachbewerten);
        }

        /**
         * ORD-DATA-01b.14: startet den OCR-Hintergrundimport unter derselben Auftragsfreigabe (true); belegt ein
         * Grundmapping- oder OCR-Auftrag die Freigabe, wird nicht gestartet (false). Die Freigabe erfolgt erst nach
         * dem Ende der Arbeit und ihrer Abmeldung, unabhaengig vom Schliessen des Dialogs; ein waehrenddessen
         * angefordertes Grundmapping wird danach ueber {@code nachbewertung} neu bewertet.
         */
        boolean starteOcrImport(Runnable arbeit, java.util.concurrent.Executor oberflaeche,
                                java.util.function.Function<Runnable, Thread> threadFabrik, Runnable nachbewertung) {
            return belegeUndStarte(new OcrImportKennung(), "OCR-Import", false, arbeit, oberflaeche, threadFabrik,
                    fehler -> { }, nachbewertung);
        }

        private boolean belegeUndStarte(Object kennung, String name, boolean nachbewertungVormerken, Runnable arbeit,
                                        java.util.concurrent.Executor oberflaeche,
                                        java.util.function.Function<Runnable, Thread> threadFabrik,
                                        java.util.function.Consumer<Throwable> abschluss, Runnable nachbewertung) {
            if (!laufend.compareAndSet(null, kennung)) {
                if (nachbewertungVormerken) {
                    nachbewerten.set(true);
                }
                return false;
            }
            Schreibvorgang.Abmeldung abmeldung = Schreibvorgang.hintergrundarbeit(name);
            try {
                Thread t = threadFabrik.apply(() -> {
                    Throwable fehler = null;
                    try {
                        arbeit.run();
                    } catch (Throwable t2) {
                        fehler = t2;
                    } finally {
                        abmeldung.close();   // Ressourcen/Registrierung vor der Freigabe
                    }
                    Throwable f = fehler;
                    oberflaeche.execute(() -> schliesseAb(kennung, f, abschluss, nachbewertung));
                });
                t.setDaemon(true);
                t.start();
                return true;
            } catch (RuntimeException | Error startFehler) {
                abmeldung.close();
                laufend.compareAndSet(kennung, null);
                throw startFehler;
            }
        }

        private void schliesseAb(Object kennung, Throwable fehler, java.util.function.Consumer<Throwable> abschluss,
                                 Runnable nachbewertung) {
            laufend.compareAndSet(kennung, null);
            boolean neuBewerten = nachbewerten.getAndSet(false);
            try {
                abschluss.accept(fehler);
            } finally {
                if (neuBewerten) {
                    nachbewertung.run();
                }
            }
        }
    }

    /** @return false, wenn bereits ein Grundmapping laeuft (die Anforderung wird danach neu bewertet) */
    private boolean starteInitialMappingImHintergrund(GrundmappingAuftrag auftrag, Runnable onSuccess) {
        GrundmappingSteuerung.Rueckmeldung rueckmeldung = new GrundmappingSteuerung.Rueckmeldung() {
            @Override
            public void fortschritt(GrundmappingAuftrag a, String text) {
                // keine bandfremden Statusmeldungen
                if (statusLabel != null && a.betrifft(ausgewaehlteBandId())) {
                    statusLabel.setText(text);
                }
            }

            @Override
            public void erfolg(GrundmappingAuftrag a) {
                if (!a.betrifft(ausgewaehlteBandId())) {
                    return;   // anderes Band ausgewaehlt: keine bandfremde Statusmeldung
                }
                if (statusLabel != null) {
                    statusLabel.setText("Seitenmapping wurde erstellt.");
                }
                if (onSuccess != null) {
                    onSuccess.run();
                }
                zeigeStatusKurz("Grundmapping wurde automatisch erstellt.");
            }

            @Override
            public void fehler(GrundmappingAuftrag a, Throwable ex) {
                ex.printStackTrace();
                if (statusLabel != null && a.betrifft(ausgewaehlteBandId())) {
                    statusLabel.setText("Fehler beim Erstellen des Seitenmappings.");
                }
                // ORD-DATA-01b.2: Grund sichtbar; eindeutig dem ausloesenden Band zugeordnet
                showAlert("Fehler", "Grundmapping fuer Band-ID " + a.bandId() + " konnte nicht erstellt werden."
                        + (ex.getMessage() != null ? "\n\n" + ex.getMessage() : ""));
            }

            @Override
            public void nachbewerten() {
                bewerteGrundmappingNeu();
            }
        };
        try {
            boolean gestartet = grundmappingSteuerung.starte(auftrag, a -> a.ausfuehren(seitenMappingRepository),
                    Platform::runLater, r -> new Thread(r, "Grundmapping"), rueckmeldung);
            if (gestartet && statusLabel != null) {
                zeigeArbeitsStatus("Grundmapping läuft ... 0 / " + auftrag.dateinamen().size()
                        + " Seiten vorbereitet. Bitte warten.");
            }
            return gestartet;
        } catch (RuntimeException | Error startFehler) {
            if (statusLabel != null) {
                statusLabel.setText("Fehler beim Erstellen des Seitenmappings.");
            }
            showAlert("Fehler", "Grundmapping fuer Band-ID " + auftrag.bandId() + " konnte nicht gestartet werden: "
                    + startFehler.getMessage());
            return true;   // nicht vorgemerkt: Fehler bereits gemeldet
        }
    }

    /** ORD-DATA-01b.4: nach Abschluss eines Auftrags die dann aktuelle Auswahl neu bewerten. */
    private void bewerteGrundmappingNeu() {
        int bandId = ausgewaehlteBandId();
        if (hatMehrjahreszeitraum(aktuellerBandNavigationEintrag) || bandId <= 0 || aktuelleBildliste.isEmpty() || istGesperrt(Schreibeinstieg.GRUNDMAPPING)
                || pruefeMappingStatusFuerAktuellesBand() != MappingStatus.NICHT_VORHANDEN) {
            return;
        }
        String anzeige = aktuellesGebiet + " – " + aktuellesBand;
        starteInitialMappingImHintergrund(GrundmappingAuftrag.erfasse(bandId, aktuelleBildliste), () -> {
            ladeAktuellesBild();
            zeigeStatusKurz("Grundmapping erstellt: " + anzeige);
        });
    }

    private String ermittleLogischeSeiteZumAktuellenBild() {

        if (aktuellesGebiet == null || aktuellesBand == null) {
            return null;
        }

        if (aktuellerBildIndex < 0) {
            return null;
        }

        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            return null;
        }

        return seitenMappingRepository.findLogischeSeiteByBandIdAndBildIndex(
                bandId,
                aktuellerBildIndex + 1
        );
    }

    private String findeLogischeSeiteZuDateiname(String dateiname) {

        if (dateiname == null || dateiname.isBlank()) {
            return null;
        }

        if (aktuellesGebiet == null || aktuellesBand == null) {
            return null;
        }

        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            return null;
        }

        return seitenMappingRepository.findLogischeSeiteByBandIdAndDateiname(
                bandId,
                dateiname
        );
    }

    //  ****************************************************************************************

    private void oeffneSeitenmappingDialog() {
        if (!schreibenErlaubt(Schreibeinstieg.SEITENMAPPING_BEARBEITEN)) {
            return;
        }

        if (aktuellesGebiet == null || aktuellesGebiet.isBlank()
                || aktuellesBand == null || aktuellesBand.isBlank()) {

            showAlert("Hinweis", "Bitte zuerst ein Gebiet und ein Band auswählen.");
            return;
        }

        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            showAlert("Fehler", "BandID konnte nicht ermittelt werden.");
            return;
        }

        final BandNavigationEintrag dialogBand = aktuellerBandNavigationEintrag;
        final String dialogGebiet = aktuellesGebiet;
        if (dialogBand == null || dialogBand.getQuelleId() != bandId) {
            showAlert("Bildordner", "Bitte den Band erneut auswaehlen.");
            return;
        }
        BildordnerAufloesung.Ergebnis dialogOrdner;
        try {
            dialogOrdner = pruefeMappingOrdner(dialogGebiet, dialogBand);
        } catch (java.io.UncheckedIOException e) {
            showAlert("Bildordner", e.getMessage());
            return;
        }
        List<String> dateinamen = dialogOrdner.bilder().stream().map(File::getName).toList();
        java.util.function.Supplier<List<String>> aktuelleDateinamen = () -> {
            var stand = pruefeMappingOrdner(dialogGebiet, dialogBand);
            if (!stand.ordner().equals(dialogOrdner.ordner())) {
                throw new IllegalStateException("Der Bildordner hat sich geaendert. Bitte den Dialog neu oeffnen.");
            }
            return stand.bilder().stream().map(File::getName).toList();
        };

        final List<String> verwaisteDateinamen;
        try {
            verwaisteDateinamen = new ArrayList<>(
                    seitenMappingRepository.findeVerwaisteDateinamenZuBand(
                            bandId,
                            dateinamen
                    )
            );
            // ORD-SEC-02b.1 (W5): keine Bestandsaenderung beim blossen Oeffnen - Ergaenzung nur nach Bestaetigung
            List<String> nichtGemappt =
                    seitenMappingRepository.findeNichtGemappteDateinamenZuBand(bandId, dateinamen);
            if (!nichtGemappt.isEmpty()) {
                if (!verwaisteDateinamen.isEmpty()) {
                    showAlert("Hinweis", nichtGemappt.size() + " Bilddatei(en) haben noch kein Seitenmapping, und "
                            + verwaisteDateinamen.size() + " Mapping-Eintrag/Einträge haben keine Bilddatei.\n\n"
                            + "Bitte zuerst die verwaisten Einträge bewusst bereinigen und den Dialog danach erneut "
                            + "öffnen. Das Mapping wurde nicht verändert.");
                } else if (schreibenErlaubt(Schreibeinstieg.MAPPING_SYNCHRONISIEREN)) {
                    Alert frage = new Alert(Alert.AlertType.CONFIRMATION);
                    frage.setTitle("Seitenmapping ergänzen");
                    frage.setHeaderText(nichtGemappt.size() + " Bilddatei(en) ohne Seitenmapping");
                    frage.setContentText("Fehlende Einträge jetzt ergänzen und alle BildIndex-Werte nach der "
                            + "Dateireihenfolge setzen?");
                    var plan = seitenMappingRepository.vorschau(bandId, dateinamen, List.of(), true, true);
                    if (zeigeBereichsplan(frage, plan)) {
                        if (!dateinamen.equals(aktuelleDateinamen.get())) {
                            throw new IllegalStateException("Die Bildordnerliste hat sich geändert. Bitte neu öffnen.");
                        }
                        int ergaenzt = seitenMappingRepository.synchronisiereMappingMitDateiliste(bandId, dateinamen, plan.hash());
                        zeigeStatusKurz(ergaenzt + " Seitenmapping-Einträge ergänzt.");
                    }
                }
            }
        } catch (RuntimeException ex) {
            SchreibfehlerAnzeige.zeige(null, "Seitenmapping", ex);
            return;
        }

        Stage ownerStage = null;

        if (gebietListView != null && gebietListView.getScene() != null) {
            ownerStage = (Stage) gebietListView.getScene().getWindow();
        }

        Stage stage = new Stage();
        stage.setTitle("Seitenmapping bearbeiten");
        stage.initModality(Modality.WINDOW_MODAL);

        if (ownerStage != null) {
            stage.initOwner(ownerStage);
        }

        Label lblTitel = new Label("Seitenmapping für das aktuell gewählte Band");
        lblTitel.getStyleClass().add(Stilklassen.BEREICHSTITEL);

        Label lblHinweis = new Label("Bereit");
        Meldungsstil.setze(lblHinweis, Meldungsstil.Art.NEUTRAL);

        ImageView previewImageView = new ImageView();
        previewImageView.setPreserveRatio(true);
        previewImageView.setFitWidth(480);
        previewImageView.setFitHeight(620);
        previewImageView.setSmooth(true);

        ScrollPane previewScrollPane = new ScrollPane(previewImageView);
        previewScrollPane.setFitToWidth(true);
        previewScrollPane.setFitToHeight(true);
        previewScrollPane.setPrefWidth(500);
        previewScrollPane.setPrefHeight(600);

        Label lblVorschau = new Label("Vorschau");
        lblVorschau.getStyleClass().add(Stilklassen.FELDTITEL);

        Consumer<String> zeigeInfo = text ->
                Meldungsstil.zeige(lblHinweis, Meldungsstil.Art.NEUTRAL, text);

        Consumer<String> zeigeFehler = text ->
                Meldungsstil.zeige(lblHinweis, Meldungsstil.Art.FEHLER, text);

        Runnable setzeHinweisZurueck = () -> {
            PauseTransition pause = new PauseTransition(Duration.seconds(3));
            pause.setOnFinished(e -> zeigeInfo.accept("Bereit"));
            pause.play();
        };

        TableView<SeitenMapping> table = new TableView<>();

        table.setRowFactory(tv -> new TableRow<>() {
            @Override
            protected void updateItem(SeitenMapping item, boolean empty) {
                super.updateItem(item, empty);

                if (empty || item == null) {
                    Stilklassen.wechsle(this, MAPPING_ZEILENKLASSEN, null);
                    return;
                }

                int aktuellerBildIndex1basiert = aktuellerBildIndex + 1;

                String dateiname = item.getDateiname();

                boolean istVerwaist = false;

                if (dateiname != null) {
                    for (String v : verwaisteDateinamen) {
                        if (dateiname.equalsIgnoreCase(v)) {
                            istVerwaist = true;
                            break;
                        }
                    }
                }

                // ORD-R03: Zustandsklassen statt Inline-Stil; markierte Zeilen bleiben so
                // auch bei verwaisten bzw. aktuellen Eintraegen als Auswahl erkennbar.
                if (istVerwaist) {
                    Stilklassen.wechsle(this, MAPPING_ZEILENKLASSEN, Stilklassen.ZEILE_FEHLER);
                }
                else if (item.getBildIndex() == aktuellerBildIndex1basiert) {
                    Stilklassen.wechsle(this, MAPPING_ZEILENKLASSEN, Stilklassen.ZEILE_AKTUELL);
                }
                else {
                    Stilklassen.wechsle(this, MAPPING_ZEILENKLASSEN, null);
                }
            }
        });

        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setEditable(false);

        TableColumn<SeitenMapping, String> colIndex = new TableColumn<>("BildIndex");

        colIndex.setCellValueFactory(data ->
                new SimpleStringProperty(
                        data.getValue().getBildIndex() + ""
                )
        );

        TableColumn<SeitenMapping, String> colDateiname = new TableColumn<>("Dateiname");

        colDateiname.setCellValueFactory(data ->
                new SimpleStringProperty(
                        data.getValue().getDateiname()
                )
        );

        setzeSchwarzeTabellenZellen(colIndex);
        setzeSchwarzeTabellenZellen(colDateiname);

        TableColumn<SeitenMapping, String> colLogisch = new TableColumn<>("Logische Seite");

        Label lblIndexHeader = new Label("BildIndex");
        lblIndexHeader.setMaxWidth(Double.MAX_VALUE);
        lblIndexHeader.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        Label lblDateinameHeader = new Label("Dateiname");
        lblDateinameHeader.setMaxWidth(Double.MAX_VALUE);
        lblDateinameHeader.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        Label lblLogischHeader = new Label("Logische Seite");
        lblLogischHeader.setMaxWidth(Double.MAX_VALUE);
        lblLogischHeader.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        colIndex.setText(null);
        colIndex.setGraphic(lblIndexHeader);

        colDateiname.setText(null);
        colDateiname.setGraphic(lblDateinameHeader);

        colLogisch.setText(null);
        colLogisch.setGraphic(lblLogischHeader);

        colLogisch.setCellValueFactory(data ->
                new SimpleStringProperty(
                        data.getValue().getLogischeSeite()
                )
        );

        // ORD-DATA-01d.2 (E-D1): LogischeSeite ist reine Positionskopie (= BildIndex) und nicht frei bearbeitbar.
        setzeSchwarzeTabellenZellen(colLogisch);
        colLogisch.setEditable(false);

        table.getColumns().addAll(colIndex, colDateiname, colLogisch);

        colIndex.setPrefWidth(110);
        colDateiname.setPrefWidth(320);
        colLogisch.setPrefWidth(140);

        table.setPlaceholder(new Label("Noch keine Daten geladen"));
        table.setPrefHeight(400);
        table.setPrefWidth(500);
        table.setMaxWidth(500);

        List<SeitenMapping> mappingListe =
                seitenMappingRepository.findByBandId(bandId);

        table.getItems().addAll(mappingListe);
        table.setPlaceholder(new Label("Keine Mapping-Daten vorhanden"));

        if (aktuellerBildIndex >= 0) {
            int aktuellerBildIndex1basiert = aktuellerBildIndex + 1;

            for (SeitenMapping eintrag : table.getItems()) {
                if (eintrag.getBildIndex() == aktuellerBildIndex1basiert) {

                    String dateiname = eintrag.getDateiname();

                    if (dateiname != null && !dateiname.isBlank()) {
                        Path bildPfad = findeBildPfadInAktuellerListe(dateiname);

                        if (bildPfad != null) {
                            Image previewImage = new Image(bildPfad.toUri().toString());
                            previewImageView.setImage(previewImage);
                        } else {
                            previewImageView.setImage(null);
                        }
                    } else {
                        previewImageView.setImage(null);
                    }

                    table.scrollTo(eintrag);

                    Platform.runLater(() -> {
                        table.getSelectionModel().clearSelection();
                        table.refresh();
                    });

                    break;
                }
            }
        }

        table.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {

            if (neu == null) {
                return;
            }

            String dateiname = neu.getDateiname();

            if (dateiname != null && !dateiname.isBlank()) {

                Path bildPfad = findeBildPfadInAktuellerListe(dateiname);

                if (bildPfad != null) {
                    Image previewImage = new Image(bildPfad.toUri().toString());
                    previewImageView.setImage(previewImage);
                } else {
                    previewImageView.setImage(null);
                }

            } else {
                previewImageView.setImage(null);
            }

            int zielSeite = neu.getBildIndex();

            if (zielSeite > 0 && zielSeite <= aktuelleBildliste.size()) {
                aktuellerBildIndex = zielSeite - 1;
                ladeAktuellesBild();
                table.refresh();

                Platform.runLater(() -> table.getSelectionModel().clearSelection());
            }
        });

        Button btnBereinigen = new Button("Verwaiste löschen");

        btnBereinigen.setOnAction(e -> {

            if (verwaisteDateinamen.isEmpty()) {
                zeigeInfo.accept("Keine verwaisten Einträge vorhanden");
                return;
            }

            // ORD-SEC-02b.1 (K3): alle verwaisten Eintraege in einer Transaktion, tatsaechliche Zeilenzahl
            List<String> dateinamenAktuell;
            try {
                dateinamenAktuell = aktuelleDateinamen.get();
                var plan = seitenMappingRepository.vorschau(bandId, dateinamenAktuell, verwaisteDateinamen, false, false);
                if (!plan.aenderungen().isEmpty()
                        && !zeigeBereichsplan(new Alert(Alert.AlertType.CONFIRMATION, "Verwaiste Einträge löschen?"), plan)) {
                    return;
                }
                if (!dateinamenAktuell.equals(aktuelleDateinamen.get())) {
                    throw new IllegalStateException("Die Bildordnerliste hat sich geändert. Bitte neu öffnen.");
                }
                SeitenMappingRepository.Bereinigung erg = seitenMappingRepository.bereinigeMapping(
                        bandId, verwaisteDateinamen, dateinamenAktuell, false, plan.hash());
                zeigeInfo.accept(erg.geloescht() + " Einträge gelöscht");
            } catch (RuntimeException ex) {
                SchreibfehlerAnzeige.zeige(null, "Verwaiste löschen", ex);
                return;
            }

            verwaisteDateinamen.clear();
            verwaisteDateinamen.addAll(
                    seitenMappingRepository.findeVerwaisteDateinamenZuBand(
                            bandId,
                            dateinamenAktuell
                    )
            );

            List<SeitenMapping> neueListe =
                    seitenMappingRepository.findByBandId(bandId);

            table.getItems().setAll(neueListe);
            table.refresh();

        });

        Button btnBildIndexNeuAufbauen = new Button("BildIndex neu aufbauen");

        btnBildIndexNeuAufbauen.setOnAction(e -> {

            int anzahl;
            List<String> dateinamenAktuell;
            try {
                dateinamenAktuell = aktuelleDateinamen.get();
                var plan = seitenMappingRepository.vorschau(bandId, dateinamenAktuell, List.of(), true, false);
                if (!plan.aenderungen().isEmpty()
                        && !zeigeBereichsplan(new Alert(Alert.AlertType.CONFIRMATION, "Bildindex neu aufbauen?"), plan)) {
                    return;
                }
                if (!dateinamenAktuell.equals(aktuelleDateinamen.get())) {
                    throw new IllegalStateException("Die Bildordnerliste hat sich geändert. Bitte neu öffnen.");
                }
                anzahl = seitenMappingRepository.synchronisiereBildIndexNachDateinamen(bandId, dateinamenAktuell, plan.hash());
            } catch (RuntimeException ex) {
                SchreibfehlerAnzeige.zeige(null, "BildIndex neu aufbauen", ex);
                return;
            }

            verwaisteDateinamen.clear();
            verwaisteDateinamen.addAll(
                    seitenMappingRepository.findeVerwaisteDateinamenZuBand(
                            bandId,
                            dateinamenAktuell
                    )
            );

            List<SeitenMapping> neueListe =
                    seitenMappingRepository.findByBandId(bandId);

            table.getItems().setAll(neueListe);
            table.refresh();

            if (anzahl == 1) {
                zeigeInfo.accept("1 BildIndex wurde neu aufgebaut");
            } else {
                zeigeInfo.accept(anzahl + " BildIndex-Werte wurden neu aufgebaut");
            }
        });

        Button btnMappingBereinigen = new Button("Mapping bereinigen (empfohlen)");

        btnMappingBereinigen.setDefaultButton(true);
        btnMappingBereinigen.getStyleClass().add(Stilklassen.PRIMAER);

        btnMappingBereinigen.setTooltip(
                new Tooltip("Empfohlene Standardaktion: verwaiste Einträge löschen und BildIndex neu aufbauen")
        );

        btnMappingBereinigen.setOnAction(e -> {

            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Mapping bereinigen");
            confirm.setHeaderText("Mapping wirklich bereinigen?");
            confirm.setContentText(
                    "Dabei werden:\n" +
                            "- verwaiste Einträge gelöscht\n" +
                            "- BildIndex neu aufgebaut\n\n" +
                            "Möchten Sie fortfahren?"
            );

            Optional<ButtonType> result = confirm.showAndWait();

            if (result.isEmpty() || result.get() != ButtonType.OK) {
                return;
            }

            zeigeInfo.accept("Bereinigung läuft ...");
            table.refresh();

            // ORD-SEC-02b.1 (K3): Loeschen und Neuindizierung in einer Transaktion, Freigaben vorab geprueft
            int geloescht;
            int neuIndex;
            List<String> dateinamenAktuell;
            try {
                dateinamenAktuell = aktuelleDateinamen.get();
                var plan = seitenMappingRepository.vorschau(bandId, dateinamenAktuell, verwaisteDateinamen, true, false);
                if (!plan.aenderungen().isEmpty()
                        && !zeigeBereichsplan(new Alert(Alert.AlertType.CONFIRMATION, "Bereinigung mit Neuaufbau durchführen?"), plan)) {
                    return;
                }
                if (!dateinamenAktuell.equals(aktuelleDateinamen.get())) {
                    throw new IllegalStateException("Die Bildordnerliste hat sich geändert. Bitte neu öffnen.");
                }
                SeitenMappingRepository.Bereinigung erg = seitenMappingRepository.bereinigeMapping(
                        bandId, verwaisteDateinamen, dateinamenAktuell, true, plan.hash());
                geloescht = erg.geloescht();
                neuIndex = erg.neuIndiziert();
            } catch (RuntimeException ex) {
                SchreibfehlerAnzeige.zeige(null, "Mapping bereinigen", ex);
                zeigeInfo.accept("Bereinigung nicht abgeschlossen – siehe Meldung");
                return;
            }

            verwaisteDateinamen.clear();
            verwaisteDateinamen.addAll(
                    seitenMappingRepository.findeVerwaisteDateinamenZuBand(
                            bandId,
                            dateinamenAktuell
                    )
            );

            List<SeitenMapping> neueListe =
                    seitenMappingRepository.findByBandId(bandId);

            table.getItems().setAll(neueListe);
            table.refresh();

            Meldungsstil.zeige(lblHinweis, Meldungsstil.Art.ERFOLG,
                    "Bereinigt: " + geloescht +
                            " gelöscht, " + neuIndex + " neu indexiert"
            );

            PauseTransition pause = new PauseTransition(Duration.seconds(4));
            pause.setOnFinished(ev ->
                    Meldungsstil.zeige(lblHinweis, Meldungsstil.Art.NEUTRAL, "Bereit"));
            pause.play();
        });

        Button btnSchliessen = new Button("Schließen");
        btnSchliessen.setOnAction(e -> stage.close());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox buttonBar = new HBox(10,
                btnBereinigen,
                btnBildIndexNeuAufbauen,
                btnMappingBereinigen,
                spacer,
                btnSchliessen
        );
        buttonBar.setPadding(new Insets(0, 20, 20, 20));

        VBox leftContent = new VBox(10, lblTitel, table, lblHinweis);
        leftContent.setPadding(new Insets(20));

        VBox rightContent = new VBox(10, lblVorschau, previewScrollPane);
        rightContent.setPadding(new Insets(20, 20, 20, 0));

        BorderPane root = new BorderPane();
        HBox centerBox = new HBox(10, leftContent, rightContent);
        HBox.setHgrow(leftContent, Priority.ALWAYS);
        HBox.setHgrow(rightContent, Priority.NEVER);
        root.setCenter(centerBox);
        root.setBottom(buttonBar);

        Scene scene = new Scene(root, 1100, 720);
        stage.setScene(scene);

        if (verwaisteDateinamen.isEmpty()) {
            zeigeInfo.accept("Bereit");
        } else if (verwaisteDateinamen.size() == 1) {
            zeigeFehler.accept("1 verwaister Mapping-Eintrag erkannt");
        } else {
            zeigeFehler.accept(verwaisteDateinamen.size() + " verwaiste Mapping-Einträge erkannt");
        }

        stage.showAndWait();
    }

    public static void main(String[] args) {
        launch(args);
    }

    private <T> void setzeSchwarzeTabellenZellen(TableColumn<SeitenMapping, T> column) {
        column.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);

                setTextFill(javafx.scene.paint.Color.BLACK);

                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    setText(String.valueOf(item));
                }
            }
        });
    }

    private void updateInhaltAnzeige(String text) {
        lblAktuellerInhalt.setText(text);
    }

    private void updateInhaltAnzeige(int aktuelleSeite) {

        HeftEintrag eintrag =
                tblHeftEintraege.getSelectionModel().getSelectedItem();

        if (eintrag != null) {

            String seiten;

            if (eintrag.getSeiteVon() == eintrag.getSeiteBis()) {
                seiten = "S. " + eintrag.getSeiteVon();
            } else {
                seiten = "S. " + eintrag.getSeiteVon() + "-" + eintrag.getSeiteBis();
            }

            String typText =
                    eintrag.getTypBezeichnung() != null
                            ? eintrag.getTypBezeichnung()
                            : "Eintrag";

            lblAktuellerInhalt.setText(
                    typText + ": " + eintrag.getTitel() + " (" + seiten + ")"
            );

        } else {

            lblAktuellerInhalt.setText("Kein HeftEintrag ausgewählt");

        }
    }

    private void updateStatusLabel(int anzahlQuellen) {
        if (statusLabel != null) {
            if (anzahlQuellen == 1) {
                statusLabel.setText("1 Quelle geladen");
            } else {
                statusLabel.setText(anzahlQuellen + " Quellen geladen");
            }
        }
    }

    private void zeigeStatusKurz(String text) {

        if (statusLabel == null) return;

        statusLabel.setText(text);

        statusPause.setOnFinished(e -> updateStatusLabel(anzahlHauptbaende()));
        statusPause.playFromStart();
    }

    private void zeigeArbeitsStatus(String text) {

        if (statusLabel == null) return;

        statusLabel.setText(text);
    }


    private void oeffneHeftEintragDialog() {
        if (!schreibenErlaubt(Schreibeinstieg.HEFTEINTRAG_ANLEGEN)) {
            return;
        }

        Heft aktuellesHeft = heftListView.getSelectionModel().getSelectedItem();

        if (aktuellesHeft == null) {
            showAlert("Hinweis", "Bitte zuerst ein Heft auswählen.");
            return;
        }

        if (markierteStartSeite == null || markierteEndeSeite == null) {
            showAlert("Hinweis", "Bitte zuerst einen Seitenbereich markieren.");
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Neuen HeftEintrag anlegen");
        dialog.setHeaderText("HeftEintrag aus markiertem Seitenbereich anlegen");

        ButtonType speichernButtonType = new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
        ButtonType abbrechenButtonType = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(speichernButtonType, abbrechenButtonType);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.getStyleClass().add(Stilklassen.FORMULAR);

        TextField txtNro = new TextField();
        TextField txtTitel = new TextField();

        ComboBox<HeftEintragTyp> cmbTyp = new ComboBox<>();

        List<HeftEintragTyp> typen =
                heftEintragRepository.findAllTypen();

        cmbTyp.getItems().addAll(typen);

        if(!typen.isEmpty()){
            cmbTyp.getSelectionModel().selectFirst();
        }

        DatePicker dpDatum = new DatePicker();

        TextField txtSeiteVon = new TextField(String.valueOf(markierteStartSeite));
        txtSeiteVon.setEditable(false);

        TextField txtSeiteBis = new TextField(String.valueOf(markierteEndeSeite));
        txtSeiteBis.setEditable(false);

        TextArea txtForschungsnotiz = new TextArea();
        txtForschungsnotiz.setPrefRowCount(4);
        txtForschungsnotiz.setWrapText(true);

        grid.add(new Label("Nro:"), 0, 0);
        grid.add(txtNro, 1, 0);

        grid.add(new Label("Titel:"), 0, 1);
        grid.add(txtTitel, 1, 1);

        grid.add(new Label("Typ:"), 0, 2);
        grid.add(cmbTyp, 1, 2);

        grid.add(new Label("Datum:"), 0, 3);
        grid.add(dpDatum, 1, 3);

        grid.add(new Label("Seite von:"), 0, 4);
        grid.add(txtSeiteVon, 1, 4);

        grid.add(new Label("Seite bis:"), 0, 5);
        grid.add(txtSeiteBis, 1, 5);

        grid.add(new Label("Forschungsnotiz:"), 0, 6);
        grid.add(txtForschungsnotiz, 1, 6);
        txtForschungsnotiz.setPrefHeight(100);

        dialog.getDialogPane().setContent(grid);

        // ORD-SEC-02b.1 (W9): bei Validierungs- oder Speicherfehler erneut anzeigen, Eingaben bleiben erhalten
        while (true) {
        Optional<ButtonType> result = dialog.showAndWait();

        if (result.isEmpty() || result.get() != speichernButtonType) {
            return;
        }

        String nro = txtNro.getText() != null ? txtNro.getText().trim() : "";
        String titel = txtTitel.getText() != null ? txtTitel.getText().trim() : "";

        String forschungsnotiz =
                txtForschungsnotiz.getText() != null
                        ? txtForschungsnotiz.getText().trim()
                        : "";

        if (titel.isEmpty()) {
            showAlert("Hinweis", "Bitte einen Titel eingeben.");
            continue; // ORD-SEC-02b.1 (W9): Eingaben bleiben erhalten
        }

            HeftEintrag eintrag = new HeftEintrag();

            // Diese Setter bitte ggf. an deine echte HeftEintrag-Klasse anpassen
            eintrag.setHeftID(aktuellesHeft.getHeftID());

            HeftEintragTyp typ = cmbTyp.getValue();

            int typID = typ != null
                    ? typ.getHeftEintragTypID()
                    : 1;

            eintrag.setHeftEintragTypID(typID);
            eintrag.setNro(nro);
            eintrag.setTitel(titel);
            eintrag.setDatum(dpDatum.getValue());
            eintrag.setSeiteVon(markierteStartSeite);
            eintrag.setSeiteBis(markierteEndeSeite);
            eintrag.setForschungsnotiz(forschungsnotiz);

            try {
                heftEintragRepository.insert(eintrag);
            } catch (Exception speicherFehler) {
                SchreibfehlerAnzeige.zeige(null, "HeftEintrag anlegen", speicherFehler);
                SpeicherAusgang ausgang = SpeicherAusgang.von(speicherFehler);
                if (ausgang == SpeicherAusgang.NICHT_GESPEICHERT) {
                    continue; // nachweislich nichts gespeichert: Dialog mit denselben Eingaben erneut anzeigen
                }
                if (ausgang == SpeicherAusgang.UNKLAR) {
                    // ORD-SEC-02b.2e (W9): Eingaben bleiben sichtbar, Speichern gesperrt, keine Erfolgsanzeige
                    sperreSpeichernUngeklaert(dialog, speichernButtonType);
                    continue;
                }
                return; // Commit bestaetigt (Journal unvollstaendig, sperrt): keine erneute Speicherung
            }

        try {
            List<HeftEintrag> liste =
                    heftEintragRepository.findByHeft(aktuellesHeft.getHeftID());

            aktuelleHeftEintragListe.clear();
            aktuelleHeftEintragListe.addAll(liste);
            aktualisiereTypfilter();
            wendeTypfilterAn();

            for (HeftEintrag h : tblHeftEintraege.getItems()) {
                if (h.getHeftEintragID() == eintrag.getHeftEintragID()) {
                    tblHeftEintraege.getSelectionModel().select(h);
                    tblHeftEintraege.scrollTo(h);
                    break;
                }
            }

            markierteStartSeite = null;
            markierteEndeSeite = null;
            updateSeitenmarkierung();

            updateOutputButtons();

            showAlert("Erfolg", "HeftEintrag wurde angelegt.");

        } catch (Exception ex) {
            // gespeichert; nur die Aktualisierung der Anzeige ist fehlgeschlagen
            showAlert("Hinweis", "HeftEintrag wurde gespeichert, die Anzeige konnte aber nicht aktualisiert werden:\n"
                    + ex.getMessage());
        }
            return;
        } // ORD-SEC-02b.1 (W9): Dialog bis zur erfolgreichen Speicherung bzw. zum Abbruch
    }

    private void oeffneHeftEintragDialog(HeftEintrag eintrag) {
        if (!schreibenErlaubt(Schreibeinstieg.HEFTEINTRAG_AENDERN)) {
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("HeftEintrag ändern");
        dialog.setHeaderText("HeftEintrag bearbeiten");

        ButtonType speichernButtonType =
                new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);

        ButtonType abbrechenButtonType =
                new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);

        dialog.getDialogPane().getButtonTypes().addAll(
                speichernButtonType,
                abbrechenButtonType
        );

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.getStyleClass().add(Stilklassen.FORMULAR);

        TextField txtNro = new TextField(eintrag.getNro());
        TextField txtTitel = new TextField(eintrag.getTitel());

        ComboBox<HeftEintragTyp> cmbTyp = new ComboBox<>();

        List<HeftEintragTyp> typen =
                heftEintragRepository.findAllTypen();

        cmbTyp.getItems().addAll(typen);

        for(HeftEintragTyp typ : typen){

            if(typ.getHeftEintragTypID()
                    == eintrag.getHeftEintragTypID()){

                cmbTyp.getSelectionModel().select(typ);
                break;
            }
        }

        DatePicker dpDatum =
                new DatePicker(eintrag.getDatum());

        TextField txtSeiteVon =
                new TextField(String.valueOf(eintrag.getSeiteVon()));

        TextField txtSeiteBis =
                new TextField(String.valueOf(eintrag.getSeiteBis()));

        txtSeiteVon.setEditable(true);
        txtSeiteBis.setEditable(true);

        TextArea txtForschungsnotiz = new TextArea();
        txtForschungsnotiz.setPrefRowCount(4);
        txtForschungsnotiz.setWrapText(true);
        txtForschungsnotiz.setPrefHeight(100);

        if (eintrag.getForschungsnotiz() != null) {
            txtForschungsnotiz.setText(eintrag.getForschungsnotiz());
        }

        grid.add(new Label("Nro:"),0,0);
        grid.add(txtNro,1,0);

        grid.add(new Label("Titel:"),0,1);
        grid.add(txtTitel,1,1);

        grid.add(new Label("Typ:"),0,2);
        grid.add(cmbTyp,1,2);

        grid.add(new Label("Datum:"),0,3);
        grid.add(dpDatum,1,3);

        grid.add(new Label("Seite von:"),0,4);
        grid.add(txtSeiteVon,1,4);

        grid.add(new Label("Seite bis:"),0,5);
        grid.add(txtSeiteBis,1,5);

        grid.add(new Label("Forschungsnotiz:"), 0, 6);
        grid.add(txtForschungsnotiz, 1, 6);

        dialog.getDialogPane().setContent(grid);

        // ORD-SEC-02b.1 (W9): bei Validierungs- oder Speicherfehler erneut anzeigen, Eingaben bleiben erhalten
        while (true) {
        Optional<ButtonType> result = dialog.showAndWait();

        if (result.isEmpty() || result.get() != speichernButtonType) {
            return;
        }

        String nro = txtNro.getText().trim();
        String titel = txtTitel.getText().trim();

        String seiteVonText = txtSeiteVon.getText().trim();
        String seiteBisText = txtSeiteBis.getText().trim();

        if (titel.isEmpty()) {
            showAlert("Hinweis","Titel darf nicht leer sein.");
            continue; // ORD-SEC-02b.1 (W9): Eingaben bleiben erhalten
        }

        if (seiteVonText.isEmpty() || seiteBisText.isEmpty()) {
            showAlert("Hinweis", "Seite von und Seite bis dürfen nicht leer sein.");
            continue; // ORD-SEC-02b.1 (W9): Eingaben bleiben erhalten
        }

        int seiteVonNeu;
        int seiteBisNeu;

        try {
            seiteVonNeu = Integer.parseInt(seiteVonText);
            seiteBisNeu = Integer.parseInt(seiteBisText);
        } catch (NumberFormatException ex) {
            showAlert("Hinweis", "Seite von und Seite bis müssen Zahlen sein.");
            continue; // ORD-SEC-02b.1 (W9): Eingaben bleiben erhalten
        }

        if(seiteBisNeu < seiteVonNeu){

            showAlert(
                    "Hinweis",
                    "Seite bis darf nicht kleiner als Seite von sein."
            );

            continue; // ORD-SEC-02b.1 (W9): Eingaben bleiben erhalten
        }

        HeftEintragTyp typ = cmbTyp.getValue();

        int typID = typ != null
                ? typ.getHeftEintragTypID()
                : 1;

        // ORD-SEC-02b.2e (W9): neue Werte bleiben nur bei bestaetigter Speicherung im Modell
        var altNro = eintrag.getNro();
        var altTitel = eintrag.getTitel();
        var altDatum = eintrag.getDatum();
        var altNotiz = eintrag.getForschungsnotiz();
        var altTyp = eintrag.getHeftEintragTypID();
        var altVon = eintrag.getSeiteVon();
        var altBis = eintrag.getSeiteBis();
        String neueNotiz = txtForschungsnotiz.getText();
        java.time.LocalDate neuesDatum = dpDatum.getValue();

        SpeicherAusgang.Ergebnis erg = SpeicherAusgang.aendere(() -> {
            eintrag.setNro(nro);
            eintrag.setTitel(titel);
            eintrag.setDatum(neuesDatum);
            eintrag.setForschungsnotiz(neueNotiz);
            eintrag.setHeftEintragTypID(typID);
            eintrag.setSeiteVon(seiteVonNeu);
            eintrag.setSeiteBis(seiteBisNeu);
        }, () -> {
            eintrag.setNro(altNro);
            eintrag.setTitel(altTitel);
            eintrag.setDatum(altDatum);
            eintrag.setForschungsnotiz(altNotiz);
            eintrag.setHeftEintragTypID(altTyp);
            eintrag.setSeiteVon(altVon);
            eintrag.setSeiteBis(altBis);
        }, () -> heftEintragRepository.update(eintrag));

        if (erg.fehler() != null) {
            SchreibfehlerAnzeige.zeige(null, "HeftEintrag ändern", erg.fehler());
            if (erg.ausgang() == SpeicherAusgang.NICHT_GESPEICHERT) {
                continue; // Dialog mit denselben Eingaben erneut anzeigen
            }
            if (erg.ausgang() == SpeicherAusgang.UNKLAR) {
                sperreSpeichernUngeklaert(dialog, speichernButtonType);   // Eingaben sichtbar, Speichern gesperrt
                continue;
            }
            return; // Commit bestaetigt (Journal unvollstaendig, sperrt): keine erneute Speicherung
        }

        zeigeGeaendertenHeftEintrag(eintrag);
        return;
        } // ORD-SEC-02b.1 (W9): Dialog bis zur erfolgreichen Speicherung bzw. zum Abbruch

    }

    /** ORD-SEC-02b.2e (W9): ungeklaerter Ausgang - Eingaben bleiben sichtbar, Speichern ist gesperrt. */
    private static void sperreSpeichernUngeklaert(Dialog<?> dialog, ButtonType speichern) {
        dialog.setHeaderText(SpeicherAusgang.HINWEIS_UNKLAR);
        dialog.getDialogPane().lookupButton(speichern).setDisable(true);
    }

    private void zeigeGeaendertenHeftEintrag(HeftEintrag eintrag){

        try{

            Heft heft =
                    heftListView.getSelectionModel().getSelectedItem();

            List<HeftEintrag> liste =
                    heftEintragRepository.findByHeft(heft.getHeftID());

            aktuelleHeftEintragListe.clear();
            aktuelleHeftEintragListe.addAll(liste);
            aktualisiereTypfilter();
            wendeTypfilterAn();

            for(HeftEintrag h : tblHeftEintraege.getItems()){

                if(h.getHeftEintragID() ==
                        eintrag.getHeftEintragID()){

                    tblHeftEintraege
                            .getSelectionModel()
                            .select(h);

                    break;
                }
            }

            showAlert("Erfolg",
                    "HeftEintrag wurde geändert.");

        }
        catch(Exception e){
            // gespeichert; nur die Aktualisierung der Anzeige ist fehlgeschlagen
            showAlert("Hinweis",
                    "HeftEintrag wurde geändert, die Anzeige konnte aber nicht aktualisiert werden:\n"
                            + e.getMessage());
        }
    }

    private void oeffneHeftDialog() {
        oeffneHeftDialog(null);
    }

       private void oeffneHeftDialog(HeftEingabe eingabe) {
        if (!schreibenErlaubt(eingabe == null ? Schreibeinstieg.HEFT_ANLEGEN : Schreibeinstieg.HEFT_AENDERN)) {
            return;
        }

        boolean istAendern = eingabe != null;

        if (!istAendern && (markierteStartSeite == null || markierteEndeSeite == null)) {
            Alert alert = new Alert(Alert.AlertType.WARNING);
            alert.setTitle("Keine Seitenmarkierung");
            alert.setHeaderText(null);
            alert.setContentText("Bitte zuerst einen Seitenbereich markieren.");
            alert.showAndWait();
            return;
        }

        Dialog<HeftEingabe> dialog = new Dialog<>();

        if (istAendern) {
            dialog.setTitle("Heft ändern");
            dialog.setHeaderText("Vorhandenes Heft bearbeiten");
        } else {
            dialog.setTitle("Heft erfassen");
            dialog.setHeaderText("Heft aus markiertem Seitenbereich anlegen (" +
                    markierteStartSeite + " bis " + markierteEndeSeite + ")");
        }

        ButtonType btnOKType     = new ButtonType("OK", ButtonBar.ButtonData.OK_DONE);
        ButtonType btnCancelType = ButtonType.CANCEL;

        dialog.getDialogPane().getButtonTypes().addAll(btnOKType, btnCancelType);

        // Buttons als Button holen (wichtig für setDefaultButton / setCancelButton)
        Button btnOk     = (Button) dialog.getDialogPane().lookupButton(btnOKType);
        Button btnCancel = (Button) dialog.getDialogPane().lookupButton(btnCancelType);

        // Default- & Cancel-Verhalten abschalten → Enter triggert NICHT mehr automatisch OK/Cancel
        btnOk.setDefaultButton(false);
        btnCancel.setCancelButton(false);

        btnOk.setDisable(true);  // anfangs deaktiviert

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20));

        TextField txtHeftNummer = new TextField(eingabe != null ? eingabe.nummer() : "");
        txtHeftNummer.setPromptText("z. B. I, IV, XII");

        DatePicker dpDatum = new DatePicker(eingabe != null ? eingabe.datum() : null);
        dpDatum.setPromptText("Ausgabedatum");

        TextField txtOrt = new TextField(eingabe != null ? eingabe.ort() : "");
        txtOrt.setPromptText("z. B. Berlin, Wien, ...");

        String initialSeiteVon = "";
        String initialSeiteBis = "";

        if (eingabe != null) {
            if (eingabe.seiteVon() != null) {
                initialSeiteVon = String.valueOf(eingabe.seiteVon());
            }

            if (eingabe.seiteBis() != null) {
                initialSeiteBis = String.valueOf(eingabe.seiteBis());
            }
        }
        else if (markierteStartSeite != null && markierteEndeSeite != null) {
            initialSeiteVon = String.valueOf(markierteStartSeite);
            initialSeiteBis = String.valueOf(markierteEndeSeite);
        }

        TextField txtSeiteVon = new TextField(initialSeiteVon);
        TextField txtSeiteBis = new TextField(initialSeiteBis);

        txtSeiteVon.setTextFormatter(new TextFormatter<>(change ->
                change.getControlNewText().matches("\\d*") ? change : null));

        txtSeiteBis.setTextFormatter(new TextFormatter<>(change ->
                change.getControlNewText().matches("\\d*") ? change : null));

        txtSeiteVon.setOnAction(e -> txtSeiteBis.requestFocus());

        txtSeiteBis.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                btnOk.requestFocus();
                event.consume();
            }
        });

        txtSeiteVon.setPrefWidth(80);
        txtSeiteBis.setPrefWidth(80);

        // ORD-SEC-02b.2e (W9): nach ungeklaertem Ausgang bleibt OK gesperrt (auch bei Eingabeaenderungen)
        java.util.concurrent.atomic.AtomicBoolean ungeklaert = new java.util.concurrent.atomic.AtomicBoolean();

        btnOk.addEventFilter(ActionEvent.ACTION, event -> {
            if (ungeklaert.get()) {
                event.consume();
                return;
            }
            String nummer = txtHeftNummer.getText().trim();
            String seiteVonText = txtSeiteVon.getText().trim();
            String seiteBisText = txtSeiteBis.getText().trim();

            if (nummer.isEmpty()) {
                showAlert("Fehler", "Bitte eine Heftnummer eingeben.");
                event.consume();
                return;
            }

            if (seiteVonText.isEmpty() || seiteBisText.isEmpty()) {
                showAlert("Fehler", "Bitte Seite von und Seite bis eingeben.");
                event.consume();
                return;
            }

            try {
                int seiteVon = Integer.parseInt(seiteVonText);
                int seiteBis = Integer.parseInt(seiteBisText);

                if (seiteBis < seiteVon) {
                    showAlert("Fehler", "Seite bis darf nicht kleiner als Seite von sein.");
                    event.consume();
                    return;
                }

                int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

                Integer aktuelleHeftId = null;

                if (istAendern) {
                    Heft aktuellesHeft = heftListView.getSelectionModel().getSelectedItem();
                    if (aktuellesHeft != null) {
                        aktuelleHeftId = aktuellesHeft.getHeftID();
                    }
                }

                if (hatUeberschneidungMitVorhandenemHeft(
                        bandId,
                        seiteVon,
                        seiteBis,
                        aktuelleHeftId
                )) {
                    showAlert("Fehler", "Der Seitenbereich überschneidet sich mit einem vorhandenen Heft.");
                    event.consume();
                    return;
                }

                int maxSeiten;
                try {
                    maxSeiten = loadBilder(aktuellesGebiet, aktuellerBandNavigationEintrag).size();
                } catch (java.io.IOException e) {
                    showAlert("Bildordner", e.getMessage());
                    event.consume();
                    return;
                }

                if (seiteVon < 1 || seiteBis > maxSeiten) {
                    showAlert("Fehler",
                            "Der Seitenbereich muss zwischen 1 und " + maxSeiten + " liegen.");
                    event.consume();
                    return;
                }

                // ORD-SEC-02b.1 (W9): Speichern vor dem Schliessen; bei nachweislich nicht gespeicherter
                // Eingabe bleibt der Dialog mit allen Eingaben offen.
                HeftEingabe neueEingabe = new HeftEingabe(nummer, dpDatum.getValue(), txtOrt.getText().trim(),
                        seiteVon, seiteBis);
                SpeicherAusgang ausgang = eingabe == null ? speichereHeft(neueEingabe) : updateHeft(neueEingabe);
                if (ausgang == SpeicherAusgang.UNKLAR) {
                    ungeklaert.set(true);
                    sperreSpeichernUngeklaert(dialog, btnOKType);
                }
                if (ausgang != SpeicherAusgang.GESPEICHERT) {
                    event.consume();   // Dialog bleibt mit allen Eingaben offen
                }

            } catch (NumberFormatException ex) {
                showAlert("Fehler", "Seite von und Seite bis müssen Zahlen sein.");
                event.consume();
            }
        });

        // Live-Validierung: OK-Button nur aktiv wenn Heftnummer gefüllt
        txtHeftNummer.textProperty().addListener((obs, old, neu) ->
                btnOk.setDisable(ungeklaert.get() || neu == null || neu.trim().isEmpty()));
        btnOk.setDisable(txtHeftNummer.getText() == null || txtHeftNummer.getText().trim().isEmpty());

        // Enter in Heftnummer → zu Datum
        txtHeftNummer.setOnAction(e -> dpDatum.requestFocus());

        // Enter / Return im DatePicker-Editor → zu Ort (wichtig: EventFilter!)
        TextField dateEditor = (TextField) dpDatum.getEditor();
        dateEditor.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                txtOrt.requestFocus();
                event.consume();
            }
        });

        txtOrt.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                txtSeiteVon.requestFocus();
                event.consume();
            }
        });

        grid.add(new Label("Heftnummer (römisch):"), 0, 0);
        grid.add(txtHeftNummer, 1, 0);

        grid.add(new Label("Datum:"), 0, 1);
        grid.add(dpDatum, 1, 1);

        grid.add(new Label("Ort:"), 0, 2);
        grid.add(txtOrt, 1, 2);

        grid.add(new Label("Seite von:"), 0, 3);
        grid.add(txtSeiteVon, 1, 3);

        grid.add(new Label("Seite bis:"), 0, 4);
        grid.add(txtSeiteBis, 1, 4);

        dialog.getDialogPane().setContent(grid);

        // ResultConverter für Klick auf OK-Button
        dialog.setResultConverter(dialogBtn -> {
            if (dialogBtn == btnOKType) {
                String nummer = txtHeftNummer.getText().trim();
                LocalDate datum = dpDatum.getValue();
                String ort = txtOrt.getText().trim();

                if (nummer.isEmpty()) return null;

                if (txtSeiteVon.getText().trim().isEmpty() || txtSeiteBis.getText().trim().isEmpty()) {
                    showAlert("Fehler", "Seite von und Seite bis müssen angegeben werden.");
                    return null;
                }

                Integer seiteVon = Integer.parseInt(txtSeiteVon.getText().trim());
                Integer seiteBis = Integer.parseInt(txtSeiteBis.getText().trim());

                return new HeftEingabe(nummer, datum, ort, seiteVon, seiteBis);
            }
            return null;
        });

        Platform.runLater(() -> txtHeftNummer.requestFocus());

        // Gespeichert wird im OK-Filter (ORD-SEC-02b.1, W9)
        dialog.showAndWait();
    }

    private record HeftEingabe(String nummer, LocalDate datum, String ort, Integer seiteVon, Integer seiteBis) {
        @Override
        public String toString() {
            return "Heft " + nummer + " | " + datum + " | " + ort;
        }
    }

    /**
     * @return GESPEICHERT: Dialog schliessen (auch wenn nichts zu speichern ist); NICHT_GESPEICHERT: offen,
     *         erneut speicherbar; UNKLAR: offen, Speichern gesperrt (ORD-SEC-02b.2e, W9).
     */
    private SpeicherAusgang speichereHeft(HeftEingabe eingabe) {

        if (eingabe == null) {
            return SpeicherAusgang.GESPEICHERT;   // nichts zu speichern: schliessen
        }

        Heft heft = new Heft();

        int bandId = ermittleBandId(aktuellesGebiet, aktuellesBand);

        if (bandId <= 0) {
            showAlert("Fehler", "BandID konnte nicht ermittelt werden.");
            return SpeicherAusgang.NICHT_GESPEICHERT;
        }

        heft.setBandID(bandId);
        heft.setHeftNummer(eingabe.nummer());
        heft.setAusgabeDatum(eingabe.datum());
        heft.setOrt(eingabe.ort());
        heft.setSeiteVon(eingabe.seiteVon());
        heft.setSeiteBis(eingabe.seiteBis());

        heft.setIstAktiv(true);
        heft.setSortierung(0);

        try {
            if (hatUeberschneidungMitVorhandenemHeft(
                    heft.getBandID(),
                    heft.getSeiteVon(),
                    heft.getSeiteBis(),
                    null
            )) {
                showAlert("Fehler", "Der Seitenbereich überschneidet sich mit einem vorhandenen Heft.");
                return SpeicherAusgang.NICHT_GESPEICHERT;
            }

            heftRepository.insert(heft);
        } catch (Exception e) {
            // ORD-SEC-02b (ORD-005): keine stille Fehlerunterdrueckung; bei UNKLAR keine Anzeige als gespeichert
            SchreibfehlerAnzeige.zeige(null, "Heft anlegen", e);
            return SpeicherAusgang.von(e);
        }

        try {
            int naechsteSeite = heft.getSeiteBis() + 1;

            int bandIdReload = ermittleBandId(aktuellesGebiet, aktuellesBand);

            heftListView.getItems().setAll(
                    heftRepository.findByBand(bandIdReload)
            );

// Nach dem Anlegen nicht im neuen Heft "hängen bleiben"
            heftListView.getSelectionModel().clearSelection();
            tblHeftEintraege.getItems().clear();
            tblHeftEintraege.getSelectionModel().clearSelection();
            lstInhalteDetail.getItems().clear();
            lstInhalteDetail.getSelectionModel().clearSelection();

            lblForschungsnotiz.setText("");
            lblAktuellerInhalt.setText("Kein HeftEintrag ausgewählt");

            markierteStartSeite = null;
            markierteEndeSeite = null;
            updateSeitenmarkierung();

            updateOutputButtons();

// Direkt auf die nächste Seite springen,
// damit das nächste Heft sofort markiert werden kann.
            if (naechsteSeite >= 1 && naechsteSeite <= aktuelleBildliste.size()) {
                aktuellerBildIndex = naechsteSeite - 1;
                ladeAktuellesBild();
            } else {
                updateNavigationState();
            }

            showAlert("Erfolg", "Heft wurde angelegt. Weiter auf Seite " + naechsteSeite + ".");

        } catch (Exception e) {
            showAlert("Hinweis", "Heft wurde gespeichert, die Anzeige konnte aber nicht aktualisiert werden:\n"
                    + e.getMessage());
        }
        return SpeicherAusgang.GESPEICHERT;
    }

    /** Rueckgabe wie {@link #speichereHeft}; Modellwerte nur nach bestaetigter Speicherung (ORD-SEC-02b.2e). */
    private SpeicherAusgang updateHeft(HeftEingabe eingabe) {

        Heft heft = heftListView.getSelectionModel().getSelectedItem();

        if (heft == null) {
            return SpeicherAusgang.GESPEICHERT;   // nichts zu speichern: schliessen
        }

        if (eingabe.seiteVon() > eingabe.seiteBis()) {
            showAlert("Fehler", "Seite bis darf nicht kleiner als Seite von sein.");
            return SpeicherAusgang.NICHT_GESPEICHERT;
        }

        try {
            if (hatUeberschneidungMitVorhandenemHeft(
                    heft.getBandID(),
                    eingabe.seiteVon(),
                    eingabe.seiteBis(),
                    heft.getHeftID()
            )) {
                showAlert("Fehler", "Der Seitenbereich überschneidet sich mit einem vorhandenen Heft.");
                return SpeicherAusgang.NICHT_GESPEICHERT;
            }
        } catch (Exception e) {
            SchreibfehlerAnzeige.zeige(null, "Heft ändern", e);
            return SpeicherAusgang.NICHT_GESPEICHERT;   // Lesepruefung, nichts geschrieben
        }

        var altNummer = heft.getHeftNummer();
        var altDatum = heft.getAusgabeDatum();
        var altOrt = heft.getOrt();
        var altVon = heft.getSeiteVon();
        var altBis = heft.getSeiteBis();

        SpeicherAusgang.Ergebnis erg = SpeicherAusgang.aendere(() -> {
            heft.setHeftNummer(eingabe.nummer());
            heft.setAusgabeDatum(eingabe.datum());
            heft.setOrt(eingabe.ort());
            heft.setSeiteVon(eingabe.seiteVon());
            heft.setSeiteBis(eingabe.seiteBis());
        }, () -> {
            heft.setHeftNummer(altNummer);
            heft.setAusgabeDatum(altDatum);
            heft.setOrt(altOrt);
            heft.setSeiteVon(altVon);
            heft.setSeiteBis(altBis);
        }, () -> heftRepository.update(heft));

        if (erg.fehler() != null) {
            SchreibfehlerAnzeige.zeige(null, "Heft ändern", erg.fehler());
            return erg.ausgang();
        }

        try {
            List<Heft> liste = heftRepository.findByBand(heft.getBandID());
            heftListView.getItems().setAll(liste);

            for (Heft h : liste) {
                if (h.getHeftID() == heft.getHeftID()) {
                    heftListView.getSelectionModel().select(h);
                    break;
                }
            }

            showAlert("Erfolg", "Heft wurde geändert.");

        } catch (Exception e) {
            showAlert("Hinweis", "Heft wurde geändert, die Anzeige konnte aber nicht aktualisiert werden:\n"
                    + e.getMessage());
        }
        return SpeicherAusgang.GESPEICHERT;
    }

    private void heftAendern() {

        Heft heft = heftListView.getSelectionModel().getSelectedItem();

        if (heft == null) {
            Alert alert = new Alert(Alert.AlertType.WARNING);
            alert.setTitle("Kein Heft gewählt");
            alert.setHeaderText(null);
            alert.setContentText("Bitte zuerst ein Heft auswählen.");
            alert.showAndWait();
            return;
        }
        HeftEingabe eingabe = new HeftEingabe(
                heft.getHeftNummer(),
                heft.getAusgabeDatum(),
                heft.getOrt(),
                heft.getSeiteVon(),
                heft.getSeiteBis()
        );

        oeffneHeftDialog(eingabe);
    }

    private void heftEintragAendern() {

        HeftEintrag eintrag =
                tblHeftEintraege.getSelectionModel().getSelectedItem();

        if (eintrag == null) {
            showAlert("Hinweis", "Bitte zuerst einen HeftEintrag auswählen.");
            return;
        }

        oeffneHeftEintragDialog(eintrag);
    }

    private void zeigeSeitenstandLabel() {
        if (txtSeiteDirekt != null) {
            txtSeiteDirekt.setVisible(false);
            txtSeiteDirekt.setManaged(false);
        }

        if (lblSeitenstand != null) {
            lblSeitenstand.setVisible(true);
            lblSeitenstand.setManaged(true);
        }
    }

    private int getAktiverBereichVon() {

        InhaltTabellenEintrag inhalt =
                lstInhalteDetail.getSelectionModel().getSelectedItem();

        if (inhalt != null && inhalt.getSeiteVon() != null && inhalt.getSeiteVon() > 0) {
            return inhalt.getSeiteVon();
        }

        HeftEintrag eintrag = tblHeftEintraege.getSelectionModel().getSelectedItem();

        if (eintrag != null && eintrag.getSeiteVon() > 0) {
            return eintrag.getSeiteVon();
        }

        Heft heft = heftListView.getSelectionModel().getSelectedItem();

        if (heft != null && heft.getSeiteVon() > 0) {
            return heft.getSeiteVon();
        }

        return 1;
    }

    private int getAktiverBereichBis() {

        InhaltTabellenEintrag inhalt =
                lstInhalteDetail.getSelectionModel().getSelectedItem();

        if (inhalt != null && inhalt.getSeiteVon() != null && inhalt.getSeiteVon() > 0) {
            return inhalt.getSeiteBis() == null || inhalt.getSeiteBis() < inhalt.getSeiteVon()
                    ? inhalt.getSeiteVon() : inhalt.getSeiteBis();
        }

        if (inhalt != null && inhalt.getSeiteBis() != null && inhalt.getSeiteBis() > 0) {
            return inhalt.getSeiteBis();
        }

        HeftEintrag eintrag = tblHeftEintraege.getSelectionModel().getSelectedItem();

        if (eintrag != null && eintrag.getSeiteVon() > 0) {
            return eintrag.getSeiteBis() == null || eintrag.getSeiteBis() < eintrag.getSeiteVon()
                    ? eintrag.getSeiteVon() : eintrag.getSeiteBis();
        }

        if (eintrag != null && eintrag.getSeiteBis() != null && eintrag.getSeiteBis() > 0) {
            return eintrag.getSeiteBis();
        }

        Heft heft = heftListView.getSelectionModel().getSelectedItem();

        if (heft != null && heft.getSeiteBis() > 0) {
            return heft.getSeiteBis();
        }

        return aktuelleBildliste.size();

    }

    private boolean hatUeberschneidungMitVorhandenemHeft(int bandId, int seiteVon, int seiteBis, Integer aktuelleHeftId) {
        List<Heft> vorhandeneHefte = heftRepository.findByBand(bandId);

        for (Heft vorhandenesHeft : vorhandeneHefte) {

            if (aktuelleHeftId != null && vorhandenesHeft.getHeftID() == aktuelleHeftId) {
                continue;
            }

            if (seiteVon <= vorhandenesHeft.getSeiteBis() && seiteBis >= vorhandenesHeft.getSeiteVon()) {
                return true;
            }
        }

        return false;
    }

    private void oeffneBandJahrDialog() {
        if (!schreibenErlaubt(Schreibeinstieg.BAND_ANLEGEN)) {
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Band/Jahr anlegen");
        dialog.setHeaderText("Neue Stammdaten für Band/Jahr erfassen");

        ButtonType speichernButtonType =
                new ButtonType(
                        "Speichern & weiter",
                        ButtonBar.ButtonData.OK_DONE
                );

        ButtonType schliessenButtonType =
                new ButtonType(
                        "Schließen",
                        ButtonBar.ButtonData.CANCEL_CLOSE
                );

        dialog.getDialogPane().getButtonTypes().addAll(
                speichernButtonType,
                schliessenButtonType
        );

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20));

        ComboBox<String> cmbGebiet = new ComboBox<>();
        cmbGebiet.getItems().addAll(loadGebiete());
        cmbGebiet.setPrefWidth(220);

        ComboBox<String> cmbBandart = new ComboBox<>();
        cmbBandart.getItems().addAll(
                "Hauptband",
                "Unterband"
        );
        cmbBandart.getSelectionModel().selectFirst();
        cmbBandart.setPrefWidth(220);

        TextField txtJahr = new TextField();
        txtJahr.setPromptText("z. B. 1846");

        txtJahr.setTextFormatter(new TextFormatter<>(change ->
                change.getControlNewText().matches("\\d*")
                        ? change
                        : null
        ));

        ComboBox<String> cmbHauptband = new ComboBox<>();
        cmbHauptband.setPrefWidth(220);
        cmbHauptband.setDisable(true);
        cmbHauptband.setPromptText("Hauptband auswählen");

        TextField txtUnterbandTitel = new TextField();
        txtUnterbandTitel.setPromptText(
                "z. B. Beiheft_02 oder Register"
        );
        txtUnterbandTitel.setDisable(true);
        txtUnterbandTitel.setPrefWidth(220);

        grid.add(new Label("Bandart:"), 0, 0);
        grid.add(cmbBandart, 1, 0);

        grid.add(new Label("Gebiet:"), 0, 1);
        grid.add(cmbGebiet, 1, 1);

        grid.add(new Label("Jahr/Band:"), 0, 2);
        grid.add(txtJahr, 1, 2);

        grid.add(
                new Label("Übergeordneter Hauptband:"),
                0,
                3
        );
        grid.add(cmbHauptband, 1, 3);

        grid.add(new Label("Unterbandtitel:"), 0, 4);
        grid.add(txtUnterbandTitel, 1, 4);

        cmbGebiet.setOnAction(e -> {

            String gebiet = cmbGebiet.getValue();

            cmbHauptband.getItems().clear();

            if (gebiet != null && !gebiet.isBlank()) {
                cmbHauptband.getItems().addAll(
                        loadBaende(gebiet)
                );
            }
        });

        cmbBandart.setOnAction(e -> {

            boolean istUnterband =
                    "Unterband".equals(cmbBandart.getValue());

            cmbHauptband.setDisable(!istUnterband);
            txtUnterbandTitel.setDisable(!istUnterband);

            if (!istUnterband) {
                cmbHauptband.getSelectionModel()
                        .clearSelection();

                txtUnterbandTitel.clear();
            }
        });

        dialog.getDialogPane().setContent(grid);

        Button btnSpeichern =
                (Button) dialog.getDialogPane()
                        .lookupButton(speichernButtonType);

        btnSpeichern.setDefaultButton(true);

        btnSpeichern.addEventFilter(
                ActionEvent.ACTION,
                event -> {

                    /*
                     * Wichtig:
                     * Der Klick wird grundsätzlich verbraucht.
                     * Dadurch bleibt der Dialog geöffnet.
                     */
                    event.consume();

                    String bandart = cmbBandart.getValue();
                    String gebiet = cmbGebiet.getValue();

                    String jahr =
                            txtJahr.getText() != null
                                    ? txtJahr.getText().trim()
                                    : "";

                    if (gebiet == null || gebiet.isBlank()) {
                        showAlert(
                                "Fehler",
                                "Bitte ein Gebiet auswählen."
                        );
                        return;
                    }

                    if (jahr.isBlank()) {
                        showAlert(
                                "Fehler",
                                "Bitte ein Jahr/Band eingeben."
                        );
                        txtJahr.requestFocus();
                        return;
                    }

                    int jahrInt;

                    try {
                        jahrInt = Integer.parseInt(jahr);
                    } catch (NumberFormatException ex) {
                        showAlert(
                                "Fehler",
                                "Das Jahr muss eine Zahl sein."
                        );
                        txtJahr.requestFocus();
                        txtJahr.selectAll();
                        return;
                    }

                    if ("Unterband".equals(bandart)) {

                        String hauptband =
                                cmbHauptband.getValue();

                        String unterbandTitel =
                                txtUnterbandTitel.getText() != null
                                        ? txtUnterbandTitel
                                        .getText()
                                        .trim()
                                        : "";

                        if (hauptband == null
                                || hauptband.isBlank()) {

                            showAlert(
                                    "Fehler",
                                    "Bitte den übergeordneten Hauptband auswählen."
                            );
                            return;
                        }

                        if (unterbandTitel.isBlank()) {
                            showAlert(
                                    "Fehler",
                                    "Bitte einen Unterbandtitel eingeben."
                            );
                            txtUnterbandTitel.requestFocus();
                            return;
                        }

                        if (unterbandTitel.matches(
                                ".*[\\\\/:*?\"<>|].*")) {

                            showAlert(
                                    "Fehler",
                                    "Der Unterbandtitel enthält ungültige Zeichen für einen Ordnernamen."
                            );
                            return;
                        }

                        int parentQuelleId =
                                quelleRepository.findHauptbandId(
                                        gebiet,
                                        hauptband
                                );

                        if (parentQuelleId <= 0) {
                            showAlert(
                                    "Fehler",
                                    "Der übergeordnete Hauptband konnte nicht ermittelt werden."
                            );
                            return;
                        }

                        boolean unterbandVorhanden;
                        try {
                            unterbandVorhanden = quelleRepository.unterbandExistiert(parentQuelleId, unterbandTitel);
                        } catch (RuntimeException pruefFehler) {
                            SchreibfehlerAnzeige.zeige(null, "Unterband anlegen", pruefFehler);
                            return;
                        }
                        if (unterbandVorhanden) {

                            showAlert(
                                    "Fehler",
                                    "Unter diesem Hauptband existiert bereits ein Unterband mit diesem Titel."
                            );
                            return;
                        }

                        File hauptbandDir;
                        try {
                            var elternband = quelleRepository.ladeBandNavigation(gebiet).stream()
                                    .filter(e -> e.getQuelleId() == parentQuelleId && !e.istUnterband())
                                    .findFirst().orElse(null);
                            hauptbandDir = bildordner(gebiet, elternband).ordner().toFile();
                        } catch (java.io.IOException | java.sql.SQLException ex) {
                            showAlert("Bildordner", ex.getMessage());
                            return;
                        }

                        File unterbandDir =
                                new File(
                                        hauptbandDir,
                                        unterbandTitel
                                );

                        if (!hauptbandDir.exists()
                                || !hauptbandDir.isDirectory()) {

                            showAlert(
                                    "Fehler",
                                    "Der Ordner des übergeordneten Hauptbandes existiert nicht:\n"
                                            + hauptbandDir
                                            .getAbsolutePath()
                            );
                            return;
                        }

                        if (unterbandDir.exists()) {
                            showAlert(
                                    "Fehler",
                                    "Der Unterordner existiert bereits:\n"
                                            + unterbandDir
                                            .getAbsolutePath()
                            );
                            return;
                        }

                        // ORD-SEC-02b.1 (K1): uebergeordneter Vorgang vor der ersten Aenderung
                        Schreibvorgang.Gesamtvorgang vorgang;
                        try {
                            vorgang = Schreibvorgang.Gesamtvorgang.eroeffne(Schreibeinstieg.UNTERBAND_ANLEGEN,
                                    "Unterband " + unterbandTitel + " zu QuelleID " + parentQuelleId
                                            + ", Ordner " + unterbandDir);
                        } catch (RuntimeException ex) {
                            SchreibfehlerAnzeige.zeige(null, "Unterband anlegen", ex);
                            return;
                        }

                        try (vorgang) {
                            vorgang.schritt("1/2 Datenbank: Unterband anlegen");
                            int neueUnterbandId;
                            try {
                                neueUnterbandId =
                                        quelleRepository.insertUnterband(
                                                parentQuelleId,
                                                gebiet,
                                                jahrInt,
                                                unterbandTitel,
                                                unterbandTitel
                                        );
                            } catch (RuntimeException dbFehler) {
                                vorgang.nachFehlerOhneAenderung(dbFehler, false);
                                throw dbFehler;
                            }
                            vorgang.merkeAngelegt(neueUnterbandId);

                            vorgang.schritt("2/2 Dateisystem: Ordner anlegen: " + unterbandDir
                                    + " (QuelleID " + neueUnterbandId + ")");
                            if (!unterbandDir.mkdir()) {

                                String ausgleich = gleicheBandAnlageAus(vorgang, neueUnterbandId,
                                        "Ordner nicht angelegt: " + unterbandDir);

                                showAlert(
                                        "Fehler",
                                        "Der Unterbandordner konnte nicht angelegt werden." + ausgleich
                                );
                                return;
                            }
                            vorgang.fertig("QuelleID " + neueUnterbandId + " und Ordner " + unterbandDir + " angelegt");

                            invalidateGebieteCache();

                            waehleGebietSynchron(gebiet);

                            ladeBandauswahl(gebiet);

                            updateStatusLabel(
                                    anzahlHauptbaende()
                            );

                            waehleBandNachQuelleId(
                                    neueUnterbandId
                            );

                            bandAuswahl.requestFocus();

                            zeigeStatusKurz(
                                    "Unterband wurde angelegt: "
                                            + unterbandTitel
                            );

                            txtUnterbandTitel.clear();
                            txtUnterbandTitel.requestFocus();

                        } catch (Exception ex) {
                            // Ohne bestaetigten Abschluss bleibt der Vorgang sperrend (kein ungeprueftes Nacharbeiten).
                            showAlert(
                                    "Fehler",
                                    "Unterband konnte nicht angelegt werden.\n"
                                            + SchreibfehlerAnzeige.text(ex)
                            );
                        }

                        return;
                    }

                    /*
                     * Hauptband
                     */
                    boolean bandVorhanden;
                    try {
                        bandVorhanden = quelleRepository.bandExistiert(gebiet, jahrInt);
                    } catch (RuntimeException pruefFehler) {
                        SchreibfehlerAnzeige.zeige(null, "Band/Jahr anlegen", pruefFehler);
                        return;
                    }
                    if (bandVorhanden) {

                        showAlert(
                                "Fehler",
                                "Dieses Band/Jahr existiert bereits."
                        );
                        txtJahr.requestFocus();
                        txtJahr.selectAll();
                        return;
                    }

                    int neueBandId = 0;

                    File rootDir =
                            new File(Config.getImageRootPath());

                    File gebietDir =
                            new File(rootDir, gebiet);

                    File bandDir =
                            new File(
                                    gebietDir,
                                    String.valueOf(jahrInt)
                            );

                    // ORD-SEC-02b: Gebietsordner vor dem DB-Eintrag pruefen (kein unnoetiger Ausgleich)
                    if (!gebietDir.exists()) {
                        showAlert(
                                "Fehler",
                                "Gebietsordner existiert nicht."
                        );
                        return;
                    }

                    // ORD-SEC-02b.1 (K1): uebergeordneter Vorgang vor der ersten Aenderung
                    Schreibvorgang.Gesamtvorgang vorgang;
                    try {
                        vorgang = Schreibvorgang.Gesamtvorgang.eroeffne(Schreibeinstieg.BAND_ANLEGEN,
                                "Band " + gebiet + " " + jahrInt + ", Ordner " + bandDir);
                    } catch (RuntimeException ex) {
                        SchreibfehlerAnzeige.zeige(null, "Band/Jahr anlegen", ex);
                        return;
                    }

                    try (vorgang) {
                        vorgang.schritt("1/2 Datenbank: Band anlegen");
                        try {
                            neueBandId = quelleRepository.insertBand(
                                    gebiet,
                                    jahrInt
                            );
                        } catch (RuntimeException dbFehler) {
                            vorgang.nachFehlerOhneAenderung(dbFehler, false);
                            throw dbFehler;
                        }
                        vorgang.merkeAngelegt(neueBandId);

                        // ORD-SEC-02b.2a: nur ein tatsaechliches Verzeichnis gilt als Bandordner
                        boolean ordnerVorhanden = bandDir.isDirectory();
                        boolean dateiKollision = !ordnerVorhanden && bandDir.exists();
                        vorgang.schritt("2/2 Dateisystem: Ordner anlegen: " + bandDir + " (QuelleID " + neueBandId
                                + (ordnerVorhanden ? ", Ordner bereits vorhanden)"
                                : dateiKollision ? ", gleichnamige Datei vorhanden)" : ")"));
                        if (!bandordnerBereit(bandDir)) {

                            String ausgleich = gleicheBandAnlageAus(vorgang, neueBandId,
                                    (dateiKollision ? "Gleichnamige Datei statt Ordner: " : "Ordner nicht angelegt: ")
                                            + bandDir);

                            showAlert(
                                    "Fehler",
                                    (dateiKollision
                                            ? "Am Zielort liegt eine gleichnamige Datei; der Band/Jahr-Ordner wurde nicht angelegt."
                                            : "Band/Jahr-Ordner konnte nicht angelegt werden.") + ausgleich
                            );
                            return;
                        }
                        vorgang.fertig("QuelleID " + neueBandId + " und Ordner " + bandDir + " vorhanden");

                        invalidateGebieteCache();

                        waehleGebietSynchron(gebiet);

                        ladeBandauswahl(gebiet);

                        updateStatusLabel(
                                anzahlHauptbaende()
                        );

                        if (neueBandId > 0) {
                            waehleBandNachQuelleId(
                                    neueBandId
                            );
                        }

                        zeigeStatusKurz(
                                "Band/Jahr wurde angelegt: "
                                        + jahrInt
                        );

                        txtJahr.setText(
                                String.valueOf(jahrInt + 1)
                        );

                        txtJahr.requestFocus();
                        txtJahr.selectAll();

                    } catch (Exception ex) {

                        showAlert(
                                "Fehler",
                                "Band/Jahr konnte nicht angelegt werden.\n" + SchreibfehlerAnzeige.text(ex)
                        );
                    }
                }
        );

        Platform.runLater(() -> {

            String aktuellesGebietAusNavigation =
                    gebietListView
                            .getSelectionModel()
                            .getSelectedItem();

            if (aktuellesGebietAusNavigation != null
                    && cmbGebiet.getItems().contains(
                    aktuellesGebietAusNavigation)) {

                cmbGebiet.getSelectionModel()
                        .select(aktuellesGebietAusNavigation);

                cmbGebiet.fireEvent(
                        new ActionEvent()
                );
            }

            txtJahr.requestFocus();
        });

        dialog.showAndWait();
    }

    /**
     * ORD-SEC-02b: Nimmt einen soeben angelegten Band-Datensatz nach einem Dateisystemfehler zurueck.
     * Datenbank und Dateisystem sind nicht gemeinsam atomar; scheitert der Ausgleich, wird das als
     * Inkonsistenz im Schreibjournal (sperrt bis zur Pruefung) und im Protokoll vermerkt.
     *
     * @return leerer Text bei erfolgreichem Ausgleich, sonst Hinweis fuer die Fehlermeldung
     */
    /**
     * ORD-SEC-02b.2a (K1): true nur, wenn danach tatsaechlich ein Verzeichnis vorliegt. Eine gleichnamige
     * Datei (oder ein anderes Nicht-Verzeichnis) gilt nicht als Bandordner und wird nicht veraendert.
     */
    static boolean bandordnerBereit(File bandDir) {
        if (bandDir.isDirectory()) {
            return true;
        }
        if (bandDir.exists()) {
            return false;
        }
        return bandDir.mkdir() && bandDir.isDirectory();
    }
    private String gleicheBandAnlageAus(Schreibvorgang.Gesamtvorgang vorgang, int bandId, String grund) {
        // ORD-SEC-02b.1 (K1): eng begrenzter Ausgleich genau des in diesem Vorgang angelegten Datensatzes,
        // unter der Anlagefreigabe; Abschluss erst nach bestaetigter Ruecknahme.
        vorgang.schritt("Ausgleich: QuelleID " + bandId + " zuruecknehmen (" + grund + ")");
        try {
            quelleRepository.nimmBandAnlageZurueck(vorgang, bandId);
        } catch (RuntimeException ausgleichsFehler) {
            String text = SchreibfehlerAnzeige.text(ausgleichsFehler).replace('\n', ' ');
            vorgang.inkonsistent("QuelleID " + bandId + " angelegt, " + grund
                    + "; Ausgleich (Loeschen) fehlgeschlagen: " + text);
            return "\n\nDer bereits gespeicherte Datenbankeintrag (QuelleID " + bandId
                    + ") konnte NICHT zurückgenommen werden:\n" + text
                    + "\n\nVermerkt als Inkonsistenz " + vorgang.id()
                    + ". Weitere Schreibvorgänge sind bis zur Prüfung gesperrt.";
        }
        vorgang.zurueckgenommen("QuelleID " + bandId + " nach '" + grund + "' wieder geloescht");
        return "\n\nDer Datenbankeintrag (QuelleID " + bandId + ") wurde zurückgenommen.";
    }

    private static boolean zeigeBereichsplan(Alert dialog, de.kluecki.db.repository.Seitenbereichsplan plan) {
        if (!plan.aenderungen().isEmpty()) {
            dialog.setHeaderText(plan.aenderungen().size() + " fachliche Seitenbereiche ändern sich");
            TextArea details = new TextArea("Seitenkennung: M<Nr> = vorhandene Seite (MappingID), N = neu eingefügte Datei."
                    + "\n\n" + String.join("\n\n", plan.aenderungen()));
            details.setEditable(false);
            details.setWrapText(true);
            details.setPrefColumnCount(72);
            details.setPrefRowCount(16);
            dialog.getDialogPane().setContent(details);
        }
        return dialog.showAndWait().filter(ButtonType.OK::equals).isPresent();
    }
}
