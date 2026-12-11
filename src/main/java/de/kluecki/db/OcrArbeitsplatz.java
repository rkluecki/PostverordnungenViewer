package de.kluecki.db;

import de.kluecki.db.UI.SchreibfehlerAnzeige;
import de.kluecki.db.config.Config;
import de.kluecki.db.UI.gestaltung.*;
import de.kluecki.db.UI.gestaltung.Symbole.Linie;
import de.kluecki.db.model.*;
import de.kluecki.db.model.OcrSeitenstand.*;
import de.kluecki.db.repository.*;
import de.kluecki.ocr.*;
import de.kluecki.ordinata.security.*;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.util.Duration;
import javafx.collections.ListChangeListener;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.StringConverter;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

final class OcrArbeitsplatz implements AutoCloseable {
    static final String TITEL = "Ordinata – OCR-Korrektur- und Qualitätsarbeitsplatz";
    private static final double MINDESTBREITE = 900;
    private static final double MINDESTHOEHE = 520;
    private static final double STANDARDANTEIL = 0.95;

    record Ziel(String gebiet, int band, String datei) {}
    record Bandinhalt(List<Heft> hefte, OcrBereich bereich) {}
    enum Aktion { SPEICHERN, BEWERTEN, ABSCHLIESSEN, WIEDERAUFNEHMEN }
    enum Wechsel { SPEICHERN, VERWERFEN, ABBRECHEN }

    interface Dienst {
        List<String> gebiete() throws Exception;
        List<BandNavigationEintrag> baende(String gebiet) throws Exception;
        Bandinhalt band(int id) throws Exception;
        OcrBereich bereich(int band, Integer heft) throws Exception;
        OcrSeitenstand seite(int id) throws Exception;
        List<File> bilder(String gebiet, int band) throws Exception;
        boolean erlaubt(Aktion aktion);
        default List<Ereignis> historie(int id) { return List.of(); }
        default boolean darfWiederherstellen() { return false; }
        default OcrSeitenstand wiederherstellen(OcrSeitenstand stand, long id) {
            throw new IllegalStateException("Wiederherstellen ist nicht freigegeben.");
        }
        OcrSeitenstand speichern(Aktion aktion, OcrSeitenstand stand, String text, Bewertung bewertung);

        static Dienst produktiv(Supplier<List<String>> gebiete, QuelleRepository quellen, HeftRepository hefte) {
            var daten = new OcrArbeitsstandRepository();
            return new Dienst() {
                public List<String> gebiete() { return gebiete.get(); }
                public List<BandNavigationEintrag> baende(String g) throws Exception { return quellen.ladeBandNavigation(g); }
                public Bandinhalt band(int id) throws Exception {
                    return new Bandinhalt(hefte.ladeHefte(id), bereich(id, null));
                }
                public OcrBereich bereich(int b, Integer h) { return daten.ladeBereich(b, h); }
                public OcrSeitenstand seite(int id) { return daten.lade(id); }
                public List<File> bilder(String g, int b) throws Exception {
                    return BildordnerAufloesung.fuerBand(Path.of(Config.getImageRootPath()), g, b,
                            quellen.ladeBandNavigation(g)).bilder();
                }
                public List<Ereignis> historie(int id) { return daten.historie(id); }
                public boolean darfWiederherstellen() {
                    return Schreibschutz.istErlaubt(Schreibeinstieg.OCR_FASSUNG_WIEDERHERSTELLEN);
                }
                public OcrSeitenstand wiederherstellen(OcrSeitenstand stand, long id) {
                    return daten.wiederherstellen(stand, id);
                }
                public boolean erlaubt(Aktion a) {
                    return Schreibschutz.istErlaubt(switch (a) {
                        case ABSCHLIESSEN -> Schreibeinstieg.OCR_PRUEFUNG_ABSCHLIESSEN;
                        case BEWERTEN -> Schreibeinstieg.OCR_BEWERTUNG_SPEICHERN;
                        case SPEICHERN, WIEDERAUFNEHMEN -> Schreibeinstieg.OCR_KORREKTUR_SPEICHERN;
                    });
                }
                public OcrSeitenstand speichern(Aktion a, OcrSeitenstand s, String t, Bewertung b) {
                    return switch (a) {
                        case SPEICHERN -> daten.speichereKorrektur(s, t, b);
                        case BEWERTEN -> daten.speichereBewertung(s, b);
                        case ABSCHLIESSEN -> daten.abschliessen(s, t, b);
                        case WIEDERAUFNEHMEN -> daten.wiederaufnehmen(s);
                    };
                }
            };
        }
    }

    private final Stage haupt;
    private final Dienst dienst;
    private final Consumer<Ziel> sprung;
    private final Consumer<Integer> aktualisiert;
    private final Supplier<Wechsel> nachfrage;
    private final Leseauftraege listenlauf = new Leseauftraege(Platform::runLater, "OCR-Bereich");
    private final Leseauftraege textlauf = new Leseauftraege(Platform::runLater, "OCR-Arbeitsstand");
    private final Leseauftraege bildlauf = new Leseauftraege(Platform::runLater, "OCR-Bild");
    private final Leseauftraege historienlauf = new Leseauftraege(Platform::runLater, "OCR-Historie");
    private final OcrVorschaubilder miniaturen = new OcrVorschaubilder();
    private java.util.Map<String, File> bilddateien = java.util.Map.of();
    private final ListChangeListener<Screen> monitore = c -> {
        if (sichtbar()) { merkeLage(); platziere(); }
    };
    final ComboBox<String> gebiet = new ComboBox<>();
    final ComboBox<BandNavigationEintrag> band = new ComboBox<>();
    final ComboBox<Heft> heft = new ComboBox<>();
    final javafx.beans.property.ObjectProperty<OcrStatus.Filter> filter =
            new javafx.beans.property.SimpleObjectProperty<>(OcrStatus.Filter.ALLE);
    private final java.util.Map<OcrStatus.Filter, ToggleButton> filtertasten =
            new java.util.EnumMap<>(OcrStatus.Filter.class);

