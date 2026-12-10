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
