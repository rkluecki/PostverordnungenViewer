package de.kluecki.ordinata.security;

import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import de.kluecki.db.repository.HeftEintragRepository;
import de.kluecki.db.repository.HeftRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ORD-NAV-04.3 – Schreibabnahme der Überschneidungsprüfung D1 (D1a–D1d) und der Erfassung gegen einen echten
 * SQL Server, einschließlich der tatsächlichen Sperrwirkung bei konkurrierenden Sitzungen.
 *
 * <p>Nur gegen die temporäre Testdatenbank {@code QuellenDB_TMP_R06} mit den NAV-Testdaten
 * ({@code werkzeuge-manuell/ORD-NAV-04.3_Testumgebung_einrichten_Admin.ps1}). Aufruf:
 * {@code mvnw.cmd -B -o test -Ptemptest -Dtest=Nav04SqlServerTest "-Dordinata.testkonfiguration=<Pfad>"}.
 * Ohne Testkonfiguration wird der Test übersprungen; der Standardlauf schließt {@code tempTest} aus.
 *
 * <p>Band 1846 „NAV Testband D1“: Heft I (1–6), Heft III (13–20); Testhefte heißen „T-…“ und werden nach jedem
 * Test direkt per SQL entfernt. Band 1847 „NAV Testband Alt“: Heft A (1–8), Heft B (5–12) als Altkonflikt;
 * Heft B wird nach jedem Test per SQL auf 5–12 zurückgesetzt.
 */
@Tag("tempTest")
class Nav04SqlServerTest {
    private static final String ZIEL = "QuellenDB_TMP_R06";
    private static final String LESEN = "Ordinata_TMP_R06_Lesen";
    private static final String SCHREIBEN = "Ordinata_TMP_R06_Schreiben";
    private static final String PROD_GUID = "EDD25FC7-A58A-4D81-9B3F-33049090C499";
    /** Dauer, die die fremde Sitzung die Bandsperre mindestens hält. */
    private static final long HALTEZEIT_MS = 1500;

    private static SicherheitsKontext kontext;
    private static SicherheitsKonfiguration konfiguration;
    private static int bandD1;
    private static int bandAlt;
    private static int heftI;
    private static int heftIII;
    private static int heftA;
    private static int heftB;

    private final HeftRepository hefte = new HeftRepository();

    @BeforeAll
    static void start() throws Exception {
        String datei = System.getProperty("ordinata.testkonfiguration");
        org.junit.jupiter.api.Assumptions.assumeTrue(datei != null && !datei.isBlank(), "Keine Testkonfiguration");
        Path pfad = Path.of(datei);
        konfiguration = KonfigurationLader.lade(pfad);
        assertEquals(ZIEL, konfiguration.datenbankName());
        assertEquals(LESEN, konfiguration.anmeldung());
        assertNotEquals(PROD_GUID, konfiguration.datenbankGuid().toUpperCase());
        assertTrue(konfiguration.freigabeEinstiege().containsAll(List.of(Schreibeinstieg.HEFT_ANLEGEN,
                Schreibeinstieg.HEFT_AENDERN, Schreibeinstieg.HEFTEINTRAG_ANLEGEN)), "NAV-Einstiege freigegeben");
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        kontext = SicherheitsStart.starte(pfad, new WindowsAnmeldeinformationen(), VerbindungsFabrik.TREIBER,
                Clock.systemDefaultZone());
        assertEquals(ZIEL, kontext.identitaet().datenbank());
        assertTrue(konfiguration.datenbankGuid().equalsIgnoreCase(kontext.identitaet().datenbankGuid()));
        assertEquals(Betriebsmodus.KORREKTUR, kontext.modus(), () -> kontext.warnungen().toString());
        try (var conn = lesen()) {
            assertEquals(LESEN, DatenbankIdentitaet.lese(conn).anmeldung());
            bandD1 = zahl(conn, "SELECT QuelleID FROM dbo.Quelle WHERE Land = N'NAV-Testgebiet' AND Jahr = 1846");
            bandAlt = zahl(conn, "SELECT QuelleID FROM dbo.Quelle WHERE Land = N'NAV-Testgebiet' AND Jahr = 1847");
            heftI = zahl(conn, "SELECT HeftID FROM dbo.Heft WHERE BandID = " + bandD1 + " AND HeftNummer = N'I'");
            heftIII = zahl(conn, "SELECT HeftID FROM dbo.Heft WHERE BandID = " + bandD1 + " AND HeftNummer = N'III'");
            heftA = zahl(conn, "SELECT HeftID FROM dbo.Heft WHERE BandID = " + bandAlt + " AND HeftNummer = N'A'");
            heftB = zahl(conn, "SELECT HeftID FROM dbo.Heft WHERE BandID = " + bandAlt + " AND HeftNummer = N'B'");
        }
        aufraeumen();
    }