    private static String filtertext(OcrStatus.Filter f) {
        return switch (f) {
            case AUFFAELLIG -> "Auffällig";
            case OHNE_OCR -> "Ohne OCR";
            default -> lesbar(f.name());
        };
    }
    final ListView<OcrBereich.Seite> liste = new ListView<>();
    final TableView<OcrBereich.Seite> kontrollliste = new TableView<>();
    final OcrStatistik statistik = new OcrStatistik();
    final OcrHistorienansicht historie = new OcrHistorienansicht(this::wiederherstellen);
    final OcrVergleichsansicht vergleich = new OcrVergleichsansicht(this::aktualisiereVergleich);
    final ToggleButton vorschaubilder = new ToggleButton();
    private final Tab vergleichTab = new Tab("Vergleich", vergleich);
    final Label meldung = new Label();
    private final Label entwurfHinweis = new Label();
    private final Label status = new Label();
    private final Label meta = new Label();
    private final VBox editor = new VBox(4);
    private final TextArea original = textfeld();
    final TextField suche = new TextField();
    final CheckBox leerfassung = new CheckBox("Bewusst leere Korrekturfassung");
    final ComboBox<Qualitaet> qualitaet = auswahl(Qualitaet.values(), q -> lesbar(q.name()));
    final ComboBox<Auffaelligkeit> auffaelligkeit = auswahl(Auffaelligkeit.values(), a -> switch (a) {
        case NICHT_BEURTEILT -> "Noch nicht beurteilt";
        case KEINE -> "Keine Auffälligkeit";
        case TABELLE_SPALTEN -> "Tabelle / Spalten";
        case SCHRIFTWECHSEL_FREMDSPRACHE -> "Schriftwechsel / Fremdsprache";
        case BESCHAEDIGT_UNLESERLICH -> "Seite beschädigt / unleserlich";
        case SEITENZUORDNUNG_ZWEIFELHAFT -> "Seitenzuordnung zweifelhaft";
        default -> lesbar(a.name());
    });
    final TextArea bemerkung = new TextArea();
    final Button speichern = taste("Korrektur speichern", Linie.SAVE);
    final Button weiter = taste("Übernehmen & Weiter", Linie.CHEVRON_RIGHT);
    final Button rueck = taste("Rückgängig", Linie.REFRESH_CW);
    final Button vorige = taste("Vorige Seite", Linie.CHEVRON_LEFT);
    final Button naechste = taste("Nächste Seite", Linie.CHEVRON_RIGHT);
    final Button hauptOeffnen = taste("Im Hauptfenster öffnen", Linie.BOOK_OPEN);
    private final Button wiederaufnahme = taste("Wiederaufnehmen", Linie.PENCIL);
    private final BorderPane wurzel = new BorderPane();
    private final Bereich seiten = new Bereich("Seiten", liste);
    private final Seitenvorschau vorschau = new Seitenvorschau(false);

    TextArea text;
    private Stage fenster;
    private Rectangle2D lage;
    private boolean maximiert;
    private boolean intern;
    private boolean beendet;
    private boolean schreibt;
    private final PauseTransition vergleichspause = new PauseTransition(Duration.millis(250));
    private OcrBereich umfang = new OcrBereich(List.of());
    private boolean bereichGeladen;
    private OcrBereich.Seite seite;
    private OcrSeitenstand stand;
    private String ausgangstext = "";
    private Ziel bildband;
    private List<File> bildliste = List.of();
    private Ziel letzteSeite;

    OcrArbeitsplatz(Stage haupt, Dienst dienst, Consumer<Ziel> sprung, Consumer<Integer> aktualisiert,
                    Supplier<Wechsel> nachfrage) {
        this.haupt = haupt;
        this.dienst = dienst;
        this.sprung = sprung;
        this.aktualisiert = aktualisiert;
        this.nachfrage = nachfrage == null ? this::frageUngespeichert : nachfrage;
        vergleichspause.setOnFinished(e -> aktualisiereVergleich());
        baueAnsicht();
        Screen.getScreens().addListener(monitore);
    }

