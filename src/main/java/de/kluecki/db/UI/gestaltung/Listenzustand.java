package de.kluecki.db.UI.gestaltung;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

/**
 * ORD-R03: Einheitliche Platzhalter fuer Listen und Tabellen (Designhandbuch §5):
 * leer, laedt, Ladefehler. Gestalterische Grundlage fuer ORD-085 (Ladefehler ≠ leere Liste);
 * die Repositories werden hier nicht umgestellt.
 */
public final class Listenzustand {

    private Listenzustand() {
    }

    /** Führt zur erforderlichen Auswahl, solange es noch keinen Ladeauftrag gibt. */
    public static Node keineAuswahl(String text) {
        return box(false, new Label(text));
    }

    /** Nur bei erfolgreich gelesenem, leerem Bestand verwenden. */
    public static Node leer(String text) {
        return box(false, new Label(text));
    }

    public static Node laedt(String text) {
        ProgressIndicator fortschritt = new ProgressIndicator();
        fortschritt.setFocusTraversable(false);
        return box(false, fortschritt, new Label(text));
    }

    /**
     * Ladefehler mit optionaler Schaltflaeche „Erneut laden“ ({@code erneutLaden} darf
     * {@code null} sein).
     */
    public static Node fehler(String text, Runnable erneutLaden) {
        Label meldung = new Label(text);
        meldung.setGraphic(Symbole.erstelle(Symbole.Symbol.FEHLER));
        meldung.setWrapText(true);
        if (erneutLaden == null) {
            return box(true, meldung);
        }
        Button erneut = new Button("Erneut laden");
        erneut.setOnAction(e -> erneutLaden.run());
        return box(true, meldung, erneut);
    }

    public static void setze(TableView<?> tabelle, Node platzhalter) {
        tabelle.setPlaceholder(platzhalter);
    }

    public static void setze(ListView<?> liste, Node platzhalter) {
        liste.setPlaceholder(platzhalter);
    }

    private static Node box(boolean fehler, Node... inhalt) {
        VBox box = new VBox(inhalt);
        box.getStyleClass().add("ord-listenzustand");
        if (fehler) {
            box.getStyleClass().add("ord-listenzustand-fehler");
        }
        return box;
    }
}
