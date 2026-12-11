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
    static de.kluecki.db.model.OcrSeitenstand ocrStand(int id, int mapping, String original, String korrektur) {
        return new de.kluecki.db.model.OcrSeitenstand(id, mapping, original, korrektur, null, null,
                null, null, null, null, de.kluecki.db.model.OcrSeitenstand.Bewertung.LEER, 0);
    }

    static void arbeitsstand(SchreibFake f, de.kluecki.db.model.OcrSeitenstand stand) {
        Map<String, Object> zeile = new HashMap<>();
        zeile.put("MappingID", stand.mappingId());
        zeile.put("OCRText", stand.original());
        zeile.put("OCRTextKorrigiert", stand.korrektur());
        zeile.put("OCRKorrekturStatus", stand.status());
        zeile.put("GeprueftAm", stand.geprueftAm());
        zeile.put("Qualitaet", stand.bewertung().qualitaet().name());
        zeile.put("Auffaelligkeit", stand.bewertung().auffaelligkeit().name());
        zeile.put("Bemerkung", stand.bewertung().bemerkung());
        zeile.put("LetzteHistorieID", stand.letzteHistorieId());
        f.zeilen.put(LeseAbfrage.OCR_ARBEITSSTAND.sql(), List.of(zeile));
        f.zeilen.put("SELECT * FROM dbo.SeitenOCR ", List.of(zeile));
    }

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
            ps.setString(1, "Test");
            ps.setInt(2, 1);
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
        var alt = ocrStand(5, 2, "Original", "alte Korrektur");
        arbeitsstand(f, alt);
        var arbeit = new de.kluecki.db.repository.OcrArbeitsstandRepository();
        SicherheitsKontext k = starteKorrektur(f, "OCR_KORREKTUR_SPEICHERN,OCR_ORIGINAL_ERSETZEN");
        SeitenOCRRepository repo = new SeitenOCRRepository();

        f.updateFehler = new SQLException("Deadlock");
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> arbeit.speichereKorrektur(alt, "neue Korrektur", alt.bewertung()));
        assertEquals(SchreibFehler.Art.NICHT_GESPEICHERT, sf.art(), "ORD-020: nicht verschluckt");

        f.updateFehler = null;
        f.aenderungen = sql -> 0;
        assertEquals(SchreibFehler.Art.ZEILENZAHL,
                assertThrows(SchreibFehler.class, () -> arbeit.speichereKorrektur(alt, "neue Korrektur", alt.bewertung())).art());

        f.aenderungen = sql -> 1;
        arbeit.speichereKorrektur(alt, "neue Korrektur", alt.bewertung());
        String journal = Files.readString(k.schreibjournal().aktuelleDatei());
        assertTrue(journal.contains("| VORHER |") && journal.contains("alte Korrektur"), "Vorher-Wert gesichert");

        // E7: Original ersetzen erhaelt die Korrektur und kennzeichnet sie
        f.zeilen.put("SELECT COUNT(*) FROM dbo.Quelle", List.of(Map.of("Anzahl", 1)));
        f.zeilen.put("SELECT SeitenOCRID FROM dbo.SeitenOCR", List.of(ocrZeile(5, "a.jpg")));
        f.zeilen.put("UPDATE dbo.SeitenOCR", List.of(Map.of("Gekennzeichnet", 1)));
        f.zeilen.put(OCR_KOLLATION, List.of(ocrZeile(5, "a.jpg")));
        bestand(f, List.of(mapping(2, "a.jpg", 2)), List.of(mapping(2, "a.jpg", 2)),
                List.of(ocrZeile(5, "a.jpg")), List.of(ocrZeile(5, "a.jpg")));
        SeitenOCR neu = new SeitenOCR();
        neu.setBandID(1);
        neu.setDateiname("a.jpg");
        neu.setOcrText("neues Original");
        assertTrue(repo.ersetzeOriginalOcr(neu, alt));
        assertTrue(f.sqlTexte.stream().anyMatch(s -> s.startsWith("UPDATE dbo.SeitenOCR")
                && s.contains("OCRKorrekturStatus = ?") && !s.contains("OCRTextKorrigiert = ")),
                "OCRTextKorrigiert wird nie ueberschrieben");
        assertFalse(k.schreibjournal().istGesperrt());
    }

    // ------------------------------------------------------------------ ORD-SEC-02c.6f/6h: BildIndex beim TXT-Import

    private static final String GESPERRT = " WITH (UPDLOCK, HOLDLOCK) WHERE ";
    /** Alle Mapping-Zeilen des Bandes (Identitaetspruefung in Java). */
    private static final String MAPPING_BAND = "SELECT MappingID, Dateiname, BildIndex, LogischeSeite FROM dbo.SeitenMapping" + GESPERRT
            + "BandID = ?";
    /** Von der Datenbank (Kollation) als gleichnamig behandelte Mapping-Zeilen. */
    private static final String MAPPING_KOLLATION = "SELECT MappingID, Dateiname FROM dbo.SeitenMapping" + GESPERRT
            + "BandID = ? AND Dateiname = ?";
    private static final String OCR_KOLLATION = "SELECT SeitenOCRID, Dateiname FROM dbo.SeitenOCR" + GESPERRT
            + "BandID = ? AND Dateiname = ?";
    private static final String OCR_BAND = "SELECT SeitenOCRID, Dateiname FROM dbo.SeitenOCR" + GESPERRT + "BandID = ?";

    private static SeitenOCR txtSeite(String dateiname, int bildIndexAusOberflaeche) {
        SeitenOCR o = new SeitenOCR();
        o.setBandID(1);
        o.setBildIndex(bildIndexAusOberflaeche);
        o.setDateiname(dateiname);
        o.setLogischeSeite("1");
        o.setOcrText("Text");
        o.setOcrQuelle("Extern");
        o.setOcrFormat("TXT");
        return o;
    }

    /** Zeile mit fester Spaltenreihenfolge (die Attrappe liest Spalten auch ueber ihre Position). */
    private static Map<String, Object> zeile(Object... namenUndWerte) {
        Map<String, Object> z = new java.util.LinkedHashMap<>();
        for (int i = 0; i < namenUndWerte.length; i += 2) {
            z.put((String) namenUndWerte[i], namenUndWerte[i + 1]);
        }
        return z;
    }

    private static Map<String, Object> mapping(int id, String dateiname, Integer bildIndex) {
        return zeile("MappingID", id, "Dateiname", dateiname, "BildIndex", bildIndex, "LogischeSeite",
                bildIndex == null ? null : bildIndex.toString());
    }

    private static Map<String, Object> ocrZeile(int id, String dateiname) {
        return zeile("SeitenOCRID", id, "Dateiname", dateiname);
    }

    /** Setzt Band- und Kollationsantwort fuer Mapping und OCR (Kollationsantwort ohne BildIndex-Spalte). */
    private static void bestand(SchreibFake f, List<Map<String, Object>> mappingBand, List<Map<String, Object>> mappingKollation,
                                List<Map<String, Object>> ocrBand, List<Map<String, Object>> ocrKollation) {
        f.zeilen.put(MAPPING_BAND, mappingBand);
        f.zeilen.put(MAPPING_KOLLATION, mappingKollation.stream()
                .map(m -> zeile("MappingID", m.get("MappingID"), "Dateiname", m.get("Dateiname"))).toList());
        f.zeilen.put(OCR_BAND, ocrBand);
        f.zeilen.put(OCR_KOLLATION, ocrKollation);
        f.zeilen.put("SELECT SeitenOCRID FROM dbo.SeitenOCR", ocrBand);
    }

    /** Schreibattrappe, deren Band (QuelleID 1) fuer {@code sichereBand} vorhanden ist. */
    private static SchreibFake ocrFake() {
        SchreibFake f = SchreibFake.gueltig(SCHREIBER, 1, 0);
        f.zeilen.put("SELECT COUNT(*) FROM dbo.Quelle", List.of(Map.of("Anzahl", 1)));
        // Reihenfolge: die laengere Kollationsabfrage vor der Bandabfrage (Praefixvergleich der Attrappe)
        bestand(f, List.of(), List.of(), List.of(), List.of());
        f.zeilen.remove(OCR_BAND);
        f.zeilen.put(OCR_BAND, List.of());
        return f;
    }

    private static String letzteAusfuehrung(SchreibFake f, String praefix) {
        return f.ausfuehrungen.stream().filter(s -> s.startsWith(praefix)).reduce((a, b) -> b).orElseThrow();
    }

    @Test
    void ocrArbeitsstandErkenntBewertungskonfliktUndRolltNachSpaetemHistorienfehlerZurueck() throws Exception {
        var f = SchreibFake.gueltig(SCHREIBER, 1, 0);
        starteKorrektur(f, "OCR_KORREKTUR_SPEICHERN,OCR_BEWERTUNG_SPEICHERN,OCR_PRUEFUNG_ABSCHLIESSEN");
        var repo = new de.kluecki.db.repository.OcrArbeitsstandRepository();
        var alt = ocrStand(5, 2, "Original", null);
        var bewertung = new de.kluecki.db.model.OcrSeitenstand.Bewertung(
                de.kluecki.db.model.OcrSeitenstand.Qualitaet.MITTEL,
                de.kluecki.db.model.OcrSeitenstand.Auffaelligkeit.SONSTIGES, "ä".repeat(900));
        var andererStand = new de.kluecki.db.model.OcrSeitenstand(5, 2, "Original", null, null, null,
                null, null, null, null, bewertung, 0);
        arbeitsstand(f, andererStand);
        f.ereignisse.clear();
        assertThrows(SchreibFehler.class, () -> repo.speichereKorrektur(alt, "Korrektur", bewertung));
        assertTrue(f.ausfuehrungen.isEmpty());
        assertTrue(f.ereignisse.contains("rollback"));
        assertFalse(f.ereignisse.contains("commit"));

        arbeitsstand(f, alt);
        f.ereignisse.clear();
        f.aenderungen = sql -> sql.contains("INSERT INTO dbo.OcrSeitenHistorie")
                && f.ausfuehrungen.getLast().contains("BEMERKUNG_GEAENDERT") ? SchreibFake.SQL_FEHLER : 1;
        assertThrows(SchreibFehler.class, () -> repo.abschliessen(alt, "", bewertung));
        assertTrue(f.ausfuehrungen.stream().anyMatch(x -> x.contains("[, leer, true, true, 5]")));
        assertTrue(f.ausfuehrungen.stream().anyMatch(x -> x.contains("BEMERKUNG_GEAENDERT")
                && x.contains(bewertung.bemerkung())));
        assertTrue(f.ereignisse.contains("rollback"));
        assertFalse(f.ereignisse.contains("commit"));
    }

    @Test
    void unveraenderterSpeichervorgangIstLeerUndWiederherstellungProtokolliertNullfassung() throws Exception {
        var f = SchreibFake.gueltig(SCHREIBER, 1, 0);
        starteKorrektur(f, "OCR_KORREKTUR_SPEICHERN,OCR_FASSUNG_WIEDERHERSTELLEN");
        var repo = new de.kluecki.db.repository.OcrArbeitsstandRepository();
        var alt = ocrStand(5, 2, "Original", "");
        arbeitsstand(f, alt);
        repo.speichereKorrektur(alt, "", alt.bewertung());
        assertTrue(f.ausfuehrungen.isEmpty());

        Map<String, Object> historischeFassung = new HashMap<>();
        historischeFassung.put("WertVorher", null);
        f.zeilen.put(LeseAbfrage.OCR_HISTORISCHE_FASSUNG.sql(), List.of(historischeFassung));
        repo.wiederherstellen(alt, 17);
        assertTrue(f.ausfuehrungen.stream().anyMatch(x -> x.contains("[null, in_bearbeitung, true, false, 5]")));
        assertTrue(f.ausfuehrungen.stream().anyMatch(x -> x.contains("[5, KORREKTUR_WIEDERHERGESTELLT, , null, 17]")));
    }

    @Test
    void txtImportUebernimmtBildIndexAusMappingFuerErsteUndWeitereSeitenSowieVorhandeneOcr() throws Exception {
        SchreibFake f = ocrFake();
        SicherheitsKontext k = starteKorrektur(f, "OCR_IMPORT,OCR_ORIGINAL_ERSETZEN");
        SeitenOCRRepository repo = new SeitenOCRRepository();
        List<Map<String, Object>> band = List.of(mapping(1, "s1.jpg", 1), mapping(3, "s3.jpg", 3));

        // erste Bildseite: Oberflaeche liefert 0 (Listenindex), gespeichert wird Mapping-Index 1
        bestand(f, band, List.of(band.get(0)), List.of(), List.of());
        assertEquals(SeitenOCRRepository.ImportErgebnis.NEU, repo.importiereTxt(txtSeite("s1.jpg", 0)));
        // ORD-SEC-02c.6i: logische Seite aus derselben Mapping-Zeile ('1'), nicht aus der Oberflaeche ('1')
        assertEquals("INSERT INTO dbo.SeitenOCR [1, 1, s1.jpg, 1, Text, Extern, TXT, 1]",
                letzteAusfuehrung(f, "INSERT INTO dbo.SeitenOCR"));

        assertTrue(letzteAusfuehrung(f, "INSERT INTO dbo.OcrSeitenHistorie").endsWith("[Text, 1]"));
        // weitere Bildseite: Oberflaeche 2, Mapping 3
        bestand(f, band, List.of(band.get(1)), List.of(), List.of());
        repo.importiereTxt(txtSeite("s3.jpg", 2));
        assertTrue(letzteAusfuehrung(f, "INSERT INTO dbo.SeitenOCR").startsWith("INSERT INTO dbo.SeitenOCR [1, 3, s3.jpg"));

        // vorhandener OCR-Datensatz (identisch nach der Normalisierungsregel, z. B. 'S3.JPG' mit altem Index):
        // ORD-DATA-01b.1: Aktualisierung laesst BildIndex/LogischeSeite unveraendert, adressiert ueber die SeitenOCRID
        bestand(f, band, List.of(band.get(1)), List.of(ocrZeile(10, "S3.JPG")), List.of(ocrZeile(10, "S3.JPG")));
        f.zeilen.put("SELECT OCRText FROM dbo.SeitenOCR", List.of(zeile("OCRText", "Original")));
        long historieVorher = f.ausfuehrungen.stream().filter(s -> s.startsWith("INSERT INTO dbo.OcrSeitenHistorie")).count();
        assertEquals(SeitenOCRRepository.ImportErgebnis.ORIGINAL_BEHALTEN, repo.importiereTxt(txtSeite("s3.jpg", 2)));
        assertEquals(historieVorher, f.ausfuehrungen.stream().filter(s -> s.startsWith("INSERT INTO dbo.OcrSeitenHistorie")).count());
        assertEquals("UPDATE dbo.SeitenOCR [Text, Extern, TXT, 10]", letzteAusfuehrung(f, "UPDATE dbo.SeitenOCR"));
        assertTrue(f.sqlTexte.stream().filter(s -> s.startsWith("UPDATE dbo.SeitenOCR"))
                .noneMatch(s -> s.contains("BildIndex") || s.contains("LogischeSeite")), "Seitenzuordnung bleibt");
        assertTrue(f.sqlTexte.stream().anyMatch(s -> s.contains("UPDATE dbo.SeitenOCR") && s.contains("WHERE SeitenOCRID = ?")
                && !s.contains("Dateiname = ?")), "Aktualisierung nur ueber SeitenOCRID");

        // Originalersetzung: eindeutiges Mapping erforderlich, Seitenzuordnung bleibt, Aenderung nur fuer SeitenOCRID 10
        var alt = ocrStand(10, 3, "Original", null);
        arbeitsstand(f, alt);
        int vorher = f.sqlTexte.size();
        assertFalse(repo.ersetzeOriginalOcr(txtSeite("s3.jpg", 2), alt));
        List<String> neu = f.sqlTexte.subList(vorher, f.sqlTexte.size());
        assertTrue(neu.stream().anyMatch(s -> s.startsWith(MAPPING_BAND)), "Originalersetzung prueft das Mapping");
        assertTrue(neu.stream().filter(s -> s.contains("OCRKorrekturStatus = ?"))
                .noneMatch(s -> s.contains("BildIndex = ?") || s.contains("LogischeSeite = ?")), "Seitenzuordnung bleibt");
        assertTrue(neu.stream().anyMatch(s -> s.equals("SELECT * FROM dbo.SeitenOCR" + GESPERRT + "SeitenOCRID = ?")),
                "Vorher-Wert nur fuer die identische Zeile");
        assertTrue(neu.stream().anyMatch(s -> s.contains("OCRKorrekturStatus = ?") && s.contains("WHERE SeitenOCRID = ?")
                && !s.contains("Dateiname = ?")), "Aenderung nur ueber SeitenOCRID");
        assertTrue(f.ereignisse.contains("commit"));
        assertFalse(k.schreibjournal().istGesperrt());
    }

    @Test
    void txtImportOhneEindeutigesMappingBrichtOhneDatenaenderungAb() throws Exception {
        SchreibFake f = ocrFake();
        SicherheitsKontext k = starteKorrektur(f, "OCR_IMPORT,OCR_ORIGINAL_ERSETZEN");
        SeitenOCRRepository repo = new SeitenOCRRepository();
        Map<String, List<List<Map<String, Object>>>> faelle = new java.util.LinkedHashMap<>();
        faelle.put("keinen Eintrag", List.of(List.of(mapping(2, "andere.jpg", 2)), List.of()));
        faelle.put("mehrdeutige Zuordnung", List.of(List.of(mapping(1, "s1.jpg", 1), mapping(2, " S1.jpg", 2)),
                List.of(mapping(1, "s1.jpg", 1))));
        faelle.put("keinen gueltigen BildIndex", List.of(List.of(mapping(1, "s1.jpg", null)), List.of(mapping(1, "s1.jpg", null))));

        for (Map.Entry<String, List<List<Map<String, Object>>>> fall : faelle.entrySet()) {
            bestand(f, fall.getValue().get(0), fall.getValue().get(1), List.of(ocrZeile(10, "s1.jpg")),
                    List.of(ocrZeile(10, "s1.jpg")));
            for (boolean ersetzen : new boolean[]{false, true}) {
                pruefeAbbruchOhneAenderung(f, repo, "s1.jpg", ersetzen, fall.getKey());
            }
        }
        assertFalse(k.schreibjournal().istGesperrt(), "Ablehnung sperrt das Journal nicht");
    }

    /**
     * ORD-SEC-02c.6h: genau ein kollationsgleicher, aber nicht identischer Treffer ('strasse.jpg' fuer
     * 'straße.jpg') wird weder im Mapping noch bei der OCR-Zeile akzeptiert, auch nicht bei der
     * Originalersetzung; es wird nichts geschrieben und kein fremder Datensatz gesichert oder geaendert.
     */
    @Test
    void kollationsgleicherFremdtrefferWirdBeiImportUndOriginalersetzungAbgewiesen() throws Exception {
        SchreibFake f = ocrFake();
        SicherheitsKontext k = starteKorrektur(f, "OCR_IMPORT,OCR_ORIGINAL_ERSETZEN");
        SeitenOCRRepository repo = new SeitenOCRRepository();
        String datei = "straße.jpg";

        // a) Mapping: einziger Datenbanktreffer ist eine fremde Datei
        bestand(f, List.of(mapping(5, "strasse.jpg", 5)), List.of(mapping(5, "strasse.jpg", 5)), List.of(), List.of());
        for (boolean ersetzen : new boolean[]{false, true}) {
            pruefeAbbruchOhneAenderung(f, repo, datei, ersetzen, "kollationsgleich, nicht identisch");
        }

        // b) OCR-Zeile: Mapping identisch, einziger OCR-Treffer der Datenbank ist eine fremde Datei
        bestand(f, List.of(mapping(4, datei, 4)), List.of(mapping(4, datei, 4)),
                List.of(ocrZeile(20, "strasse.jpg")), List.of(ocrZeile(20, "strasse.jpg")));
        f.zeilen.put("SELECT OCRText FROM dbo.SeitenOCR", List.of(zeile("OCRText", "fremdes Original")));
        for (boolean ersetzen : new boolean[]{false, true}) {
            int vorher = f.sqlTexte.size();
            pruefeAbbruchOhneAenderung(f, repo, datei, ersetzen, "kollationsgleich, nicht identisch");
            List<String> neu = f.sqlTexte.subList(vorher, f.sqlTexte.size());
            assertTrue(neu.stream().noneMatch(s -> s.startsWith("SELECT * FROM dbo.SeitenOCR")
                    || s.contains("UPDATE dbo.SeitenOCR") || s.contains("INSERT INTO dbo.SeitenOCR")), neu.toString());
        }
        assertFalse(Files.readString(k.schreibjournal().aktuelleDatei()).contains("fremdes Original"),
                "kein Vorher-Wert des fremden Datensatzes");
        assertFalse(k.schreibjournal().istGesperrt(), "Ablehnung sperrt das Journal nicht");
    }

    private static void pruefeAbbruchOhneAenderung(SchreibFake f, SeitenOCRRepository repo, String datei, boolean ersetzen,
                                                   String erwartet) {
        f.ausfuehrungen.clear();
        f.ereignisse.clear();
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> {
            if (ersetzen) {
                repo.ersetzeOriginalOcr(txtSeite(datei, 0), null);
            } else {
                repo.importiereTxt(txtSeite(datei, 0));
            }
        });
        assertTrue(sf.getMessage().contains(erwartet) && sf.getMessage().contains("nichts gespeichert"), sf.getMessage());
        assertTrue(f.ausfuehrungen.isEmpty(), "keine Aenderung: " + f.ausfuehrungen);
        assertTrue(f.ereignisse.contains("rollback") && !f.ereignisse.contains("commit"), f.ereignisse.toString());
    }

    /**
     * ORD-DATA-01b (ersetzt die SEC-02-Festschreibung "Downloadpfad unveraendert"): Der Download verwendet
     * dieselbe Identitaetsregel wie der TXT-Import; ohne eindeutigen Mapping-Eintrag wird nichts gespeichert,
     * neue Zeilen erhalten den Mapping-Index statt des uebergebenen Werts.
     */
    @Test
    void downloadImportVerwendetDieEindeutigeMappingZuordnung() throws Exception {
        SchreibFake f = ocrFake();
        starteKorrektur(f, "OCR_IMPORT");
        SchreibFehler sf = assertThrows(SchreibFehler.class,
                () -> new SeitenOCRRepository().insertOrUpdate(txtSeite("d.jpg", 7)));
        assertTrue(sf.getMessage().contains("keinen Eintrag"), sf.getMessage());
        assertTrue(f.ausfuehrungen.isEmpty(), "ohne Mapping nichts gespeichert: " + f.ausfuehrungen);

        List<Map<String, Object>> band = List.of(mapping(4, "d.jpg", 4));
        bestand(f, band, List.of(band.get(0)), List.of(), List.of());
        assertEquals(SeitenOCRRepository.ImportErgebnis.NEU, new SeitenOCRRepository().insertOrUpdate(txtSeite("d.jpg", 7)));
        assertTrue(letzteAusfuehrung(f, "INSERT INTO dbo.SeitenOCR").startsWith("INSERT INTO dbo.SeitenOCR [1, 4, d.jpg"),
                letzteAusfuehrung(f, "INSERT INTO dbo.SeitenOCR"));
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
