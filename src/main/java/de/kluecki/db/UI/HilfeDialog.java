package de.kluecki.db.UI;

import de.kluecki.db.Leseauftraege;
import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Fensterregeln;
import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.model.HilfeThema;
import de.kluecki.db.repository.HilfeRepository;
import de.kluecki.db.repository.HilfeRepository.HilfeInhalt;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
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

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Kurzhilfe (ORD-R10.4.5b/c). Höchstens ein Fenster; kontextbezogener F1-Aufruf wählt das passende
 * aktive Thema, der Menüaufruf ist allgemein und erhält eine offene Auswahl. Bei Besitzerwechsel wird das
 * Fenster kontrolliert neu erstellt. Alle Datenbankzugriffe laufen über {@link Leseauftraege} im Hintergrund;
 * überholte Ergebnisse werden verworfen.
 */
public final class HilfeDialog {
    /** Aufrufart: Kontext-F1 (mit Ziel oder unbekannt) oder allgemeiner Menüaufruf. */
    record Aufruf(boolean kontext, Hilfeziel ziel, String herkunft) {
        static Aufruf allgemein() {
            return new Aufruf(false, null, null);
        }
    }

    private record Geladen(List<HilfeThema> themen, int themaId, List<HilfeInhalt> inhalt) {}

    private static HilfeDialog aktuell;
    /** Testnaht: Speicher der Fensterlage. */
    static HilfeFensterlage lageSpeicher = HilfeFensterlage.sitzung();

    private final Stage stage = new Stage();
    private final Window besitzer;
    private final Node vorherFokus;
    private final HilfeRepository repository;
    private final Leseauftraege leseauftraege = new Leseauftraege(Platform::runLater, "Kurzhilfe");
    private final TextField filter = new TextField();
    private final Label filterLeer = new Label("Kein Thema passt zum Filter.");
    private final TreeItem<Object> wurzel = new TreeItem<>();
    private final TreeView<Object> navigation = new TreeView<>(wurzel);
    private final Map<Hilfeziel.Gruppe, Boolean> aufgeklappt = new EnumMap<>(Hilfeziel.Gruppe.class);
    private final BorderPane inhaltsbereich = new BorderPane();
    private final Label titel = new Label();
    private final Label kontext = new Label();
    private final Label status = new Label();
    private List<HilfeThema> themen = List.of();
    private boolean geladen;
    private boolean intern;
    private Integer gewaehlt;
    private Aufruf ausstehend;
    private Rectangle2D normallage;
    /** ORD-R10.4.5bc.1: Breite der Navigation in px, dauerhaft im Fensterzustand. */
    static final double NAVIGATION_STANDARD = 340, NAVIGATION_MIN = 240, NAVIGATION_MAX = 720;
    private final SplitPane split;
    private double navigationsbreite = NAVIGATION_STANDARD;

    /** Allgemeiner Aufruf über das Hilfemenü. */
    public static void show(Stage owner) {
        oeffne(owner, new HilfeRepository(), Aufruf.allgemein());
    }

    static void show(Window owner, HilfeRepository repository) {
        oeffne(owner, repository, Aufruf.allgemein());
    }

    /** Kontextbezogener F1-Aufruf; leeres Ziel = unbekannter Kontext (erstes aktives Thema). */
    public static void zeige(Window owner, Optional<Hilfeziel> ziel) {
        zeige(owner, ziel, new HilfeRepository());
    }

    static void zeige(Window owner, Optional<Hilfeziel> ziel, HilfeRepository repository) {
        oeffne(owner, repository, new Aufruf(true, ziel.orElse(null), herkunft(owner)));
    }

