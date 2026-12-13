package de.kluecki.db.UI;

import de.kluecki.db.UI.gestaltung.Symbole;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;

/**
 * ORD-R10.4.5c (AP3): Darstellung nummerierter Schritte und typisierter Hinweise. Die Nutztexte bleiben
 * unverändert; Typ und Text werden getrennt dargestellt, Rohmarker wie „>>> INFO“ entstehen nicht mehr.
 */
public final class HilfeDarstellung {
    /** Darstellungstypen. HANDBUCH ist ein INFO-Hinweis mit Handbuchverweis (Text beginnt mit „Weiterführend:“). */
    public enum Hinweistyp {
        INFO("Info", Symbole.Linie.INFO, "ord-hilfe-hinweis-info"),
        TIPP("Tipp", Symbole.Linie.LIGHTBULB, "ord-hilfe-hinweis-tipp"),
        WICHTIG("Wichtig", Symbole.Linie.TRIANGLE_ALERT, "ord-hilfe-hinweis-wichtig"),
        HANDBUCH("Handbuch", Symbole.Linie.BOOK_OPEN, "ord-hilfe-hinweis-handbuch");

        private final String bezeichnung;
        private final Symbole.Linie symbol;
        private final String stilklasse;

        Hinweistyp(String bezeichnung, Symbole.Linie symbol, String stilklasse) {
            this.bezeichnung = bezeichnung;
            this.symbol = symbol;
            this.stilklasse = stilklasse;
        }

        public String bezeichnung() {
            return bezeichnung;
        }

        public String stilklasse() {
            return stilklasse;
        }

        /** Gespeicherter Typ (beliebige Schreibweise) und Text → Darstellungstyp; Unbekanntes wird als INFO gezeigt. */
        public static Hinweistyp von(String typ, String text) {
            String t = typ == null ? "" : typ.strip().toUpperCase(Locale.ROOT);
            return switch (t) {
                case "WICHTIG" -> WICHTIG;
                case "TIPP" -> TIPP;
                default -> text != null && text.startsWith("Weiterführend:") ? HANDBUCH : INFO;
            };
        }
    }

    private HilfeDarstellung() {
    }

    public static Node hinweis(String typ, String text) {
        var art = Hinweistyp.von(typ, text);
        var symbol = Symbole.linie(art.symbol);
        symbol.getStyleClass().add("ord-hilfe-hinweis-symbol");
        var bezeichnung = new Label(art.bezeichnung());
        bezeichnung.getStyleClass().add("ord-hilfe-hinweis-typ");
        var inhalt = umbrechend(text == null ? "" : text, "ord-hilfe-hinweis-text");
        var spalte = new VBox(2, bezeichnung, inhalt);
        HBox.setHgrow(spalte, Priority.ALWAYS);
        var box = new HBox(10, symbol, spalte);
        box.setAlignment(Pos.TOP_LEFT);
        box.getStyleClass().addAll("ord-hilfe-hinweis", art.stilklasse());
        box.getProperties().put(Hinweistyp.class, art);
        return box;
    }

    public static Node schritt(int nummer, String text, List<Node> hinweise) {
        var marke = new Label(Integer.toString(nummer));
        marke.getStyleClass().add("ord-hilfe-schrittnummer");
        marke.setMinSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        var spalte = new VBox(8);
        spalte.getChildren().add(umbrechend(text == null ? "" : text, "ord-hilfe-schritttext"));
        spalte.getChildren().addAll(hinweise);
        HBox.setHgrow(spalte, Priority.ALWAYS);
        var zeile = new HBox(12, marke, spalte);
        zeile.setAlignment(Pos.TOP_LEFT);
        zeile.getStyleClass().add("ord-hilfe-schritt");
        return zeile;
    }

    /** Label mit Zeilenumbruch, das nie abgeschnitten wird (Mindesthöhe = bevorzugte Höhe). */
    static Label umbrechend(String text, String stilklasse) {
        var label = new Label(text);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        label.setMaxWidth(Double.MAX_VALUE);
        label.getStyleClass().add(stilklasse);
        return label;
    }
}
