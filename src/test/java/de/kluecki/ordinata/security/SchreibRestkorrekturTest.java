package de.kluecki.ordinata.security;

import de.kluecki.db.repository.QuelleRepository;
import de.kluecki.db.repository.SeitenMappingRepository;
import de.kluecki.ocr.OcrDownloadService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SEC-02b.1: gezielte Fehlerfalltests zu K1-K3 und W1-W10 (Attrappen, Dateisystem im TempDir,
 * Aufhebungsskript als echter zweiter Prozess). Keine Datenbank, keine Produktivpfade.
 */
class SchreibRestkorrekturTest {

    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    static final Clock HEUTE = Clock.fixed(Instant.parse("2026-12-07T10:00:00Z"), ZONE);
    static final Clock MORGEN = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZONE);
    static final Path SKRIPT = Path.of("werkzeuge-manuell", "ORD-SEC-02b_Schreibsperre_aufheben.ps1").toAbsolutePath();

    @TempDir
    Path tmp;

    static final String G = TestKonfiguration.GUID;

    @org.junit.jupiter.api.BeforeEach
    void zentraleSperreImTempDir() {
        Schreibjournal.zentraleWurzel = tmp.resolve("pd").resolve("Ordinata").resolve("Schreibsperre");
    }

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        String pd = System.getenv("ProgramData");
        if (pd != null) {
            assertFalse(Files.exists(Path.of(pd, "Ordinata", "Schreibsperre", G + ".journalordner")),
                    "Tests duerfen die echte zentrale Sperre nicht beruehren");
        }
    }

    private static String zeile(String zeit, String typ, String id, String text) {
        return Schreibjournal.zeile(OffsetDateTime.parse(zeit), typ, id, text);
    }

    private Path datei(String tag) {
        return tmp.resolve(Schreibjournal.PRAEFIX + tag + ".log");
    }

    private void haenge(Path datei, String text) throws Exception {
        Files.writeString(datei, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    // ================================================================== W2: strenges Journalformat

    @Test
    void w2_formatwirdStrengGeprueft() {
        assertEquals(null, Schreibjournal.formatFehler("2026-12-07T10:00+01:00 | COMMIT | V1 | ok | ENDE"));
        assertNotNull(Schreibjournal.formatFehler("2026-12-07T10:00+01:00 | COMMIT | V1 | ok"), "altes Format ohne ENDE");
        assertNotNull(Schreibjournal.formatFehler("2026-12-07T10:00+01:00 | COMMIT | V1"), "abgebrochen nach Kennung");
        assertNotNull(Schreibjournal.formatFehler("gestern | COMMIT | V1 | ok | ENDE"), "Zeitpunkt");
        assertNotNull(Schreibjournal.formatFehler("2026-12-07T10:00+01:00 | COMIT | V1 | ok | ENDE"), "Typ");
        assertNotNull(Schreibjournal.formatFehler("2026-12-07T10:00+01:00 | COMMIT | V 1 | ok | ENDE"), "Kennung");
        assertNotNull(Schreibjournal.formatFehler("2026-12-07T10:00+01:00 | COMMIT | V1 | ok | END"), "Endfeld");
    }

    @Test
    void w2_unvollstaendigeAbschlusszeileSchliesstNichtUndSperrtUeberTageswechsel() throws Exception {
        Schreibjournal heute = new Schreibjournal(tmp, HEUTE);
        heute.beginne("V1", "Band anlegen");
        // Abbruch beim Schreiben des COMMIT: Zeitpunkt, Typ und vollstaendige Kennung, aber kein Endfeld/Zeilenabschluss
        haenge(datei("2026-12-07"), "2026-12-07T11:00+01:00 | COMMIT | V1 | gespei");

        Schreibjournal morgen = new Schreibjournal(tmp, MORGEN);
        assertTrue(morgen.istGesperrt());
        assertEquals(List.of("V1", "UNLESBAR:schreibjournal-2026-12-07.log:2"), morgen.sperrendeVorgaenge());

        // Auch eine vollstaendig abgeschlossene, aber endfeldlose Zeile (alte Teilzeile + Zeilenumbruch) schliesst nicht
        haenge(datei("2026-12-07"), System.lineSeparator());
        assertTrue(new Schreibjournal(tmp, MORGEN).sperrendeVorgaenge().contains("V1"));

        // Einzelne Aufhebung beider Kennungen in der Datei des Folgetags hebt die Sperre auf
        haenge(datei("2026-12-08"), zeile("2026-12-08T09:00+01:00", Schreibjournal.AUFGEHOBEN, "V1", "geprueft")
                + zeile("2026-12-08T09:01+01:00", Schreibjournal.AUFGEHOBEN, "UNLESBAR:schreibjournal-2026-12-07.log:2", "geprueft"));
        assertFalse(new Schreibjournal(tmp, MORGEN).istGesperrt());
    }

    @Test
    void w2_unvollstaendigeAufhebungHebtNichtAuf() throws Exception {
        new Schreibjournal(tmp, HEUTE).beginne("V1", "x");
        haenge(datei("2026-12-07"), "2026-12-07T12:00:00.000+01:00 | AUFGEHOBEN | V1 | geprueft | ENDE"); // ohne Zeilenabschluss
        assertTrue(new Schreibjournal(tmp, MORGEN).sperrendeVorgaenge().contains("V1"));
    }

    @Test
    void w2_schreiberSetztAbgebrocheneZeileNieFort() throws Exception {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        haenge(datei("2026-12-07"), "2026-12-07T09:00+01:00 | BEGINN | V0 | abgebr");
        j.sperre(Schreibjournal.UNKLAR, "V9", "Commit-Fehler");
        List<String> zeilen = Files.readAllLines(datei("2026-12-07"));
        assertEquals(2, zeilen.size(), zeilen.toString());
        assertTrue(zeilen.get(1).startsWith("2026-12-07T11:00+01:00 | UNKLAR | V9 |") && zeilen.get(1).endsWith("| ENDE"));
        assertEquals(List.of("UNLESBAR:schreibjournal-2026-12-07.log:1", "V9"),
                new Schreibjournal(tmp, MORGEN).sperrendeVorgaenge());
    }

    // ================================================================== W4: Rollback unbestaetigt

    private Schreibvorgang.Umgebung umgebung(Schreibjournal j, SchreibFake f) {
        SchreibSperre sperre = new SchreibSperre(Betriebsmodus.REGELBETRIEB, null, Set.of(), null, HEUTE, j, null);
        return new Schreibvorgang.Umgebung(sperre, j, null, f::verbindung, TestKonfiguration.GUID);
    }

    private static int aendere(Schreibvorgang v) throws SQLException {
        try (var ps = v.verbindung().prepareStatement("UPDATE dbo.Heft SET Ort = ? WHERE HeftID = ?")) {
            ps.setString(1, "Test");
            ps.setInt(2, 1);
            return Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Test");
        }
    }

    @Test
    void w4_rollbackUndCloseFehlerSperrenOhneRollbackAbschluss() throws Exception {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        SchreibFake f = new SchreibFake();
        f.updateFehler = new SQLException("Verbindung unterbrochen");
        f.rollbackFehler = new SQLException("Rollback nicht moeglich");
        f.closeFehler = new SQLException("Schliessen nicht moeglich");
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> Schreibvorgang.ausfuehren(umgebung(j, f),
                Schreibeinstieg.HEFT_AENDERN, "t", SchreibRestkorrekturTest::aendere));
        assertEquals(SchreibFehler.Art.ROLLBACK_FEHLGESCHLAGEN, sf.art());
        assertTrue(sf.getMessage().contains("auch das Schliessen der Verbindung ist fehlgeschlagen"), sf.getMessage());
        assertFalse(sf.getMessage().contains("verworfen"), "keine unbestaetigte Behauptung");
        String journal = Files.readString(j.aktuelleDatei());
        assertFalse(journal.contains("| ROLLBACK |"), journal);
        assertTrue(journal.contains("| UNKLAR |"), journal);
        assertTrue(new Schreibjournal(tmp, MORGEN).istGesperrt());
        assertFalse(SchreibFehler.istNachweislichNichtGespeichert(sf), "keine erneute Speicherung anbieten");
    }

    // ================================================================== K2/W3: Instanzsperre

    @Test
    void k2_zweiteInstanzErhaeltKeineSchreibfreigabe() {
        Schreibjournal erste = Schreibjournal.oeffneExklusiv(tmp, HEUTE, G);
        try {
            assertFalse(erste.istGesperrt());
            assertTrue(erste.haeltInstanzsperre());
            Schreibjournal zweite = Schreibjournal.oeffneExklusiv(tmp, HEUTE, G);
            assertTrue(zweite.istGesperrt());
            assertTrue(zweite.sperrgrund().contains("andere Ordinata-Instanz"), zweite.sperrgrund());
            assertFalse(new Schreibjournal(tmp, HEUTE).istGesperrt(), "Lesebetrieb unberuehrt");
        } finally {
            erste.freigeben();
        }
        Schreibjournal danach = Schreibjournal.oeffneExklusiv(tmp, HEUTE, G);
        try {
            assertFalse(danach.istGesperrt(), "nach Programmende wieder verfuegbar");
        } finally {
            danach.freigeben();
        }
    }

    @Test
    void k2_neuStartLiestJournalErstNachSperre() throws Exception {
        // Instanz A haelt die Sperre und hinterlaesst einen offenen Vorgang; Instanz B (vorher gestartet) bleibt gesperrt
        Schreibjournal a = Schreibjournal.oeffneExklusiv(tmp, HEUTE, G);
        Schreibjournal b = Schreibjournal.oeffneExklusiv(tmp, HEUTE, G);
        a.beginne("VA", "offen");
        assertThrows(Schreibjournal.JournalAusfall.class, () -> b.beginne("VB", "darf nicht schreiben"));
        a.freigeben();
        Schreibjournal c = Schreibjournal.oeffneExklusiv(tmp, HEUTE, G);
        try {
            assertTrue(c.istGesperrt(), "offener Vorgang der anderen Instanz wird nach Sperrerwerb gelesen");
            assertEquals(List.of("VA"), c.sperrendeVorgaenge());
        } finally {
            c.freigeben();
        }
    }

    private record Lauf(int code, String ausgabe) {
    }

    private Lauf skript(String eingabe, String... zusatz) throws Exception {
        return skript(tmp, eingabe, zusatz);
    }

    /** Startet das Aufhebungsskript mit einer Konfiguration fuer den angegebenen Protokollordner (GUID G). */
    private Lauf skript(Path protokoll, String eingabe, String... zusatz) throws Exception {
        return skriptMitGuid(protokoll, G, eingabe, zusatz);
    }

    private Lauf skriptMitGuid(Path protokoll, String guid, String eingabe, String... zusatz) throws Exception {
        Path cfg = Files.createTempFile(tmp, "cfg", ".properties");
        Files.writeString(cfg, "pfad.protokoll=" + protokoll.toString().replace('\\', '/') + System.lineSeparator()
                + "db.guid=" + guid + System.lineSeparator());
        List<String> befehl = new java.util.ArrayList<>(List.of("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
                "-File", SKRIPT.toString(), "-Konfiguration", cfg.toString()));
        befehl.addAll(List.of(zusatz));
        ProcessBuilder pb = new ProcessBuilder(befehl).redirectErrorStream(true);
        // gleiche zentrale Wurzel wie Java; Maven reicht Variablennamen ggf. grossgeschrieben weiter (PROGRAMDATA)
        pb.environment().keySet().removeIf(k -> k.equalsIgnoreCase("ProgramData"));
        pb.environment().put("ProgramData", tmp.resolve("pd").toString());
        Process p = pb.start();
        try (OutputStream in = p.getOutputStream()) {
            in.write(eingabe.getBytes(StandardCharsets.UTF_8));
        }
        ByteArrayOutputStream aus = new ByteArrayOutputStream();
        try (InputStream s = p.getInputStream()) {
            s.transferTo(aus);
        }
        assertTrue(p.waitFor(60, TimeUnit.SECONDS), "Skript beendet");
        return new Lauf(p.exitValue(), aus.toString(StandardCharsets.UTF_8));
    }

    // ================================================================== ORD-SEC-02b.2b

    @Test
    void k2_zweiKonfigurationenGleicherGuidMitUnterschiedlichenProtokollordnern() throws Exception {
        // Instanz mit Konfiguration A (eigener Protokollordner) laeuft und hinterlaesst einen offenen Vorgang
        Path ordnerA = Files.createDirectories(tmp.resolve("A-protokoll"));
        Schreibjournal a = Schreibjournal.oeffneExklusiv(ordnerA, HEUTE, G);
        assertFalse(a.istGesperrt());
        a.beginne("VA", "offen");

        // Konfiguration B: gleiche Datenbank-GUID, anderer Protokollordner (TestKonfiguration: tmp/protokoll)
        SicherheitsKontext b1 = starteKorrektur(SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0), "BAND_ANLEGEN");
        assertTrue(b1.schreibjournal().istGesperrt());
        assertTrue(b1.schreibjournal().sperrgrund().contains("andere Ordinata-Instanz"), b1.schreibjournal().sperrgrund());
        SicherheitsKontext.zuruecksetzenNurFuerTests();

        // A beendet (Vorgang VA bleibt offen): B darf ihn nicht ueber den eigenen Ordner umgehen
        a.freigeben();
        SicherheitsKontext b2 = starteKorrektur(SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0), "BAND_ANLEGEN");
        assertTrue(b2.schreibjournal().istGesperrt());
        assertTrue(b2.schreibjournal().sperrgrund().contains("gebunden"), b2.schreibjournal().sperrgrund());
        assertThrows(Schreibjournal.JournalAusfall.class, () -> b2.schreibjournal().beginne("VB", "x"));
        SicherheitsKontext.zuruecksetzenNurFuerTests();

        // Mit Konfiguration A bleibt der offene Vorgang sichtbar und sperrend
        Schreibjournal a2 = Schreibjournal.oeffneExklusiv(ordnerA, HEUTE, G);
        try {
            assertEquals(List.of("VA"), a2.sperrendeVorgaenge());
        } finally {
            a2.freigeben();
        }
    }

    // ================================================================== ORD-SEC-02b.3a: Ordner -> genau eine GUID

    static final String G2 = "0f0e0d0c-0b0a-4908-8706-050403020100";
    static final String G3 = "a1b2c3d4-e5f6-4a0b-9c8d-7e6f5a4b3c2d";

    private Path bindungVon(String guid) {
        return Schreibjournal.zentraleWurzel.resolve(guid.toLowerCase(java.util.Locale.ROOT) + ".journalordner");
    }

    @Test
    void b3a_zweiUnterschiedlicheGuidsMitDemselbenJournalordner() throws Exception {
        Path ordner = Files.createDirectories(tmp.resolve("gemeinsam"));
        Schreibjournal a = Schreibjournal.oeffneExklusiv(ordner, HEUTE, G);
        assertFalse(a.istGesperrt(), a.sperrgrund());
        a.freigeben();
        assertEquals(G.toLowerCase(java.util.Locale.ROOT),
                Files.readString(ordner.resolve(Schreibjournal.GUID_KENNUNG)).strip());

        Schreibjournal b = Schreibjournal.oeffneExklusiv(ordner, HEUTE, G2);
        try {
            assertTrue(b.istGesperrt());
            assertTrue(b.sperrgrund().contains("zusaetzlich an eine andere Datenbank"), b.sperrgrund());   // 02b.4: Gegenbindung zuerst
            assertThrows(Schreibjournal.JournalAusfall.class, () -> b.beginne("VB", "x"));
        } finally {
            b.freigeben();
        }
        assertFalse(Files.exists(bindungVon(G2)), "abgewiesener Versuch hinterlaesst keine Bindung");

        // Altbestand: zentrale Bindung einer anderen GUID zeigt bereits auf einen Ordner ohne Kennung
        Path alt = Files.createDirectories(tmp.resolve("altbestand"));
        Files.writeString(bindungVon(G2), alt.toAbsolutePath().normalize() + "\n");
        Schreibjournal c = Schreibjournal.oeffneExklusiv(alt, HEUTE, G3);
        try {
            assertTrue(c.istGesperrt());
            assertTrue(c.sperrgrund().contains("zusaetzlich an eine andere Datenbank"), c.sperrgrund());
        } finally {
            c.freigeben();
        }
        // ORD-SEC-02b.4: abgewiesener Versuch hinterlaesst keine (falsche) Kennung; die berechtigte GUID startet
        assertFalse(Files.exists(alt.resolve(Schreibjournal.GUID_KENNUNG)), "keine Kennung nach Abweisung");
        assertFalse(Files.exists(bindungVon(G3)), "keine Bindung nach Abweisung");
        Schreibjournal berechtigt = Schreibjournal.oeffneExklusiv(alt, HEUTE, G2);
        try {
            assertFalse(berechtigt.istGesperrt(), berechtigt.sperrgrund());
            assertEquals(G2, Files.readString(alt.resolve(Schreibjournal.GUID_KENNUNG)).strip());
        } finally {
            berechtigt.freigeben();
        }
        // der berechtigte Ordner bleibt fuer G nutzbar
        Schreibjournal a2 = Schreibjournal.oeffneExklusiv(ordner, HEUTE, G);
        try {
            assertFalse(a2.istGesperrt(), a2.sperrgrund());
        } finally {
            a2.freigeben();
        }
    }

    @Test
    void b3a_gleichzeitigerErstmaligerBindungsversuchZweierGuids() throws Exception {
        for (int i = 0; i < 25; i++) {
            Path ordner = Files.createDirectories(tmp.resolve("erst" + i));
            java.util.concurrent.CyclicBarrier start = new java.util.concurrent.CyclicBarrier(2);
            Schreibjournal[] j = new Schreibjournal[2];
            String[] guids = {G, G2};
            Thread[] t = new Thread[2];
            for (int k = 0; k < 2; k++) {
                int n = k;
                t[k] = new Thread(() -> {
                    try {
                        start.await();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                    j[n] = Schreibjournal.oeffneExklusiv(ordner, HEUTE, guids[n]);
                });
                t[k].start();
            }
            for (Thread th : t) {
                th.join(30_000);
            }
            try {
                int frei = (j[0].istGesperrt() ? 0 : 1) + (j[1].istGesperrt() ? 0 : 1);
                assertEquals(1, frei, "Lauf " + i + ": genau eine Datenbank erhaelt den Ordner: "
                        + j[0].sperrgrund() + " / " + j[1].sperrgrund());
                int sieger = j[0].istGesperrt() ? 1 : 0;
                assertEquals(guids[sieger].toLowerCase(java.util.Locale.ROOT),
                        Files.readString(ordner.resolve(Schreibjournal.GUID_KENNUNG)).strip());
                Path verliererBindung = bindungVon(guids[1 - sieger]);
                assertFalse(Files.exists(verliererBindung)
                                && Files.readString(verliererBindung).strip()
                                .equalsIgnoreCase(ordner.toAbsolutePath().normalize().toString()),
                        "Verlierer ist nicht an den Ordner gebunden");
            } finally {
                j[0].freigeben();
                j[1].freigeben();
                // zentrale Bindungen zwischen den Laeufen entfernen (gepruefte Einzelpfade im Testordner)
                Files.deleteIfExists(bindungVon(G));
                Files.deleteIfExists(bindungVon(G2));
            }
        }
    }

    @Test
    void b4_skriptAbgewiesenerBindungsversuchBeiAltbestandOhneKennung() throws Exception {
        // Altbestand: zentrale Bindung von G2 zeigt auf einen Ordner ohne Kennungsdatei
        Path alt = Files.createDirectories(tmp.resolve("altbestandSkript"));
        Files.createDirectories(Schreibjournal.zentraleWurzel);
        Files.writeString(bindungVon(G2), alt.toAbsolutePath().normalize() + "\n");

        Lauf fremd = skriptMitGuid(alt, G3, "\r\n");
        assertEquals(3, fremd.code(), fremd.ausgabe());
        assertTrue(fremd.ausgabe().contains("zusaetzlich an eine andere Datenbank"), fremd.ausgabe());
        assertFalse(Files.exists(alt.resolve(Schreibjournal.GUID_KENNUNG)), "keine Kennung nach Abweisung");
        assertFalse(Files.exists(bindungVon(G3)), "keine Bindung nach Abweisung");

        // die berechtigte GUID kommt mit dem Skript und mit Java weiterhin durch
        Lauf berechtigt = skriptMitGuid(alt, G2, "\r\n");
        assertTrue(berechtigt.code() != 3, berechtigt.ausgabe());
        assertEquals(G2, Files.readString(alt.resolve(Schreibjournal.GUID_KENNUNG)).strip(), berechtigt.ausgabe());
        Schreibjournal j = Schreibjournal.oeffneExklusiv(alt, HEUTE, G2);
        try {
            assertFalse(j.istGesperrt(), j.sperrgrund());
        } finally {
            j.freigeben();
        }
    }

    @Test
    void b3a_entsperrversuchMitFremderGuid() throws Exception {
        // Java bindet den Ordner an G; das Skript mit G2 wird abgewiesen und aendert nichts
        Path ordner = Files.createDirectories(tmp.resolve("javaGebunden"));
        Schreibjournal a = Schreibjournal.oeffneExklusiv(ordner, HEUTE, G);
        a.beginne("VA", "offen");
        a.freigeben();
        Map<Path, String> vorher = new LinkedHashMap<>();
        try (var s = Files.list(ordner)) {
            for (Path p : s.toList()) {
                vorher.put(p, Files.readString(p));
            }
        }
        Lauf l = skriptMitGuid(ordner, G2, "VA\r\nAUFHEBEN\r\n");
        assertEquals(3, l.code(), l.ausgabe());
        assertTrue(l.ausgabe().contains("zusaetzlich an eine andere Datenbank"), l.ausgabe());   // 02b.4: Gegenbindung zuerst
        assertFalse(Files.exists(bindungVon(G2)), "keine Bindung fuer die fremde GUID angelegt");
        try (var s = Files.list(ordner)) {
            assertEquals(vorher.keySet(), new java.util.LinkedHashSet<>(s.sorted().toList().stream()
                    .filter(vorher::containsKey).toList()));
        }
        for (var e : vorher.entrySet()) {
            assertEquals(e.getValue(), Files.readString(e.getKey()), "unveraendert: " + e.getKey());
        }

        // Gegenrichtung: das Skript bindet einen neuen Ordner an G2; Java mit G3 wird abgewiesen
        Path skriptOrdner = Files.createDirectories(tmp.resolve("skriptGebunden"));
        Lauf l2 = skriptMitGuid(skriptOrdner, G2, "\r\n");
        assertEquals(G2, Files.readString(skriptOrdner.resolve(Schreibjournal.GUID_KENNUNG)).strip(), l2.ausgabe());
        Schreibjournal b = Schreibjournal.oeffneExklusiv(skriptOrdner, HEUTE, G3);
        try {
            assertTrue(b.istGesperrt());
            assertTrue(b.sperrgrund().contains("zusaetzlich an eine andere Datenbank"), b.sperrgrund());   // 02b.4: Gegenbindung zuerst
        } finally {
            b.freigeben();
        }
    }

    @Test
    void w2_abschlusszeileMitEndeOhneZeilenumbruchWirdNieNachtraeglichGueltig() throws Exception {
        // (a) Versiegelung beim exklusiven Oeffnen
        new Schreibjournal(tmp, HEUTE).beginne("V1", "Band anlegen");
        String abgebrochen = "2026-12-07T11:00:00.000+01:00 | COMMIT | V1 | gespeichert | ENDE";   // ohne Zeilenumbruch
        haenge(datei("2026-12-07"), abgebrochen);
        Schreibjournal j = Schreibjournal.oeffneExklusiv(tmp, HEUTE, G);
        j.freigeben();
        assertTrue(Files.readString(datei("2026-12-07")).contains(abgebrochen + Schreibjournal.ABBRUCH));
        haenge(datei("2026-12-07"), System.lineSeparator());     // spaeter angehaengter Zeilenumbruch
        List<String> offen = new Schreibjournal(tmp, MORGEN).sperrendeVorgaenge();
        assertTrue(offen.contains("V1") && offen.contains("UNLESBAR:schreibjournal-2026-12-07.log:2"), offen.toString());

        // (b) Versiegelung durch den Schreiber vor dem naechsten Eintrag
        haenge(datei("2026-12-08"), zeile("2026-12-08T09:00+01:00", "BEGINN", "V2", "x")
                + "2026-12-08T09:01:00.000+01:00 | ROLLBACK | V2 | verworfen | ENDE");
        new Schreibjournal(tmp, MORGEN).sperre(Schreibjournal.UNKLAR, "V3", "Test");
        haenge(datei("2026-12-08"), System.lineSeparator());
        assertTrue(new Schreibjournal(tmp, MORGEN).sperrendeVorgaenge().contains("V2"));

        // (c) Versiegelung durch das Aufhebungsskript vor dem Anhaengen (heutige Datei)
        Path heute = datei(java.time.LocalDate.now().toString());
        haenge(heute, zeile(OffsetDateTime.now().toString(), "BEGINN", "V4", "y")
                + OffsetDateTime.now() + " | COMMIT | V4 | gespeichert | ENDE");
        Lauf lauf = skript("V1\r\ngeprueft\r\n\r\n\r\n\r\n\r\n\r\n\r\n");   // V1 aufheben -> Skript haengt an
        assertEquals(0, lauf.code(), lauf.ausgabe());
        haenge(heute, System.lineSeparator());
        assertTrue(new Schreibjournal(tmp, HEUTE).sperrendeVorgaenge().contains("V4"));
    }

    @Test
    void w3_strengeZeitstempelpruefungIdentischInJavaUndPowerShell() throws Exception {
        assertTrue(Files.readString(SKRIPT).contains("'" + Schreibjournal.ZEITPUNKT_MUSTER.replace("\\\\", "\\") + "'"),
                "gleiches Muster im Skript");
        List<String> ungueltig = List.of("2026-02-29T10:00+01:00", "2026-02-30T10:00+01:00", "2026-04-31T10:00+01:00",
                "1900-02-29T10:00Z", "2026-13-01T10:00+01:00", "2026-00-10T10:00+01:00", "2026-12-00T10:00+01:00",
                "2026-12-07T24:00+01:00", "2026-12-07T10:60+01:00", "2026-12-07T10:00:60+01:00",
                "2026-12-07T10:00+18:01", "2026-12-07T10:00+01:60", "2026-12-07t10:00+01:00", "2026-12-07T10:00z",
                "2026-12-07T10:00:00.1234567890+01:00", "2026-12-07T10:00+0100", "2026-12-07 10:00+01:00");
        List<String> gueltig = List.of("2024-02-29T10:00+01:00", "2000-02-29T10:00Z", "2026-12-07T23:59:59.123456789Z",
                "2026-12-07T10:00+18:00", "2026-12-07T10:00-18:00", "2026-12-07T10:00:00-00:00");
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String z : ungueltig) {
            assertNotNull(Schreibjournal.formatFehler(z + " | BEGINN | U" + n + " | x | ENDE"), z);
            sb.append(z).append(" | BEGINN | U").append(n++).append(" | x | ENDE\r\n");
        }
        for (String z : gueltig) {
            assertEquals(null, Schreibjournal.formatFehler(z + " | BEGINN | G" + n + " | x | ENDE"), z);
            sb.append(z).append(" | BEGINN | G").append(n++).append(" | x | ENDE\r\n");
        }
        haenge(datei("2026-12-01"), sb.toString());
        Set<String> java = new TreeSet<>(new Schreibjournal(tmp, HEUTE).sperrendeVorgaenge());
        assertEquals(ungueltig.size() + gueltig.size(), java.size());
        Lauf anzeige = skript("", "-NurAnzeigen");
        assertEquals(0, anzeige.code(), anzeige.ausgabe());
        assertEquals(java, angezeigteVorgaenge(anzeige.ausgabe()), "identische Bewertung in Java und PowerShell");
    }

    @Test
    void w3_entsperrversuchBeiAktiverSchreibinstanzAuchUeberAndereKonfiguration() throws Exception {
        haenge(datei("2026-12-07"), zeile("2026-12-07T08:00+01:00", "BEGINN", "V1", "offen"));
        Path andererOrdner = Files.createDirectories(tmp.resolve("B-protokoll"));
        Files.writeString(andererOrdner.resolve(Schreibjournal.PRAEFIX + "2026-12-07.log"), "");
        long vorherA = Files.size(datei("2026-12-07"));

        Schreibjournal laufend = Schreibjournal.oeffneExklusiv(tmp, HEUTE, G);
        try {
            Lauf gleich = skript(tmp, "V1\r\ngeprueft\r\n");
            assertEquals(2, gleich.code(), gleich.ausgabe());
            Lauf anders = skript(andererOrdner, "V1\r\ngeprueft\r\n");
            assertEquals(2, anders.code(), "Sperre gilt je GUID, nicht je Protokollordner: " + anders.ausgabe());
        } finally {
            laufend.freigeben();
        }
        // ohne laufende Instanz: abweichender Ordner wird an der Journalbindung abgewiesen
        Lauf gebunden = skript(andererOrdner, "V1\r\ngeprueft\r\n");
        assertEquals(3, gebunden.code(), gebunden.ausgabe());
        assertEquals(vorherA, Files.size(datei("2026-12-07")), "nichts geschrieben");
        assertEquals(0, Files.size(andererOrdner.resolve(Schreibjournal.PRAEFIX + "2026-12-07.log")));
        assertEquals(List.of("V1"), new Schreibjournal(tmp, HEUTE).sperrendeVorgaenge());
    }

    private static Set<String> angezeigteVorgaenge(String ausgabe) {
        Set<String> ids = new TreeSet<>();
        Matcher m = Pattern.compile("(?m)^- (\\S+): ").matcher(ausgabe);
        while (m.find()) {
            ids.add(m.group(1));
        }
        return ids;
    }

    @Test
    void w3_skriptWertetWieJavaAusUndBeachtetDieInstanzsperre() throws Exception {
        haenge(datei("2026-12-06"), zeile("2026-12-06T10:00+01:00", "BEGINN", "V1", "offen")
                + zeile("2026-12-06T10:01+01:00", "BEGINN", "V2", "abgeschlossen")
                + zeile("2026-12-06T10:02+01:00", "COMMIT", "V2", "ok")
                + "2026-12-06T10:03+01:00 | ROLLBACK | V1 | alt\r\n"            // altes Format: unlesbar, schliesst nicht
                + zeile("2026-12-06T10:04+01:00", "BEGINN", "V3", "x")
                + zeile("2026-12-06T10:05+01:00", "UNKLAR", "V3", "Commit-Fehler")
                + zeile("2026-12-06T10:06+01:00", "COMMIT", "V3", "zu spaet"));   // UNKLAR bleibt sperrend
        haenge(datei("2026-12-07"), zeile("2026-12-07T08:00+01:00", "BEGINN", "V4", "y")
                + "2026-12-07T08:01+01:00 | COMMIT | V4 | gespeichert | ENDE");   // ohne Zeilenabschluss
        Set<String> java = new TreeSet<>(new Schreibjournal(tmp, HEUTE).sperrendeVorgaenge());
        assertEquals(Set.of("V1", "V3", "V4", "UNLESBAR:schreibjournal-2026-12-06.log:4",
                "UNLESBAR:schreibjournal-2026-12-07.log:2"), java);

        Lauf anzeige = skript("", "-NurAnzeigen");
        assertEquals(0, anzeige.code(), anzeige.ausgabe());
        assertEquals(java, angezeigteVorgaenge(anzeige.ausgabe()), "gleiche Formatpruefung wie Java");

        // Bei schreibender Instanz bricht das Skript ohne Aenderung ab (Sperre ueber Prozessgrenzen)
        Schreibjournal laufend = Schreibjournal.oeffneExklusiv(tmp, HEUTE, G);   // versiegelt die Teilzeile (W2)
        long vorher = Files.size(datei("2026-12-07"));
        try {
            Lauf gesperrt = skript("V1\r\nGeprueft\r\n");
            assertEquals(2, gesperrt.code(), gesperrt.ausgabe());
            assertEquals(vorher, Files.size(datei("2026-12-07")), "nichts geschrieben");
        } finally {
            laufend.freigeben();
        }
    }

    @Test
    void w3_skriptHebtNurEinzelnBestaetigteVorgaengeAufUndSperrtWaehrendDesLaufs() throws Exception {
        haenge(datei("2026-12-07"), zeile("2026-12-07T08:00+01:00", "BEGINN", "V1", "a")
                + zeile("2026-12-07T08:01+01:00", "BEGINN", "V2", "b"));
        // V1 mit Kennung und Begruendung bestaetigt; V2 mit falscher Kennung -> uebersprungen
        Lauf lauf = skript("V1\r\nWert in DB geprueft\r\nV1\r\n");
        assertEquals(0, lauf.code(), lauf.ausgabe());
        Schreibjournal danach = new Schreibjournal(tmp, HEUTE);
        assertEquals(List.of("V2"), danach.sperrendeVorgaenge(), lauf.ausgabe());
        String inhalt = Files.readString(datei(java.time.LocalDate.now().toString()));
        assertTrue(inhalt.contains("| AUFGEHOBEN | V1 | Wert in DB geprueft (durch "), inhalt);
        assertFalse(inhalt.contains("| AUFGEHOBEN | V2 |"));
        // Nach dem Skriptlauf ist die Sperre wieder frei
        Schreibjournal j = Schreibjournal.oeffneExklusiv(tmp, HEUTE, G);
        try {
            assertTrue(j.haeltInstanzsperre());
        } finally {
            j.freigeben();
        }
    }

    // ================================================================== K1/W1: uebergeordneter Vorgang

    private SchreibSperre regel(Schreibjournal j) {
        return new SchreibSperre(Betriebsmodus.REGELBETRIEB, null, Set.of(Schreibeinstieg.BAND_LOESCHEN,
                Schreibeinstieg.GEBIET_LOESCHEN), null, HEUTE, j, null);
    }

    @Test
    void k1_gesamtvorgangOhneAbschlussSperrtImLaufUndNachNeustart() throws Exception {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        SchreibFake f = new SchreibFake();
        String id;
        try (Schreibvorgang.Gesamtvorgang g = Schreibvorgang.Gesamtvorgang.eroeffne(regel(j), j, null,
                Schreibeinstieg.BAND_LOESCHEN, "Band 7")) {
            id = g.id();
            assertFalse(j.istGesperrt(), "eigener aktiver Vorgang sperrt seine Teilschritte nicht");
            g.schritt("1/2 Datenbank");
            Schreibvorgang.ausfuehren(new Schreibvorgang.Umgebung(regel(j), j, null, f::verbindung, TestKonfiguration.GUID), Schreibeinstieg.BAND_LOESCHEN, "Teil", SchreibRestkorrekturTest::aendere);
            g.schritt("2/2 Ordner entfernen");
            // Abbruch vor der Fertigstellung (z. B. Programmfehler) -> close() ohne Abschluss
        }
        assertTrue(j.istGesperrt());
        assertEquals(List.of(id), new Schreibjournal(tmp, MORGEN).sperrendeVorgaenge(), "persistenter BEGINN offen");
        String inhalt = Files.readString(j.aktuelleDatei());
        assertTrue(inhalt.contains("Teil von " + id), "Teilvorgang verweist auf den uebergeordneten Vorgang");
    }

    @Test
    void k1_fertigUndBestaetigteRuecknahmeSchliessen_InkonsistenzSperrt() throws Exception {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        try (var g = Schreibvorgang.Gesamtvorgang.eroeffne(regel(j), j, null, Schreibeinstieg.GEBIET_LOESCHEN, "G1")) {
            g.schritt("Ordner entfernen");
            g.fertig("entfernt");
        }
        try (var g = Schreibvorgang.Gesamtvorgang.eroeffne(regel(j), j, null, Schreibeinstieg.BAND_LOESCHEN, "B1")) {
            SchreibFehler ohneAenderung = new SchreibFehler(SchreibFehler.Art.NICHT_GESPEICHERT, "Rollback", null);
            assertTrue(g.nachFehlerOhneAenderung(ohneAenderung, false));
        }
        assertFalse(new Schreibjournal(tmp, MORGEN).istGesperrt());

        String id;
        try (var g = Schreibvorgang.Gesamtvorgang.eroeffne(regel(j), j, null, Schreibeinstieg.BAND_LOESCHEN, "B2")) {
            id = g.id();
            SchreibFehler unklar = new SchreibFehler(SchreibFehler.Art.AUSGANG_UNKLAR, "Commit", null);
            assertFalse(g.nachFehlerOhneAenderung(unklar, false), "unklarer Ausgang wird nicht als Ruecknahme gewertet");
            g.inkonsistent("DB geloescht, Ordner nicht entfernt");
        }
        assertTrue(new Schreibjournal(tmp, MORGEN).sperrendeVorgaenge().contains(id));
    }

    @Test
    void k1_journalausfallVorDemSchrittVerhindertDieAenderung() throws Exception {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        AtomicBoolean geoeffnet = new AtomicBoolean();
        String id;
        Path datei = j.aktuelleDatei();
        try (var g = Schreibvorgang.Gesamtvorgang.eroeffne(regel(j), j, null, Schreibeinstieg.GEBIET_LOESCHEN, "G2")) {
            id = g.id();
            Files.setAttribute(datei, "dos:readonly", true);
            assertThrows(SchreibFehler.class, () -> g.schritt("Ordner entfernen"));
            geoeffnet.set(false); // der Schritt wurde nicht ausgefuehrt
        } finally {
            Files.setAttribute(datei, "dos:readonly", false);
        }
        assertFalse(geoeffnet.get());
        assertEquals(List.of(id), new Schreibjournal(tmp, MORGEN).sperrendeVorgaenge());
    }

    private SchreibFake schreibFake;

    private SicherheitsKontext starteKorrektur(SchreibFake fake, String einstiege) throws Exception {
        schreibFake = fake;
        FakeJdbc lesen = FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
        Path dateiCfg = new TestKonfiguration(tmp).setze("ordinata.modus", "KORREKTUR")
                .setze("db.login.schreiben", SchreibbetriebTest.SCHREIBER)
                .setze("zugangsdaten.ziel.schreiben", SchreibbetriebTest.ZIEL_SCHREIBEN)
                .setze("freigabe.einstiege", einstiege)
                .setze("freigabe.bis", "2026-12-31").schreibeDatei();
        ZugangsdatenQuelle quelle = ziel -> ziel.equals(SchreibbetriebTest.ZIEL_SCHREIBEN)
                ? new Zugangsdaten(SchreibbetriebTest.SCHREIBER, "geheim-Schreiben".toCharArray())
                : new Zugangsdaten(TestKonfiguration.LOGIN, "geheim-Lesen".toCharArray());
        return SicherheitsStart.starte(dateiCfg, quelle, (url, p) -> url.contains("-Schreiben")
                ? schreibFake.verbindung() : lesen.verbindung(), HEUTE);
    }

    @Test
    void k1_bandanlageMitOrdnerfehlerWirdEngBegrenztUnterAnlagefreigabeZurueckgenommen() throws Exception {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.zeilen.put("INSERT INTO Quelle", List.of(Map.of("QuelleID", 42)));
        f.zeilen.put("SELECT * FROM dbo.Quelle ", List.of(Map.of("QuelleID", 42)));
        SicherheitsKontext k = starteKorrektur(f, "BAND_ANLEGEN");     // keine Loeschfreigabe
        assertTrue(k.schreibjournal().haeltInstanzsperre(), "K2: schreibender Start setzt die Instanzsperre");
        QuelleRepository repo = new QuelleRepository();
        try (var g = Schreibvorgang.Gesamtvorgang.eroeffne(Schreibeinstieg.BAND_ANLEGEN, "Band T 1900")) {
            g.schritt("1/2 Datenbank");
            int id = repo.insertBand("T", 1900);
            g.merkeAngelegt(id);
            g.schritt("2/2 Ordner anlegen (scheitert)");
            assertThrows(IllegalStateException.class, () -> repo.nimmBandAnlageZurueck(g, 41), "nur der eigene Datensatz");
            repo.nimmBandAnlageZurueck(g, id);
            g.zurueckgenommen("QuelleID 42 wieder geloescht");
        }
        assertTrue(f.sqlTexte.stream().anyMatch(s -> s.strip().startsWith("DELETE FROM dbo.Quelle")), "Ausgleich ausgefuehrt");
        assertFalse(k.schreibjournal().istGesperrt());
        assertFalse(new Schreibjournal(k.konfiguration().protokollWurzel(), MORGEN).istGesperrt());
        assertThrows(SicherheitsAusnahme.class, () -> repo.deleteBand(42), "allgemeines Loeschen bleibt gesperrt");
    }

    @Test
    void k1_journalausfallNachBestaetigtemCommitHaeltDenBandvorgangOffen() throws Exception {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.zeilen.put("INSERT INTO Quelle", List.of(Map.of("QuelleID", 43)));
        SicherheitsKontext k = starteKorrektur(f, "BAND_ANLEGEN");
        Path datei = k.schreibjournal().aktuelleDatei();
        f.beimCommit = () -> {
            try {
                Files.setAttribute(datei, "dos:readonly", true);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        String id;
        try {
            try (var g = Schreibvorgang.Gesamtvorgang.eroeffne(Schreibeinstieg.BAND_ANLEGEN, "Band T 1901")) {
                id = g.id();
                g.schritt("1/2 Datenbank");
                SchreibFehler sf = assertThrows(SchreibFehler.class, () -> new QuelleRepository().insertBand("T", 1901));
                assertTrue(sf.istGespeichert());
                assertFalse(g.nachFehlerOhneAenderung(sf, false), "gespeichert: keine Ruecknahme behaupten");
                // die Oberflaeche fuehrt die Ordneranlage nicht aus; der Vorgang bleibt offen
            }
        } finally {
            Files.setAttribute(datei, "dos:readonly", false);
        }
        List<String> offen = new Schreibjournal(k.konfiguration().protokollWurzel(), MORGEN).sperrendeVorgaenge();
        assertTrue(offen.contains(id), "uebergeordneter Bandvorgang offen: " + offen);
        assertEquals(2, offen.size(), "Band- und Teilvorgang sperren: " + offen);
    }

    // ================================================================== K3/W5: Mapping

    private static Map<String, Object> mz(String datei, int index) {
        return mz(10 + index, datei, index);
    }

    private static Map<String, Object> mz(int mappingId, String datei, int index) {
        Map<String, Object> z = new LinkedHashMap<>();
        z.put("MappingID", mappingId);
        z.put("Dateiname", datei);
        z.put("BildIndex", index);
        return z;
    }

    // ---------------------------------------------------------------- ORD-SEC-02b.2c: Zuordnung ueber MappingID

    /** Fake mit frei gewaehltem Bestand; Gesamtzaehlung = Bestand - Loeschungen, kein Index ausserhalb. */
    private SchreibFake zuordnungsFake(List<Map<String, Object>> bestand) {
        AtomicInteger loeschungen = new AtomicInteger();
        Set<Object> geloescht = new java.util.HashSet<>();
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.zeilen.put("SELECT COUNT(*) FROM dbo.Quelle", List.of(Map.of("n", 1)));
        f.zeilen.put("SELECT * FROM dbo.SeitenMapping ", List.of(Map.of("MappingID", 1)));
        f.zeilen.put("SELECT COUNT(*) FROM dbo.SeitenMapping WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ? AND (",
                List.of(Map.of("n", 0)));
        f.antwortFunktion = sql -> {
            if (sql.startsWith("SELECT MappingID, Dateiname, BildIndex FROM dbo.SeitenMapping")) {
                return bestand.stream().filter(z -> !geloescht.contains(z.get("MappingID"))).toList();
            }
            if (sql.startsWith("SELECT COUNT(*) FROM dbo.SeitenMapping WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ?")
                    && !sql.contains("BildIndex")) {
                return List.of(Map.of("n", bestand.size() - loeschungen.get()));
            }
            return null;
        };
        f.aenderungen = sql -> {
            if (sql.strip().startsWith("DELETE FROM dbo.SeitenMapping")) {
                loeschungen.incrementAndGet();
                String letzte = f.ausfuehrungen.get(f.ausfuehrungen.size() - 1);   // "... [MappingID, BandID]"
                geloescht.add(Integer.valueOf(letzte.substring(letzte.indexOf('[') + 1, letzte.indexOf(','))));
                return 1;
            }
            return sql.contains("BildIndex = BildIndex + ?") ? bestand.size() - loeschungen.get() : 1;
        };
        return f;
    }

    private static List<String> aenderungen(SchreibFake f, String praefix, int parameter) {
        return f.ausfuehrungen.stream().filter(a -> a.startsWith(praefix))
                .filter(a -> a.split(",").length == parameter).toList();
    }

    @Test
    void k3_schluesselNurInJava_GrossKleinLeerzeichenAkzente() {
        java.util.Locale vorher = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"));   // kein tuerkisches i
            assertEquals("bild_i.jpg", SeitenMappingRepository.schluessel("  BILD_I.JPG \t"));
        } finally {
            java.util.Locale.setDefault(vorher);
        }
        assertEquals(SeitenMappingRepository.schluessel("Café.jpg"), SeitenMappingRepository.schluessel("Café.JPG"),
                "NFC und NFD derselben Datei");
        assertFalse(SeitenMappingRepository.schluessel("Cafe.jpg").equals(SeitenMappingRepository.schluessel("Café.jpg")),
                "Akzent unterscheidet Dateien");
        assertFalse(SeitenMappingRepository.schluessel("bild 1.jpg").equals(SeitenMappingRepository.schluessel("bild1.jpg")),
                "innere Leerzeichen bleiben");
    }

    /** ORD-SEC-02c.6i: gemeinsame Identitaetspruefung der Lese- und Schreibpfade des TXT-OCR-Ablaufs. */
    @Test
    void identischeZeilenFolgenDerEinzigenNormalisierungsregel() {
        List<String[]> zeilen = List.of(new String[]{"1", "a.jpg"}, new String[]{"2", "B.JPG"},
                new String[]{"3", "é.jpg"}, new String[]{"4", " c.jpg\t"}, new String[]{"5", "strasse.jpg"},
                new String[]{"6", null}, new String[]{"7", "x.jpg"}, new String[]{"8", " X.JPG"});
        java.util.function.Function<String, List<String>> ids = d -> SeitenMappingRepository.identischeZeilen(zeilen, d)
                .stream().map(z -> z[0]).toList();
        assertEquals(List.of("1"), ids.apply("a.jpg"), "identisch");
        assertEquals(List.of("2"), ids.apply("b.jpg"), "Gross-/Kleinschreibung");
        assertEquals(List.of("3"), ids.apply("é.jpg"), "Unicode NFC/NFD");
        assertEquals(List.of("4"), ids.apply("c.jpg "), "Rand-Leerraum");
        assertEquals(List.of(), ids.apply("straße.jpg"), "kollationsgleich, aber andere Datei");
        assertEquals(List.of(), ids.apply("fehlt.jpg"), "fehlende Zuordnung");
        assertEquals(List.of("7", "8"), ids.apply("x.jpg"), "mehrdeutige Zuordnung");
        assertEquals(List.of(), ids.apply(" "), "leerer Name stimmt nie ueberein");
        assertEquals(List.of(), ids.apply(null));
    }

    @Test
    void k3_bestaetigteGeloeschteUndNeuindizierteZeilenSindIdentisch() throws Exception {
        SchreibFake f = zuordnungsFake(List.of(mz(11, "Bild_A.JPG", 5), mz(12, "  bild_b.jpg ", 6),
                mz(13, "Café.jpg", 7), mz(14, "Cafe.jpg", 8)));
        starteKorrektur(f, "MAPPING_EINTRAG_LOESCHEN,BILDINDEX_NEUAUFBAU");
        SeitenMappingRepository.Bereinigung erg = new SeitenMappingRepository().bereinigeMapping(7,
                List.of("Cafe.jpg"), List.of("bild_a.jpg", "BILD_B.JPG", "Café.jpg"), true);
        assertEquals(new SeitenMappingRepository.Bereinigung(1, 3), erg);
        assertEquals(List.of("DELETE FROM dbo.SeitenMapping [14, 7]"), aenderungen(f, "DELETE", 2),
                "genau der bestaetigte Datensatz (MappingID 14), nicht 'Café.jpg'");
        // ORD-DATA-01d.2: Positionierung setzt BildIndex und LogischeSeite gemeinsam (je MappingID)
        assertEquals(List.of("UPDATE dbo.SeitenMapping [1, 1, 11, 7]", "UPDATE dbo.SeitenMapping [2, 2, 12, 7]",
                "UPDATE dbo.SeitenMapping [3, 3, 13, 7]"), aenderungen(f, "UPDATE", 4), "Positionierung je MappingID");
        assertTrue(f.sqlTexte.stream().noneMatch(s -> s.contains("LOWER(") || s.contains("LTRIM(")),
                "keine Dateinamen-Normalisierung in SQL: " + f.sqlTexte);
        assertEquals(1, f.ereignisse.stream().filter("commit"::equals).count());
    }

    @Test
    void k3_bestaetigungMussDemExaktenDatenbankwertEntsprechen() throws Exception {
        SchreibFake f = zuordnungsFake(List.of(mz(11, "a.jpg", 1), mz(14, "Cafe.jpg", 2)));
        starteKorrektur(f, "MAPPING_EINTRAG_LOESCHEN,BILDINDEX_NEUAUFBAU");
        SeitenMappingRepository m = new SeitenMappingRepository();
        for (List<String> falsch : List.of(List.of("cafe.jpg"), List.of(" Cafe.jpg"), List.of("Café.jpg"),
                List.of("Cafe.jpg", "Cafe.jpg"))) {
            assertEquals(SchreibFehler.Art.ZEILENZAHL, assertThrows(SchreibFehler.class,
                    () -> m.bereinigeMapping(7, falsch, List.of("a.jpg"), true)).art(), falsch.toString());
        }
        assertTrue(f.ausfuehrungen.isEmpty(), "nichts geaendert: " + f.ausfuehrungen);
    }

    @Test
    void k3_mehrdeutigeZuordnungenWerdenVorJederAenderungAbgewiesen() throws Exception {
        List<List<Map<String, Object>>> faelle = List.of(
                List.of(mz(21, "A.jpg", 1), mz(22, " a.JPG", 2)),                    // Gross/Klein + Leerzeichen
                List.of(mz(23, "Café.jpg", 1), mz(24, "Café.jpg", 2)));    // NFC/NFD
        for (List<Map<String, Object>> bestand : faelle) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = zuordnungsFake(bestand);
            starteKorrektur(f, "MAPPING_EINTRAG_LOESCHEN,BILDINDEX_NEUAUFBAU,MAPPING_SYNCHRONISIEREN");
            SeitenMappingRepository m = new SeitenMappingRepository();
            List<String> dateien = List.of(bestand.get(0).get("Dateiname").toString().strip());
            SchreibFehler a = assertThrows(SchreibFehler.class, () -> m.bereinigeMapping(7, List.of(), dateien, true));
            SchreibFehler b = assertThrows(SchreibFehler.class, () -> m.synchronisiereBildIndexNachDateinamen(7, dateien));
            SchreibFehler c = assertThrows(SchreibFehler.class, () -> m.synchronisiereMappingMitDateiliste(7, dateien));
            for (SchreibFehler sf : List.of(a, b, c)) {
                assertEquals(SchreibFehler.Art.ZEILENZAHL, sf.art());
                assertTrue(sf.getMessage().toLowerCase(java.util.Locale.ROOT).contains("mehrdeutig"), sf.getMessage());
            }
            assertTrue(f.ausfuehrungen.isEmpty(), "keine Aenderung: " + f.ausfuehrungen);
        }
        // mehrdeutige Dateiliste (gleiche Datei in zwei Schreibweisen)
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        SchreibFake f = zuordnungsFake(List.of(mz(31, "x.jpg", 1)));
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        assertEquals(SchreibFehler.Art.ZEILENZAHL, assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                .synchronisiereBildIndexNachDateinamen(7, List.of("x.jpg", " X.JPG"))).art());
        assertTrue(f.ausfuehrungen.isEmpty());
    }

    /** Fake fuer Mapping-Tests: erster Bestand a,b,c; nach einer Loeschung a,c. */
    private SchreibFake mappingFake(AtomicInteger loeschungen) {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.zeilen.put("SELECT COUNT(*) FROM dbo.Quelle", List.of(Map.of("n", 1)));
        f.zeilen.put("SELECT * FROM dbo.SeitenMapping ", List.of(Map.of("MappingID", 2)));
        f.zeilen.put("SELECT COUNT(*) FROM dbo.SeitenMapping WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ? AND (",
                List.of(Map.of("n", 0)));
        f.antwortFunktion = sql -> {
            if (sql.startsWith("SELECT MappingID, Dateiname, BildIndex FROM dbo.SeitenMapping")) {
                return loeschungen.get() == 0 ? List.of(mz("a.jpg", 1), mz("b.jpg", 2), mz("c.jpg", 3))
                        : List.of(mz("a.jpg", 1), mz("c.jpg", 3));
            }
            if (sql.startsWith("SELECT COUNT(*) FROM dbo.SeitenMapping WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ?")
                    && !sql.contains("BildIndex")) {
                return List.of(Map.of("n", 3 - loeschungen.get()));
            }
            return null;
        };
        return f;
    }

    @Test
    void k3_bereinigungUndNeuindizierungInEinerTransaktionMitTatsaechlichenZahlen() throws Exception {
        AtomicInteger loeschungen = new AtomicInteger();
        SchreibFake f = mappingFake(loeschungen);
        f.aenderungen = sql -> {
            if (sql.startsWith("DELETE FROM dbo.SeitenMapping")) {
                loeschungen.incrementAndGet();
                return 1;
            }
            return sql.contains("BildIndex = BildIndex + ?") ? 2 : 1;
        };
        SicherheitsKontext k = starteKorrektur(f, "MAPPING_EINTRAG_LOESCHEN,BILDINDEX_NEUAUFBAU");
        SeitenMappingRepository.Bereinigung erg = new SeitenMappingRepository().bereinigeMapping(7, List.of("b.jpg"),
                List.of("c.jpg", "a.jpg"), true);
        assertEquals(1, erg.geloescht());
        assertEquals(2, erg.neuIndiziert());
        assertEquals(1, f.ereignisse.stream().filter("commit"::equals).count(), "genau eine Transaktion");
        assertFalse(k.schreibjournal().istGesperrt());
    }

    @Test
    void k3_fehlerNachAusgefuehrterLoeschungNimmtAllesZurueck() throws Exception {
        AtomicInteger loeschungen = new AtomicInteger();
        AtomicInteger positionen = new AtomicInteger();
        SchreibFake f = mappingFake(loeschungen);
        f.aenderungen = sql -> {
            if (sql.startsWith("DELETE FROM dbo.SeitenMapping")) {
                loeschungen.incrementAndGet();
                return 1;
            }
            if (sql.contains("BildIndex = BildIndex + ?")) {
                return 2;
            }
            return positionen.incrementAndGet() == 2 ? SchreibFake.SQL_FEHLER : 1;   // zweite Positionierung scheitert
        };
        starteKorrektur(f, "MAPPING_EINTRAG_LOESCHEN,BILDINDEX_NEUAUFBAU");
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                .bereinigeMapping(7, List.of("b.jpg"), List.of("c.jpg", "a.jpg"), true));
        assertEquals(SchreibFehler.Art.NICHT_GESPEICHERT, sf.art());
        int loeschIndex = f.ereignisse.indexOf("update");
        assertTrue(loeschIndex >= 0 && f.ereignisse.contains("rollback") && !f.ereignisse.contains("commit"),
                f.ereignisse.toString());
    }

    @Test
    void k3_freigabenWerdenVorabGeprueft_keineTeilausfuehrung() throws Exception {
        SchreibFake f = mappingFake(new AtomicInteger());
        SicherheitsKontext k = starteKorrektur(f, "MAPPING_EINTRAG_LOESCHEN");   // BILDINDEX_NEUAUFBAU fehlt
        int sqlVorher = f.sqlTexte.size();
        assertThrows(SicherheitsAusnahme.class, () -> new SeitenMappingRepository()
                .bereinigeMapping(7, List.of("b.jpg"), List.of("c.jpg", "a.jpg"), true));
        assertEquals(sqlVorher, f.sqlTexte.size(), "keine Anweisung gesendet");
        assertFalse(Files.exists(k.schreibjournal().aktuelleDatei()), "kein BEGINN geschrieben");
    }

    @Test
    void k3_bestaetigteListeMussDemBestandEntsprechen() throws Exception {
        SchreibFake f = mappingFake(new AtomicInteger());
        starteKorrektur(f, "MAPPING_EINTRAG_LOESCHEN,BILDINDEX_NEUAUFBAU");
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                .bereinigeMapping(7, List.of(), List.of("c.jpg", "a.jpg"), true));
        assertEquals(SchreibFehler.Art.ZEILENZAHL, sf.art());
        assertFalse(f.ereignisse.contains("update"), "nichts geloescht");
    }

    @Test
    void w5_fehlendeBilddateiVerschiebtKeineIndizes() throws Exception {
        SchreibFake f = mappingFake(new AtomicInteger());
        starteKorrektur(f, "MAPPING_SYNCHRONISIEREN,BILDINDEX_NEUAUFBAU");
        SeitenMappingRepository m = new SeitenMappingRepository();
        // b.jpg ist nicht mehr im Ordner: Synchronisierung und Neuaufbau lehnen ab, bevor etwas verschoben wird
        assertEquals(SchreibFehler.Art.ZEILENZAHL, assertThrows(SchreibFehler.class,
                () -> m.synchronisiereMappingMitDateiliste(7, List.of("a.jpg", "c.jpg", "d.jpg"))).art());
        assertEquals(SchreibFehler.Art.ZEILENZAHL, assertThrows(SchreibFehler.class,
                () -> m.synchronisiereBildIndexNachDateinamen(7, List.of("a.jpg", "c.jpg"))).art());
        assertFalse(f.ereignisse.contains("update"), "keine Verschiebung: " + f.ereignisse);
    }

    @Test
    void w5_abweichendeZeilenzahlDerVerschiebungFuehrtZumRollback() throws Exception {
        SchreibFake f = mappingFake(new AtomicInteger());
        f.aenderungen = sql -> sql.contains("BildIndex = BildIndex + ?") ? 2 : 1;   // 3 Zeilen im Bestand
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        assertEquals(SchreibFehler.Art.ZEILENZAHL, assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                .synchronisiereBildIndexNachDateinamen(7, List.of("a.jpg", "b.jpg", "c.jpg"))).art());
        assertTrue(f.ereignisse.contains("rollback") && !f.ereignisse.contains("commit"));
    }

    @Test
    void w5_resultierendeIndizesWerdenGeprueft() throws Exception {
        SchreibFake f = mappingFake(new AtomicInteger());
        f.aenderungen = sql -> sql.contains("BildIndex = BildIndex + ?") ? 3 : 1;
        f.zeilen.put("SELECT COUNT(*) FROM dbo.SeitenMapping WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ? AND (",
                List.of(Map.of("n", 1)));   // ein Index ausserhalb 1..n
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        assertEquals(SchreibFehler.Art.ZEILENZAHL, assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                .synchronisiereBildIndexNachDateinamen(7, List.of("a.jpg", "b.jpg", "c.jpg"))).art());
        assertFalse(f.ereignisse.contains("commit"));
    }

    // ================================================================== W9

    @Test
    void w9_fortschrittEntsprichtDemImportstatus() {
        assertEquals("unveraendert (vorhandenes OCR beibehalten)", OcrDownloadService.importStatusText(
                de.kluecki.db.repository.SeitenOCRRepository.ImportErgebnis.ORIGINAL_BEHALTEN));
        assertEquals("neu gespeichert", OcrDownloadService.importStatusText(
                de.kluecki.db.repository.SeitenOCRRepository.ImportErgebnis.NEU));
        assertEquals("ergaenzt", OcrDownloadService.importStatusText(
                de.kluecki.db.repository.SeitenOCRRepository.ImportErgebnis.ERGAENZT));
    }

    @Test
    void w9_erneuteSpeicherungNurBeiNachweislichNichtGespeichert() {
        assertTrue(SchreibFehler.istNachweislichNichtGespeichert(
                new SchreibFehler(SchreibFehler.Art.NICHT_GESPEICHERT, "x", null)));
        assertTrue(SchreibFehler.istNachweislichNichtGespeichert(
                new RuntimeException(new SchreibFehler(SchreibFehler.Art.ZEILENZAHL, "x", null))));
        assertTrue(SchreibFehler.istNachweislichNichtGespeichert(
                new SicherheitsAusnahme(SicherheitsAusnahme.Art.SCHREIBSPERRE, "gesperrt")));
        for (SchreibFehler.Art a : List.of(SchreibFehler.Art.AUSGANG_UNKLAR, SchreibFehler.Art.ROLLBACK_FEHLGESCHLAGEN,
                SchreibFehler.Art.GESPEICHERT_JOURNAL_UNVOLLSTAENDIG, SchreibFehler.Art.INKONSISTENZ)) {
            assertFalse(SchreibFehler.istNachweislichNichtGespeichert(new SchreibFehler(a, "x", null)), a.name());
        }
        assertFalse(SchreibFehler.istNachweislichNichtGespeichert(new IllegalStateException("unbekannt")));
    }

    // ================================================================== W10

    @Test
    void w10_hintergrundarbeitVorDemStartAngemeldetUndErstNachDemEndeAbgemeldet() throws Exception {
        String name = "Test-Hintergrund-" + System.nanoTime();
        CountDownLatch los = new CountDownLatch(1);
        AtomicBoolean beiErzeugungAngemeldet = new AtomicBoolean();
        Thread t = Schreibvorgang.starteHintergrund(name, () -> {
            try {
                los.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, r -> {
            beiErzeugungAngemeldet.set(Schreibvorgang.laufendeArbeiten().contains(name));
            return new Thread(r);
        });
        assertTrue(beiErzeugungAngemeldet.get(), "vor dem Threadstart angemeldet");
        assertTrue(Schreibvorgang.laufendeArbeiten().contains(name), "Schliessen sieht die laufende Arbeit sofort");
        los.countDown();
        t.join(10_000);
        assertFalse(Schreibvorgang.laufendeArbeiten().contains(name), "nach dem tatsaechlichen Ende abgemeldet");
    }

    @Test
    void w10_startfehlerMeldetSofortAb() throws Exception {
        String name = "Test-Startfehler-" + System.nanoTime();
        Thread verbraucht = new Thread(() -> { });
        verbraucht.start();
        verbraucht.join();
        assertThrows(IllegalThreadStateException.class,
                () -> Schreibvorgang.starteHintergrund(name, () -> { }, r -> verbraucht));
        assertFalse(Schreibvorgang.laufendeArbeiten().contains(name));
    }
}
