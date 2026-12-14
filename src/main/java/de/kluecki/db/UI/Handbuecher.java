package de.kluecki.db.UI;

import de.kluecki.db.UI.gestaltung.Meldungsdialoge;
import de.kluecki.db.UI.gestaltung.Symbole;
import javafx.scene.control.Alert;
import javafx.scene.control.MenuItem;
import javafx.stage.Window;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * ORD-R11: Menüeinträge für die PDF-Handbücher. Die Dateien liegen im produktiven Programmordner unter
 * {@code Handbuecher} (von der Bereitstellung aus {@code app\Postverordnungen\handbuch} kopiert), werden nur
 * relativ zum Ordner von Ordinata.jar aufgelöst und mit dem Windows-Standardprogramm geöffnet.
 * Nur lesender Zugriff; die F1-Hilfe bleibt unberührt.
 */
public final class Handbuecher {

    static final String ORDNER = "Handbuecher";

    public enum Handbuch {
        BENUTZER("Benutzerhandbuch (PDF)", "Benutzerhandbuch", "Ordinata_Benutzerhandbuch.pdf", Symbole.Linie.BOOK_OPEN_TEXT),
        TECHNIK("Technisches Handbuch (PDF)", "technische Handbuch","Ordinata_Technisches_Handbuch.pdf", Symbole.Linie.BOOK_TEXT);

        final String menuetext;
        final String bezeichnung;
        final String datei;
        final Symbole.Linie symbol;

        Handbuch(String menuetext, String bezeichnung, String datei, Symbole.Linie symbol) {
            this.menuetext = menuetext;
            this.bezeichnung = bezeichnung;
            this.datei = datei;
            this.symbol = symbol;
        }
    }

    private Handbuecher() {
    }

    /** Einziger Suchort, relativ zum produktiven Programmordner: {@code <programm>\Handbuecher\<Datei>}. */
    static List<Path> suchorte(Path programmordner, Handbuch handbuch) {
        return List.of(programmordner.resolve(ORDNER).resolve(handbuch.datei).normalize());
    }

    /** Erste vorhandene, lesbare Datei; leer, wenn keine gefunden wird. */
    static Optional<Path> finde(Path programmordner, Handbuch handbuch) {
        if (programmordner == null) return Optional.empty();
        return suchorte(programmordner, handbuch).stream()
                .filter(p -> Files.isRegularFile(p) && Files.isReadable(p))
                .findFirst();
    }

    /** Ordner, aus dem Ordinata gestartet wurde (Ordner von Ordinata.jar); leer, wenn nicht ermittelbar. */
    static Optional<Path> programmordner() {
        try {
            var quelle = Handbuecher.class.getProtectionDomain().getCodeSource();
            if (quelle == null) return Optional.empty();
            Path ort = Path.of(quelle.getLocation().toURI());
            return Optional.ofNullable(Files.isRegularFile(ort) ? ort.getParent() : ort);
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    static String fehlermeldung(Handbuch handbuch, Optional<Path> programmordner) {
        String orte = programmordner
                .map(p -> String.join("\n", suchorte(p, handbuch).stream().map(o -> "• " + o).toList()))
                .orElse("• Der Programmordner konnte nicht ermittelt werden.");
        return "Das " + handbuch.bezeichnung + " wurde nicht gefunden.\n\n"
                + "Gesucht wurde die Datei „" + handbuch.datei + "“ im Programmordner:\n" + orte + "\n\n"
                + "Die Handbücher werden bei der Bereitstellung von Ordinata in den Ordner „" + ORDNER
                + "“ des Programmordners kopiert. Bitte die Bereitstellung prüfen oder die PDF-Datei dort ablegen.";
    }

    /** Menüeintrag mit Lucide-Buchsymbol; die Datei wird mit dem Windows-Standardprogramm für PDF geöffnet. */
    public static MenuItem menueeintrag(Handbuch handbuch, Supplier<Window> besitzer) {
        var eintrag = new MenuItem(handbuch.menuetext, Symbole.linie(handbuch.symbol));
        eintrag.setOnAction(e -> oeffne(handbuch, programmordner(), besitzer,
                datei -> mitStandardprogramm(handbuch, datei, besitzer)));
        return eintrag;
    }

    static void oeffne(Handbuch handbuch, Optional<Path> programmordner, Supplier<Window> besitzer,
                       Consumer<Path> oeffnen) {
        Optional<Path> datei = programmordner.flatMap(p -> finde(p, handbuch));
        if (datei.isPresent()) {
            oeffnen.accept(datei.get());
            return;
        }
        warne(besitzer, "Handbuch nicht gefunden", handbuch.menuetext, fehlermeldung(handbuch, programmordner));
    }

    /**
     * Öffnet über die Windows-Dateizuordnung (ShellExecute „open“), also mit dem für .pdf eingestellten Programm.
     * Außerhalb des FX-Threads, damit ein langsamer Start des PDF-Programms die Oberfläche nicht blockiert.
     */
    private static void mitStandardprogramm(Handbuch handbuch, Path datei, Supplier<Window> besitzer) {
        Thread.ofVirtual().name("Handbuch öffnen").start(() -> {
            try {
                if (!java.awt.Desktop.isDesktopSupported()
                        || !java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
                    throw new UnsupportedOperationException("Öffnen von Dateien wird nicht unterstützt.");
                }
                java.awt.Desktop.getDesktop().open(datei.toFile());
            } catch (Exception fehler) {
                javafx.application.Platform.runLater(() -> warne(besitzer, "Handbuch kann nicht geöffnet werden",
                        handbuch.menuetext, "Die Datei „" + datei + "“ konnte nicht mit dem Standardprogramm für "
                                + "PDF-Dateien geöffnet werden.\n\nBitte prüfen, ob unter Windows ein Programm zum Anzeigen "
                                + "von PDF-Dateien eingerichtet ist.\n\nTechnischer Hinweis: " + fehler.getMessage()));
            }
        });
    }

    private static void warne(Supplier<Window> besitzer, String titel, String kopf, String text) {
        Alert alert = Meldungsdialoge.alert(Alert.AlertType.WARNING);
        Window fenster = besitzer.get();
        if (fenster != null) alert.initOwner(fenster);
        alert.setTitle(titel);
        alert.setHeaderText(kopf);
        alert.setContentText(text);
        alert.showAndWait();
    }
}
