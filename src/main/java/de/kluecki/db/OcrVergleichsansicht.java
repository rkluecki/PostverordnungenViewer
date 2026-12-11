package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.ocr.OcrTextvergleich;
import javafx.application.Platform;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

final class OcrVergleichsansicht extends VBox implements AutoCloseable {
    private final Leseauftraege lauf = new Leseauftraege(Platform::runLater, "OCR-Textvergleich");
    private final Label legende = new Label("Durchgestrichen: entfernt · Unterstrichen: ergänzt");
    private final CheckBox gespeichert = new CheckBox("Gespeicherte Fassung vergleichen");
    private final StackPane inhalt = new StackPane();

    OcrVergleichsansicht(Runnable wechseln) {
        super(6);
        gespeichert.setOnAction(e -> wechseln.run());
        legende.setWrapText(true);
        getChildren().addAll(gespeichert, legende, inhalt);
        VBox.setVgrow(inhalt, Priority.ALWAYS);
        getStyleClass().add("ord-ocr-vergleich");
    }

    boolean gespeichert() { return gespeichert.isSelected(); }

    void verwerfeBerechnung() { lauf.verwerfe(); }

    void leere() {
        lauf.verwerfe();
        inhalt.getChildren().setAll(Listenzustand.keineAuswahl("OCR-Seite auswählen."));
    }

    void zeige(String original, String korrektur, boolean festeFassung) {
        lauf.verwerfe();
        String rechteSeite = festeFassung ? "Gespeicherte Korrekturfassung" : "Aktueller Editorstand";
        if (korrektur == null) {
            inhalt.getChildren().setAll(Listenzustand.leer(rechteSeite + ": keine Korrekturfassung gespeichert."));
            return;
        }
        inhalt.getChildren().setAll(Listenzustand.laedt("Textvergleich wird erstellt …"));
        lauf.lade(p -> OcrTextvergleich.vergleiche(original, korrektur, p), abschnitte -> {
            var links = new TextFlow();
            var rechts = new TextFlow();
            links.getStyleClass().add("ord-ocr-vergleichstext");
            rechts.getStyleClass().add("ord-ocr-vergleichstext");
            for (var abschnitt : abschnitte) {
                switch (abschnitt.art()) {
                    case GLEICH -> {
                        links.getChildren().add(text(abschnitt.text(), null));
                        rechts.getChildren().add(text(abschnitt.text(), null));
                    }
                    case ENTFERNT -> links.getChildren().add(text(abschnitt.text(), "ord-diff-entfernt"));
                    case ERGAENZT -> rechts.getChildren().add(text(abschnitt.text(), "ord-diff-ergaenzt"));
                }
            }
            String titel = korrektur.isEmpty() ? rechteSeite + " · bewusst leer" : rechteSeite;
            inhalt.getChildren().setAll(new SplitPane(spalte("Original-OCR", links), spalte(titel, rechts)));
        }, fehler -> inhalt.getChildren().setAll(Listenzustand.fehler("Textvergleich fehlgeschlagen.",
                () -> zeige(original, korrektur, festeFassung))));
    }

    private static VBox spalte(String titel, TextFlow inhalt) {
        var label = new Label(titel);
        label.setWrapText(true);
        var rollen = new ScrollPane(inhalt);
        rollen.setFitToWidth(true);
        VBox.setVgrow(rollen, Priority.ALWAYS);
        return new VBox(4, label, rollen);
    }

    private static Text text(String wert, String stil) {
        var teil = new Text(wert);
        if (stil != null) teil.getStyleClass().add(stil);
        return teil;
    }

    @Override public void close() { lauf.close(); }
}
