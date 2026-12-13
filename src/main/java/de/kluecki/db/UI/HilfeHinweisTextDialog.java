package de.kluecki.db.UI;

import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Meldungsdialoge;
import de.kluecki.db.UI.gestaltung.Symbole;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.stage.Window;

import java.util.Optional;

public final class HilfeHinweisTextDialog {

    private HilfeHinweisTextDialog() {
    }

    public static Optional<String> anzeigen(
            Window owner,
            String titel,
            String kopftext,
            String vorhandenerText
    ) {
        return dialog(owner, titel, kopftext, vorhandenerText).showAndWait();
    }

    static Dialog<String> dialog(Window owner, String titel, String kopftext, String vorhandenerText) {
        Dialog<String> dialog = new Dialog<>();
        HilfeKontext.setze(dialog, Hilfeziel.H14_3); // ORD-R10.4.5b

        dialog.setTitle(titel);
        dialog.setHeaderText(kopftext);

        if (owner != null) {
            dialog.initOwner(owner);
        }

        ButtonType speichernButton = new ButtonType(
                "Speichern",
                ButtonBar.ButtonData.OK_DONE
        );

        dialog.getDialogPane().getButtonTypes().addAll(
                speichernButton,
                ButtonType.CANCEL
        );

        TextArea txtText = new TextArea();
        txtText.setPromptText("Hinweistext eingeben");
        txtText.setWrapText(true);
        txtText.setPrefRowCount(10);
        txtText.setPrefColumnCount(60);

        if (vorhandenerText != null) {
            txtText.setText(vorhandenerText);
        }

        var inhalt = new GridPane();
        inhalt.setVgap(8);
        var beschriftung = new Label("Text:");
        beschriftung.setLabelFor(txtText);
        inhalt.add(beschriftung, 0, 0);
        inhalt.add(txtText, 0, 1);
        GridPane.setHgrow(txtText, Priority.ALWAYS);
        Meldungsdialoge.kopfsymbol(dialog, Symbole.Linie.PENCIL);
        Dialogbausteine.formular(dialog, inhalt, 650, 310, speichernButton, ButtonType.CANCEL);

        Button speichern =
                (Button) dialog.getDialogPane().lookupButton(speichernButton);

        speichern.disableProperty().bind(
                txtText.textProperty().isEmpty()
        );

        dialog.setResultConverter(button -> {
            if (button != speichernButton) {
                return null;
            }

            String text = txtText.getText().trim();
            return text.isEmpty() ? null : text;
        });

        dialog.setOnShown(e -> {
            txtText.requestFocus();
            txtText.positionCaret(txtText.getText().length());
        });

        return dialog;
    }
}