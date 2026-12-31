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
                new Rectangle2D(1930, 40, 1200, 720), false, new Rectangle2D(-1250, 70, 1200, 680), true,
                new Rectangle2D(200, 120, 1040, 700), false, 380, java.util.List.of(SuchverlaufTest.eintrag("Lahr_ä NAHE/5 \"%\"")));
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
        Files.writeString(datei, text.replace("version=6", "version=7"));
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
        // ORD-R10.4.5c: Version 3 bleibt ohne Hilfelage lesbar, Version 4 trägt sie
        Files.writeString(datei, v1.replace("version=1", "version=3")
                + "rechercheLage=\nrechercheMaximiert=false\nocrLage=\nocrMaximiert=false\n");
        var v3 = speicher.lade().orElseThrow();
        Files.writeString(datei, Files.readString(datei).replace("version=3", "version=4")
                + "hilfeLage=\nhilfeMaximiert=false\n");
        assertEquals(0, speicher.lade().orElseThrow().hilfeNavigation());
        assertNull(v3.hilfeLage());
        assertFalse(v3.hilfeMaximiert());
        assertEquals(new Rectangle2D(200, 120, 1040, 700), geladen.hilfeLage());
        assertEquals(380, geladen.hilfeNavigation());
        assertEquals(0, v3.hilfeNavigation(), "ältere Versionen: Standardbreite");
        // ORD-172: Version 5 bleibt ohne Suchverlauf lesbar
        Files.writeString(datei, Files.readString(datei).replace("version=4", "version=5") + "hilfeNavigation=300.0\n");
        var v5 = speicher.lade().orElseThrow();
        assertEquals(300, v5.hilfeNavigation());
        assertTrue(v5.suchverlauf().isEmpty());
    }

    @Test
    void suchverlaufWirdAlleinErsetztUndGeloescht() throws Exception {
        var speicher = FensterzustandSpeicher.ausBenutzerprofil(profil.toString());
        assertTrue(speicher.speichereSuchverlauf(java.util.List.of()), "ohne Zustandsdatei ist nichts zu tun");
        var vorher = zustand(QuellenAuswahl.Ansicht.OCR);
        assertTrue(speicher.speichere(vorher));
        Path datei = profil.resolve("Ordinata").resolve("fensterzustand.properties");
        assertTrue(Files.readString(datei).contains("NAHE"));
        // 50 längste Anfragen, jedes Zeichen maskiert, bleiben lesbar
        var voll = java.util.stream.IntStream.range(0, Suchverlauf.MAX_EINTRAEGE)
                .mapToObj(i -> SuchverlaufTest.eintrag("„".repeat(Suchverlauf.MAX_LAENGE - 2) + (i + 10))).toList();
        assertTrue(speicher.speichereSuchverlauf(voll));
        assertEquals(vorher.mitSuchverlauf(voll), speicher.lade().orElseThrow());
        assertTrue(speicher.speichereSuchverlauf(java.util.List.of()));
        assertEquals(vorher.mitSuchverlauf(java.util.List.of()), speicher.lade().orElseThrow());
        assertFalse(Files.readString(datei).contains("%"), "keine Anfrage bleibt in der Datei");
    }

    @Test
    void unlesbarerZustandBestaetigtKeineLoeschung() throws Exception {
        var speicher = FensterzustandSpeicher.ausBenutzerprofil(profil.toString());
        assertTrue(speicher.speichere(zustand(QuellenAuswahl.Ansicht.OCR)));
        Path datei = profil.resolve("Ordinata").resolve("fensterzustand.properties");
        String defekt = Files.readString(datei) + "version=6\n";
        Files.writeString(datei, defekt);
        assertFalse(speicher.speichereSuchverlauf(java.util.List.of()));
        assertEquals(defekt, Files.readString(datei));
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
