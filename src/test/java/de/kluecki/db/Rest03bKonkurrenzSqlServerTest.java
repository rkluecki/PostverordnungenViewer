package de.kluecki.db;

import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import de.kluecki.db.repository.HeftEintragRepository;
import de.kluecki.db.repository.HeftRepository;
import de.kluecki.db.repository.InhaltseinheitRepository;
import de.kluecki.db.repository.QuelleRepository;
import de.kluecki.db.repository.SeitenMappingRepository;
import de.kluecki.ordinata.security.D4aTestzugang;
import de.kluecki.ordinata.security.SicherheitsKonfiguration;
import de.kluecki.ordinata.security.SicherheitsKontext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-REST-03b – vorbereiteter Konkurrenznachweis (NOCH NICHT AUSGEFUEHRT) fuer die Nummernpruefung
 * {@code pruefeNummerFrei} gegen einen realen SQL Server.
 *
 * <p>Ordinata selbst laesst je Datenbank nur eine schreibende Instanz und darin nur einen Schreibvorgang zu.
 * Die konkurrierende Seite ("Halter") ist deshalb eine eigene Sitzung der Testanmeldung, die exakt die
 * Sperrabfrage der Anwendung verwendet ({@code SELECT InhaltseinheitID FROM dbo.Inhaltseinheit WITH (UPDLOCK,
 * HOLDLOCK) WHERE HeftEintragID = ? AND LfdNr = ?}) und danach die Nummer belegt.
 *
 * <p>Aufruf nur gegen eine isolierte, migrierte Testdatenbank {@code QuellenDB_TMP_*}:
 * {@code mvnw.cmd -B test -Ptemptest -Dtest=Rest03bKonkurrenzSqlServerTest
 * "-Dordinata.testkonfiguration=<Pfad>" -Dordinata.rest03b.konkurrenz=JA [-Dordinata.rest03b.dmv=JA]}.
 */
@Tag("tempTest")
class Rest03bKonkurrenzSqlServerTest {

    private static final String SPERRABFRAGE =
            "SELECT InhaltseinheitID FROM dbo.Inhaltseinheit WITH (UPDLOCK, HOLDLOCK) WHERE HeftEintragID = ? AND LfdNr = ?";
    private static final String LAUF = String.valueOf(System.currentTimeMillis());
    private static final long WARTEZEIT_MS = 3000;
    private static SicherheitsKontext kontext;
    private static int jahr = 1650;

    private final InhaltseinheitRepository inhalte = new InhaltseinheitRepository();

    @BeforeAll
    static void starte() {
        String pfad = System.getProperty("ordinata.testkonfiguration");
        Assumptions.assumeTrue(pfad != null && !pfad.isBlank(), "Keine Testkonfiguration");
        Assumptions.assumeTrue("JA".equals(System.getProperty("ordinata.rest03b.konkurrenz")),
                "Konkurrenztest nur auf ausdruecklichen Aufruf");
        SicherheitsKonfiguration k = D4aTestzugang.lade(Path.of(pfad));
        assertTrue(k.datenbankName().startsWith("QuellenDB_TMP_"), "nur gegen eine Testdatenbank QuellenDB_TMP_*");
        kontext = D4aTestzugang.starte(Path.of(pfad));
        assertEquals(k.datenbankName(), kontext.identitaet().datenbank());
        assertTrue(k.datenbankGuid().equalsIgnoreCase(kontext.identitaet().datenbankGuid()), "Ziel-GUID bestaetigt");
        assertTrue(kontext.hatStabilesSeitenschema(), "migriertes Schema (MappingID-Spalten) erforderlich");
    }

    @AfterAll
    static void beende() {
        D4aTestzugang.beende();
    }

    // ------------------------------------------------------------------ Testbestand (synthetisch, je Test eigen)

    private record Bestand(int heftEintrag, int x, int y) {
    }

    /** Band mit Grundmapping, Heft, Hefteintrag und zwei Inhaltseinheiten X (Nr. 1) und Y (Nr. 5). */
    private Bestand bestand(String test) throws Exception {
        int band;
        synchronized (Rest03bKonkurrenzSqlServerTest.class) {
            band = new QuelleRepository().insertBand("R03B-" + test + "-" + LAUF, jahr++);
        }
        new SeitenMappingRepository().initialisiereGrundmappingFuerBand(band,
                List.of(test + "-" + LAUF + "-01.jpg", test + "-" + LAUF + "-02.jpg", test + "-" + LAUF + "-03.jpg"));
        HeftRepository hefte = new HeftRepository();
        Heft h = new Heft();
        h.setBandID(band);
        h.setHeftNummer(test);
        h.setSeiteVon(1);
        h.setSeiteBis(3);
        h.setIstAktiv(true);
        hefte.insert(h);
        int heftId = hefte.findByBand(band).stream().filter(x -> test.equals(x.getHeftNummer())).findFirst()
                .orElseThrow().getHeftID();
        HeftEintragRepository eintraege = new HeftEintragRepository();
        HeftEintrag e = new HeftEintrag();
        e.setHeftID(heftId);
        e.setHeftEintragTypID(1);
        e.setTitel(test + "-Eintrag");
        e.setSeiteVon(1);
        e.setSeiteBis(3);
        eintraege.insert(e);
        int eintrag = eintraege.findByHeft(heftId).stream().filter(x -> (test + "-Eintrag").equals(x.getTitel()))
                .findFirst().orElseThrow().getHeftEintragID();
        int typ = inhaltstyp();
        inhalte.insert(eintrag, 1, test + "-X", typ, 1, null, null);
        inhalte.insert(eintrag, 5, test + "-Y", typ, 2, null, null);
        return new Bestand(eintrag, id(eintrag, 1), id(eintrag, 5));
    }