    private static void oeffne(Window owner, HilfeRepository repository, Aufruf aufruf) {
        if (aktuell != null && aktuell.besitzer != owner) aktuell.stage.close();
        if (aktuell != null) {
            aktuell.anwenden(aufruf);
            aktuell.stage.setIconified(false);
            aktuell.stage.toFront();
            return;
        }
        var dialog = new HilfeDialog(owner, repository);
        aktuell = dialog;
        try {
            dialog.stage.show();
            dialog.setzeTeiler();
            dialog.lade(aufruf);
        } catch (RuntimeException e) {
            dialog.stage.close();
            throw e;
        }
    }

    private static String herkunft(Window owner) {
        return owner instanceof Stage s && s.getTitle() != null && !s.getTitle().isBlank() ? s.getTitle() : "Ordinata";
    }

    private HilfeDialog(Window owner, HilfeRepository repository) {
        this.besitzer = owner;
        this.repository = repository;
        this.vorherFokus = owner != null && owner.getScene() != null ? owner.getScene().getFocusOwner() : null;
        stage.setTitle("Hilfe");
        if (owner != null) stage.initOwner(owner);
        // Bestehende Modalität nicht umgehen: über anwendungsmodalen Dialogen ebenfalls modal, sonst frei.
        stage.initModality(owner instanceof Stage s && s.getModality() == Modality.APPLICATION_MODAL
                ? Modality.APPLICATION_MODAL : Modality.NONE);
        HilfeKontext.ausnehmen(stage);

        split = new SplitPane(navigationsbereich(), lesebereich());
        split.setDividerPositions(0.33);
        // ORD-R10.4.5bc.1: absolute Navigationsbreite hält wendeBreiteAn(), nicht der Skin

        var schliessen = new Button("Schließen");
        Dialogbausteine.aktion(schliessen, Symbole.Linie.X, false);
        schliessen.setCancelButton(true);
        schliessen.setOnAction(e -> stage.close());
        status.getStyleClass().add("ord-statusleiste-info");
        var statusleiste = new HBox(status);
        statusleiste.getStyleClass().add("ord-statusleiste");
        var root = new BorderPane(split);
        root.setBottom(new VBox(Dialogbausteine.aktionsleiste(schliessen), statusleiste));
        root.getStyleClass().add("ord-hilfe");
        stage.setScene(new Scene(root));
        platziere();
        javafx.beans.value.ChangeListener<Number> lagewechsel = (o, alt, neu) -> merkeNormallage();
        stage.xProperty().addListener(lagewechsel);
        stage.yProperty().addListener(lagewechsel);
        stage.widthProperty().addListener(lagewechsel);
        stage.heightProperty().addListener(lagewechsel);
        stage.setOnHidden(e -> geschlossen());
    }

