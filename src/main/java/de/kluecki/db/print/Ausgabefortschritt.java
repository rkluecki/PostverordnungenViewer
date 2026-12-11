package de.kluecki.db.print;

import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Fensterregeln;
import de.kluecki.db.UI.gestaltung.Symbole;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableNumberValue;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

/** Fortschrittsanzeige für Druck und PDF. Der Aufrufer steuert den Abbruch. */
final class Ausgabefortschritt {
    private Ausgabefortschritt() {}

    static Stage fenster(Window owner, String titel, String auftrag, Label status,
                         ObservableNumberValue fortschritt, Button abbrechen) {
        var unbestimmt = Bindings.lessThan(fortschritt, 0);
        var ring = new ProgressIndicator(ProgressIndicator.INDETERMINATE_PROGRESS);
        ring.setMaxSize(36, 36);
        ring.visibleProperty().bind(unbestimmt);
        ring.managedProperty().bind(ring.visibleProperty());

        var balken = new ProgressBar();
        balken.setMaxWidth(Double.MAX_VALUE);
        balken.progressProperty().bind(Bindings.max(0, fortschritt));
        balken.visibleProperty().bind(unbestimmt.not());
        balken.managedProperty().bind(balken.visibleProperty());

        var bezeichnung = new Label(auftrag);
        bezeichnung.setWrapText(true);
        status.setWrapText(true);
        var inhalt = new VBox(10, bezeichnung, ring, balken, status);
        inhalt.getStyleClass().add("ord-ausgabefortschritt");
        if (abbrechen != null) {
            Dialogbausteine.aktion(abbrechen, Symbole.Linie.X, false);
            inhalt.getChildren().add(Dialogbausteine.aktionsleiste(abbrechen));
        }

        var dialog = new Stage(StageStyle.UTILITY);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle(titel);
        dialog.setScene(new Scene(inhalt));
        Fensterregeln.platziereStartfenster(dialog, 470, 240, 300, 190);
        return dialog;
    }
}
