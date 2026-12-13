package de.kluecki.db.UI;

import de.kluecki.db.core.AppInfo;
import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Fensterregeln;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.ordinata.security.SicherheitsKonfiguration;
import de.kluecki.ordinata.security.SicherheitsKontext;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** ORD-121: Anzeige und Kopie stammen aus derselben expliziten Feldliste. */
public final class Konfigurationsanzeige {
    private static final String NICHT_VERFUEGBAR = "Nicht verfügbar";
    private static final Pattern VERTRAULICH = Pattern.compile(
            "(?i)jdbc:|(?:passwort|password|pwd|kennwort|secret|token|user(?:name)?|benutzer(?:name)?|uid|api[-_ ]?key)\\s*[:=]"
                    + "|[a-z][a-z0-9+.-]*://[^/\\s]*@");

    private Konfigurationsanzeige() {}

    record Feld(String titel, String wert) {
        Feld {
            wert = wert == null || wert.isBlank() || VERTRAULICH.matcher(wert).find()
                    || wert.codePoints().anyMatch(Character::isISOControl) ? NICHT_VERFUEGBAR : wert.strip();
        }

        String zeile() {
            return titel + ": " + wert;
        }
    }

    record Gruppe(String titel, List<Feld> felder) {}

    static List<Gruppe> informationen(SicherheitsKonfiguration c, boolean beimStartBestaetigt) {
        return List.of(
                new Gruppe("Anwendung", List.of(
                        new Feld("Programmversion", AppInfo.VERSION),
                        new Feld("Technologie", "Java mit JavaFX"),
                        new Feld("Programmordner", programmordner()))),
                new Gruppe("Datenbank", List.of(
                        new Feld("Datenbankname", c.datenbankName()),
                        new Feld("Konfigurierter SQL Server", c.dbHost() == null ? null : c.dbHost() + " (Port " + c.dbPort() + ")"),
                        new Feld("Letzter bekannter Verbindungsstatus",
                                beimStartBestaetigt ? "Beim Start bestätigt. Keine Live-Prüfung." : null))),
                new Gruppe("Verzeichnisse", List.of(
                        new Feld("Quellenbilder", pfad(c.bilderWurzel())),
                        new Feld("OCR-Dateien", pfad(c.ocrWurzel())),
                        new Feld("PDF-Ausgabe", pfad(c.exportWurzel())),
                        new Feld("Protokolle", pfad(c.protokollWurzel())))),
                new Gruppe("Technische Konfiguration", List.of(
                        new Feld("Aktive Konfigurationsdatei", pfad(c.quelle())),
                        new Feld("Java-Version", System.getProperty("java.runtime.version")),
                        new Feld("JavaFX-Version", System.getProperty("javafx.runtime.version",
                                System.getProperty("javafx.version"))))));
    }

    private static String programmordner() {
        var quelle = AppInfo.class.getProtectionDomain().getCodeSource();
        if (quelle == null || !"file".equals(quelle.getLocation().getProtocol())) {
            return null;
        }
        try {
            var pfad = Path.of(quelle.getLocation().toURI()).toAbsolutePath().normalize();
            return pfad(Files.isDirectory(pfad) ? pfad : pfad.getParent());
        } catch (URISyntaxException | IllegalArgumentException e) {
            return null;
        }
    }

    private static String pfad(Path pfad) {
        return pfad == null ? null : pfad.toString();
    }

    public static void zeige(Window owner) {
        var kontext = SicherheitsKontext.aktuell();
        fenster(owner, informationen(kontext.konfiguration(), kontext.identitaet() != null), text -> {
            var inhalt = new ClipboardContent();
            inhalt.putString(text);
            try {
                return Clipboard.getSystemClipboard().setContent(inhalt);
            } catch (IllegalStateException | SecurityException e) {
                return false;
            }
        }).showAndWait();
    }

    static Stage fenster(Window owner, List<Gruppe> gruppen, Predicate<String> kopieren) {
        var fenster = new Stage();
        de.kluecki.db.UI.HilfeKontext.setze(fenster, de.kluecki.db.UI.Hilfeziel.H14_1); // ORD-R10.4.5b
        if (owner != null) {
            fenster.initOwner(owner);
        }
        fenster.initModality(Modality.WINDOW_MODAL);
        fenster.setTitle("Technische Konfiguration");

        var inhalt = new VBox(12);
        inhalt.getStyleClass().add("ord-konfigurationsanzeige");
        var kopiertext = new StringBuilder();
        for (var gruppe : gruppen) {
            if (!kopiertext.isEmpty()) {
                kopiertext.append('\n');
            }
            kopiertext.append(gruppe.titel()).append('\n');
            var titel = new Label(gruppe.titel());
            titel.getStyleClass().add("ord-konfiguration-gruppe");
            var abschnitt = new VBox(5, titel);
            for (var feld : gruppe.felder()) {
                String zeile = feld.zeile();
                kopiertext.append(zeile).append('\n');
                var label = new Label(zeile);
                label.setMinWidth(0);
                label.setWrapText(true);
                abschnitt.getChildren().add(label);
            }
            inhalt.getChildren().add(abschnitt);
        }
        var rollen = new ScrollPane(inhalt);
        rollen.setFitToWidth(true);
        var status = new Label();
        status.setWrapText(true);
        var kopierenTaste = new Button("Informationen kopieren");
        Dialogbausteine.aktion(kopierenTaste, Symbole.Linie.COPY, true);
        String text = kopiertext.toString().stripTrailing();
        kopierenTaste.setOnAction(e -> status.setText(kopieren.test(text)
                ? "Informationen kopiert." : "Die Informationen konnten nicht kopiert werden."));
        var schliessen = new Button("Schließen");
        Dialogbausteine.aktion(schliessen, Symbole.Linie.X, false);
        schliessen.setCancelButton(true);
        schliessen.setOnAction(e -> fenster.close());

        var root = new BorderPane(rollen);
        root.setBottom(Dialogbausteine.aktionsleiste(status, kopierenTaste, schliessen));
        fenster.setScene(new Scene(root));
        Fensterregeln.platziereStartfenster(fenster, 720, 660, 420, 360);
        return fenster;
    }
}