    private void baueAnsicht() {
        gebiet.setPrefWidth(135);
        band.setPrefWidth(200);
        heft.setPrefWidth(160);
        band.setConverter(anzeige(BandNavigationEintrag::getAnzeigeText));
        heft.setConverter(anzeige(h -> h.getHeftNummer() + (h.getTitel() == null ? "" : " – " + h.getTitel())));
        heft.setPromptText("Ganzer Band");
        var ganz = taste("Ganzer Band", Linie.LIST);
        ganz.disableProperty().bind(heft.valueProperty().isNull());
        ganz.setOnAction(e -> heft.setValue(null));
        var ansichten = new HBox(3);
        ansichten.setAccessibleText("Ansicht");
        var gruppe = new ToggleGroup();
        for (var wert : OcrStatus.Filter.values()) {
            var taste = new ToggleButton(filtertext(wert));
            taste.getStyleClass().add("ord-segment");
            taste.setToggleGroup(gruppe);
            taste.setOnAction(e -> {
                filter.setValue(wert);
                gruppe.selectToggle(filtertasten.get(filter.getValue()));
            });
            filtertasten.put(wert, taste);
            ansichten.getChildren().add(taste);
        }
        gruppe.selectToggle(filtertasten.get(filter.getValue()));
        filter.addListener((o, a, n) -> gruppe.selectToggle(filtertasten.get(n)));
        var bereichswahl = new HBox(6, feld("Gebiet", gebiet), feld("Band", band), feld("Heft", heft), ganz);
        bereichswahl.setAlignment(javafx.geometry.Pos.BOTTOM_LEFT);
        var kopf = new FlowPane(12, 4, bereichswahl, ansichten);
        kopf.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        kopf.getStyleClass().add("ord-ocr-navigation");
        wurzel.setTop(kopf);
        suche.setPromptText("Im Editor suchen");
        suche.setPrefColumnCount(12);
        suche.setAccessibleText("Im OCR-Editor suchen");
        bemerkung.setPrefRowCount(2);
        wiederaufnahme.visibleProperty().bind(wiederaufnahme.disableProperty().not());
        wiederaufnahme.managedProperty().bind(wiederaufnahme.visibleProperty());
        bemerkung.setWrapText(true);
        var pruefung = new VBox(4, status, feld("Original-OCR-Qualität", qualitaet),
                feld("Hauptauffälligkeit", auffaelligkeit), feld("Bemerkung", bemerkung), wiederaufnahme);
        pruefung.getStyleClass().add("ord-ocr-pruefung");
        var rollen = new ScrollPane(pruefung);
        rollen.setFitToWidth(true);
        var pruefbereich = new Bereich("Prüfung und Bearbeitung", rollen);
        original.getStyleClass().add("ord-ocr-text");
        meta.setWrapText(true);
        var register = new TabPane(new Tab("OCR-Text", editor), new Tab("Original-OCR", original),
                vergleichTab, new Tab("Metadaten", new ScrollPane(meta)));
        register.getSelectionModel().selectedItemProperty().addListener((o, a, n) -> {
            if (n == vergleichTab) aktualisiereVergleich();
            else if (a == vergleichTab) {
                vergleichspause.stop();
                vergleich.leere();
            }
        });
        register.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        var bild = new Bereich("Originalseite", vorschau);
        var dokument = new SplitPane(register, bild);
        dokument.setDividerPositions(0.58);
        var sichtbar = new ToggleButton("Originalseite");
        Symbole.beschrifte(sichtbar, Linie.COLUMNS_2, "Originalseite ein- oder ausblenden");
        sichtbar.setSelected(true);
        sichtbar.selectedProperty().addListener((o, alt, neu) -> {
            if (neu) { dokument.getItems().add(bild); dokument.setDividerPositions(0.58); }
            else dokument.getItems().remove(bild);
        });
        var rechts = new SplitPane(pruefbereich, historie);
        rechts.setOrientation(javafx.geometry.Orientation.VERTICAL);
        pruefbereich.setMinHeight(0);
        historie.setMinHeight(0);
        rechts.setDividerPositions(0.72);
        var mitte = new SplitPane(seiten, dokument, rechts);
        seiten.setMinWidth(142);
        rechts.setMinWidth(224);
        mitte.setDividerPositions(0.15, 0.72);
        baueKontrollliste();
        var unten = new SplitPane(new Bereich("OCR-Kontrollliste", kontrollliste), statistik);
        unten.setDividerPositions(0.51);
        unten.setMinHeight(0);
        var arbeitsflaechen = new SplitPane(mitte, unten);
        arbeitsflaechen.setOrientation(javafx.geometry.Orientation.VERTICAL);
        arbeitsflaechen.setDividerPositions(0.53);
        var uebersicht = new ToggleButton("Kontrollliste und Statistik");
        Symbole.beschrifte(uebersicht, Linie.LIST, "Kontrollliste und Statistik ein- oder ausblenden");
        uebersicht.setSelected(true);
        uebersicht.selectedProperty().addListener((o, a, n) -> {
            if (n) {
                arbeitsflaechen.getItems().add(unten);
                arbeitsflaechen.setDividerPositions(0.53);
            } else arbeitsflaechen.getItems().remove(unten);
        });
        wurzel.setCenter(arbeitsflaechen);
        speichern.getStyleClass().add("ord-primaer");
        weiter.getStyleClass().add("ord-primaer");
        meldung.setWrapText(true);
        for (var taste : List.of(vorige, naechste, sichtbar, uebersicht, hauptOeffnen)) {
            taste.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }
        var abstand = new javafx.scene.layout.Region();
        HBox.setHgrow(abstand, Priority.ALWAYS);
        var aktionen = new HBox(5, vorige, naechste, sichtbar, uebersicht, hauptOeffnen,
                abstand, speichern, rueck, weiter);
        aktionen.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        aktionen.getStyleClass().add("ord-ocr-navigation");
        wurzel.setBottom(new VBox(aktionen, new HBox(12, entwurfHinweis, meldung)));
        wurzel.getStyleClass().add("ord-ocr-arbeitsplatz");

        vorschaubilder.setSelected(true);
        Symbole.beschrifte(vorschaubilder, Linie.COLUMNS_2, "Vorschaubilder ein- oder ausblenden");
        seiten.kopfRechts(vorschaubilder);
        liste.setFixedCellSize(66);
        liste.setCellFactory(l -> new Seitenzelle());
        vorschaubilder.selectedProperty().addListener((o, a, n) -> {
            miniaturen.verwerfe();
            liste.setFixedCellSize(n ? 66 : 46);
            liste.refresh();
        });
        beobachten(gebiet.valueProperty(), g -> ladeBaende(g, null));
        beobachten(band.valueProperty(), b -> ladeBand(b, null));
        beobachten(heft.valueProperty(), this::ladeHeft);
        beobachten(filter, f -> zeigeListe(seite == null ? null : seite.dateiname(), true));
        liste.getSelectionModel().selectedItemProperty().addListener((o, a, n) -> wechsleSeite(n));
        kontrollliste.getSelectionModel().selectedItemProperty().addListener((o, a, n) -> wechsleSeite(n));
        qualitaet.valueProperty().addListener(o -> bedienung());
        auffaelligkeit.valueProperty().addListener(o -> bedienung());
        bemerkung.textProperty().addListener(o -> bedienung());
        leerfassung.selectedProperty().addListener(o -> {
            bedienung();
            planeVergleich();
        });
        speichern.setOnAction(e -> speichere(speicheraktion(), () -> {}));
        rueck.setOnAction(e -> zeigeStand(stand));
        wiederaufnahme.setOnAction(e -> speichere(Aktion.WIEDERAUFNEHMEN, () -> {}));
        weiter.setOnAction(e -> {
            var ziel = nachbar(true);
            speichere(Aktion.ABSCHLIESSEN, () -> {
                if (ziel != null) wechsleZurMappingSeite(ziel.mappingId());
            });
        });
        vorige.setOnAction(e -> waehleNachbar(false));
        naechste.setOnAction(e -> waehleNachbar(true));
        hauptOeffnen.setOnAction(e -> {
            if (seite == null) return;
            Runnable oeffnen = () -> sprung.accept(aktuelleSeite());
            if (wechselErlaubt(oeffnen)) oeffnen.run();
        });
        zeigeStand(null);
    }

    private void baueKontrollliste() {
        kontrollliste.getStyleClass().add("ord-tabelle");
        kontrollliste.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        kontrollliste.getColumns().setAll(List.of(spalte("Seite", s -> Integer.toString(s.bildIndex()), 52),
                spalte("Bearbeitungsstatus", s -> statustext(s.status()), 155),
                spalte("Original-OCR-Qualität", s -> s.qualitaet() == null ? "–" : lesbar(s.qualitaet().name()), 110),
                spalte("Auffälligkeit", s -> s.ocrId() == null ? "–"
                        : auffaelligkeit.getConverter().toString(s.auffaelligkeit()), 135),
                spalte("Bemerkung", s -> Objects.toString(s.bemerkung(), "–"), 140),
                spalte("Bearbeitung / Prüfung (Ortszeit)", s -> s.geprueftAm() != null
                        ? "Geprüft · " + OcrHistorienansicht.zeit(s.geprueftAm())
                        : OcrHistorienansicht.zeit(s.bearbeitetAm()), 165,
                        s -> OcrHistorienansicht.utc(s.geprueftAm() != null ? s.geprueftAm() : s.bearbeitetAm()))));
    }

    private static TableColumn<OcrBereich.Seite, String> spalte(String titel,
            Function<OcrBereich.Seite, String> wert, int breite) {
        return spalte(titel, wert, breite, wert);
    }

