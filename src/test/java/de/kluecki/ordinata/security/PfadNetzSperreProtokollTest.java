package de.kluecki.ordinata.security;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** S05, S11, S14, S20: Pfadschutz, Netzschutz, Schreibsperre und Protokoll. */
class PfadNetzSperreProtokollTest {

    @TempDir
    Path tmp;

    private PfadWaechter waechter(TestKonfiguration t) {
        return new PfadWaechter(t.lade(), new Sicherheitsprotokoll(t.protokoll, Clock.systemDefaultZone()));
    }

    @Test
    void schreibzielImExportordnerIstErlaubt() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp);
        assertDoesNotThrow(() -> waechter(t).pruefeSchreibziel(t.export.resolve("heft.pdf")));
    }

    @Test
    void schreibzieleImBildOderOcrBestandUndAusserhalbSindVerboten() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp);
        PfadWaechter w = waechter(t);
        Path ausserhalb = Files.createDirectories(tmp.resolve("irgendwo"));
        for (Path ziel : new Path[]{t.bilder.resolve("seite.pdf"), t.ocr.resolve("x.pdf"),
                ausserhalb.resolve("x.pdf"), t.export.resolve("fehlt").resolve("x.pdf")}) {
            SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, () -> w.pruefeSchreibziel(ziel), ziel.toString());
            assertEquals(SicherheitsAusnahme.Art.PFAD, e.art());
        }
        assertThrows(SicherheitsAusnahme.class, () -> w.pruefeSchreibziel(Path.of("relativ.pdf")));
        assertThrows(SicherheitsAusnahme.class, () -> w.pruefeSchreibziel(Path.of("\\\\server\\freigabe\\x.pdf")));
        String protokoll = Files.readString(new Sicherheitsprotokoll(t.protokoll, Clock.systemDefaultZone())
                .aktuelleDatei(), StandardCharsets.UTF_8);
        assertTrue(protokoll.contains("PFAD_ABGEWIESEN"));
    }

    /** Eine Junction im Exportordner, die in den Bildbestand zeigt, wird nach Aufloesung erkannt. */
    @Test
    void junctionAusDemExportInDenBildbestandWirdErkannt() throws Exception {
        Assumptions.assumeTrue(System.getProperty("os.name", "").toLowerCase().startsWith("windows"));
        TestKonfiguration t = new TestKonfiguration(tmp);
        Path link = t.export.resolve("verknuepfung");
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), t.bilder.toString())
                .redirectErrorStream(true).start();
        boolean fertig = p.waitFor(20, TimeUnit.SECONDS);
        Assumptions.assumeTrue(fertig && p.exitValue() == 0 && Files.isDirectory(link),
                "Junction konnte im Testordner nicht angelegt werden");
        PfadWaechter w = waechter(t);
        assertThrows(SicherheitsAusnahme.class, () -> w.pruefeSchreibziel(link.resolve("x.pdf")));
    }

    @Test
    void ueberschneidungVonExportUndBildbestandWirdAbgewiesen() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp);
        Path imBestand = Files.createDirectories(t.bilder.resolve("export"));
        t.setze("pfad.export", TestKonfiguration.slash(imBestand));
        assertThrows(SicherheitsAusnahme.class, () -> waechter(t).pruefeWurzeln());
    }

    /** ORD-SEC-01b: Der Protokollordner ist kein Ausgabeziel; Export und Protokoll muessen getrennt sein. */
    @Test
    void protokollordnerIstKeinAusgabezielUndNichtImExport() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp);
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class,
                () -> waechter(t).pruefeSchreibziel(t.protokoll.resolve("protokoll.pdf")));
        assertEquals(SicherheitsAusnahme.Art.PFAD, e.art());
        assertDoesNotThrow(() -> waechter(t).pruefeWurzeln());

        Path imExport = Files.createDirectories(t.export.resolve("protokoll"));
        t.setze("pfad.protokoll", TestKonfiguration.slash(imExport));
        PfadWaechter w = new PfadWaechter(t.lade(), null);
        assertThrows(SicherheitsAusnahme.class, w::pruefeWurzeln);
        assertThrows(SicherheitsAusnahme.class, () -> w.pruefeSchreibziel(imExport.resolve("x.pdf")));
    }

    @Test
    void netzzugriffIstOhneFreigabeGesperrt() {
        NetzWaechter w = new NetzWaechter(false, null);
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class,
                () -> w.pruefe("OCR-Download", "https://example.invalid/ocr"));
        assertEquals(SicherheitsAusnahme.Art.NETZ, e.art());
        assertDoesNotThrow(() -> new NetzWaechter(true, null).pruefe("Test", "x"));
    }

    @Test
    void nurLesenSperrtJedenSchreibeinstiegUndProtokolliert() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp);
        Sicherheitsprotokoll log = new Sicherheitsprotokoll(t.protokoll, Clock.systemDefaultZone());
        SchreibSperre s = new SchreibSperre(Betriebsmodus.NUR_LESEN, log);
        for (Schreibeinstieg e : Schreibeinstieg.values()) {
            assertFalse(s.istErlaubt(e), e.name());
            SicherheitsAusnahme a = assertThrows(SicherheitsAusnahme.class, () -> s.pruefe(e));
            assertEquals(SicherheitsAusnahme.Art.SCHREIBSPERRE, a.art());
        }
        String text = Files.readString(log.aktuelleDatei(), StandardCharsets.UTF_8);
        assertEquals(Schreibeinstieg.values().length, text.lines().filter(z -> z.contains("SCHREIBSPERRE")).count());
    }

    @Test
    void vorbereiteteModiFolgenDenRisikoklassen() {
        // ORD-SEC-02b: schreibende Modi verlangen ein verfuegbares Schreibjournal
        assertFalse(new SchreibSperre(Betriebsmodus.REGELBETRIEB, null).istErlaubt(Schreibeinstieg.HEFT_ANLEGEN),
                "ohne Schreibjournal kein Schreiben");
        SchreibSperre regel = new SchreibSperre(Betriebsmodus.REGELBETRIEB, null, java.util.Set.of(), null,
                Clock.systemDefaultZone(), new Schreibjournal(tmp, Clock.systemDefaultZone()), null);
        assertTrue(regel.istErlaubt(Schreibeinstieg.HEFT_ANLEGEN));
        assertTrue(regel.istErlaubt(Schreibeinstieg.GRUNDMAPPING));
        assertFalse(regel.istErlaubt(Schreibeinstieg.HEFT_LOESCHEN), "R3 nur mit Freigabe (SEC-02)");
        assertFalse(regel.istErlaubt(Schreibeinstieg.DATENBANK_SICHERUNG), "in der Entwicklungsphase deaktiviert");
        SchreibSperre korrektur = new SchreibSperre(Betriebsmodus.KORREKTUR, null);
        for (Schreibeinstieg e : Schreibeinstieg.values()) {
            assertFalse(korrektur.istErlaubt(e), "KORREKTUR ohne Freigabe: " + e);
        }
        assertFalse(new SchreibSperre(Betriebsmodus.TEMPTEST, null).istErlaubt(Schreibeinstieg.EINSTELLUNGEN_SPEICHERN));
    }

    @Test
    void protokollHaengtAnUndEntschaerftZeilenumbrueche() throws Exception {
        Sicherheitsprotokoll log = new Sicherheitsprotokoll(tmp, Clock.systemDefaultZone());
        assertTrue(log.schreibe("TEST", "erste"));
        assertTrue(log.schreibe("TEST", "zweite\nGEFAELSCHT | EINTRAG"));
        var zeilen = Files.readAllLines(log.aktuelleDatei(), StandardCharsets.UTF_8);
        assertEquals(2, zeilen.size());
        assertFalse(zeilen.get(1).contains("| EINTRAG"));
    }

    @Test
    void fehlenderProtokollordnerMeldetNichtVerfuegbar() {
        Sicherheitsprotokoll log = new Sicherheitsprotokoll(tmp.resolve("fehlt"), Clock.systemDefaultZone());
        assertFalse(log.istVerfuegbar());
        assertFalse(log.schreibe("TEST", "x"));
    }
}