    @AfterAll
    static void ende() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    @AfterEach
    void zuruecksetzen() throws Exception {
        aufraeumen();
    }

    /** Entfernt Testhefte (ohne Einträge) und setzt den Altkonflikt zurück; direkt per SQL im Testziel. */
    private static void aufraeumen() throws SQLException {
        if (kontext == null) return;
        try (var conn = kontext.verbindungsFabrik().oeffneSchreibend()) {
            assertEquals(ZIEL, DatenbankIdentitaet.lese(conn).datenbank());
            try (var a = conn.prepareStatement("DELETE h FROM dbo.Heft h WHERE h.BandID IN (?, ?) AND h.HeftNummer LIKE N'T-%' "
                    + "AND NOT EXISTS (SELECT 1 FROM dbo.HeftEintrag e WHERE e.HeftID = h.HeftID)");
                 var b = conn.prepareStatement("UPDATE dbo.Heft SET SeiteVon = 5, SeiteBis = 12, Ort = NULL, "
                         + "MappingIDVon = (SELECT MappingID FROM dbo.SeitenMapping WHERE BandID = ? AND BildIndex = 5), "
                         + "MappingIDBis = (SELECT MappingID FROM dbo.SeitenMapping WHERE BandID = ? AND BildIndex = 12) "
                         + "WHERE HeftID = ?")) {
                a.setInt(1, bandD1);
                a.setInt(2, bandAlt);
                a.executeUpdate();
                b.setInt(1, bandAlt);
                b.setInt(2, bandAlt);
                b.setInt(3, heftB);
                assertEquals(1, b.executeUpdate());
            }
        }
    }

    // ------------------------------------------------------------------ J: Anlegen (AK46–AK52, AK54, AK55)

    @Test
    void ak46RegulaeresHeftWirdOhneRueckfrageGespeichert() throws Exception {
        hefte.insert(heft(bandD1, "T-II", 7, 12));
        assertEquals(List.of("I 1-6", "T-II 7-12", "III 13-20"), bestand(bandD1));
    }

    @Test
    void ak47UndAk55UebergangsseiteNurMitBestaetigung() throws Exception {
        int vorher = vorkommen("Uebergangsseite bestaetigt: UEBERGANGSSEITE HeftID " + heftI + " S. 6-6");
        String text = meldung(() -> hefte.insert(heft(bandD1, "T-II", 6, 12)));
        assertTrue(text.contains("Heft I (S. 1–6)") && text.contains("S. 6"), text);
        assertEquals(List.of("I 1-6", "III 13-20"), bestand(bandD1), "kein Datensatz ohne Bestätigung");
        hefte.insert(heft(bandD1, "T-II", 6, 12), uebergang(heftI, 6));
        assertEquals(List.of("I 1-6", "T-II 6-12", "III 13-20"), bestand(bandD1));
        assertEquals(vorher + 1, vorkommen("Uebergangsseite bestaetigt: UEBERGANGSSEITE HeftID " + heftI + " S. 6-6"),
                "Bestätigung im Journal");
    }

    @Test
    void ak48EineBestaetigungFuerBeideUebergangsseiten() throws Exception {
        hefte.insert(heft(bandD1, "T-II", 6, 13), uebergang(heftI, 6) + "; " + uebergang(heftIII, 13));
        assertEquals(List.of("I 1-6", "T-II 6-13", "III 13-20"), bestand(bandD1));
    }

