package de.kluecki.db;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-SEC-02b.2a (K1): Eine gleichnamige Datei gilt nicht als vorhandener Bandordner. */
class BandordnerKollisionTest {

    @TempDir
    Path gebiet;

    @Test
    void gleichnamigeDateiWirdNichtAlsBandordnerAkzeptiertUndNichtVeraendert() throws Exception {
        Path datei = gebiet.resolve("1900");
        Files.writeString(datei, "keine Bandablage", StandardCharsets.UTF_8);

        assertFalse(PostverordnungenApp.bandordnerBereit(datei.toFile()),
                "Dateikollision muss zum Fehler-/Ruecknahmepfad fuehren");
        assertTrue(Files.isRegularFile(datei), "Datei bleibt Datei");
        assertEquals("keine Bandablage", Files.readString(datei, StandardCharsets.UTF_8), "Inhalt unveraendert");
    }

    @Test
    void vorhandenerOrdnerUndNeuanlageSindGueltig() throws Exception {
        Path vorhanden = Files.createDirectory(gebiet.resolve("1901"));
        assertTrue(PostverordnungenApp.bandordnerBereit(vorhanden.toFile()));

        File neu = gebiet.resolve("1902").toFile();
        assertTrue(PostverordnungenApp.bandordnerBereit(neu));
        assertTrue(neu.isDirectory());
    }

    @Test
    void fehlenderGebietsordnerFuehrtNichtZumErfolg() {
        File ohneElternordner = gebiet.resolve("fehlt").resolve("1903").toFile();
        assertFalse(PostverordnungenApp.bandordnerBereit(ohneElternordner));
        assertFalse(ohneElternordner.exists());
    }
}
