package de.kluecki.ordinata.security;

import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.repository.HeftRepository;
import de.kluecki.db.repository.SeitenOCRRepository;
import de.kluecki.db.model.SeitenOCR;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SEC-02b: Schreibbetrieb ohne Datenbank (Attrappen) - Konfiguration, Freigabematrix,
 * Schreibjournal mit Wiederanlaufschutz, Transaktionsrahmen, Schreibverbindung und Repository-Pfad.
 */
class SchreibbetriebTest {

    static final String SCHREIBER = "Schreiber";
    static final String ZIEL_SCHREIBEN = "Ordinata/TestDB/Schreiber";
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    static final Clock HEUTE = Clock.fixed(Instant.parse("2026-12-07T10:00:00Z"), ZONE);
    static final Clock MORGEN = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZONE);

    @TempDir
    Path tmp;

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    private TestKonfiguration korrektur(String einstiege, String bis) throws Exception {
        return new TestKonfiguration(tmp).setze("ordinata.modus", "KORREKTUR")
                .setze("db.login.schreiben", SCHREIBER)
                .setze("zugangsdaten.ziel.schreiben", ZIEL_SCHREIBEN)
                .setze("freigabe.einstiege", einstiege)
                .setze("freigabe.bis", bis);
    }

    // ------------------------------------------------------------------ Konfiguration

    @Test
    void korrekturVerlangtFreigabeUndGetrennteAnmeldung() throws Exception {
        SicherheitsKonfiguration k = korrektur("OCR_KORREKTUR_SPEICHERN, LOGISCHE_SEITE_AENDERN", "2026-12-31").lade();
        assertEquals(Betriebsmodus.KORREKTUR, k.modus());
        assertEquals(EnumSet.of(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN, Schreibeinstieg.LOGISCHE_SEITE_AENDERN),
                k.freigabeEinstiege());
        assertEquals(LocalDate.of(2026, 12, 31), k.freigabeBis());

        assertThrows(SicherheitsAusnahme.class, () -> korrektur("", "2026-12-31").lade(), "leere Freigabe");
        assertThrows(SicherheitsAusnahme.class, () -> korrektur("OCR_KORREKTUR_SPEICHERN", null).lade(), "ohne Ablauf");
        assertThrows(SicherheitsAusnahme.class, () -> korrektur("GIBT_ES_NICHT", "2026-12-31").lade());
        assertThrows(SicherheitsAusnahme.class, () -> korrektur("OCR_KORREKTUR_SPEICHERN", "31.12.2026").lade());
        assertThrows(SicherheitsAusnahme.class, () -> korrektur("OCR_KORREKTUR_SPEICHERN", "2026-12-31")
                .setze("db.login.schreiben", TestKonfiguration.LOGIN).lade(), "gleiche Anmeldung");
        assertThrows(SicherheitsAusnahme.class, () -> korrektur("OCR_KORREKTUR_SPEICHERN", "2026-12-31")
                .setze("zugangsdaten.ziel.schreiben", TestKonfiguration.ZIEL).lade(), "gleiches Zugangsdatenziel");
    }

    @Test
    void schreibschluesselImLesemodusUndTemptestUnzulaessig() throws Exception {
        assertThrows(SicherheitsAusnahme.class, () -> new TestKonfiguration(tmp)
                .setze("db.login.schreiben", SCHREIBER).lade());
        assertThrows(SicherheitsAusnahme.class, () -> korrektur("HEFT_ANLEGEN", "2026-12-31")
                .setze("ordinata.modus", "TEMPTEST").lade());
        SicherheitsKonfiguration regel = korrektur("HEFT_LOESCHEN", null).setze("ordinata.modus", "REGELBETRIEB").lade();
        assertNull(regel.freigabeBis(), "Regelbetrieb ohne Ablaufdatum zulaessig (E3)");
    }

    // ------------------------------------------------------------------ Freigabematrix

    @Test
    void freigabematrixKorrekturUndRegelbetrieb() {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        SchreibSperre korr = new SchreibSperre(Betriebsmodus.KORREKTUR, null,
                Set.of(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN, Schreibeinstieg.GEBIET_UMBENENNEN),
                LocalDate.of(2026, 12, 7), HEUTE, j, null);
        for (Schreibeinstieg e : Schreibeinstieg.values()) {
            assertEquals(e == Schreibeinstieg.OCR_KORREKTUR_SPEICHERN, korr.istErlaubt(e), e.name());
        }
        SchreibSperre abgelaufen = new SchreibSperre(Betriebsmodus.KORREKTUR, null,
                Set.of(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN), LocalDate.of(2026, 12, 7), MORGEN, j, null);
        assertFalse(abgelaufen.istErlaubt(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN));
        assertTrue(abgelaufen.meldung(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN).contains("abgelaufen"));

        SchreibSperre regel = new SchreibSperre(Betriebsmodus.REGELBETRIEB, null,
                Set.of(Schreibeinstieg.HEFT_LOESCHEN), null, HEUTE, j, null);
        assertTrue(regel.istErlaubt(Schreibeinstieg.HEFT_ANLEGEN));
        assertTrue(regel.istErlaubt(Schreibeinstieg.OCR_IMPORT));
        assertTrue(regel.istErlaubt(Schreibeinstieg.HEFT_LOESCHEN), "R3 mit Freigabe");
        assertFalse(regel.istErlaubt(Schreibeinstieg.BAND_LOESCHEN), "R3 ohne Freigabe");
        assertFalse(regel.istErlaubt(Schreibeinstieg.GEBIET_UMBENENNEN), "E6: vorlaeufig gesperrt");
        assertFalse(regel.istErlaubt(Schreibeinstieg.DATENBANK_SICHERUNG));

        SchreibSperre startgesperrt = new SchreibSperre(Betriebsmodus.REGELBETRIEB, null, Set.of(), null, HEUTE, j,
                "Schreibanmeldung abgewiesen");
        assertFalse(startgesperrt.istErlaubt(Schreibeinstieg.HEFT_ANLEGEN));
    }

    // ------------------------------------------------------------------ Schreibjournal

    @Test
    void offenerBeginnSperrtNachNeustartUndTageswechsel() throws Exception {
        Schreibjournal heute = new Schreibjournal(tmp, HEUTE);
        assertFalse(heute.istGesperrt());
        heute.beginne("V1", "Test");
        assertTrue(heute.istGesperrt(), "im laufenden Programm");

        Schreibjournal morgen = new Schreibjournal(tmp, MORGEN);
        assertTrue(morgen.istGesperrt(), "nach Neustart am Folgetag");
        assertEquals(List.of("V1"), morgen.sperrendeVorgaenge());
        assertTrue(morgen.sperrgrund().contains("V1"));
    }

    @Test
    void abschlussUnklarUndAufhebung() throws Exception {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        j.beginne("V1", "a");
        j.schliesse(Schreibjournal.COMMIT, "V1", "ok");
        j.beginne("V2", "b");
        j.schliesse(Schreibjournal.ROLLBACK, "V2", "nicht gespeichert");
        assertFalse(new Schreibjournal(tmp, MORGEN).istGesperrt());

        Schreibjournal j2 = new Schreibjournal(tmp, MORGEN);
        j2.beginne("V3", "c");
        j2.sperre(Schreibjournal.UNKLAR, "V3", "Commit-Fehler");
        assertTrue(new Schreibjournal(tmp, MORGEN).istGesperrt(), "UNKLAR sperrt dauerhaft");
        // Aufhebung (wie Skript ORD-SEC-02b_Schreibsperre_aufheben.ps1): AUFGEHOBEN-Zeile anhaengen
        Files.writeString(j2.aktuelleDatei(), Schreibjournal.zeile(java.time.OffsetDateTime.parse("2026-12-08T12:00+01:00"),
                Schreibjournal.AUFGEHOBEN, "V3", "geprueft"), StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.APPEND);
        assertFalse(new Schreibjournal(tmp, MORGEN).istGesperrt());
    }

    @Test
    void unlesbareZeileUndFehlenderOrdnerSperren() throws Exception {
        Files.writeString(tmp.resolve(Schreibjournal.PRAEFIX + "2026-12-01.log"), "kaputt\n", StandardCharsets.UTF_8);
        assertTrue(new Schreibjournal(tmp, HEUTE).istGesperrt());
        assertTrue(new Schreibjournal(tmp.resolve("fehlt"), HEUTE).istGesperrt());
    }

    @Test
    void kodierungIstUmkehrbar() {
        String text = "Zeile 1\r\nZeile | 2 \\ Ende";
        String kodiert = Schreibjournal.kodiere(text);
        assertFalse(kodiert.contains("\n") || kodiert.contains("|"));
        assertEquals(text, Schreibjournal.dekodiere(kodiert));
    }

    // ------------------------------------------------------------------ Transaktionsrahmen

    private Schreibvorgang.Umgebung umgebung(Schreibjournal j, SchreibFake f, AtomicBoolean geoeffnet) {
        SchreibSperre sperre = new SchreibSperre(Betriebsmodus.REGELBETRIEB, null, Set.of(), null, HEUTE, j, null);
        return new Schreibvorgang.Umgebung(sperre, j, null, () -> {
            geoeffnet.set(true);
            return f.verbindung();
        }, TestKonfiguration.GUID);
    }

    private static int aendere(Schreibvorgang v) throws SQLException {
        try (var ps = v.verbindung().prepareStatement("UPDATE dbo.Heft SET Ort = ? WHERE HeftID = ?")) {
            return Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Test");
        }
    }

    @Test
    void erfolgreicherVorgangSchreibtBeginnUndCommit() throws Exception {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        SchreibFake f = new SchreibFake();
        int n = Schreibvorgang.ausfuehren(umgebung(j, f, new AtomicBoolean()), Schreibeinstieg.HEFT_AENDERN, "t",
                SchreibbetriebTest::aendere);
        assertEquals(1, n);
        assertEquals(Boolean.FALSE, f.autoCommit);
        assertEquals(List.of("update", "commit", "close"), f.ereignisse);
        String journal = Files.readString(j.aktuelleDatei());
        assertTrue(journal.contains("| BEGINN |") && journal.contains("| COMMIT |"), journal);
        assertFalse(journal.contains("password") || journal.contains("geheim"));
        assertFalse(new Schreibjournal(tmp, MORGEN).istGesperrt());
    }

    @Test
    void fehlerVorCommitFuehrtZuRollbackOhneSperre() {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        SchreibFake f = new SchreibFake();
        f.updateFehler = new SQLException("Verletzung UX_SeitenMapping_Band_LogischeSeite");
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> Schreibvorgang.ausfuehren(
                umgebung(j, f, new AtomicBoolean()), Schreibeinstieg.HEFT_AENDERN, "t", SchreibbetriebTest::aendere));
        assertEquals(SchreibFehler.Art.NICHT_GESPEICHERT, sf.art());
        assertFalse(sf.istGespeichert());
        assertEquals(List.of("update", "rollback", "close"), f.ereignisse);
        assertFalse(j.istGesperrt());

        SchreibFake null_ = new SchreibFake();
        null_.aenderungen = sql -> 0;
        SchreibFehler zz = assertThrows(SchreibFehler.class, () -> Schreibvorgang.ausfuehren(
                umgebung(j, null_, new AtomicBoolean()), Schreibeinstieg.HEFT_AENDERN, "t", SchreibbetriebTest::aendere));
        assertEquals(SchreibFehler.Art.ZEILENZAHL, zz.art());
        assertTrue(null_.ereignisse.contains("rollback") && !null_.ereignisse.contains("commit"));
    }

    @Test
    void rollbackFehlerWirdUnterschieden() {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        SchreibFake f = new SchreibFake();
        f.updateFehler = new SQLException("Verbindung unterbrochen");
        f.rollbackFehler = new SQLException("Rollback nicht moeglich");
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> Schreibvorgang.ausfuehren(
                umgebung(j, f, new AtomicBoolean()), Schreibeinstieg.HEFT_AENDERN, "t", SchreibbetriebTest::aendere));
        assertEquals(SchreibFehler.Art.ROLLBACK_FEHLGESCHLAGEN, sf.art());
        assertFalse(f.ereignisse.contains("commit"));
        assertTrue(f.geschlossen, "Sitzung wird geschlossen");
        // ORD-SEC-02b.1 (W4): unbestaetigte Ruecknahme sperrt, kein ROLLBACK-Abschluss
        assertTrue(j.istGesperrt(), "unbestaetigter Rollback sperrt");
        assertTrue(new Schreibjournal(tmp, MORGEN).istGesperrt(), "auch nach Neustart");
        assertTrue(sf.getMessage().contains("nicht bestaetigt"), sf.getMessage());
    }

    @Test
    void commitFehlerIstUnklarSperrtUndWirdNichtWiederholt() {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        SchreibFake f = new SchreibFake();
        f.commitFehler = new SQLException("Verbindung beim Commit verloren");
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> Schreibvorgang.ausfuehren(
                umgebung(j, f, new AtomicBoolean()), Schreibeinstieg.HEFT_AENDERN, "t", SchreibbetriebTest::aendere));
        assertEquals(SchreibFehler.Art.AUSGANG_UNKLAR, sf.art());
        assertEquals(1, f.ereignisse.stream().filter("update"::equals).count(), "keine Wiederholung");
        assertTrue(j.istGesperrt());
        assertTrue(new Schreibjournal(tmp, MORGEN).istGesperrt(), "auch nach Neustart");
        AtomicBoolean geoeffnet = new AtomicBoolean();
        assertThrows(SicherheitsAusnahme.class, () -> Schreibvorgang.ausfuehren(umgebung(j, new SchreibFake(), geoeffnet),
                Schreibeinstieg.HEFT_AENDERN, "t", SchreibbetriebTest::aendere));
        assertFalse(geoeffnet.get(), "kein weiterer Schreibvorgang");
    }

    @Test
    void journalausfallVorBeginnAendertNichts() throws Exception {
        Schreibjournal j = new Schreibjournal(tmp.resolve("fehlt"), HEUTE);
        AtomicBoolean geoeffnet = new AtomicBoolean();
        SchreibSperre offen = new SchreibSperre(Betriebsmodus.TEMPTEST, null);
        Schreibvorgang.Umgebung u = new Schreibvorgang.Umgebung(offen, j, null, () -> {
            geoeffnet.set(true);
            return new SchreibFake().verbindung();
        }, TestKonfiguration.GUID);
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> Schreibvorgang.ausfuehren(u,
                Schreibeinstieg.HEFT_AENDERN, "t", SchreibbetriebTest::aendere));
        assertEquals(SchreibFehler.Art.JOURNAL_VOR_BEGINN, sf.art());
        assertFalse(geoeffnet.get(), "ohne BEGINN keine Verbindung");
    }

    @Test
    void journalausfallNachCommitMeldetGespeichertUndSperrtPersistent() throws Exception {
        Schreibjournal j = new Schreibjournal(tmp, HEUTE);
        SchreibFake f = new SchreibFake();
        Path datei = j.aktuelleDatei();
        f.beimCommit = () -> {
            try {
                Files.setAttribute(datei, "dos:readonly", true);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        try {
            SchreibFehler sf = assertThrows(SchreibFehler.class, () -> Schreibvorgang.ausfuehren(
                    umgebung(j, f, new AtomicBoolean()), Schreibeinstieg.HEFT_AENDERN, "t", SchreibbetriebTest::aendere));
            assertEquals(SchreibFehler.Art.GESPEICHERT_JOURNAL_UNVOLLSTAENDIG, sf.art());
            assertTrue(sf.istGespeichert());
            assertTrue(j.istGesperrt(), "im laufenden Programm");
            assertTrue(new Schreibjournal(tmp, MORGEN).istGesperrt(), "offener BEGINN nach Neustart (ohne Sperrdatei)");
        } finally {
            Files.setAttribute(datei, "dos:readonly", false);
        }
    }

    // ------------------------------------------------------------------ Start, Schreibverbindung, Repository

    private SchreibFake schreibFake;

    private SicherheitsKontext starteKorrektur(SchreibFake fake, String einstiege) throws Exception {
        schreibFake = fake;
        FakeJdbc lesen = FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
        Path datei = korrektur(einstiege, "2026-12-31").schreibeDatei();
        ZugangsdatenQuelle quelle = ziel -> ziel.equals(ZIEL_SCHREIBEN)
                ? new Zugangsdaten(SCHREIBER, "geheim-Schreiben".toCharArray())
                : new Zugangsdaten(TestKonfiguration.LOGIN, "geheim-Lesen".toCharArray());
        return SicherheitsStart.starte(datei, quelle, (url, p) -> url.contains("-Schreiben")
                ? schreibFake.verbindung() : lesen.verbindung(), HEUTE);
    }

    @Test
    void startKorrekturMitGepruefterSchreibanmeldung() throws Exception {
        SicherheitsKontext k = starteKorrektur(SchreibFake.gueltig(SCHREIBER, 1, 0), "OCR_KORREKTUR_SPEICHERN");
        assertTrue(k.warnungen().isEmpty(), k.warnungen().toString());
        assertTrue(Schreibschutz.istErlaubt(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN));
        assertFalse(Schreibschutz.istErlaubt(Schreibeinstieg.HEFT_ANLEGEN));
        // Leseverbindungen bleiben im Schreibmodus unveraendert geschuetzt (Leseanmeldung, ReadOnly, Huelle)
        assertTrue(k.verbindungsFabrik().urlOhneGeheimnisse().contains(";applicationIntent=ReadOnly;"));
        try (Connection c = DatabaseConnection.getConnection()) {
            assertTrue(c.toString().startsWith("Schreibgeschuetzt["), c.toString());
            assertThrows(SQLException.class, () -> c.prepareStatement("UPDATE dbo.Heft SET Ort = 'x'"));
        }
        String protokoll = Files.readString(k.protokoll().aktuelleDatei());
        assertTrue(protokoll.contains("RECHTE_BESTAETIGT_SCHREIBEN"));
        assertFalse(protokoll.contains("geheim"));
    }

    @Test
    void falscheIdentitaetOderRechteDerSchreibanmeldungSperrenAllesSchreiben() throws Exception {
        for (SchreibFake f : List.of(SchreibFake.gueltig(TestKonfiguration.LOGIN, 1, 0),  // Leseanmeldung statt Schreiber
                SchreibFake.gueltig(SCHREIBER, 1, 2),                                     // Rechte ausserhalb des Profils
                SchreibFake.gueltig(SCHREIBER, 0, 0))) {                                  // Schreibrecht fehlt
            SicherheitsKontext k = starteKorrektur(f, "OCR_KORREKTUR_SPEICHERN");
            assertFalse(Schreibschutz.istErlaubt(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN));
            assertTrue(k.warnungen().stream().anyMatch(w -> w.contains("Schreibanmeldung abgewiesen")), k.warnungen().toString());
            SicherheitsKontext.zuruecksetzenNurFuerTests();
        }
    }

    private static Map<String, Object> ocrZeile(String korrektur) {
        Map<String, Object> z = new HashMap<>();
        z.put("SeitenOCRID", 5);
        z.put("OCRText", "Original");
        z.put("OCRTextKorrigiert", korrektur);
        return z;
    }

    @Test
    void ocrKorrekturfehlerWerdenWeitergegebenUndVorherWerteProtokolliert() throws Exception {
        SchreibFake f = SchreibFake.gueltig(SCHREIBER, 1, 0);
        f.zeilen.put("SELECT * FROM dbo.SeitenOCR ", List.of(ocrZeile("alte Korrektur")));
        SicherheitsKontext k = starteKorrektur(f, "OCR_KORREKTUR_SPEICHERN,OCR_ORIGINAL_ERSETZEN");
        SeitenOCRRepository repo = new SeitenOCRRepository();

        f.updateFehler = new SQLException("Deadlock");
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> repo.updateKorrigiertenText(5, "neue Korrektur"));
        assertEquals(SchreibFehler.Art.NICHT_GESPEICHERT, sf.art(), "ORD-020: nicht verschluckt");

        f.updateFehler = null;
        f.aenderungen = sql -> 0;
        assertEquals(SchreibFehler.Art.ZEILENZAHL,
                assertThrows(SchreibFehler.class, () -> repo.updateKorrigiertenText(5, "neue Korrektur")).art());

        f.aenderungen = sql -> 1;
        repo.updateKorrigiertenText(5, "neue Korrektur");
        String journal = Files.readString(k.schreibjournal().aktuelleDatei());
        assertTrue(journal.contains("| VORHER |") && journal.contains("alte Korrektur"), "Vorher-Wert gesichert");

        // E7: Original ersetzen erhaelt die Korrektur und kennzeichnet sie
        f.zeilen.put("UPDATE dbo.SeitenOCR", List.of(Map.of("Gekennzeichnet", 1)));
        SeitenOCR neu = new SeitenOCR();
        neu.setBandID(1);
        neu.setDateiname("a.jpg");
        neu.setOcrText("neues Original");
        assertTrue(repo.ersetzeOriginalOcr(neu));
        assertTrue(f.sqlTexte.stream().anyMatch(s -> s.startsWith("UPDATE dbo.SeitenOCR")
                && s.contains("OCRKorrekturStatus = CASE") && !s.contains("OCRTextKorrigiert = ")),
                "OCRTextKorrigiert wird nie ueberschrieben");
        assertFalse(k.schreibjournal().istGesperrt());
    }

    @Test
    void heftLoeschenIstFailClosedUndGegenGleichzeitigesAnlegenGesperrt() throws Exception {
        SchreibFake f = SchreibFake.gueltig(SCHREIBER, 1, 0);
        f.zeilen.put("SELECT * FROM dbo.Heft ", List.of(Map.of("HeftID", 7)));
        f.aenderungen = sql -> 0;   // NOT EXISTS verhindert das Loeschen
        starteKorrektur(f, "HEFT_LOESCHEN");
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> new HeftRepository().delete(7));
        assertEquals(SchreibFehler.Art.ZEILENZAHL, sf.art());
        assertTrue(sf.getMessage().contains("HeftEintraege"));
        assertTrue(f.sqlTexte.stream().anyMatch(s -> s.contains("DELETE FROM dbo.Heft")
                && s.contains("NOT EXISTS (SELECT 1 FROM dbo.HeftEintrag WITH (UPDLOCK, HOLDLOCK)")));
        assertTrue(f.ereignisse.contains("rollback"));
    }
}
