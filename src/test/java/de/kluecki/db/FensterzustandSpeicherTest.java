package de.kluecki.db;

import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class FensterzustandSpeicherTest {
    @TempDir Path profil;

    private static FensterzustandSpeicher.Zustand zustand(QuellenAuswahl.Ansicht ansicht) {
        return new FensterzustandSpeicher.Zustand(new Rectangle2D(0, 0, 1000, 680), true,
                ExplorerFenster.Modus.FENSTER, new Rectangle2D(-1200, 30, 800, 480), true, 280, ansicht,
                new Rectangle2D(1930, 40, 1200, 720), false, new Rectangle2D(-1250, 70, 1200, 680), true);
    }

    @Test
    void speichertUndErsetztNurDieZugesagteDatei() throws Exception {
        var speicher = FensterzustandSpeicher.ausBenutzerprofil(profil.toString());
        assertTrue(speicher.lade().isEmpty());
        assertTrue(speicher.speichere(zustand(QuellenAuswahl.Ansicht.OCR)));
        assertTrue(speicher.speichere(zustand(QuellenAuswahl.Ansicht.DOKUMENT)));
        assertEquals(zustand(QuellenAuswahl.Ansicht.DOKUMENT), speicher.lade().orElseThrow());
        try (var dateien = Files.list(profil.resolve("Ordinata"))) {
            assertEquals(java.util.List.of("fensterzustand.properties"),
                    dateien.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void ungueltigeVersionUndNichtEndlicheHoeheVerwerfenDenDateistand() throws Exception {
        var speicher = FensterzustandSpeicher.ausBenutzerprofil(profil.toString());
        assertTrue(speicher.speichere(zustand(QuellenAuswahl.Ansicht.OCR)));
        Path datei = profil.resolve("Ordinata").resolve("fensterzustand.properties");
        var text = Files.readString(datei);
        Files.writeString(datei, text.replace("version=3", "version=4"));
        assertTrue(speicher.lade().isEmpty());
        Files.writeString(datei, text.replace("andockhoehe=280.0", "andockhoehe=NaN"));
        assertTrue(speicher.lade().isEmpty());
    }

    @Test
    void recherchelageWirdGespeichertUndVersionEinsBleibtLesbar() throws Exception {
        var speicher = FensterzustandSpeicher.ausBenutzerprofil(profil.toString());
        assertTrue(speicher.speichere(zustand(QuellenAuswahl.Ansicht.OCR)));
        var geladen = speicher.lade().orElseThrow();
        assertEquals(new Rectangle2D(1930, 40, 1200, 720), geladen.rechercheLage(), "Lage auf dem zweiten Bildschirm");
        assertFalse(geladen.rechercheMaximiert());

        Path datei = profil.resolve("Ordinata").resolve("fensterzustand.properties");
        String v1 = String.join("\n", "version=1", "haupt=0.0,0.0,1000.0,680.0", "maximiert=true",
                "explorer=ANGEDOCKT", "explorerLage=", "explorerMaximiert=false", "andockhoehe=200.0",
                "ansicht=BEIDE") + "\n";
        Files.writeString(datei, v1);
        var alt = speicher.lade().orElseThrow();
        assertEquals(ExplorerFenster.Modus.ANGEDOCKT, alt.explorer());
        assertNull(alt.rechercheLage(), "Bestandsdatei ohne Recherchelage bleibt gültig");
        assertNull(alt.ocrLage());
        assertFalse(alt.ocrMaximiert());
        assertEquals(new Rectangle2D(-1250, 70, 1200, 680), geladen.ocrLage());
        assertTrue(geladen.ocrMaximiert());
        Files.writeString(datei, v1.replace("version=1", "version=2")
                + "rechercheLage=1930,40,1200,720\nrechercheMaximiert=true\n");
        var v2 = speicher.lade().orElseThrow();
        assertTrue(v2.rechercheMaximiert());
        assertNull(v2.ocrLage());

        Files.writeString(datei, v1.replace("version=1", "version=2"));
        assertTrue(speicher.lade().isEmpty(), "Version 2 verlangt die Recherche-Schlüssel");
    }

    @Test
    void blockierterZielordnerFuehrtZuKeinemAusweichpfad() throws Exception {
        Path blockiert = Files.writeString(profil.resolve("Ordinata"), "Bestand");
        var speicher = FensterzustandSpeicher.ausBenutzerprofil(profil.toString());
        var meldungen = new ByteArrayOutputStream();
        PrintStream vorher = System.err;
        try (var ausgabe = new PrintStream(meldungen, true, StandardCharsets.UTF_8)) {
            System.setErr(ausgabe);
            assertFalse(speicher.speichere(zustand(QuellenAuswahl.Ansicht.OCR)));
            assertFalse(FensterzustandSpeicher.ausBenutzerprofil("relativ")
                    .speichere(zustand(QuellenAuswahl.Ansicht.OCR)));
        } finally {
            System.setErr(vorher);
        }
        assertEquals(java.util.List.of(
                "Fensterzustand nicht gespeichert: lokales Ziel oder Schreibvorgang fehlgeschlagen.",
                "Fensterzustand nicht gespeichert: kein gültiger lokaler Profilordner."),
                meldungen.toString(StandardCharsets.UTF_8).lines().toList());
        assertTrue(speicher.lade().isEmpty());
        assertEquals("Bestand", Files.readString(blockiert));
    }
}
