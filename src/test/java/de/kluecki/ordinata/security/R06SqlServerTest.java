package de.kluecki.ordinata.security;

import de.kluecki.db.model.OcrSeitenstand;
import de.kluecki.db.model.OcrSeitenstand.Aktion;
import de.kluecki.db.model.OcrSeitenstand.Auffaelligkeit;
import de.kluecki.db.model.OcrSeitenstand.Bewertung;
import de.kluecki.db.model.OcrSeitenstand.Qualitaet;
import de.kluecki.db.model.SeitenOCR;
import de.kluecki.db.repository.OcrArbeitsstandRepository;
import de.kluecki.db.repository.SeitenOCRRepository;
import de.kluecki.ocr.OcrStatus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Tag("tempTest")
class R06SqlServerTest {
    private static final String ZIEL = "QuellenDB_TMP_R06";
    private static final String LESEN = "Ordinata_TMP_R06_Lesen";
    private static final String SCHREIBEN = "Ordinata_TMP_R06_Schreiben";
    private static final Bewertung BEWERTUNG = new Bewertung(Qualitaet.GUT, Auffaelligkeit.SONSTIGES, "ä".repeat(900));
    private static SicherheitsKontext kontext;
    private static SicherheitsKonfiguration konfiguration;
    private static Path pfad;
    private final OcrArbeitsstandRepository arbeit = new OcrArbeitsstandRepository();
    private final SeitenOCRRepository ocr = new SeitenOCRRepository();

    @BeforeAll
    static void start() {
        String datei = System.getProperty("ordinata.testkonfiguration");
        org.junit.jupiter.api.Assumptions.assumeTrue(datei != null && !datei.isBlank());
        pfad = Path.of(datei);
        konfiguration = KonfigurationLader.lade(pfad);
        assertEquals(ZIEL, konfiguration.datenbankName());
        assertEquals(LESEN, konfiguration.anmeldung());
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        kontext = SicherheitsStart.starte(pfad, new WindowsAnmeldeinformationen(), VerbindungsFabrik.TREIBER,
                Clock.systemDefaultZone());
        assertEquals(ZIEL, kontext.identitaet().datenbank());
        assertEquals(Betriebsmodus.KORREKTUR, kontext.modus(), () -> kontext.warnungen().toString());
    }

