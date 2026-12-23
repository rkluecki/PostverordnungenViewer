package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Fensterregeln;
import javafx.beans.InvalidationListener;
import javafx.geometry.Orientation;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.MenuButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.StackPane;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.EnumMap;

final class ExplorerFenster implements AutoCloseable {
    enum Modus {
        AUSGEBLENDET("Ausblenden"), ANGEDOCKT("Unten andocken"), FENSTER("Eigenständiges Fenster");

        final String text;

        Modus(String text) {
            this.text = text;
        }
    }

    private final Stage haupt;
    private final Node explorer;
    private final SplitPane dock;
    private final StackPane fensterinhalt = new StackPane();
    private final MenuButton menue = new MenuButton("Quellenexplorer");
    private final EnumMap<Modus, RadioMenuItem> optionen = new EnumMap<>(Modus.class);
    private Stage fenster;
    private final InvalidationListener bildschirme;
    private Modus modus = Modus.AUSGEBLENDET;
    private Rectangle2D fensterlage;
    private double andockhoehe;
    private boolean maximiert;
    private boolean beendet;

    ExplorerFenster(Stage haupt, Node dokument, Node explorer) {
        this.haupt = haupt;
        menue.getStyleClass().add(de.kluecki.db.UI.gestaltung.Stilklassen.PRIMAER);
        de.kluecki.db.UI.gestaltung.Symbole.beschrifte(menue,
                de.kluecki.db.UI.gestaltung.Symbole.Linie.FOLDER_OPEN, "Quellenexplorer");
        this.bildschirme = ignoriert -> {
            if (fenster != null && fenster.isShowing()
                    && Screen.getScreensForRectangle(fenster.getX(), fenster.getY(),
                            fenster.getWidth(), fenster.getHeight()).isEmpty()) {
                boolean warMaximiert = fenster.isMaximized();
                fenster.setMaximized(false);
                platziere(fenster, fensterlage, haupt);
                fenster.setMaximized(warMaximiert);
            }
        };
        this.explorer = explorer;
        de.kluecki.db.UI.HilfeKontext.setze(explorer, de.kluecki.db.UI.Hilfeziel.H03); // ORD-R10.4.5b
        dock = new SplitPane(dokument);
        dock.setOrientation(Orientation.VERTICAL);
        ToggleGroup gruppe = new ToggleGroup();
        for (Modus wahl : Modus.values()) {
            RadioMenuItem option = new RadioMenuItem(wahl.text);
            option.setToggleGroup(gruppe);
            option.setOnAction(e -> wechsle(wahl));
            menue.getItems().add(option);
            optionen.put(wahl, option);
        }
        optionen.get(modus).setSelected(true);
        Screen.getScreens().addListener(bildschirme);
    }

    SplitPane dock() { return dock; }
    MenuButton menue() { return menue; }
    Modus modus() { return modus; }

    /** ORD-NAV-04 (R12): Szenen-Tastenkürzel, die auch im eigenständigen Explorerfenster wirken (Strg+B). */
    private final java.util.Map<javafx.scene.input.KeyCombination, Runnable> tastenkuerzel = new java.util.LinkedHashMap<>();

    void tastenkuerzel(javafx.scene.input.KeyCombination kuerzel, Runnable aktion) {
        tastenkuerzel.put(kuerzel, aktion);
        if (fenster != null && fenster.getScene() != null) fenster.getScene().getAccelerators().put(kuerzel, aktion);
    }

