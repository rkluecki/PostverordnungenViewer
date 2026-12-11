package de.kluecki.db.UI.gestaltung;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Blättert in genau der sichtbaren Listenreihenfolge und überlässt das Speichern dem Formular. */
public final class Datensatznavigation<T> {
    private final Supplier<List<T>> zeilen;
    private final Supplier<T> aktuell;
    private final Consumer<T> wechsel;
    private final BooleanSupplier wechselErlaubt;
    private final Label position = new Label();
    private final Button erster = Symbole.taste(Symbole.Linie.CHEVRONS_LEFT, "Erster Datensatz");
    private final Button voriger = Symbole.taste(Symbole.Linie.CHEVRON_LEFT, "Vorheriger Datensatz");
    private final Button naechster = Symbole.taste(Symbole.Linie.CHEVRON_RIGHT, "Nächster Datensatz");
    private final Button letzter = Symbole.taste(Symbole.Linie.CHEVRONS_RIGHT, "Letzter Datensatz");
    private final FlowPane leiste = Dialogbausteine.aktionsleiste(erster, voriger, position, naechster, letzter);

    public Datensatznavigation(Supplier<List<T>> zeilen, Supplier<T> aktuell, Consumer<T> wechsel,
                               BooleanSupplier wechselErlaubt) {
        this.zeilen = zeilen;
        this.aktuell = aktuell;
        this.wechsel = wechsel;
        this.wechselErlaubt = wechselErlaubt;
        erster.setOnAction(e -> wechsle(0));
        voriger.setOnAction(e -> wechsle(index() - 1));
        naechster.setOnAction(e -> wechsle(index() + 1));
        letzter.setOnAction(e -> wechsle(zeilen.get().size() - 1));
        aktualisiere();
    }

    private int index() {
        var wert = aktuell.get();
        return wert == null ? -1 : zeilen.get().indexOf(wert);
    }

    private void wechsle(int ziel) {
        var liste = zeilen.get();
        int index = index();
        if (index >= 0 && ziel >= 0 && ziel < liste.size() && ziel != index && wechselErlaubt.getAsBoolean()) {
            wechsel.accept(liste.get(ziel));
            aktualisiere();
        }
    }

    public void aktualisiere() {
        int index = index();
        int anzahl = zeilen.get().size();
        position.setText(index < 0 ? "Kein Datensatz gewählt" : (index + 1) + " von " + anzahl);
        erster.setDisable(index <= 0);
        voriger.setDisable(index <= 0);
        naechster.setDisable(index < 0 || index >= anzahl - 1);
        letzter.setDisable(index < 0 || index >= anzahl - 1);
    }

    public FlowPane leiste() {
        return leiste;
    }

    /** Modale Bearbeitungsdialoge wechseln den Datensatz erst nach dem Schließen des offenen Formulars. */
    public static final class Dialogwechsel<T> {
        private final Supplier<List<T>> sichtbareZeilen;
        private T aktuell;
        private T ziel;

        private Dialogwechsel(Supplier<List<T>> sichtbareZeilen) {
            this.sichtbareZeilen = sichtbareZeilen;
        }

        public static <T> void oeffne(T start, Supplier<List<T>> zeilen, Consumer<T> auswahl,
                                     BiConsumer<T, Dialogwechsel<T>> bearbeiten) {
            var wechsel = new Dialogwechsel<>(zeilen);
            for (T wert = start; wert != null; wert = wechsel.ziel) {
                wechsel.aktuell = wert;
                wechsel.ziel = null;
                auswahl.accept(wert);
                bearbeiten.accept(wert, wechsel);
            }
        }

        public void binde(Dialog<?> dialog, Node formular) {
            var entwurf = new java.util.concurrent.atomic.AtomicReference<>(stand(formular));
            var fenster = dialog.getDialogPane().getScene().getWindow();
            fenster.addEventHandler(javafx.stage.WindowEvent.WINDOW_SHOWN, e -> entwurf.set(stand(formular)));
            var navigation = new Datensatznavigation<>(sichtbareZeilen, () -> aktuell, neu -> {
                ziel = neu;
                dialog.close();
            }, () -> entwurf.get().equals(stand(formular)) || verwerfen(fenster));
            var inhalt = dialog.getDialogPane().getContent();
            var rahmen = new VBox(4, navigation.leiste(), inhalt);
            VBox.setVgrow(inhalt, Priority.ALWAYS);
            dialog.getDialogPane().setContent(rahmen);
        }
    }

    public static boolean verwerfen(Window besitzer) {
        var weg = new ButtonType("Änderungen verwerfen");
        var dialog = new Alert(Alert.AlertType.CONFIRMATION,
                "Der aktuelle Datensatz enthält ungespeicherte Änderungen.", ButtonType.CANCEL, weg);
        dialog.setTitle("Datensatz wechseln");
        ((Button) dialog.getDialogPane().lookupButton(ButtonType.CANCEL)).setText("Abbrechen");
        dialog.initOwner(besitzer);
        return dialog.showAndWait().filter(weg::equals).isPresent();
    }

    public static List<Object> stand(Node... formular) {
        var werte = new ArrayList<>();
        for (Node feld : formular) sammle(feld, werte);
        return werte;
    }

    private static void sammle(Node knoten, List<Object> werte) {
        switch (knoten) {
            case TextInputControl text -> werte.add(text.getText());
            case CheckBox haken -> werte.add(haken.isSelected());
            case DatePicker datum -> werte.add(datum.getEditor().getText());
            case ComboBox<?> liste when liste.isEditable() -> {
                werte.add(liste.getValue());
                werte.add(liste.getEditor().getText());
            }
            case ComboBoxBase<?> auswahl -> werte.add(auswahl.getValue());
            case Parent container -> container.getChildrenUnmodifiable().forEach(kind -> sammle(kind, werte));
            default -> { }
        }
    }
}