    @Test
    void ak49Bis52Und54SperrenAuchMitBestaetigung() throws Exception {
        assertTrue(meldung(() -> hefte.insert(heft(bandD1, "T-X", 5, 12), JEDE)).contains("in 2 Seiten (S. 5–6)"));
        assertTrue(meldung(() -> hefte.insert(heft(bandD1, "T-X", 14, 16), JEDE)).contains("Heft III"));
        assertTrue(meldung(() -> hefte.insert(heft(bandD1, "T-X", 10, 22), JEDE)).contains("Heft III"));
        assertTrue(meldung(() -> hefte.insert(heft(bandD1, "T-X", 13, 20), JEDE)).contains("denselben Bereich"));
        assertTrue(meldung(() -> hefte.insert(heft(bandD1, "T-X", 6, 0), JEDE)).contains("liegt vollständig in Heft I"));
        String mehrere = meldung(() -> hefte.insert(heft(bandD1, "T-X", 4, 15), JEDE));
        assertTrue(mehrere.contains("Heft I (S. 1–6)") && mehrere.contains("Heft III (S. 13–20)"), mehrere);
        assertEquals(List.of("I 1-6", "III 13-20"), bestand(bandD1), "keine Sperre hat geschrieben");
    }

    // ------------------------------------------------------------------ J/L: Ändern (AK53, AK61–AK63)

    @Test
    void ak53AendernUnterliegtDenselbenRegeln() throws Exception {
        hefte.insert(heft(bandD1, "T-II", 7, 12));
        Heft geaendert = lade(bandD1, "T-II");
        geaendert.setSeiteVon(6);
        assertTrue(meldung(() -> hefte.update(geaendert)).contains("nicht bestätigt"));
        hefte.update(geaendert, uebergang(heftI, 6));
        geaendert.setSeiteVon(5);
        assertTrue(meldung(() -> hefte.update(geaendert, JEDE)).contains("in 2 Seiten"));
        Heft nurOrt = lade(bandD1, "T-II");
        nurOrt.setOrt("Testort");
        hefte.update(nurOrt);
        assertEquals(List.of("I 1-6", "T-II 6-12", "III 13-20"), bestand(bandD1));
    }

    @Test
    void ak61AltkonfliktBleibtBeiAenderungOhneSeitenbereich() throws Exception {
        int vorher = vorkommen(D1D);
        Heft b = lade(bandAlt, "B");
        b.setOrt("Nur Ort geaendert");
        hefte.update(b);
        assertEquals(List.of("A 1-8", "B 5-12"), bestand(bandAlt), "Konflikt und Bereiche unverändert");
        assertEquals("Nur Ort geaendert", lade(bandAlt, "B").getOrt());
        assertEquals(vorher + 1, vorkommen(D1D));
    }

    @Test
    void ak62GeaenderterBereichMussDenAltkonfliktBeheben() throws Exception {
        Heft b = lade(bandAlt, "B");
        b.setSeiteVon(6);
        assertTrue(meldung(() -> hefte.update(b, JEDE)).contains("Heft A"), "Konflikt besteht fort");
        b.setSeiteVon(8);
        assertTrue(meldung(() -> hefte.update(b)).contains("nicht bestätigt"), "verbleibende Übergangsseite");
        b.setSeiteVon(9);
        hefte.update(b);
        assertEquals(List.of("A 1-8", "B 9-12"), bestand(bandAlt));
    }

    @Test
    void ak63LeereEndseiteGleichAnfangsseiteGiltAlsUnveraendert() throws Exception {
        hefte.insert(heft(bandD1, "T-E", 25, 0));
        int vorher = vorkommen(D1D);
        Heft e = lade(bandD1, "T-E");
        e.setSeiteBis(25);
        e.setOrt("Endseite gesetzt");
        hefte.update(e);
        assertEquals(vorher + 1, vorkommen(D1D));
        assertEquals("Endseite gesetzt", lade(bandD1, "T-E").getOrt());
    }

    // ------------------------------------------------------------------ Erfassung von Hefteinträgen (K3, S5)

    @Test
    void hefteintragWirdImHeftErfasstUndAusserhalbAbgelehnt() throws Exception {
        var repo = new HeftEintragRepository();
        int vorher = repo.findByHeft(heftI).size();
        repo.insert(eintrag(heftI, "NAV-Testeintrag", 2, 3));
        assertEquals(vorher + 1, repo.findByHeft(heftI).size());
        assertThrows(Exception.class, () -> repo.insert(eintrag(heftI, "NAV-ausserhalb", 7, 8)));
        assertEquals(vorher + 1, repo.findByHeft(heftI).size(), "Elternprüfung im Repository (S5)");
    }

