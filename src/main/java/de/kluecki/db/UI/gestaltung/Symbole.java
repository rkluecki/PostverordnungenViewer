package de.kluecki.db.UI.gestaltung;

import javafx.scene.layout.Region;

/**
 * ORD-R03: Einheitliche Symbole ohne Bild- oder Icon-Bibliothek. Form und Farbe stehen als
 * {@code -fx-shape} in {@code ordinata.css} (Klassen {@code ord-symbol-*}); Java erzeugt nur
 * den Knoten.
 */
public final class Symbole {

    public enum Symbol {
        INFO("ord-symbol-info"),
        WARNUNG("ord-symbol-warnung"),
        FEHLER("ord-symbol-fehler"),
        ERFOLG("ord-symbol-erfolg"),
        SUCHE("ord-symbol-suche"),
        FILTER("ord-symbol-filter"),
        DOKUMENT("ord-symbol-dokument");

        private final String stilklasse;

        Symbol(String stilklasse) {
            this.stilklasse = stilklasse;
        }

        public String stilklasse() {
            return stilklasse;
        }
    }

    /** Kuratierte Lucide-Symbole. Geometrie und Lizenz liegen als lokale JAR-Ressourcen vor. */
    public enum Linie {
        FOLDER_OPEN, SEARCH, PENCIL, SAVE, TRASH_2, ZOOM_IN, ZOOM_OUT, MAXIMIZE, ROTATE_CW,
        ROTATE_CCW, REFRESH_CW, BOOK_OPEN, COLUMNS_2, ALIGN_LEFT, FILTER, SETTINGS, BOOKMARK,
        NOTEBOOK_PEN, PLUS, X, CHEVRON_LEFT, CHEVRON_RIGHT, CHEVRON_UP, CHEVRON_DOWN, CHEVRONS_LEFT, CHEVRONS_RIGHT, COPY, UPLOAD,
        LIST, FILE_TEXT, INFO, CHECK, PRINTER, CIRCLE_HELP, CIRCLE_X, TRIANGLE_ALERT, LIGHTBULB, MAP_PIN,
        BOOK_OPEN_TEXT, BOOK_TEXT, LOCK;

        public String bezeichnung() {
            return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        }
    }

    private static final class Lucide {
        private static final java.util.Properties PFADE = lade();

        private static java.util.Properties lade() {
            try (var eingabe = Symbole.class.getResourceAsStream("/lucide/pfade.properties")) {
                var pfade = new java.util.Properties();
                pfade.load(java.util.Objects.requireNonNull(eingabe, "Lucide-Pfade fehlen"));
                return pfade;
            } catch (java.io.IOException fehler) {
                throw new java.io.UncheckedIOException(fehler);
            }
        }
    }

    /** 24er-Lucide-Zeichenfläche im 16-Pixel-Raster, mit skalierter Strichstärke. */
    public static Region linie(Linie symbol) {
        return linie(symbol, 16);
    }

    static Region linie(Linie symbol, double groesse) {
        String teile = java.util.Objects.requireNonNull(Lucide.PFADE.getProperty(symbol.bezeichnung()),
                symbol.bezeichnung());
        var zeichenflaeche = new javafx.scene.shape.Rectangle(24, 24, javafx.scene.paint.Color.TRANSPARENT);
        var gruppe = new javafx.scene.Group(zeichenflaeche);
        for (String teil : teile.split("\\|")) {
            var pfad = new javafx.scene.shape.SVGPath();
            pfad.setContent(teil);
            pfad.getStyleClass().add("ord-lucide-strich");
            gruppe.getChildren().add(pfad);
        }
        double faktor = groesse / 24;
        gruppe.getTransforms().add(new javafx.scene.transform.Scale(faktor, faktor));
        var symbolflaeche = new javafx.scene.layout.StackPane(new javafx.scene.Group(gruppe));
        symbolflaeche.setMinSize(groesse, groesse);
        symbolflaeche.setPrefSize(groesse, groesse);
        symbolflaeche.setMaxSize(groesse, groesse);
        symbolflaeche.setMouseTransparent(true);
        symbolflaeche.getProperties().put(Linie.class, symbol);
        return symbolflaeche;
    }

    /**
     * ORD-143: eigene Instanz desselben Symbols für ein weiteres Element (ein JavaFX-Knoten hat nur einen
     * Elternknoten). Liefert {@code null}, wenn {@code grafik} kein Lucide-Symbol ist.
     */
    public static Region kopie(javafx.scene.Node grafik) {
        return grafik != null && grafik.getProperties().get(Linie.class) instanceof Linie symbol ? linie(symbol) : null;
    }

    /** Ein Symbol mit der Beschriftung koppeln, auch wenn nur das Symbol sichtbar ist. */
    public static void beschrifte(javafx.scene.control.Labeled taste, Linie symbol, String beschreibung) {
        taste.setGraphic(linie(symbol));
        taste.setTooltip(new javafx.scene.control.Tooltip(beschreibung));
        taste.setAccessibleText(beschreibung);
    }

    public static javafx.scene.control.Button taste(Linie symbol, String beschreibung) {
        var taste = new javafx.scene.control.Button();
        beschrifte(taste, symbol, beschreibung);
        return taste;
    }

    private Symbole() {
    }

    /** Symbol in Standardgroesse (14 px logisch). */
    public static Region erstelle(Symbol symbol) {
        Region region = new Region();
        region.getStyleClass().addAll("ord-symbol", symbol.stilklasse());
        region.setFocusTraversable(false);
        region.setMouseTransparent(true);
        return region;
    }

    /** Symbol in grosser Ausfuehrung (24 px logisch), z. B. fuer Listenzustaende. */
    public static Region erstelleGross(Symbol symbol) {
        Region region = erstelle(symbol);
        region.getStyleClass().add("ord-symbol-gross");
        return region;
    }
}