    private static int inhaltstyp() throws SQLException {
        List<Integer> t = ganzzahlen("SELECT MIN(InhaltstypID) FROM dbo.Inhaltstyp", null, null);
        assertFalse(t.isEmpty() || t.get(0) == null, "mindestens ein Inhaltstyp erforderlich");
        return t.get(0);
    }

    private static int id(int heftEintrag, int nr) throws SQLException {
        List<Integer> ids = ganzzahlen("SELECT InhaltseinheitID FROM dbo.Inhaltseinheit WHERE HeftEintragID = ? AND LfdNr = ?",
                heftEintrag, nr);
        assertEquals(1, ids.size(), "genau eine Inhaltseinheit Nr. " + nr);
        return ids.get(0);
    }

    private static List<Integer> belegungen(int heftEintrag, int nr) throws SQLException {
        return ganzzahlen("SELECT InhaltseinheitID FROM dbo.Inhaltseinheit WHERE HeftEintragID = ? AND LfdNr = ? "
                + "ORDER BY InhaltseinheitID", heftEintrag, nr);
    }

    private static List<Integer> ganzzahlen(String sql, Integer a, Integer b) throws SQLException {
        List<Integer> l = new ArrayList<>();
        try (Connection c = D4aTestzugang.schreibend(kontext); PreparedStatement ps = c.prepareStatement(sql)) {
            if (a != null) {
                ps.setInt(1, a);
            }
            if (b != null) {
                ps.setInt(2, b);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    l.add((Integer) rs.getObject(1));
                }
            }
        }
        return l;
    }

    /** Halter nimmt die Bereichssperre der Anwendung fuer (Hefteintrag, Nr.); die Nummer ist noch frei. */
    private static void sperreNummer(Connection halter, int heftEintrag, int nr) throws SQLException {
        halter.setAutoCommit(false);
        try (PreparedStatement ps = halter.prepareStatement(SPERRABFRAGE)) {
            ps.setInt(1, heftEintrag);
            ps.setInt(2, nr);
            try (ResultSet rs = ps.executeQuery()) {
                assertFalse(rs.next(), "Nummer " + nr + " ist zu Beginn frei");
            }
        }
    }

    /** Wartet die Anwendung tatsaechlich auf den Halter? Zeitnachweis, optional zusaetzlich ueber die DMV. */
    private static void pruefeBlockiert(Connection halter, CompletableFuture<?> vorgang) throws Exception {
        Thread.sleep(WARTEZEIT_MS);
        assertFalse(vorgang.isDone(), "der Anwendungsvorgang wartet auf die Sperre des Halters");
        if ("JA".equals(System.getProperty("ordinata.rest03b.dmv"))) {
            int spid;
            try (PreparedStatement ps = halter.prepareStatement("SELECT @@SPID"); ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                spid = rs.getInt(1);
            }
            List<Integer> n = ganzzahlen("SELECT COUNT(*) FROM sys.dm_exec_requests WHERE blocking_session_id = ?", spid, null);
            assertTrue(n.get(0) >= 1, "sys.dm_exec_requests: mindestens eine Sitzung von SPID " + spid + " blockiert");
        }
    }

    private static String meldung(Throwable t) {
        Throwable u = t instanceof ExecutionException && t.getCause() != null ? t.getCause() : t;
        return String.valueOf(u.getMessage());
    }

    // ------------------------------------------------------------------ K1: Anlegen gegen fremdes Umnummerieren

    @Test
    void k1AnlegenWartetAufFremdesUmnummerierenUndWirdDanachAbgewiesen() throws Exception {
        Bestand b = bestand("K1");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        CompletableFuture<Void> anlegen = null;
        try (Connection halter = D4aTestzugang.schreibend(kontext)) {
            sperreNummer(halter, b.heftEintrag(), 2);
            try (PreparedStatement ps = halter.prepareStatement("UPDATE dbo.Inhaltseinheit SET LfdNr = 2 WHERE InhaltseinheitID = ?")) {
                ps.setInt(1, b.y());
                assertEquals(1, ps.executeUpdate());
            }
            try {
                anlegen = CompletableFuture.runAsync(
                        () -> inhalte.insert(b.heftEintrag(), 2, "K1-neu", typOderFehler(), 3, null, null), pool);
                pruefeBlockiert(halter, anlegen);
                halter.commit();
                CompletableFuture<Void> a = anlegen;
                Exception fehler = org.junit.jupiter.api.Assertions.assertThrows(ExecutionException.class,
                        () -> a.get(60, TimeUnit.SECONDS));
                assertTrue(meldung(fehler).contains("bereits vergeben"), meldung(fehler));
            } finally {
                halter.rollback();
                warteAb(anlegen);
                pool.shutdown();
            }
        }
        assertEquals(List.of(b.y()), belegungen(b.heftEintrag(), 2), "genau eine Belegung der Nr. 2 (fremd umnummeriert)");
        assertFalse(kontext.schreibjournal().istGesperrt(), "kein offener Vorgang");
    }

    // ------------------------------------------------------------------ K2: Umnummerieren gegen fremdes Anlegen

    @Test
    void k2UmnummerierenWartetAufFremdesAnlegenUndWirdDanachAbgewiesen() throws Exception {
        Bestand b = bestand("K2");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        CompletableFuture<Void> umnummerieren = null;
        try (Connection halter = D4aTestzugang.schreibend(kontext)) {
            sperreNummer(halter, b.heftEintrag(), 3);
            try {
                umnummerieren = CompletableFuture.runAsync(() -> inhalte.update(b.x(), b.heftEintrag(), 1, 3,
                        "K2-X", typOderFehler(), 1, null, null), pool);
                pruefeBlockiert(halter, umnummerieren);
                // fremdes Anlegen der Nr. 3: Kopie einer gueltigen Zeile (erfuellt die Bereichs-CHECKs)
                try (PreparedStatement ps = halter.prepareStatement("""
                        INSERT INTO dbo.Inhaltseinheit (HeftEintragID, LfdNr, Ueberschrift, InhaltstypID, SeiteVon, SeiteBis,
                                                        Bemerkung, IstUnsicher, ErstelltAm, BandID, MappingIDVon, MappingIDBis)
                        SELECT HeftEintragID, 3, 'K2-fremd', InhaltstypID, SeiteVon, SeiteBis,
                               NULL, 0, SYSDATETIME(), BandID, MappingIDVon, MappingIDBis
                        FROM dbo.Inhaltseinheit WHERE InhaltseinheitID = ?""")) {
                    ps.setInt(1, b.y());
                    assertEquals(1, ps.executeUpdate());
                }
                halter.commit();
                CompletableFuture<Void> u = umnummerieren;
                Exception fehler = org.junit.jupiter.api.Assertions.assertThrows(ExecutionException.class,
                        () -> u.get(60, TimeUnit.SECONDS));
                assertTrue(meldung(fehler).contains("bereits vergeben"), meldung(fehler));
            } finally {
                halter.rollback();
                warteAb(umnummerieren);
                pool.shutdown();
            }
        }
        List<Integer> nr3 = belegungen(b.heftEintrag(), 3);
        assertEquals(1, nr3.size(), "genau eine Belegung der Nr. 3 (fremd angelegt)");
        assertFalse(nr3.contains(b.x()));
        assertEquals(List.of(b.x()), belegungen(b.heftEintrag(), 1), "X behaelt Nr. 1");
        assertFalse(kontext.schreibjournal().istGesperrt(), "kein offener Vorgang");
    }

    // ------------------------------------------------------------------ K3: Sperre allein weist nicht ab

    @Test
    void k3NachFreigabeOhneBelegungLaeuftDerWartendeVorgangDurch() throws Exception {
        Bestand b = bestand("K3");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        CompletableFuture<Void> umnummerieren = null;
        try (Connection halter = D4aTestzugang.schreibend(kontext)) {
            sperreNummer(halter, b.heftEintrag(), 4);
            try {
                umnummerieren = CompletableFuture.runAsync(() -> inhalte.update(b.x(), b.heftEintrag(), 1, 4,
                        "K3-X", typOderFehler(), 1, null, null), pool);
                pruefeBlockiert(halter, umnummerieren);
                halter.rollback();
                umnummerieren.get(60, TimeUnit.SECONDS);
            } finally {
                halter.rollback();
                warteAb(umnummerieren);
                pool.shutdown();
            }
        }
        assertEquals(List.of(b.x()), belegungen(b.heftEintrag(), 4), "genau eine Belegung der Nr. 4 (Anwendung)");
        assertFalse(kontext.schreibjournal().istGesperrt(), "kein offener Vorgang");
    }

    private static int typOderFehler() {
        try {
            return inhaltstyp();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void warteAb(CompletableFuture<?> vorgang) {
        if (vorgang == null) {
            return;
        }
        try {
            vorgang.get(60, TimeUnit.SECONDS);
        } catch (Exception ignoriert) {
            // Ergebnis oben geprueft; hier nur sicherstellen, dass kein Vorgang offen bleibt
        }
    }
}