    @AfterAll
    static void ende() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    @Test
    void t2StartMitR06UndGegenprobeMitVorhandenemR05() throws Exception {
        try (var conn = lesen(); var schreiber = kontext.verbindungsFabrik().oeffneSchreibend()) {
            assertEquals(LESEN, DatenbankIdentitaet.lese(conn).anmeldung());
            assertEquals(SCHREIBEN, DatenbankIdentitaet.lese(schreiber).anmeldung());
        }
        Path r05 = Path.of(System.getProperty("ordinata.r05.jar", "../../programm/Ordinata.jar")).toRealPath();
        try (var alt = new URLClassLoader(new URL[]{r05.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            assertNull(alt.getResource("de/kluecki/db/repository/OcrArbeitsstandRepository.class"),
                    "Die Gegenprobe braucht den bisherigen R05-Build.");
            var datei = Files.createTempFile(pfad.toAbsolutePath().getParent(), "r05-gegenprobe-", ".properties");
            var protopfad = Files.createTempDirectory(datei.getParent(), "r05-protokoll-");
            var altwerte = new Properties();
            try (var eingabe = Files.newBufferedReader(pfad)) {
                altwerte.load(eingabe);
            }
            altwerte.setProperty("freigabe.einstiege", "OCR_KORREKTUR_SPEICHERN");
            altwerte.setProperty("pfad.protokoll", protopfad.toString());

            try {
                try (var ausgabe = Files.newBufferedWriter(datei)) {
                    altwerte.store(ausgabe, "R05 Gegenprobe");
                }
                var start = alt.loadClass("de.kluecki.ordinata.security.SicherheitsStart");
                var zugangTyp = alt.loadClass("de.kluecki.ordinata.security.ZugangsdatenQuelle");
                var jdbcTyp = alt.loadClass("de.kluecki.ordinata.security.VerbindungsFabrik$Verbinder");
                var zugang = alt.loadClass("de.kluecki.ordinata.security.WindowsAnmeldeinformationen")
                        .getConstructor().newInstance();
                var jdbc = java.lang.reflect.Proxy.newProxyInstance(alt, new Class<?>[]{jdbcTyp},
                        (proxy, methode, args) -> VerbindungsFabrik.TREIBER.verbinde((String) args[0], (Properties) args[1]));
                var fehler = assertThrows(java.lang.reflect.InvocationTargetException.class,
                        () -> start.getMethod("starte", Path.class, zugangTyp, jdbcTyp, Clock.class)
                                .invoke(null, datei, zugang, jdbc, Clock.systemDefaultZone()));
                assertTrue(fehler.getCause().getMessage().contains("ausserhalb des Minimalprofils"), fehler::getMessage);
                assertTrue(fehler.getCause().getMessage().contains("dbo.OcrSeitenbewertung SELECT"),
                        fehler.getCause()::getMessage);
            } finally {
                Files.deleteIfExists(datei);
            }
        }
    }

    @Test
    void t3UndT4ConstraintsUndRechteAmServer() throws Exception {
        int seite = stand(2).id();
        int andere = stand(3).id();
        try (var schreiber = kontext.verbindungsFabrik().oeffneSchreibend(); var sql = schreiber.createStatement()) {
            schreiber.setAutoCommit(false);
            try {
                String insert = "INSERT dbo.OcrSeitenbewertung (SeitenOCRID, Qualitaet, Auffaelligkeit) VALUES ";
                assertThrows(SQLException.class, () -> sql.executeUpdate(insert + "(" + seite + ", N'FALSCH', N'KEINE')"));
                assertThrows(SQLException.class, () -> sql.executeUpdate(insert + "(" + seite + ", N'GUT ', N'KEINE')"));
                assertThrows(SQLException.class, () -> sql.executeUpdate(insert + "(" + seite + ", N'GUT', N'SONSTIGES')"));
                assertThrows(SQLException.class, () -> sql.executeUpdate(insert + "(-1, N'GUT', N'KEINE')"));
                assertEquals(1, sql.executeUpdate(insert + "(" + seite + ", N'GUT', N'KEINE')"));
                String historie = "INSERT dbo.OcrSeitenHistorie (SeitenOCRID, Aktion, WiederhergestelltAus) VALUES ";
                assertThrows(SQLException.class, () -> sql.executeUpdate(historie + "(" + seite + ", N'KORREKTUR_WIEDERHERGESTELLT', NULL)"));
                assertEquals(1, sql.executeUpdate(historie + "(" + seite + ", N'KORREKTUR_GESPEICHERT', NULL)"));
                long id;
                try (var rs = sql.executeQuery("SELECT MAX(HistorieID) FROM dbo.OcrSeitenHistorie")) {
                    assertTrue(rs.next());
                    id = rs.getLong(1);
                }
                assertThrows(SQLException.class, () -> sql.executeUpdate(historie + "(" + andere + ", N'KORREKTUR_WIEDERHERGESTELLT', " + id + ")"));
                assertEquals(1, sql.executeUpdate(historie + "(" + seite + ", N'KORREKTUR_WIEDERHERGESTELLT', " + id + ")"));
                assertThrows(SQLException.class, () -> sql.executeUpdate("UPDATE dbo.OcrSeitenHistorie SET WertNachher = NULL WHERE 1 = 0"));
                assertThrows(SQLException.class, () -> sql.executeUpdate("DELETE FROM dbo.OcrSeitenHistorie WHERE 1 = 0"));
            } finally {
                schreiber.rollback();
            }
        }
        try (var conn = lesen(); var sql = conn.createStatement()) {
            try (var rs = sql.executeQuery("SELECT COUNT(*) FROM dbo.OcrSeitenHistorie")) {
                assertTrue(rs.next());
            }
            assertThrows(SQLException.class, () -> sql.executeUpdate("INSERT dbo.OcrSeitenHistorie (SeitenOCRID, Aktion) VALUES ("
                    + seite + ", N'OCR_IMPORTIERT')"));
        }
    }

    @Test
    void t5BereichUndVollstaendigerArbeitsablauf() {
        var band = arbeit.ladeBereich(1, null);
        assertEquals(30, band.seiten().size());
        assertEquals(7, band.statistik().status().values().stream().filter(n -> n > 0).count());
        var heft = arbeit.ladeBereich(1, 1);
        assertEquals(19, heft.seiten().size());
        assertEquals(998, heft.seiten().getFirst().mappingId());
        assertEquals(980, heft.seiten().getLast().mappingId());
        assertEquals(6, heft.seiten().subList(1, 7).stream().filter(s -> s.status() == OcrStatus.IN_BEARBEITUNG).count());
        var alt = stand(15);
        var bewertet = arbeit.speichereBewertung(alt, BEWERTUNG);
        var korrigiert = arbeit.speichereKorrektur(bewertet, "", BEWERTUNG);
        assertEquals("", korrigiert.korrektur());
        var fertig = arbeit.abschliessen(korrigiert, "", BEWERTUNG);
        assertEquals(OcrStatus.ABGESCHLOSSEN_KEIN_TEXT, fertig.gruppe());
        assertNotNull(fertig.geprueftAm());
        var wieder = arbeit.wiederaufnehmen(fertig);
        assertNull(wieder.geprueftAm());
        var ereignisse = arbeit.historie(wieder.id());
        assertTrue(ereignisse.stream().anyMatch(e -> BEWERTUNG.bemerkung().equals(e.nachher())));
        assertTrue(ereignisse.stream().allMatch(e -> SCHREIBEN.equals(e.sqlAnmeldung())));
        var fassung = ereignisse.stream().filter(e -> e.aktion() == Aktion.KORREKTUR_GESPEICHERT).findFirst().orElseThrow();
        assertNull(arbeit.wiederherstellen(wieder, fassung.id()).korrektur());
    }

    @Test
    void t6ZweiSitzungenErkennenKonflikteEinschliesslichErstbewertungUndOriginalersatz() throws Exception {
        var korrektur = stand(16);
        gegenSitzung("UPDATE dbo.SeitenOCR SET OCRTextKorrigiert = N'Andere Sitzung' WHERE SeitenOCRID = " + korrektur.id(),
                () -> arbeit.speichereKorrektur(korrektur, "Veraltete Fassung", Bewertung.LEER));
        assertEquals("Andere Sitzung", arbeit.lade(korrektur.id()).korrektur());
        var ersatz = stand(17);
        gegenSitzung("UPDATE dbo.SeitenOCR SET OCRTextKorrigiert = N'Andere Sitzung' WHERE SeitenOCRID = " + ersatz.id(),
                () -> ocr.ersetzeOriginalOcr(neuesOcr(17, "Ersatz"), ersatz));
        assertEquals(ersatz.original(), arbeit.lade(ersatz.id()).original());
        var bewertung = stand(18);
        gegenSitzung("INSERT dbo.OcrSeitenbewertung (SeitenOCRID, Qualitaet, Auffaelligkeit) VALUES ("
                        + bewertung.id() + ", N'MITTEL', N'KEINE')",
                () -> arbeit.speichereBewertung(bewertung, BEWERTUNG));
        assertEquals(Qualitaet.MITTEL, arbeit.lade(bewertung.id()).bewertung().qualitaet());
        for (var alt : List.of(korrektur, ersatz, bewertung)) assertTrue(arbeit.historie(alt.id()).isEmpty());
    }

    /** Die zweite Sitzung hält eine echte SQL-Sperre, während der Anwendungsweg normal journalisiert. */
    private static void gegenSitzung(String sql, Callable<?> arbeit) throws Exception {
        try (var pool = Executors.newSingleThreadExecutor();
             var andere = kontext.verbindungsFabrik().oeffneSchreibend();
             var stmt = andere.createStatement()) {
            andere.setAutoCommit(false);
            try {
                assertEquals(1, stmt.executeUpdate(sql));
                var lauf = pool.submit(arbeit);
                assertThrows(TimeoutException.class, () -> lauf.get(200, TimeUnit.MILLISECONDS));
                andere.commit();
                var fehler = assertThrows(ExecutionException.class, () -> lauf.get(30, TimeUnit.SECONDS));
                assertInstanceOf(SchreibFehler.class, fehler.getCause());
                assertTrue(fehler.getCause().getMessage().contains("inzwischen geändert"), fehler::getMessage);
            } finally {
                andere.rollback();
            }
        }
    }

    @Test
    void t7SpaeterHistorienfehlerRolltAlleAenderungenZurueck() {
        var alt = stand(19);
        var vorher = arbeit.historie(alt.id());
        var fehler = assertThrows(SchreibFehler.class, () -> arbeit.abschliessen(alt, "Testkorrektur",
                new Bewertung(Qualitaet.GUT, Auffaelligkeit.SONSTIGES, "R06_TEST_ROLLBACK")));
        assertEquals(SchreibFehler.Art.NICHT_GESPEICHERT, fehler.art());
        assertEquals(alt, arbeit.lade(alt.id()));
        assertEquals(vorher, arbeit.historie(alt.id()));
    }

    @Test
    void t8ImportUndOriginalersatz() {
        var importiert = neuesOcr(20, "Original A");
        assertEquals(SeitenOCRRepository.ImportErgebnis.NEU, ocr.insertOrUpdate(importiert));
        var alt = stand(20);
        assertEquals(List.of(Aktion.OCR_IMPORTIERT), arbeit.historie(alt.id()).stream().map(OcrSeitenstand.Ereignis::aktion).toList());
        var geprueft = arbeit.abschliessen(alt, "", BEWERTUNG);
        assertEquals(SeitenOCRRepository.ImportErgebnis.ORIGINAL_BEHALTEN, ocr.insertOrUpdate(neuesOcr(20, "Normalimport")));
        var nachImport = stand(20);
        assertEquals(geprueft.letzteHistorieId(), nachImport.letzteHistorieId());
        assertEquals(BEWERTUNG, nachImport.bewertung());
        assertEquals("Original A", nachImport.original());
        assertTrue(ocr.ersetzeOriginalOcr(neuesOcr(20, "Ersatz"), nachImport));
        var danach = stand(20);
        assertEquals("", danach.korrektur());
        assertNull(danach.geprueftAm());
        assertEquals(OcrStatus.NACHPRUEFEN, danach.gruppe());
        assertEquals(Qualitaet.NICHT_BEWERTET, danach.bewertung().qualitaet());
        assertEquals(BEWERTUNG.bemerkung(), danach.bewertung().bemerkung());
    }

    @Test
    void t9LaufzeitVergleichMit800Seiten() {
        arbeit.ladeBereich(2, null);
        for (int i = 0; i < 3; i++) {
            long start = System.nanoTime();
            var bereich = arbeit.ladeBereich(2, null);
            assertEquals(800, bereich.statistik().status().get(OcrStatus.OFFEN));
            System.out.printf("R06 T9 Lauf %d: %.1f ms%n", i + 1, (System.nanoTime() - start) / 1e6);
        }
    }

    private OcrSeitenstand stand(int bildindex) {
        return arbeit.lade(ocr.findByBandIdAndDateiname(1, "r06-" + bildindex + ".jpg").getSeitenOCRID());
    }

    private static SeitenOCR neuesOcr(int bildindex, String text) {
        var neu = new SeitenOCR();
        neu.setBandID(1);
        neu.setDateiname("r06-" + bildindex + ".jpg");
        neu.setOcrText(text);
        neu.setOcrQuelle("Synthetisch");
        neu.setOcrFormat("TXT");
        return neu;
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
