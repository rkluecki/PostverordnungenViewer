package de.kluecki.db.UI.gestaltung;

import javafx.scene.control.Alert;
import javafx.stage.Window;

/** Gemeinsame Lucide-Grafiken für JavaFX-Meldungen. */
public final class Meldungsdialoge {
    private Meldungsdialoge() {}

    public static Alert alert(Alert.AlertType typ) {
        var alert = new Alert(typ);
        var symbol = switch (typ) {
            case INFORMATION -> Symbole.Linie.INFO;
            case CONFIRMATION -> Symbole.Linie.CIRCLE_HELP;
            case WARNING -> Symbole.Linie.TRIANGLE_ALERT;
            case ERROR -> Symbole.Linie.CIRCLE_X;
            case NONE -> null;
        };
        if (symbol != null) {
            kopfsymbol(alert, symbol);
        }
        return alert;
    }

    public static void kopfsymbol(javafx.scene.control.Dialog<?> dialog, Symbole.Linie symbol) {
        var grafik = Symbole.linie(symbol, 32);
        grafik.getStyleClass().add("ord-alert-symbol");
        dialog.setGraphic(grafik);
    }

    public static void zeige(Window owner, Alert.AlertType typ, String titel, String kopf, String text) {
        var alert = alert(typ);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle(titel);
        alert.setHeaderText(kopf);
        var inhalt = new javafx.scene.control.Label(text);
        inhalt.setWrapText(true);
        var rollen = new javafx.scene.control.ScrollPane(inhalt);
        rollen.setFitToWidth(true);
        rollen.setMaxHeight(Math.max(80, Fensterregeln.arbeitsflaeche(owner).getHeight() - 180));
        rollen.setHbarPolicy(javafx.scene.control.ScrollPane.ScrollBarPolicy.NEVER);
        alert.getDialogPane().setContent(rollen);
        alert.getDialogPane().setPrefWidth(Math.min(560,
                Fensterregeln.arbeitsflaeche(owner).getWidth() * 0.9));
        ((javafx.scene.control.Button) alert.getDialogPane()
                .lookupButton(javafx.scene.control.ButtonType.OK)).setText("OK");
        alert.showAndWait();
    }
}