    private static TableColumn<OcrBereich.Seite, String> spalte(String titel,
            Function<OcrBereich.Seite, String> wert, int breite, Function<OcrBereich.Seite, String> hinweis) {
        var spalte = new TableColumn<OcrBereich.Seite, String>(titel);
        spalte.setCellValueFactory(e -> new javafx.beans.property.ReadOnlyStringWrapper(wert.apply(e.getValue())));
        spalte.setPrefWidth(breite);
        spalte.setSortable(false);
        spalte.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String text, boolean leer) {
                super.updateItem(text, leer);
                setText(leer ? null : text);
                var zeile = getTableRow() == null ? null : getTableRow().getItem();
                String tooltip = leer || zeile == null ? null : hinweis.apply(zeile);
                setTooltip(tooltip == null ? null : new Tooltip(tooltip));
            }
        });
        return spalte;
    }

    private void wechsleSeite(OcrBereich.Seite ziel) {
        if (intern || Objects.equals(ziel, seite)) return;
        Runnable danach = () -> {
            if (ziel == null) {
                gleicheAuswahl(null);
                ladeSeite(null);
            } else wechsleZurMappingSeite(ziel.mappingId());
        };
        if (wechselErlaubt(danach)) danach.run();
        else gleicheAuswahl(seite);
    }

    private void wechsleZurMappingSeite(int mappingId) {
        liste.getItems().stream().filter(s -> s.mappingId() == mappingId).findFirst().ifPresent(ziel -> {
            gleicheAuswahl(ziel);
            ladeSeite(ziel);
        });
    }

    private void gleicheAuswahl(OcrBereich.Seite ziel) {
        intern(() -> {
            int index = liste.getItems().indexOf(ziel);
            if (index < 0) {
                liste.getSelectionModel().clearSelection();
                kontrollliste.getSelectionModel().clearSelection();
            } else {
                liste.getSelectionModel().select(index);
                kontrollliste.getSelectionModel().select(index);
                liste.scrollTo(index);
                kontrollliste.scrollTo(index);
            }
        });
    }

    private void planeVergleich() {
        if (!intern && vergleichTab.isSelected() && !vergleich.gespeichert()) {
            vergleich.verwerfeBerechnung();
            vergleichspause.playFromStart();
        }
    }

    private void aktualisiereVergleich() {
        vergleichspause.stop();
        if (stand == null) {
            vergleich.leere();
            return;
        }
        boolean gespeichert = vergleich.gespeichert();
        vergleich.zeige(Objects.toString(stand.original(), ""), gespeichert ? stand.korrektur() : entwurf(), gespeichert);
    }

    private void ladeHistorie(OcrSeitenstand grundlage) {
        historie.zustand(Listenzustand.laedt("Korrekturhistorie wird geladen …"));
        historienlauf.lade(p -> dienst.historie(grundlage.id()),
                ereignisse -> historie.zeige(ereignisse, grundlage, dienst.darfWiederherstellen()),
                e -> historie.zustand(Listenzustand.fehler("Korrekturhistorie konnte nicht geladen werden: "
                        + e.getMessage(), () -> ladeHistorie(grundlage))));
    }

    private void wiederherstellen(Ereignis auswahl) {
        if (stand == null || !dienst.darfWiederherstellen()) return;
        Runnable wiederherstellung = () -> {
            var aktuell = stand;
            starteSchreibvorgang(() -> dienst.wiederherstellen(aktuell, auswahl.id()),
                    "Frühere Korrekturfassung wiederhergestellt.", "Wiederherstellen fehlgeschlagen.", () -> {});
        };
        if (wechselErlaubt(wiederherstellung)) wiederherstellung.run();
    }

    private static String bildschluessel(String dateiname) {
        return dateiname.toLowerCase(java.util.Locale.ROOT);
    }

    private final class Seitenzelle extends ListCell<OcrBereich.Seite> {
        private Runnable abmelden = () -> {};
        private final javafx.scene.image.ImageView miniatur = new javafx.scene.image.ImageView();

        Seitenzelle() {
            setWrapText(true);
            setMinWidth(0);
            setPrefWidth(0);
            miniatur.setFitWidth(52);
            miniatur.setFitHeight(52);
            miniatur.setPreserveRatio(true);
            visibleProperty().addListener(o -> zeichne());
            sceneProperty().addListener(o -> zeichne());
        }

        @Override protected void updateItem(OcrBereich.Seite seite, boolean leer) {
            super.updateItem(seite, leer);
            zeichne();
        }

        private void zeichne() {
            abmelden.run();
            miniatur.setImage(null);
            var eintrag = getItem();
            if (isEmpty() || eintrag == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            setText(eintrag.bildIndex() + " · " + eintrag.dateiname() + "\n" + statustext(eintrag.status()));
            var symbol = Symbole.linie(eintrag.status().abgeschlossen() ? Linie.CHECK : switch (eintrag.status()) {
                case OHNE_OCR -> Linie.X;
                case OFFEN -> Linie.FILE_TEXT;
                case NACHPRUEFEN -> Linie.INFO;
                default -> Linie.PENCIL;
            });
            setGraphic(symbol);
            File datei = bilddateien.get(bildschluessel(eintrag.dateiname()));
            if (datei == null || !vorschaubilder.isSelected() || !isVisible() || getScene() == null) return;
            var bildplatz = new StackPane(miniatur);
            bildplatz.setMinSize(52, 52);
            bildplatz.getStyleClass().add("ord-ocr-miniatur");
            var grafik = new HBox(4, bildplatz, symbol);
            grafik.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            setGraphic(grafik);
            abmelden = miniaturen.lade(datei, bild -> {
                if (bild != null) miniatur.setImage(bild);
                else bildplatz.getChildren().setAll(Symbole.linie(Linie.INFO));
            });
        }
    }

    private <T> void beobachten(javafx.beans.property.ObjectProperty<T> auswahl, Consumer<T> wechsel) {
        auswahl.addListener((o, alt, neu) -> {
            if (intern || Objects.equals(alt, neu)) return;
            Runnable danach = () -> {
                intern(() -> auswahl.setValue(neu));
                wechsel.accept(neu);
            };
            if (wechselErlaubt(danach)) wechsel.accept(neu);
            else intern(() -> auswahl.setValue(alt));
        });
    }

    void zeige(Ziel ziel) {
        if (beendet || schreibt) return;
        if (sichtbar()) {
            fenster.setIconified(false);
            fenster.toFront();
            fenster.requestFocus();
            if (ziel == null || ziel.equals(aktuelleSeite())
                    || !wechselErlaubt(() -> ladeGebiete(ziel))) return;
        } else {
            if (fenster == null) baueFenster();
            platziere();
            fenster.show();
            fenster.toFront();
        }
        ladeGebiete(ziel == null ? letzteSeite : ziel);
    }

    private void baueFenster() {
        fenster = new Stage();
        if (haupt != null) fenster.getIcons().setAll(haupt.getIcons());
        var scene = new Scene(wurzel, 1200, 680);
        scene.getStylesheets().add(Gestaltung.stylesheetUrl());
        fenster.setScene(scene);
        javafx.beans.InvalidationListener merke = o -> Platform.runLater(() -> {
            if (sichtbar() && !fenster.isMaximized() && !fenster.isIconified()) merkeLage();
        });
        fenster.xProperty().addListener(merke);
        fenster.yProperty().addListener(merke);
        fenster.widthProperty().addListener(merke);
        fenster.heightProperty().addListener(merke);
        fenster.setOnCloseRequest(e -> { if (!wechselErlaubt(fenster::hide)) e.consume(); });
        fenster.setOnHiding(e -> {
            merkeLage();
            letzteSeite = aktuelleSeite();
            verwerfe();
            bildband = null;
            bildliste = List.of();
            bilddateien = java.util.Map.of();
            vorschau.leer("Originalseite auswählen.");
            zeigeStand(null);
        });
        bedienung();
    }

    private void platziere() {
        boolean max = maximiert;
        fenster.setMaximized(false);
        var flaechen = Screen.getScreens().stream().map(Screen::getVisualBounds).toList();
        var hauptlage = haupt == null ? null : ExplorerFenster.rechteck(haupt);
        var flaeche = Fensterregeln.arbeitsbereichFuer(lage, hauptlage, flaechen, Screen.getPrimary().getVisualBounds());
        var ziel = fensterlage(lage, flaeche);
        fenster.setMinWidth(Math.min(MINDESTBREITE, STANDARDANTEIL * flaeche.getWidth()));
        fenster.setMinHeight(Math.min(MINDESTHOEHE, STANDARDANTEIL * flaeche.getHeight()));
        fenster.setX(ziel.getMinX());
        fenster.setY(ziel.getMinY());
        fenster.setWidth(ziel.getWidth());
        fenster.setHeight(ziel.getHeight());
        fenster.setMaximized(max);
    }

    static Rectangle2D fensterlage(Rectangle2D gespeichert, Rectangle2D arbeitsbereich) {
        double breite = STANDARDANTEIL * arbeitsbereich.getWidth();
        double hoehe = STANDARDANTEIL * arbeitsbereich.getHeight();
        if (gespeichert != null && gespeichert.getWidth() >= Math.min(MINDESTBREITE, breite)
                && gespeichert.getHeight() >= Math.min(MINDESTHOEHE, hoehe)) {
            return Fensterregeln.inArbeitsbereich(gespeichert, arbeitsbereich);
        }
        return new Rectangle2D(arbeitsbereich.getMinX() + (arbeitsbereich.getWidth() - breite) / 2,
                arbeitsbereich.getMinY() + (arbeitsbereich.getHeight() - hoehe) / 2, breite, hoehe);
    }

    void merkeLage() {
        if (fenster == null) return;
        maximiert = fenster.isMaximized();
        if (!maximiert && !fenster.isIconified()) lage = ExplorerFenster.rechteck(fenster);
    }
    void ladeLage(Rectangle2D ort, boolean max) { lage = ort; maximiert = max; }
    Rectangle2D lage() { return lage; }
    boolean maximiert() { return maximiert; }
    Stage fenster() { return fenster; }
    Seitenvorschau vorschau() { return vorschau; }
    private boolean sichtbar() { return fenster != null && fenster.isShowing(); }

    private void ladeGebiete(Ziel ziel) {
        intern(() -> {
            gebiet.setValue(null); gebiet.getItems().clear();
            band.setValue(null); band.getItems().clear();
            heft.setValue(null); heft.getItems().clear();
        });
        leererBereich("Gebiete werden geladen …");
        listenlauf.lade(p -> dienst.gebiete(), ergebnis -> {
            String g = ziel != null && ergebnis.contains(ziel.gebiet()) ? ziel.gebiet()
                    : ergebnis.stream().findFirst().orElse(null);
            intern(() -> { gebiet.getItems().setAll(ergebnis); gebiet.setValue(g); });
            ladeBaende(g, ziel);
        }, e -> listenfehler(e, () -> ladeGebiete(ziel)));
    }

    private void ladeBaende(String g, Ziel ziel) {
        intern(() -> { band.setValue(null); band.getItems().clear(); heft.setValue(null); heft.getItems().clear(); });
        leererBereich(g == null ? null : "Bände werden geladen …");
        if (g == null) return;
        listenlauf.lade(p -> dienst.baende(g), ergebnis -> {
            var b = ergebnis.stream().filter(x -> ziel != null && x.getQuelleId() == ziel.band()).findFirst()
                    .orElse(ergebnis.isEmpty() ? null : ergebnis.getFirst());
            intern(() -> { band.getItems().setAll(ergebnis); band.setValue(b); });
            ladeBand(b, b != null && ziel != null && b.getQuelleId() == ziel.band() ? ziel.datei() : null);
        }, e -> listenfehler(e, () -> ladeBaende(g, ziel)));
    }

    private void ladeBand(BandNavigationEintrag b, String datei) {
        intern(() -> { heft.setValue(null); heft.getItems().clear(); });
        leererBereich(b == null ? null : "Bandseiten werden geladen …");
        if (b == null) return;
        listenlauf.lade(p -> dienst.band(b.getQuelleId()), ergebnis -> {
            intern(() -> heft.getItems().setAll(ergebnis.hefte()));
            umfang = ergebnis.bereich();
            bereichGeladen = true;
            if (datei != null && umfang.filter(filter.getValue()).stream()
                    .noneMatch(s -> datei.equalsIgnoreCase(s.dateiname()))) {
                intern(() -> filter.setValue(OcrStatus.Filter.ALLE));
            }
            zeigeListe(datei, true);
        }, e -> listenfehler(e, () -> ladeBand(b, datei)));
    }

    private void ladeHeft(Heft h) {
        var b = band.getValue();
        String datei = seite == null ? null : seite.dateiname();
        leererBereich(b == null ? null : "Seitenbereich wird geladen …");
        if (b == null) return;
        listenlauf.lade(p -> dienst.bereich(b.getQuelleId(), h == null ? null : h.getHeftID()), ergebnis -> {
            umfang = ergebnis;
            bereichGeladen = true;
            zeigeListe(datei, true);
        }, e -> listenfehler(e, () -> ladeHeft(h)));
    }

    private void leererBereich(String hinweis) {
        verwerfe();
        umfang = new OcrBereich(List.of());
        bereichGeladen = false;
        intern(() -> {
            liste.getItems().clear();
            kontrollliste.getItems().clear();
        });
        aktualisiereFilterzaehler(null);
        statistik.laden(hinweis);
        kontrollliste.setPlaceholder(hinweis == null ? Listenzustand.keineAuswahl("Bitte einen Band auswählen.")
                : Listenzustand.laedt(hinweis));
        liste.setPlaceholder(hinweis == null ? Listenzustand.keineAuswahl("Bitte einen Band auswählen.")
                : Listenzustand.laedt(hinweis));
        seiten.setAnzahl(null);
        meldung("", Meldungsstil.Art.NEUTRAL);
        ladeSeite(null);
    }

    private void listenfehler(Exception e, Runnable retry) {
        liste.setPlaceholder(Listenzustand.fehler("Seitenbereich konnte nicht geladen werden: " + e.getMessage(), retry));
        kontrollliste.setPlaceholder(Listenzustand.fehler("Kontrollliste nicht verfügbar.", retry));
        statistik.fehler(retry);
        meldung("Seitenbereich konnte nicht geladen werden.", Meldungsstil.Art.FEHLER);
    }

    private void zeigeListe(String datei, boolean laden) {
        if (!bereichGeladen || listenlauf.laedt()) return;
        var sichtbar = umfang.filter(filter.getValue());
        var ziel = sichtbar.stream().filter(s -> datei != null && datei.equalsIgnoreCase(s.dateiname())).findFirst()
                .orElse(laden && !sichtbar.isEmpty() ? sichtbar.getFirst() : null);
        intern(() -> {
            liste.getItems().setAll(sichtbar);
            kontrollliste.getItems().setAll(sichtbar);
            gleicheAuswahl(ziel);
        });
        liste.setPlaceholder(Listenzustand.leer("Keine Seiten im gewählten Filter."));
        kontrollliste.setPlaceholder(Listenzustand.leer("Keine Seiten im gewählten Filter."));
        var zahlen = umfang.statistik();
        aktualisiereFilterzaehler(zahlen);
        statistik.zeige(umfang, zahlen);
        seiten.setAnzahl(sichtbar.size());
        if (laden) ladeSeite(ziel);
    }

    private void aktualisiereFilterzaehler(OcrBereich.Statistik zahlen) {
        filtertasten.forEach((wert, taste) -> {
            String name = filtertext(wert);
            if (zahlen != null) {
                int anzahl = wert == OcrStatus.Filter.AUFFAELLIG ? zahlen.auffaellig()
                        : zahlen.status().entrySet().stream()
                        .filter(e -> wert.passt(e.getKey(), false))
                        .mapToInt(java.util.Map.Entry::getValue).sum();
                name += " (" + anzahl + ")";
            }
            taste.setText(name);
        });
    }

    private void ladeSeite(OcrBereich.Seite ziel) {
        textlauf.verwerfe();
        bildlauf.verwerfe();
        historienlauf.verwerfe();
        historie.zustand(Listenzustand.keineAuswahl("OCR-Seite auswählen."));
        seite = ziel;
        zeigeStand(null);
        if (ziel == null) {
            vorschau.leer("Originalseite auswählen.");
            return;
        }
        if (ziel.ocrId() == null) {
            meldung("Für diese Seite liegt kein OCR vor.", Meldungsstil.Art.NEUTRAL);
            editor.getChildren().setAll(Listenzustand.leer("Diese Seite hat keine OCR-Fassung."));
        } else {
            editor.getChildren().setAll(Listenzustand.laedt("OCR-Arbeitsstand wird geladen …"));
            textlauf.lade(p -> {
                var ergebnis = Objects.requireNonNull(dienst.seite(ziel.ocrId()), "OCR-Seite nicht gefunden");
                if (ergebnis.mappingId() != ziel.mappingId()) throw new IllegalStateException("Die Seitenzuordnung hat sich geändert.");
                return ergebnis;
            }, antwort -> {
                zeigeStand(antwort);
                ladeHistorie(antwort);
                meldung("Seite " + ziel.bildIndex() + " · " + ziel.dateiname(), Meldungsstil.Art.NEUTRAL);
            }, e -> {
                editor.getChildren().setAll(Listenzustand.fehler("OCR-Arbeitsstand konnte nicht geladen werden: "
                        + e.getMessage(), () -> ladeSeite(ziel)));
                meldung("OCR-Arbeitsstand konnte nicht geladen werden.", Meldungsstil.Art.FEHLER);
            });
        }
        ladeBild(aktuelleSeite());
    }

    private void ladeBild(Ziel ziel) {
        var schluessel = new Ziel(ziel.gebiet(), ziel.band(), null);
        if (schluessel.equals(bildband)) {
            zeigeBild(ziel, bildliste);
            return;
        }
        if (!bilddateien.isEmpty()) {
            miniaturen.verwerfe();
            bildband = null;
            bilddateien = java.util.Map.of();
            liste.refresh();
        }
        vorschau.laedt("Originalseite wird geladen …");
        bildlauf.lade(p -> dienst.bilder(ziel.gebiet(), ziel.band()), bilder -> {
            bildband = schluessel;
            bildliste = List.copyOf(bilder);
            var dateien = new java.util.HashMap<String, File>();
            for (File datei : bilder) dateien.putIfAbsent(bildschluessel(datei.getName()), datei);
            bilddateien = java.util.Map.copyOf(dateien);
            miniaturen.verwerfe();
            liste.refresh();
            zeigeBild(ziel, bildliste);
        }, e -> vorschau.fehler("Originalseite nicht verfügbar: " + e.getMessage()));
    }

    private void zeigeBild(Ziel ziel, List<File> bilder) {
        int position = Recherchearbeitsplatz.positionVon(bilder, ziel.datei());
        if (position < 0) vorschau.fehler("Die ausgewählte Datei ist im Bildordner nicht vorhanden.");
        else vorschau.zeige(bilder, position);
    }

    private void zeigeStand(OcrSeitenstand neu) {
        intern(() -> {
            stand = neu;
            text = textfeld();
            text.getStyleClass().add("ord-ocr-text");
            original.setText(neu == null ? "" : Objects.toString(neu.original(), ""));
            text.setText(neu == null ? "" : Objects.toString(neu.korrektur(), original.getText()));
            ausgangstext = text.getText();
            var bewertung = neu == null ? Bewertung.LEER : neu.bewertung();
            qualitaet.setValue(bewertung.qualitaet());
            auffaelligkeit.setValue(bewertung.auffaelligkeit());
            bemerkung.setText(Objects.toString(bewertung.bemerkung(), ""));
            leerfassung.setSelected(neu != null && "".equals(neu.korrektur()));
            status.setText(seite == null ? "Keine Seite ausgewählt" : statustext(neu == null ? seite.status() : neu.gruppe()));
            meta.setText(metadaten(seite, neu));
            meta.setTooltip(neu == null ? null : new Tooltip(
                    "OCR zuletzt geändert: " + Objects.toString(OcrHistorienansicht.utc(neu.geaendertAm()), "–")
                    + "\nKorrekturfassung: " + Objects.toString(OcrHistorienansicht.utc(neu.korrigiertAm()), "–")
                    + "\nFachlich geprüft: " + Objects.toString(OcrHistorienansicht.utc(neu.geprueftAm()), "–")));
            suche.clear();
            editor.getChildren().clear();
            if (neu != null) baueEditorwerkzeuge();
            else editor.getChildren().setAll(Listenzustand.keineAuswahl("OCR-Seite auswählen."));
            text.textProperty().addListener((o, alt, wert) -> {
                if (!intern && !wert.isEmpty()) leerfassung.setSelected(false);
                bedienung();
                planeVergleich();
            });
        });
        bedienung();
        if (vergleichTab.isSelected()) aktualisiereVergleich();
    }

    private void baueEditorwerkzeuge() {
        var undo = Symbole.taste(Linie.ROTATE_CCW, "Eingabe zurücknehmen");
        var redo = Symbole.taste(Linie.ROTATE_CW, "Eingabe wiederholen");
        undo.disableProperty().bind(text.undoableProperty().not().or(text.editableProperty().not()));
        redo.disableProperty().bind(text.redoableProperty().not().or(text.editableProperty().not()));
        undo.setOnAction(e -> text.undo());
        redo.setOnAction(e -> text.redo());
        var zurueck = Symbole.taste(Linie.CHEVRON_LEFT, "Vorige Fundstelle");
        var vor = Symbole.taste(Linie.CHEVRON_RIGHT, "Nächste Fundstelle");
        zurueck.setOnAction(e -> sucheText(false));
        vor.setOnAction(e -> sucheText(true));
        suche.setOnAction(e -> sucheText(true));
        leerfassung.setOnAction(e -> { if (leerfassung.isSelected()) text.clear(); bedienung(); });
        editor.getChildren().setAll(new ToolBar(undo, redo, suche, zurueck, vor), text, leerfassung);
        VBox.setVgrow(text, Priority.ALWAYS);
    }

    private void sucheText(boolean vor) {
        if (suche.getText().isBlank()) return;
        var stellen = Trefferpositionen.ermittle(text.getText(), suche.getText(), "enthält");
        if (stellen.isEmpty()) {
            meldung("Keine Fundstelle im Editor.", Meldungsstil.Art.NEUTRAL);
            return;
        }
        var treffer = vor ? stellen.stream().filter(f -> f.start() >= text.getSelection().getEnd()).findFirst()
                .orElse(stellen.getFirst())
                : stellen.reversed().stream().filter(f -> f.start() < text.getSelection().getStart()).findFirst()
                .orElse(stellen.getLast());
        text.requestFocus();
        text.selectRange(treffer.start(), treffer.start() + treffer.laenge());
    }

    boolean ungespeichert() {
        return stand != null && (!Objects.equals(entwurf(), stand.korrektur()) || bewertungGeaendert());
    }

    private boolean bewertungGeaendert() {
        var wert = stand.bewertung();
        return qualitaet.getValue() != wert.qualitaet() || auffaelligkeit.getValue() != wert.auffaelligkeit()
                || !bemerkung.getText().equals(Objects.toString(wert.bemerkung(), ""));
    }

    private String entwurf() {
        if (leerfassung.isSelected()) return "";
        // H1: Bei unverändertem Editorwert die tatsächlich gespeicherte Fassung übergeben.
        return text.getText().equals(ausgangstext) ? stand.korrektur() : text.getText();
    }

    boolean wechselErlaubt(Runnable nachSpeichern) {
        if (schreibt) return false;
        if (!ungespeichert()) return true;
        return switch (nachfrage.get()) {
            case SPEICHERN -> {
                speichere(speicheraktion(), nachSpeichern);
                yield false;
            }
            case VERWERFEN -> { zeigeStand(stand); yield true; }
            case ABBRECHEN -> false;
        };
    }

    private Wechsel frageUngespeichert() {
        var sichern = new ButtonType("Speichern", ButtonBar.ButtonData.YES);
        var weg = new ButtonType("Verwerfen", ButtonBar.ButtonData.NO);
        var dialog = new Alert(Alert.AlertType.CONFIRMATION, "Die aktuelle Seite enthält ungespeicherte Änderungen.",
                weg, ButtonType.CANCEL);
        if (speicheraktion() != null) dialog.getButtonTypes().addFirst(sichern);
        dialog.initOwner(fenster);
        dialog.setTitle(TITEL);
        dialog.setHeaderText("Änderungen an der OCR-Seite");
        var wahl = dialog.showAndWait().orElse(ButtonType.CANCEL);
        return wahl == sichern ? Wechsel.SPEICHERN : wahl == weg ? Wechsel.VERWERFEN : Wechsel.ABBRECHEN;
    }

    private Aktion speicheraktion() {
        if (stand == null) return null;
        if (Objects.equals(entwurf(), stand.korrektur()) && dienst.erlaubt(Aktion.BEWERTEN)
                && (bewertungGeaendert() || !dienst.erlaubt(Aktion.SPEICHERN))) {
            return Aktion.BEWERTEN;
        }
        return dienst.erlaubt(Aktion.SPEICHERN) ? Aktion.SPEICHERN : null;
    }

    private Bewertung bewertung() {
        String alt = stand.bewertung().bemerkung();
        String kommentar = bemerkung.getText().equals(Objects.toString(alt, "")) ? alt : bemerkung.getText();
        return new Bewertung(qualitaet.getValue(), auffaelligkeit.getValue(), kommentar);
    }

    private void speichere(Aktion aktion, Runnable danach) {
        if (schreibt || stand == null || aktion == null || !dienst.erlaubt(aktion)) return;
        if (aktion == Aktion.WIEDERAUFNEHMEN && ungespeichert()) return;
        if (bewertungGeaendert() && !dienst.erlaubt(Aktion.BEWERTEN)) {
            meldung("Keine Berechtigung zum Speichern der OCR-Bewertung.", Meldungsstil.Art.FEHLER);
            return;
        }
        var aktuell = stand;
        var korrektur = entwurf();
        Bewertung wert;
        try {
            wert = bewertung();
        } catch (IllegalArgumentException e) {
            meldung(e.getMessage(), Meldungsstil.Art.FEHLER);
            return;
        }
        starteSchreibvorgang(() -> dienst.speichern(aktion, aktuell, korrektur, wert),
                aktion == Aktion.ABSCHLIESSEN ? "Prüfung abgeschlossen." : "OCR-Arbeitsstand gespeichert.",
                "Speichern fehlgeschlagen.", danach);
    }

    private void starteSchreibvorgang(Supplier<OcrSeitenstand> vorgang, String erfolg, String fehler,
                                      Runnable danach) {
        int id = stand.id();
        schreibt = true;
        wurzel.setDisable(true);
        meldung("OCR-Arbeitsstand wird gespeichert …", Meldungsstil.Art.NEUTRAL);
        var auftrag = new Task<OcrSeitenstand>() {
            @Override protected OcrSeitenstand call() { return vorgang.get(); }
        };
        auftrag.setOnSucceeded(e -> {
            beendeSchreibvorgang();
            if (beendet) return;
            uebernehmeGespeichert(auftrag.getValue());
            meldung(erfolg, Meldungsstil.Art.ERFOLG);
            danach.run();
        });
        auftrag.setOnFailed(e -> {
            beendeSchreibvorgang();
            if (beendet) return;
            Throwable ursache = auftrag.getException();
            meldung(Objects.toString(ursache.getMessage(), fehler), Meldungsstil.Art.FEHLER);
            if (SchreibfehlerAnzeige.istGespeichert(ursache)) {
                aktualisiert.accept(id);
                ladeSeite(seite);
            }
        });
        Thread.ofVirtual().name("OCR-Schreibvorgang").start(auftrag);
    }

    private void beendeSchreibvorgang() {
        schreibt = false;
        wurzel.setDisable(false);
    }

    private void uebernehmeGespeichert(OcrSeitenstand gespeichert) {
        var neu = new OcrBereich.Seite(seite.mappingId(), seite.bildIndex(), seite.dateiname(), seite.ocrId(),
                gespeichert.gruppe(), seite.qualitaet() == null ? null : gespeichert.bewertung().qualitaet(),
                gespeichert.bewertung().auffaelligkeit(), gespeichert.bewertung().bemerkung(),
                OcrBereich.letzteAenderung(OcrBereich.letzteAenderung(gespeichert.geaendertAm(),
                        gespeichert.korrigiertAm()), gespeichert.bewertetAm()), gespeichert.geprueftAm());
        umfang = new OcrBereich(umfang.seiten().stream().map(s -> s.mappingId() == neu.mappingId() ? neu : s).toList());
        seite = neu;
        zeigeListe(neu.dateiname(), false);
        zeigeStand(gespeichert);
        ladeHistorie(gespeichert);
        aktualisiert.accept(gespeichert.id());
    }

    private void bedienung() {
        if (intern || text == null) return;
        boolean schreibbar = stand != null && dienst.erlaubt(Aktion.SPEICHERN);
        boolean abschliessbar = stand != null && dienst.erlaubt(Aktion.ABSCHLIESSEN);
        text.setEditable(schreibbar || abschliessbar);
        leerfassung.setDisable(!text.isEditable());
        boolean bewertbar = stand != null && dienst.erlaubt(Aktion.BEWERTEN);
        qualitaet.setDisable(!bewertbar);
        auffaelligkeit.setDisable(!bewertbar);
        bemerkung.setEditable(bewertbar);
        var speicheraktion = speicheraktion();
        String speichertext = speicheraktion == Aktion.BEWERTEN ? "Bewertung speichern" : "Korrektur speichern";
        speichern.setText(speichertext);
        speichern.setAccessibleText(speichertext);
        speichern.getTooltip().setText(speichertext);
        speichern.setDisable(speicheraktion == null);
        weiter.setDisable(!abschliessbar);
        rueck.setDisable(!ungespeichert());
        wiederaufnahme.setDisable(!schreibbar || !stand.gruppe().abgeschlossen() || ungespeichert());
        vorige.setDisable(nachbar(false) == null);
        naechste.setDisable(nachbar(true) == null);
        hauptOeffnen.setDisable(seite == null);
        boolean geaendert = ungespeichert();
        entwurfHinweis.setText(geaendert ? "Ungespeicherte Änderungen" : "");
        entwurfHinweis.setManaged(geaendert);
        if (fenster != null) fenster.setTitle(TITEL + (geaendert ? " *" : ""));
    }

    private OcrBereich.Seite nachbar(boolean vor) {
        if (seite == null) return null;
        return (vor ? liste.getItems() : liste.getItems().reversed()).stream()
                .filter(s -> vor ? s.bildIndex() > seite.bildIndex() : s.bildIndex() < seite.bildIndex())
                .findFirst().orElse(null);
    }

    private void waehleNachbar(boolean vor) {
        var ziel = nachbar(vor);
        if (ziel != null) liste.getSelectionModel().select(ziel);
    }

    private Ziel aktuelleSeite() {
        return band.getValue() == null ? null : new Ziel(gebiet.getValue(), band.getValue().getQuelleId(),
                seite == null ? null : seite.dateiname());
    }

    private void meldung(String text, Meldungsstil.Art art) { Meldungsstil.zeige(meldung, art, text); }

    private void intern(Runnable aktion) {
        boolean vorher = intern;
        intern = true;
        try { aktion.run(); } finally { intern = vorher; }
    }

    private void verwerfe() {
        vergleichspause.stop();
        listenlauf.verwerfe();
        textlauf.verwerfe();
        bildlauf.verwerfe();
        historienlauf.verwerfe();
        miniaturen.verwerfe();
        vergleich.leere();
    }

    @Override public void close() {
        beendet = true;
        vergleichspause.stop();
        Screen.getScreens().removeListener(monitore);
        if (fenster != null) {
            fenster.setOnCloseRequest(null);
            fenster.hide();
            fenster.setScene(null);
            fenster = null;
        }
        listenlauf.close();
        textlauf.close();
        bildlauf.close();
        historienlauf.close();
        miniaturen.close();
        vergleich.close();
    }

    private static VBox feld(String label, Control feld) {
        var beschriftung = new Label(label);
        beschriftung.setLabelFor(feld);
        return new VBox(2, beschriftung, feld);
    }

    private static TextArea textfeld() {
        var feld = new TextArea();
        feld.setEditable(false);
        feld.setWrapText(true);
        return feld;
    }

    private static Button taste(String text, Linie symbol) {
        var button = new Button(text);
        Symbole.beschrifte(button, symbol, text);
        return button;
    }

    private static <T> ComboBox<T> auswahl(T[] werte, Function<T, String> formatter) {
        var box = new ComboBox<T>();
        box.getItems().setAll(werte);
        box.setConverter(anzeige(formatter));
        return box;
    }

    private static <T> StringConverter<T> anzeige(Function<T, String> formatter) {
        return new StringConverter<>() {
            @Override public String toString(T wert) { return wert == null ? "" : formatter.apply(wert); }
            @Override public T fromString(String wert) { throw new UnsupportedOperationException(); }
        };
    }

    static String lesbar(String wert) {
        String klein = wert.toLowerCase(java.util.Locale.GERMAN).replace('_', ' ');
        return Character.toUpperCase(klein.charAt(0)) + klein.substring(1);
    }

    static String statustext(OcrStatus s) {
        return switch (s) {
            case OHNE_OCR -> "Ohne OCR";
            case IN_BEARBEITUNG -> "In Bearbeitung";
            case NACHPRUEFEN -> "Nachprüfen";
            case ABGESCHLOSSEN_KORRIGIERT -> "Abgeschlossen – korrigiert";
            case ABGESCHLOSSEN_OHNE_AENDERUNG -> "Abgeschlossen – ohne Änderung";
            case ABGESCHLOSSEN_KEIN_TEXT -> "Abgeschlossen – kein Text";
            default -> lesbar(s.name());
        };
    }

    private static String metadaten(OcrBereich.Seite s, OcrSeitenstand stand) {
        if (s == null) return "";
        var text = "Datei: " + s.dateiname() + "\nBildposition: " + s.bildIndex() + "\nMapping-ID: " + s.mappingId();
        if (stand == null) return text;
        return text + "\nOCR-Quelle: " + Objects.toString(stand.quelle(), "–")
                + "\nFormat: " + Objects.toString(stand.format(), "–")
                + "\nOriginalzeichen: " + Objects.toString(stand.original(), "").length()
                + "\nOCR zuletzt geändert (Ortszeit): " + OcrHistorienansicht.zeit(stand.geaendertAm())
                + "\nKorrekturfassung laut Datenstand (Ortszeit): " + OcrHistorienansicht.zeit(stand.korrigiertAm())
                + "\nFachlich geprüft (Ortszeit): " + OcrHistorienansicht.zeit(stand.geprueftAm());
    }
}
