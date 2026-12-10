package de.kluecki.db.UI.gestaltung;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * ORD-R03: Bereich mit einheitlichem dunkelgruenem Kopfband (Titel, optional Symbol, Anzahl
 * und Elemente rechts) und Inhaltsflaeche (Designhandbuch §6 {@code .ord-bereich}).
 */
public class Bereich extends VBox {

    private final HBox kopf = new HBox();
    private final Label titel = new Label();
    private final Label anzahl = new Label();
    private final Region fueller = new Region();
    private final HBox rechts = new HBox(8);

    public Bereich(String titelText, Node inhalt) {
        getStyleClass().add("ord-bereich");

        titel.setText(titelText);
        titel.getStyleClass().add("ord-bereich-titel");
        anzahl.getStyleClass().add("ord-bereich-anzahl");
        anzahl.setVisible(false);
        anzahl.setManaged(false);

        HBox.setHgrow(fueller, Priority.ALWAYS);
        rechts.getStyleClass().add("ord-bereich-kopf-rechts");
        kopf.getStyleClass().add("ord-bereich-kopf");
        kopf.getChildren().addAll(titel, anzahl, fueller, rechts);
        getChildren().add(kopf);

        if (inhalt != null) {
            setInhalt(inhalt);
        }
    }

    public Bereich(String titelText, Symbole.Symbol symbol, Node inhalt) {
        this(titelText, inhalt);
        if (symbol != null) {
            kopf.getChildren().add(0, Symbole.erstelle(symbol));
        }
    }

    /** Ersetzt die Inhaltsflaeche; sie waechst mit dem Bereich. */
    public final void setInhalt(Node inhalt) {
        if (getChildren().size() > 1) {
            getChildren().remove(1, getChildren().size());
        }
        inhalt.getStyleClass().add("ord-bereich-inhalt");
        VBox.setVgrow(inhalt, Priority.ALWAYS);
        getChildren().add(inhalt);
    }

    public void setTitel(String text) {
        titel.setText(text);
    }

    /** Zeigt „(n)“ hinter dem Titel; {@code null} blendet die Anzahl aus. */
    public void setAnzahl(Integer wert) {
        boolean sichtbar = wert != null;
        anzahl.setText(sichtbar ? "(" + wert + ")" : "");
        anzahl.setVisible(sichtbar);
        anzahl.setManaged(sichtbar);
    }

    /** Elemente am rechten Rand des Kopfbands (z. B. Filter- oder Menueschaltflaeche). */
    public void kopfRechts(Node... elemente) {
        rechts.getChildren().setAll(elemente);
    }

    public void kopfMitUeberlauf(Node... elemente) {
        titel.setMinWidth(USE_PREF_SIZE);
        kopf.getChildren().remove(fueller);
        var abstand = new Region();
        HBox.setHgrow(abstand, Priority.ALWAYS);
        var werkzeuge = new javafx.scene.control.ToolBar(abstand);
        werkzeuge.getItems().addAll(elemente);
        werkzeuge.getStyleClass().add("ord-kopfaktionen");
        HBox.setHgrow(werkzeuge, Priority.ALWAYS);
        HBox.setHgrow(rechts, Priority.ALWAYS);
        rechts.setMinWidth(0);
        rechts.getChildren().setAll(werkzeuge);
    }

    public HBox getKopf() {
        return kopf;
    }
}
