package de.kluecki.db;

import de.kluecki.db.config.Config;
import de.kluecki.ordinata.security.Schreibeinstieg;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-REST-05a – Nutzerentscheidungen vom 10.12.2026: interne Backupfunktion entfernt, Einstellungsdialog und
 * "Gebiet umbenennen" ausgeblendet; die technischen Sperren des Security Core bleiben unveraendert bestehen.
 */
class BetriebsentscheidungenTest {

    private static String app() throws Exception {
        return Files.readString(Path.of(System.getProperty("user.dir"),
                "src/main/java/de/kluecki/db/PostverordnungenApp.java"), StandardCharsets.UTF_8);
    }

    @Test
    void interneBackupfunktionIstEntfernt() throws Exception {
        String app = app();
        assertFalse(app.contains("BACKUP DATABASE"));
        assertFalse(app.contains("\"Backup erstellen\""));
        assertFalse(app.contains("backupErstellen"));
        assertFalse(app.contains("createStatement("), "keine freie SQL-Anweisung mehr in der Oberflaeche");
        assertTrue(Arrays.stream(Config.class.getDeclaredMethods()).map(Method::getName)
                .noneMatch(n -> n.contains("Backup")), "kein Backup-Pfad mehr");
    }

    @Test
    void einstellungenUndGebietUmbenennenSindAusgeblendet() throws Exception {
        String app = app();
        assertFalse(app.contains("\"Einstellungen...\""));
        assertFalse(app.contains("oeffneEinstellungenDialog"));
        assertFalse(app.contains("new MenuItem(\"Gebiet umbenennen\")"));
        assertTrue(Arrays.stream(Config.class.getDeclaredMethods())
                .filter(m -> Modifier.isPublic(m.getModifiers()))
                .noneMatch(m -> m.getName().startsWith("set")), "Konfiguration in der Anwendung nur lesend");
    }

    @Test
    void technischeSperrenBleibenBestehen() {
        assertTrue(Schreibeinstieg.GEBIET_UMBENENNEN.istInEntwicklungsphaseDeaktiviert());
        assertTrue(Schreibeinstieg.DATENBANK_SICHERUNG.istInEntwicklungsphaseDeaktiviert());
        assertTrue(Schreibeinstieg.EINSTELLUNGEN_SPEICHERN.istInEntwicklungsphaseDeaktiviert());
    }

    @Test
    void sicherheitsstatusBleibtImDateimenue() throws Exception {
        assertTrue(app().contains("menuDatei.getItems().add(miSicherheitsstatus);"));
    }
}