    void wechsle(Modus ziel) {
        if (beendet) return;
        if (ziel == modus) {
            optionen.get(modus).setSelected(true);
            if (ziel == Modus.FENSTER) {
                // ORD-R04b.4 (N5): vorhandenes, minimiertes Fenster wiederherstellen, keine zweite Instanz
                if (fenster.isIconified()) fenster.setIconified(false);
                fenster.toFront();
            }
            return;
        }
        merkeLage();
        if (modus == Modus.ANGEDOCKT) dock.getItems().remove(explorer);
        if (modus == Modus.FENSTER) {
            fensterinhalt.getChildren().clear();
            fenster.hide();
        }

        modus = ziel;
        optionen.get(ziel).setSelected(true);
        switch (ziel) {
            case ANGEDOCKT -> {
                dock.getItems().add(explorer);
                double hoehe = dock.getHeight();
                dock.setDividerPositions(andockhoehe > 0 && hoehe > 0
                        ? Math.clamp(1 - andockhoehe / hoehe, 0.15, 0.85) : 0.70);
            }
            case FENSTER -> {
                if (fenster == null) {
                    fenster = new Stage();
                    de.kluecki.db.UI.HilfeKontext.setze(fenster, de.kluecki.db.UI.Hilfeziel.H03); // ORD-R10.4.5b
                    fenster.setTitle("Ordinata – Quellenexplorer");
                    fenster.setScene(new Scene(fensterinhalt, 1080, 420));
                    fenster.getScene().getAccelerators().putAll(tastenkuerzel);   // ORD-NAV-04 (R12)
                    InvalidationListener speichereNormalgroesse = ignoriert -> javafx.application.Platform.runLater(() -> {
                        if (fenster != null && modus == Modus.FENSTER && fenster.isShowing()
                                && !fenster.isMaximized() && !fenster.isIconified()) fensterlage = rechteck(fenster);
                    });
                    fenster.xProperty().addListener(speichereNormalgroesse);
                    fenster.yProperty().addListener(speichereNormalgroesse);
                    fenster.widthProperty().addListener(speichereNormalgroesse);
                    fenster.heightProperty().addListener(speichereNormalgroesse);
                    fenster.setOnCloseRequest(e -> {
                        e.consume();
                        wechsle(Modus.AUSGEBLENDET);
                    });
                }
                fensterinhalt.getChildren().setAll(explorer);
                fenster.setMaximized(false);
                platziere(fenster, fensterlage, haupt);
                fenster.setMaximized(maximiert);
                fenster.show();
                fenster.toFront();
            }
            case AUSGEBLENDET -> { }
        }
    }

    void merkeLage() {
        if (modus == Modus.ANGEDOCKT && dock.getHeight() > 0 && dock.getDividerPositions().length == 1) {
            andockhoehe = dock.getHeight() * (1 - dock.getDividerPositions()[0]);
        } else if (modus == Modus.FENSTER && !fenster.isIconified()) {
            maximiert = fenster.isMaximized();
            if (maximiert) return;
            fensterlage = rechteck(fenster);
        }
    }

    double andockhoehe() { return andockhoehe; }
    Rectangle2D fensterlage() { return fensterlage; }

    boolean maximiert() { return maximiert; }

    void ladeLage(double hoehe, Rectangle2D lage, boolean maximiert) {
        this.maximiert = maximiert;
        andockhoehe = hoehe;
        fensterlage = lage;
    }

    static Rectangle2D rechteck(Stage stage) {
        if (!Double.isFinite(stage.getX()) || !Double.isFinite(stage.getY())
                || !(stage.getWidth() > 0) || !(stage.getHeight() > 0)) return null;
        return new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
    }

    static void platziere(Stage stage, Rectangle2D lage, Stage haupt) {
        var flaechen = Screen.getScreens().stream().map(Screen::getVisualBounds).toList();
        Rectangle2D standard = Screen.getPrimary().getVisualBounds();
        Rectangle2D hauptlage = haupt == null ? null : rechteck(haupt);
        Rectangle2D ziel = Fensterregeln.wiederherstellen(lage, hauptlage, flaechen, standard);
        stage.setX(ziel.getMinX());
        stage.setY(ziel.getMinY());
        stage.setWidth(ziel.getWidth());
        stage.setHeight(ziel.getHeight());
    }

    @Override
    public void close() {
        if (beendet) return;
        wechsle(Modus.AUSGEBLENDET);
        beendet = true;
        Screen.getScreens().removeListener(bildschirme);
        if (fenster != null) {
            fenster.setOnCloseRequest(null);
            fenster.close();
            fenster.setScene(null);
            fenster = null;
        }
    }
}