package de.kluecki.db;

import de.kluecki.ordinata.security.KonfigurationLader;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-REST-05 (A): Programmstart ohne Maven und Entwicklungsstart bleiben mit der Sicherheitskonfiguration,
 * der Hauptklasse und der JAR-Bereitstellung konsistent.
 */
class StartkonsistenzTest {

    private static final Path PROJEKT = Path.of(System.getProperty("user.dir"));
    private static final String HAUPTKLASSE = PostverordnungenApp.class.getName();

    private static String lies(String relativ) throws Exception {
        return Files.readString(PROJEKT.resolve(relativ), StandardCharsets.UTF_8);
    }

    @Test
    void programmstartUebergibtDieSicherheitskonfigurationWieDerEntwicklungsstart() throws Exception {
        String start = lies("bereitstellung/Ordinata_starten.bat");
        String entwicklung = lies("Postverordnungen_starten.bat");
        String pom = lies("pom.xml");

        assertTrue(start.contains("-D" + KonfigurationLader.SYSTEM_EIGENSCHAFT + "=\"%ORDINATA_KONFIGURATION%\""));
        assertTrue(pom.contains("-D" + KonfigurationLader.SYSTEM_EIGENSCHAFT + "=${ordinata.konfiguration.start}"));
        for (String datei : new String[]{start, entwicklung}) {
            assertTrue(datei.contains("if not defined " + KonfigurationLader.UMGEBUNGSVARIABLE), "Vorrang der Umgebungsvariable");
            assertTrue(datei.contains("betrieb\\config\\ordinata.properties"), "gleiche Standardablage");
            assertTrue(datei.contains("goto fehler_konfiguration"), "ohne Konfiguration kein Start");
        }
        assertTrue(start.contains("%PROG_DIR%..\\betrieb\\config\\ordinata.properties"), "<Ordinata>\\programm -> <Ordinata>\\betrieb");
    }

    @Test
    void programmstartBrauchtWederMavenNochInternet() throws Exception {
        String start = lies("bereitstellung/Ordinata_starten.bat");
        assertFalse(start.toLowerCase().contains("mvnw"), "kein Maven im Programmstart");
        assertFalse(start.toLowerCase().contains("http"), "keine Netzadresse");
        String bereitstellen = lies("bereitstellung/Ordinata_bereitstellen.ps1");
        assertFalse(bereitstellen.contains("Invoke-WebRequest") || bereitstellen.contains("http"), "keine Nachinstallation");
        assertFalse(bereitstellen.contains("Remove-Item"), "Bereitstellung loescht nichts");
    }

    @Test
    void hauptklasseUndJavaFxModuleStimmenUeberein() throws Exception {
        String start = lies("bereitstellung/Ordinata_starten.bat");
        String pom = lies("pom.xml");
        assertTrue(pom.contains("<mainClass>" + HAUPTKLASSE + "</mainClass>"));
        assertEquals(2, start.split(java.util.regex.Pattern.quote(" " + HAUPTKLASSE), -1).length - 1,
                "Start und Pruefung (--dry-run) mit derselben Hauptklasse");
        assertTrue(start.contains("--dry-run"));
        assertTrue(start.contains("--add-modules javafx.controls,javafx.fxml,javafx.swing"));
        assertTrue(pom.contains("<classpathLayoutType>repository</classpathLayoutType>")
                && pom.contains("<classpathPrefix>lib/</classpathPrefix>"), "Manifest fuer die Bereitstellung");
    }

    @Test
    void startdateiHatWindowsZeilenenden() throws Exception {
        byte[] b = Files.readAllBytes(PROJEKT.resolve("bereitstellung/Ordinata_starten.bat"));
        for (int i = 0; i < b.length; i++) {
            if (b[i] == '\n') {
                assertTrue(i > 0 && b[i - 1] == '\r', "LF ohne CR an Byte " + i);
            }
        }
    }
}