    // ------------------------------------------------------------------ Konkurrenz: echte SQL-Server-Sperre

    /**
     * Eine fremde Sitzung (wie SSMS) hält die Bandzeile mit derselben Sperre wie {@code sichereBand} und legt Heft
     * T-FREMD (7–12) an. Ordinata speichert gleichzeitig T-A (8–12): Es muss an der Bandsperre warten, nach dem
     * Commit der fremden Sitzung den neuen Stand lesen und ablehnen. Es entsteht keine Überschneidung.
     */
    @Test
    void konkurrenzFremdeSitzungUnterBandsperreFuehrtZurAblehnung() throws Exception {
        try (var pool = Executors.newSingleThreadExecutor();
             var fremd = kontext.verbindungsFabrik().oeffneSchreibend()) {
            fremd.setAutoCommit(false);
            try {
                sperreBand(fremd, bandD1);
                fuegeEin(fremd, bandD1, "T-FREMD", 7, 12);
                long beginn = System.nanoTime();
                var ordinata = pool.submit(() -> {
                    hefte.insert(heft(bandD1, "T-A", 8, 12));
                    return null;
                });
                assertThrows(TimeoutException.class, () -> ordinata.get(HALTEZEIT_MS, TimeUnit.MILLISECONDS),
                        "Ordinata muss an der Bandsperre warten");
                fremd.commit();
                var fehler = assertThrows(ExecutionException.class, () -> ordinata.get(30, TimeUnit.SECONDS));
                long gewartet = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - beginn);
                assertInstanceOf(SchreibFehler.class, fehler.getCause());
                assertTrue(fehler.getCause().getMessage().contains("Heft T-FREMD (S. 7–12)"), fehler.getCause()::getMessage);
                assertTrue(gewartet >= HALTEZEIT_MS, "Wartezeit " + gewartet + " ms");
                System.out.printf("NAV-04.3 Konkurrenz: Ordinata wartete %d ms an der Bandsperre%n", gewartet);
            } finally {
                fremd.rollback();
            }
        }
        assertEquals(List.of("I 1-6", "T-FREMD 7-12", "III 13-20"), bestand(bandD1), "keine Überschneidung entstanden");
    }

    /**
     * Gegenprobe: Hält die fremde Sitzung die Sperre ohne zu schreiben und bricht ab, speichert Ordinata nach der
     * Freigabe regulär. Das Warten ist also die Sperre und kein Fehler; es gibt keinen Deadlock.
     */
    @Test
    void konkurrenzGegenprobeNachFreigabeOhneFremdaenderungWirdGespeichert() throws Exception {
        try (var pool = Executors.newSingleThreadExecutor();
             var fremd = kontext.verbindungsFabrik().oeffneSchreibend()) {
            fremd.setAutoCommit(false);
            try {
                sperreBand(fremd, bandD1);
                var ordinata = pool.submit(() -> {
                    hefte.insert(heft(bandD1, "T-A", 8, 12));
                    return null;
                });
                assertThrows(TimeoutException.class, () -> ordinata.get(HALTEZEIT_MS, TimeUnit.MILLISECONDS));
                fremd.rollback();
                ordinata.get(30, TimeUnit.SECONDS);
            } finally {
                fremd.rollback();
            }
        }
        assertEquals(List.of("I 1-6", "T-A 8-12", "III 13-20"), bestand(bandD1));
    }

    /**
     * Umgekehrte Richtung: Hält eine Sitzung die Prüfsperre der Überschneidungsprüfung (wörtlich die Abfrage von
     * {@code leseAlleGesperrt}, UPDLOCK und HOLDLOCK), muss ein fremdes Einfügen in denselben Band warten
     * (Schlüsselbereichssperre). Der Prüfstand ist damit bis zum Commit stabil, auch für Sitzungen, die die
     * Bandsperre nicht beachten.
     */
    @Test
    void konkurrenzGesperrteHeftleseSperreBlockiertFremdesEinfuegen() throws Exception {
        try (var pool = Executors.newSingleThreadExecutor();
             var pruefer = kontext.verbindungsFabrik().oeffneSchreibend();
             var fremd = kontext.verbindungsFabrik().oeffneSchreibend()) {
            pruefer.setAutoCommit(false);
            fremd.setAutoCommit(false);
            try {
                try (var ps = pruefer.prepareStatement(
                        "SELECT HeftID, HeftNummer, SeiteVon, SeiteBis FROM dbo.Heft WITH (UPDLOCK, HOLDLOCK) "
                                + "WHERE BandID = ? AND HeftID <> ?")) {   // wörtlich wie leseAlleGesperrt
                    ps.setInt(1, bandD1);
                    ps.setInt(2, 0);
                    try (var rs = ps.executeQuery()) {
                        while (rs.next()) { /* Sperren aufbauen */ }
                    }
                }
                var einfuegen = pool.submit(() -> {
                    fuegeEin(fremd, bandD1, "T-FREMD", 21, 22);
                    return null;
                });
                assertThrows(TimeoutException.class, () -> einfuegen.get(HALTEZEIT_MS, TimeUnit.MILLISECONDS),
                        "fremdes Einfügen in den Band muss auf die Prüfsperre warten");
                pruefer.rollback();
                einfuegen.get(30, TimeUnit.SECONDS);
                fremd.rollback();
            } finally {
                pruefer.rollback();
                fremd.rollback();
            }
        }
        assertEquals(List.of("I 1-6", "III 13-20"), bestand(bandD1));
    }

    // ------------------------------------------------------------------ ORD-NAV-04.4 (R1): gebundene Bestätigung

    @Test
    void r1BestaetigungFuerAndereKonflikteWirdAbgelehnt() throws Exception {
        String text = meldung(() -> hefte.insert(heft(bandD1, "T-II", 6, 13), uebergang(heftI, 6)));
        assertTrue(text.contains("seit der Bestätigung geändert") && text.contains("Heft III"), text);
        assertEquals(List.of("I 1-6", "III 13-20"), bestand(bandD1));
    }

    /**
     * Zwischen Rückfrage (S. 6 mit Heft I) und Speichern legt eine fremde Sitzung T-FREMD (9–12) an. Die alte
     * Bestätigung deckt die neue Übergangsseite S. 9 nicht: Ablehnung; erst die erneute Bestätigung speichert.
     */
    @Test
    void r1NeuerKonfliktDurchFremdeSitzungVerlangtErneuteBestaetigung() throws Exception {
        String angezeigt = uebergang(heftI, 6);
        try (var fremd = kontext.verbindungsFabrik().oeffneSchreibend()) {
            fuegeEin(fremd, bandD1, "T-FREMD", 9, 12);   // Autocommit
        }
        String text = meldung(() -> hefte.insert(heft(bandD1, "T-II", 6, 9), angezeigt));
        assertTrue(text.contains("Heft T-FREMD (S. 9–12)") && text.contains("neu bestätigen"), text);
        assertEquals(List.of("I 1-6", "T-FREMD 9-12", "III 13-20"), bestand(bandD1));
        int fremdId;
        try (var conn = lesen()) {
            fremdId = zahl(conn, "SELECT HeftID FROM dbo.Heft WHERE BandID = " + bandD1 + " AND HeftNummer = N'T-FREMD'");
        }
        hefte.insert(heft(bandD1, "T-II", 6, 9), angezeigt + "; " + uebergang(fremdId, 9));
        assertEquals(List.of("I 1-6", "T-II 6-9", "T-FREMD 9-12", "III 13-20"), bestand(bandD1));
    }

    // ------------------------------------------------------------------ Hilfen

    /** Nicht passende Bestätigung: Sperren bleiben trotzdem gesperrt. */
    private static final String JEDE = "UEBERGANGSSEITE HeftID 0 S. 0-0";

    private static String uebergang(int heftId, int seite) {
        return "UEBERGANGSSEITE HeftID " + heftId + " S. " + seite + "-" + seite;
    }

    private static void sperreBand(Connection conn, int band) throws SQLException {
        try (var ps = conn.prepareStatement("SELECT QuelleID FROM dbo.Quelle WITH (UPDLOCK, HOLDLOCK) WHERE QuelleID = ?")) {
            ps.setInt(1, band);
            try (var rs = ps.executeQuery()) {
                assertTrue(rs.next(), "Band vorhanden");
            }
        }
    }

    private static void fuegeEin(Connection conn, int band, String nummer, int von, int bis) throws SQLException {
        try (var ps = conn.prepareStatement("INSERT dbo.Heft (BandID, HeftNummer, SeiteVon, SeiteBis, MappingIDVon, MappingIDBis) "
                + "VALUES (?, ?, ?, ?, (SELECT MappingID FROM dbo.SeitenMapping WHERE BandID = ? AND BildIndex = ?), "
                + "(SELECT MappingID FROM dbo.SeitenMapping WHERE BandID = ? AND BildIndex = ?))")) {
            ps.setInt(1, band);
            ps.setString(2, nummer);
            ps.setInt(3, von);
            ps.setInt(4, bis);
            ps.setInt(5, band);
            ps.setInt(6, von);
            ps.setInt(7, band);
            ps.setInt(8, bis);
            assertEquals(1, ps.executeUpdate());
        }
    }

    private static Heft heft(int band, String nummer, int von, int bis) {
        Heft h = new Heft();
        h.setBandID(band);
        h.setHeftNummer(nummer);
        h.setSeiteVon(von);
        h.setSeiteBis(bis);
        h.setIstAktiv(true);
        return h;
    }

    private static HeftEintrag eintrag(int heft, String titel, int von, int bis) throws SQLException {
        HeftEintrag e = new HeftEintrag();
        e.setHeftID(heft);
        e.setBandID(bandD1);
        e.setTitel(titel);
        e.setSeiteVon(von);
        e.setSeiteBis(bis);
        try (var conn = lesen()) {
            e.setHeftEintragTypID(zahl(conn, "SELECT MIN(HeftEintragTypID) FROM dbo.HeftEintragTyp"));
        }
        return e;
    }

    private Heft lade(int band, String nummer) {
        return hefte.findByBand(band).stream().filter(h -> nummer.equals(h.getHeftNummer())).findFirst()
                .orElseThrow(() -> new AssertionError("Heft " + nummer + " fehlt"));
    }

    /** Bestand des Bands als „Nummer Von-Bis“, nach Anfangsseite und Nummer sortiert, frisch gelesen. */
    private static List<String> bestand(int band) throws SQLException {
        List<String> zeilen = new ArrayList<>();
        try (var conn = lesen(); PreparedStatement ps = conn.prepareStatement(
                "SELECT HeftNummer, SeiteVon, ISNULL(SeiteBis, SeiteVon) FROM dbo.Heft WHERE BandID = ? "
                        + "ORDER BY SeiteVon, HeftNummer")) {
            ps.setInt(1, band);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) zeilen.add(rs.getString(1) + " " + rs.getInt(2) + "-" + rs.getInt(3));
            }
        }
        return zeilen;
    }

    private static final String D1D = "Seitenbereich unveraendert: keine Ueberschneidungspruefung (D1d)";

    /** Anzahl der Vorkommen im aktuellen Schreibjournal (Zuwachs je Test, unabhängig von früheren Läufen). */
    private static int vorkommen(String text) throws Exception {
        Path datei = kontext.schreibjournal().aktuelleDatei();
        if (datei == null || !Files.exists(datei)) return 0;
        String inhalt = Files.readString(datei);
        int n = 0;
        for (int i = inhalt.indexOf(text); i >= 0; i = inhalt.indexOf(text, i + text.length())) n++;
        return n;
    }

    private static String meldung(ThrowingRunnable aufruf) {
        return assertThrows(SchreibFehler.class, aufruf::run).getMessage();
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static int zahl(Connection conn, String sql) throws SQLException {
        try (var st = conn.createStatement(); var rs = st.executeQuery(sql)) {
            assertTrue(rs.next(), sql);
            return rs.getInt(1);
        }
    }

    private static Connection lesen() throws SQLException {
        var z = new WindowsAnmeldeinformationen().lese(konfiguration.zugangsdatenZiel());
        var props = new Properties();
        props.setProperty("user", LESEN);
        char[] passwort = z.passwortKopie();
        try {
            props.setProperty("password", new String(passwort));
            return VerbindungsFabrik.TREIBER.verbinde(kontext.verbindungsFabrik().urlOhneGeheimnisse(), props);
        } finally {
            props.clear();
            Arrays.fill(passwort, '\0');
            z.loeschen();
        }
    }
}
