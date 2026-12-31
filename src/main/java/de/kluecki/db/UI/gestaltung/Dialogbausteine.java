package de.kluecki.db.UI.gestaltung;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.stage.WindowEvent;

/** Gemeinsame Gestaltung für Fachdialoge mit getrenntem Formular- und Aktionsbereich. */
public final class Dialogbausteine {
    private Dialogbausteine() {
    }

    public static void formular(Dialog<?> dialog, GridPane raster, double breite, double formularhoehe,
                                 ButtonType primaer, ButtonType abbrechen) {
        stil(raster, Stilklassen.FORMULAR);
        var pane = dialog.getDialogPane();
        var flaeche = Fensterregeln.arbeitsflaeche(dialog.getOwner());
        var rollen = new ScrollPane(raster);
        rollen.setFitToWidth(true);
        rollen.setMinHeight(0);
        // Platz für native Titelleiste, Dialogkopf und die Aktionsleiste reservieren.
        rollen.setPrefViewportHeight(Math.min(formularhoehe, Math.max(0, flaeche.getHeight() - 150)));
        pane.setContent(rollen);
        pane.setPrefWidth(Math.min(breite, flaeche.getWidth() * 0.95));
        dialog.setResizable(true);
        var fenster = pane.getScene().getWindow();
        fenster.addEventHandler(WindowEvent.WINDOW_SHOWN, event ->
                Fensterregeln.begrenzeAufArbeitsflaeche(fenster, Fensterregeln.arbeitsflaeche(dialog.getOwner())));

        var speichern = (Button) pane.lookupButton(primaer);
        var abbruch = (Button) pane.lookupButton(abbrechen);
        boolean loeschen = "Löschen".equals(speichern.getText());
        aktion(speichern, loeschen ? Symbole.Linie.TRASH_2 : Symbole.Linie.SAVE, !loeschen);
        abbruch.setText(abbrechen == ButtonType.CANCEL ? "Abbrechen" : abbrechen.getText());
        Symbole.beschrifte(abbruch, Symbole.Linie.X, abbruch.getText());
        if (pane.lookup(".button-bar") instanceof ButtonBar leiste) {
            leiste.setButtonOrder("L_E+U+FBXI_YNCAHO_R");
        }
    }

    public static FlowPane bearbeitungsleiste(Node... elemente) {
        var leiste = aktionsleiste(elemente);
        leiste.setVgap(8);
        leiste.setPadding(new javafx.geometry.Insets(8, 12, 12, 12));
        return leiste;
    }

    public static FlowPane aktionsleiste(Node... elemente) {
        var leiste = new FlowPane(8, 6, elemente);
        leiste.setAlignment(Pos.CENTER_RIGHT);
        leiste.getStyleClass().add("ord-dialogleiste");
        return leiste;
    }

    public static void aktion(Button taste, Symbole.Linie symbol, boolean primaer) {
        if (primaer) stil(taste, Stilklassen.PRIMAER);
        Symbole.beschrifte(taste, symbol, taste.getText());
    }

    public static void tabelle(TableView<?> tabelle) {
        stil(tabelle, Stilklassen.TABELLE);
        tabelle.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    }

    private static void stil(javafx.scene.Node knoten, String klasse) {
        if (!knoten.getStyleClass().contains(klasse)) knoten.getStyleClass().add(klasse);
    }
}