    private Node navigationsbereich() {
        filter.setPromptText("Thema suchen …");
        filter.setAccessibleText("Themen filtern");
        filter.textProperty().addListener((o, a, n) -> baueNavigation());
        filter.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE && !filter.getText().isEmpty()) {
                filter.clear();
                e.consume();
            } else if (e.getCode() == KeyCode.DOWN) {
                navigation.requestFocus();
                e.consume();
            }
        });
        var lupe = Symbole.linie(Symbole.Linie.SEARCH);
        var filterzeile = new HBox(6, lupe, filter);
        filterzeile.getStyleClass().add("ord-hilfe-filter");
        HBox.setHgrow(filter, Priority.ALWAYS);
        filterLeer.getStyleClass().add("ord-fachhinweis");
        filterLeer.setWrapText(true);
        filterLeer.setManaged(false);
        filterLeer.setVisible(false);

        navigation.setShowRoot(false);
        navigation.getStyleClass().add("ord-hilfe-navigation");
        navigation.setCellFactory(baum -> new TreeCell<>() {
            @Override
            protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("ord-hilfe-gruppe", "ord-hilfe-thema");
                // ORD-R10.4.5bc.1: lange Titel umbrechen statt abschneiden; keine horizontale Scrollleiste
                setWrapText(true);
                setPrefWidth(0);
                if (empty || item == null) {
                    setText(null);
                } else if (item instanceof Hilfeziel.Gruppe gruppe) {
                    setText(gruppe.titel());
                    getStyleClass().add("ord-hilfe-gruppe");
                } else {
                    setText(((HilfeThema) item).getTitel());
                    getStyleClass().add("ord-hilfe-thema");
                }
            }
        });
        navigation.getSelectionModel().selectedItemProperty().addListener((o, alt, neu) -> {
            if (intern || neu == null) return;
            if (neu.getValue() instanceof HilfeThema thema && !Integer.valueOf(thema.getHilfeThemaID()).equals(gewaehlt)) {
                gewaehlt = thema.getHilfeThemaID();
                ladeThema(thema);
            }
        });
        var bereich = new VBox(8, filterzeile, filterLeer, navigation);
        VBox.setVgrow(navigation, Priority.ALWAYS);
        bereich.getStyleClass().add("ord-hilfe-seitenleiste");
        bereich.setMinWidth(NAVIGATION_MIN);
        bereich.setMaxWidth(NAVIGATION_MAX);
        return bereich;
    }

    private Node lesebereich() {
        titel.getStyleClass().add("ord-hilfe-titel");
        titel.setWrapText(true);
        titel.setMinHeight(Region.USE_PREF_SIZE);
        kontext.getStyleClass().add("ord-hilfe-kontext");
        kontext.setWrapText(true);
        kontext.setMinHeight(Region.USE_PREF_SIZE);
        kontext.setGraphic(Symbole.linie(Symbole.Linie.MAP_PIN));
        var kopf = new VBox(4, titel, kontext);
        kopf.getStyleClass().add("ord-hilfe-kopfbereich");
        inhaltsbereich.setTop(kopf);
        inhaltsbereich.getStyleClass().add("ord-hilfe-inhalt");
        inhaltsbereich.setMinWidth(320);   // ORD-R10.4.5bc.1: Teiler nicht durch Inhaltsminimum blockieren
        return inhaltsbereich;
    }

    private void platziere() {
        var lage = lageSpeicher.lade();
        lage.filter(l -> l.navigationsbreite() > 0).ifPresent(l -> navigationsbreite = begrenzt(l.navigationsbreite()));
        if (lage.isEmpty() || lage.get().rechteck() == null) {
            Fensterregeln.platziereStartfenster(stage, 1040, 700, 640, 420);
            merkeNormallage();
            return;
        }
        var flaechen = Screen.getScreens().stream().map(Screen::getVisualBounds).toList();
        var r = Fensterregeln.wiederherstellen(lage.get().rechteck(), null, flaechen, Screen.getPrimary().getVisualBounds());
        var minimum = Fensterregeln.zulaessigeMindestgroesse(640, 420);
        stage.setMinWidth(Math.min(minimum[0], r.getWidth()));
        stage.setMinHeight(Math.min(minimum[1], r.getHeight()));
        stage.setX(r.getMinX());
        stage.setY(r.getMinY());
        stage.setWidth(r.getWidth());
        stage.setHeight(r.getHeight());
        normallage = r;
        stage.setMaximized(lage.get().maximiert());
    }

    private void merkeNormallage() {
        if (!stage.isMaximized() && !stage.isIconified() && stage.getWidth() > 0 && stage.getHeight() > 0) {
            normallage = new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
        }
    }

    /** Auch vor dem Schliessen des Hauptfensters den noch sichtbaren Dialog erfassen. */
    public static void merkeLage() {
        if (aktuell != null) aktuell.sichereLage();
    }

    private void sichereLage() {
        merkeNormallage();
        if (normallage != null) {
            lageSpeicher.speichere(new HilfeFensterlage.Lage(normallage, stage.isMaximized(), navigationsbreite));
        }
    }

    private void geschlossen() {
        leseauftraege.close();
        sichereLage();
        if (aktuell == this) aktuell = null;
        // Zur vorherigen Arbeitssituation zurückkehren; Eingaben des auslösenden Fensters bleiben unberührt.
        if (besitzer != null && besitzer.isShowing()) {
            besitzer.requestFocus();
            if (vorherFokus != null && vorherFokus.getScene() == besitzer.getScene()) vorherFokus.requestFocus();
        }
    }

    static double begrenzt(double breite) {
        return Math.max(NAVIGATION_MIN, Math.min(NAVIGATION_MAX, breite));
    }

    /** Anfangs- bzw. gespeicherte Breite anwenden; danach folgt sie dem verschiebbaren Teiler. */
    private void setzeTeiler() {
        // Die Navigation behält ihre absolute Breite; der Teiler folgt der Gesamtbreite (auch bei Größenänderung).
        split.widthProperty().addListener((o, a, n) -> wendeBreiteAn());
        split.getDividers().getFirst().positionProperty().addListener((o, a, n) -> {
            if (teilerIntern || split.getWidth() <= 0) return;
            navigationsbreite = begrenzt(n.doubleValue() * split.getWidth());
            split.getItems().getFirst().setStyle("-fx-pref-width: " + navigationsbreite + "px;");
        });
        split.applyCss();
        split.layout();
        wendeBreiteAn();
        Platform.runLater(this::wendeBreiteAn);
    }

    private boolean teilerIntern;

    private void wendeBreiteAn() {
        // Bevorzugte Breite = gewählte Breite, sonst verteilt die SplitPane beim Layout nach der (umbrechend
        // kleinen) Vorzugsbreite der Navigation neu.
        split.getItems().getFirst().setStyle("-fx-pref-width: " + navigationsbreite + "px;");
        double gesamt = split.getWidth();
        if (gesamt <= 0) return;
        teilerIntern = true;
        try {
            split.setDividerPosition(0, Math.min(0.7, navigationsbreite / gesamt));
        } finally {
            teilerIntern = false;
        }
    }

    double navigationsbreite() {
        return navigationsbreite;
    }

    SplitPane teiler() {
        return split;
    }

    private void lade(Aufruf aufruf) {
        geladen = false;
        ausstehend = null;
        setzeKontext(aufruf, false);
        inhaltsbereich.setCenter(Listenzustand.laedt("Hilfe wird geladen …"));
        status.setText("Hilfe wird geladen …");
        leseauftraege.lade(pruefe -> {
            var start = repository.ladeKurzhilfe(pruefe);
            if (start.themen().isEmpty()) return new Geladen(List.of(), 0, List.of());
            int id = zielId(start.themen(), aufruf, start.themen().getFirst().getHilfeThemaID());
            var inhalt = id == start.themen().getFirst().getHilfeThemaID()
                    ? start.ersterInhalt() : repository.ladeKurzhilfeThema(id, pruefe);
            return new Geladen(start.themen(), id, inhalt);
        }, ergebnis -> {
            themen = List.copyOf(ergebnis.themen());
            geladen = true;
            if (themen.isEmpty()) {
                baueNavigation();
                titel.setText("Kurzhilfe");
                inhaltsbereich.setCenter(Listenzustand.leer("Keine Hilfethemen vorhanden."));
                status.setText("Keine aktiven Hilfethemen");
                return;
            }
            var thema = thema(ergebnis.themaId());
            setzeKontext(aufruf, aufruf.ziel() != null && aufruf.ziel().themaId() == ergebnis.themaId());
            waehle(thema);
            zeigeThema(thema, ergebnis.inhalt());
            if (ausstehend != null) anwenden(ausstehend);
        }, fehler -> {
            titel.setText("Kurzhilfe");
            status.setText("Ladefehler");
            inhaltsbereich.setCenter(Listenzustand.fehler("Die Hilfe konnte nicht geladen werden.", () -> lade(aufruf)));
        });
    }

    /** Aufruf auf ein bereits geöffnetes Fenster anwenden. */
    private void anwenden(Aufruf aufruf) {
        if (!geladen) {
            if (leseauftraege.laedt()) {
                ausstehend = aufruf.kontext() ? aufruf : ausstehend;
            } else {
                lade(aufruf);
            }
            return;
        }
        ausstehend = null;
        if (!aufruf.kontext() || themen.isEmpty()) {
            setzeKontext(aufruf, false);
            return;
        }
        var id = zielId(themen, aufruf, themen.getFirst().getHilfeThemaID());
        setzeKontext(aufruf, aufruf.ziel() != null && aufruf.ziel().themaId() == id);
        var thema = thema(id);
        if (!Integer.valueOf(id).equals(gewaehlt)) {
            waehle(thema);
            ladeThema(thema);
        } else {
            waehle(thema);
        }
    }

    /** Ziel nur, wenn es als aktives Thema geladen wurde; sonst erstes aktives Thema. */
    static int zielId(List<HilfeThema> aktiv, Aufruf aufruf, int erstes) {
        if (aufruf.ziel() == null) return erstes;
        int ziel = aufruf.ziel().themaId();
        return aktiv.stream().anyMatch(t -> t.getHilfeThemaID() == ziel) ? ziel : erstes;
    }

    private HilfeThema thema(int id) {
        return themen.stream().filter(t -> t.getHilfeThemaID() == id).findFirst().orElse(themen.getFirst());
    }

    private void setzeKontext(Aufruf aufruf, boolean treffer) {
        if (!aufruf.kontext()) {
            kontext.setText("Allgemeiner Aufruf über das Hilfemenü");
        } else if (treffer) {
            kontext.setText("Passend zu „" + aufruf.herkunft() + "“ (F1)");
        } else {
            kontext.setText("Für „" + aufruf.herkunft() + "“ ist kein eigenes Thema freigegeben. "
                    + "Angezeigt wird die allgemeine Übersicht.");
        }
    }

    /** Wählt ein Thema in der Navigation; ein verdeckender Filter wird zurückgesetzt. */
    private void waehle(HilfeThema thema) {
        gewaehlt = thema.getHilfeThemaID();
        if (!passt(thema)) {
            intern = true;
            try {
                filter.clear();
            } finally {
                intern = false;
            }
        }
        baueNavigation();
    }

    private boolean passt(HilfeThema thema) {
        String f = filter.getText() == null ? "" : filter.getText().strip().toLowerCase(Locale.GERMAN);
        return f.isEmpty() || thema.getTitel().toLowerCase(Locale.GERMAN).contains(f);
    }

    private void baueNavigation() {
        boolean gefiltert = filter.getText() != null && !filter.getText().isBlank();
        boolean vorher = intern;
        intern = true;
        try {
            for (var gruppe : wurzel.getChildren()) {
                if (!gefiltert && gruppe.getValue() instanceof Hilfeziel.Gruppe g) aufgeklappt.put(g, gruppe.isExpanded());
            }
            wurzel.getChildren().clear();
            TreeItem<Object> auswahl = null;
            for (var gruppe : Hilfeziel.Gruppe.values()) {
                var eintraege = new ArrayList<TreeItem<Object>>();
                for (var thema : themen) {
                    if (Hilfeziel.gruppeVon(thema.getHilfeThemaID()) != gruppe || !passt(thema)) continue;
                    var eintrag = new TreeItem<Object>(thema);
                    if (Integer.valueOf(thema.getHilfeThemaID()).equals(gewaehlt)) auswahl = eintrag;
                    eintraege.add(eintrag);
                }
                if (eintraege.isEmpty()) continue;
                var knoten = new TreeItem<Object>(gruppe);
                knoten.getChildren().setAll(eintraege);
                knoten.setExpanded(gefiltert || aufgeklappt.getOrDefault(gruppe, true) || eintraege.contains(auswahl));
                wurzel.getChildren().add(knoten);
            }
            if (auswahl != null) {
                auswahl.getParent().setExpanded(true);
                navigation.getSelectionModel().select(auswahl);
                int zeile = navigation.getRow(auswahl);
                if (zeile >= 0) navigation.scrollTo(Math.max(0, zeile - 3));
            } else {
                navigation.getSelectionModel().clearSelection();
            }
            boolean leer = geladen && !themen.isEmpty() && wurzel.getChildren().isEmpty();
            filterLeer.setVisible(leer);
            filterLeer.setManaged(leer);
        } finally {
            intern = vorher;
        }
    }

    private void ladeThema(HilfeThema thema) {
        titel.setText(thema.getTitel());
        inhaltsbereich.setCenter(Listenzustand.laedt("Thema wird geladen …"));
        leseauftraege.lade(pruefe -> repository.ladeKurzhilfeThema(thema.getHilfeThemaID(), pruefe),
                inhalt -> zeigeThema(thema, inhalt),
                fehler -> inhaltsbereich.setCenter(Listenzustand.fehler(
                        "Das Hilfethema konnte nicht geladen werden.", () -> ladeThema(thema))));
    }

    private void zeigeThema(HilfeThema thema, List<HilfeInhalt> inhalt) {
        titel.setText(thema.getTitel());
        int nr = themen.indexOf(thema) + 1;
        status.setText("Thema " + nr + " von " + themen.size() + " · "
                + Hilfeziel.gruppeVon(thema.getHilfeThemaID()).titel());
        if (inhalt.isEmpty()) {
            inhaltsbereich.setCenter(Listenzustand.leer("Für dieses Thema sind keine Schritte hinterlegt."));
            return;
        }
        var schritte = new VBox(18);
        schritte.getStyleClass().add("ord-hilfe-schritte");
        for (var eintrag : inhalt) {
            var hinweise = new ArrayList<Node>();
            int themaId = thema.getHilfeThemaID();
            int schritt = eintrag.schritt().getReihenfolge();
            if ((themaId == Hilfeziel.H04.themaId() && schritt == 4)
                    || (themaId == Hilfeziel.H11_1.themaId() && schritt == 3)
                    || (themaId == Hilfeziel.H11_3.themaId() && schritt == 2)) {
                hinweise.add(HilfeDarstellung.hinweis("TIPP",
                        "Mit Strg+Umschalt+S markieren Sie die aktuelle Seite als Startseite, mit Strg+Umschalt+E als Endseite. "
                        + "Rechts neben „Inhalt“ sehen Sie beide Seitenzahlen. "
                        + "Grün steht für den Start, Bernstein für das Ende. "
                        + "Ein grauer Strich bedeutet, dass die Seite noch fehlt. Ein neuer Start löscht die Endmarkierung."));
            }
            for (var hinweis : eintrag.hinweise()) hinweise.add(HilfeDarstellung.hinweis(hinweis.getTyp(), hinweis.getText()));
            schritte.getChildren().add(HilfeDarstellung.schritt(eintrag.schritt().getReihenfolge(),
                    eintrag.schritt().getText(), hinweise));
        }
        var rollen = new ScrollPane(new StackPane(schritte));
        rollen.setFitToWidth(true);
        rollen.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        rollen.getStyleClass().add("ord-hilfe-lesebereich");
        inhaltsbereich.setCenter(rollen);
    }

    // ---------------------------------------------------------------- Prüfzugriffe (Tests)

    static HilfeDialog aktuell() {
        return aktuell;
    }

    Stage stage() {
        return stage;
    }

    TreeView<Object> navigation() {
        return navigation;
    }

    TextField filter() {
        return filter;
    }

    Label kontext() {
        return kontext;
    }

    Label titel() {
        return titel;
    }

    BorderPane inhaltsbereich() {
        return inhaltsbereich;
    }

    Integer gewaehlt() {
        return gewaehlt;
    }

    boolean filterLeerSichtbar() {
        return filterLeer.isVisible();
    }
}
