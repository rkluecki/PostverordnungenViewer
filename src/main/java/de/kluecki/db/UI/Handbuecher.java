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
 * ORD-R11/R11.1: Menüeinträge für die PDF-Handbücher, geöffnet über die Windows-Dateizuordnung.
 * Der Ablageort folgt aus der Startvariante, nur relativ zur Codequelle von Ordinata:
 * <ul>
 *   <li>Produktivbetrieb (Start aus {@code Ordinata.jar}): {@code <Ordner von Ordinata.jar>\Handbuecher};
 *       die Bereitstellung kopiert die PDFs dorthin.</li>
 *   <li>Entwicklungsbetrieb (Klassenordner, z. B. {@code target\classes} in IntelliJ): Quellverzeichnis
 *       {@code handbuch} im Maven-Projekt (erster übergeordneter Ordner mit {@code pom.xml}).</li>
 * </ul>
 * Nur lesender Zugriff; die F1-Hilfe bleibt unberührt.
 */
public final class Handbuecher {

    static final String ORDNER = "Handbuecher";
    static final String QUELLORDNER = "handbuch";
    private static final int MAX_EBENEN = 5;

    public enum Handbuch {
        BENUTZER("Benutzerhandbuch (PDF)", "Benutzerhandbuch", "Ordinata_Benutzerhandbuch.pdf", Symbole.Linie.BOOK_OPEN_TEXT),
        TECHNIK("Technisches Handbuch (PDF)", "technische Handbuch", "Ordinata_Technisches_Handbuch.pdf", Symbole.Linie.BOOK_TEXT);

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

    /**
     * Handbuchordner zur Codequelle: JAR-Datei → Produktivbetrieb; Verzeichnis → Entwicklungsbetrieb.
     * Leer, wenn die Startvariante nicht eindeutig ist (kein Maven-Projekt oberhalb des Klassenordners).
     */
    static Optional<Path> handbuchordner(Path codequelle) {
        if (codequelle == null) return Optional.empty();
        Path ort = codequelle.toAbsolutePath().normalize();
        if (Files.isRegularFile(ort)) {
            return Optional.ofNullable(ort.getParent()).map(p -> p.resolve(ORDNER));
        }
        Path ebene = ort;
        for (int i = 0; i < MAX_EBENEN && ebene != null; i++, ebene = ebene.getParent()) {
            if (Files.isRegularFile(ebene.resolve("pom.xml"))) {
                return Optional.of(ebene.resolve(QUELLORDNER));
            }
        }
        return Optional.empty();
    }

    /** Einziger Suchort im Handbuchordner. */
    static List<Path> suchorte(Path handbuchordner, Handbuch handbuch) {
        return List.of(handbuchordner.resolve(handbuch.datei).normalize());
    }

    /** Vorhandene, lesbare Datei; leer, wenn keine gefunden wird. */
    static Optional<Path> finde(Path handbuchordner, Handbuch handbuch) {
        if (handbuchordner == null) return Optional.empty();
        return suchorte(handbuchordner, handbuch).stream()
                .filter(p -> Files.isRegularFile(p) && Files.isReadable(p))
                .findFirst();
    }

    /** Handbuchordner der laufenden Anwendung; leer, wenn nicht ermittelbar. */
    static Optional<Path> handbuchordner() {
        try {
            var quelle = Handbuecher.class.getProtectionDomain().getCodeSource();
            if (quelle == null) return Optional.empty();
            return handbuchordner(Path.of(quelle.getLocation().toURI()));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    static String fehlermeldung(Handbuch handbuch, Optional<Path> handbuchordner) {
        String orte = handbuchordner
                .map(p -> String.join("\n", suchorte(p, handbuch).stream().map(o -> "• " + o).toList()))
                .orElse("• Der Ablageort der Handbücher konnte nicht ermittelt werden.");
        return "Das " + handbuch.bezeichnung + " wurde nicht gefunden.\n\n"
                + "Gesucht wurde die Datei „" + handbuch.datei + "“:\n" + orte + "\n\n"
                + "Im Produktivbetrieb kopiert die Bereitstellung die Handbücher in den Ordner „" + ORDNER
                + "“ des Programmordners. Bitte die Bereitstellung prüfen oder die PDF-Datei dort ablegen.";
    }

    /** Menüeintrag mit Lucide-Buchsymbol; die Datei wird mit dem Windows-Standardprogramm für PDF geöffnet. */
    public static MenuItem menueeintrag(Handbuch handbuch, Supplier<Window> besitzer) {
        var eintrag = new MenuItem(handbuch.menuetext, Symbole.linie(handbuch.symbol));
        eintrag.setOnAction(e -> oeffne(handbuch, handbuchordner(), besitzer,
                datei -> mitStandardprogramm(handbuch, datei, besitzer)));
        return eintrag;
    }

    static void oeffne(Handbuch handbuch, Optional<Path> handbuchordner, Supplier<Window> besitzer,
                       Consumer<Path> oeffnen) {
        Optional<Path> datei = handbuchordner.flatMap(p -> finde(p, handbuch));
        if (datei.isPresent()) {
            oeffnen.accept(datei.get());
            return;
        }
        warne(besitzer, "Handbuch nicht gefunden", handbuch.menuetext, fehlermeldung(handbuch, handbuchordner));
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
