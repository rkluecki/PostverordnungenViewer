package de.kluecki.ordinata.security;

import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import de.kluecki.db.model.SeitenMapping;
import de.kluecki.db.model.SeitenOCR;
import de.kluecki.db.repository.HeftEintragRepository;
import de.kluecki.db.repository.HeftRepository;
import de.kluecki.db.repository.QuelleRepository;
import de.kluecki.db.repository.SeitenMappingRepository;
import de.kluecki.db.repository.SeitenOCRRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SEC-02b (E5), korrigiert in ORD-SEC-02b.1 (W6/W7): echte Transaktions-, Rechte-, Sperr- und
 * Loeschschutzpruefung gegen die temporaere Testdatenbank (Einrichtung:
 * werkzeuge-manuell/ORD-SEC-02b_Testdatenbank_einrichten_Admin.ps1).
 *
 * <p>Nur auf ausdruecklichen Aufruf:
 * {@code mvnw.cmd -B test -Ptemptest "-Dordinata.testkonfiguration=<Pfad>"} (ORD-SEC-02b.2d: Profil
 * {@code temptest} hebt nur den Ausschluss von tempTest auf; produktivLesend/produktivMessung bleiben
 * ausgeschlossen).
 * Zielbindung: Die Konfiguration muss genau auf {@value #TESTDATENBANK} im Modus KORREKTUR zeigen; der
 * gepruefte Start bestaetigt Server, GUID und Erstellungszeit aus der beim Einrichten erzeugten
 * Testkonfiguration. Synthetische Daten mit eindeutigem Gebietsnamen je Lauf; keine Produktivdaten.</p>
 */
@Tag("tempTest")
class SchreibbetriebSqlServerTest {

    static final String TESTDATENBANK = "QuellenDB_TMP_SEC02B";
    static final List<String> DIAGRAMMOBJEKTE = List.of("sp_helpdiagrams", "sp_helpdiagramdefinition",
            "sp_creatediagram", "sp_renamediagram", "sp_alterdiagram", "sp_dropdiagram", "fn_diagramobjects");

    private static SicherheitsKontext kontext;
    private static SicherheitsKonfiguration konfiguration;
    private static final String GEBIET = "TEST-" + System.currentTimeMillis();

    @BeforeAll
    static void starte() {
        String pfad = System.getProperty("ordinata.testkonfiguration");
        Assumptions.assumeTrue(pfad != null && !pfad.isBlank(), "Keine Testkonfiguration - SQL-Server-Test uebersprungen");
        konfiguration = KonfigurationLader.lade(Path.of(pfad));
        assertEquals(TESTDATENBANK, konfiguration.datenbankName(), "W7: nur gegen genau " + TESTDATENBANK);
        assertEquals(Betriebsmodus.KORREKTUR, konfiguration.modus());
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        kontext = SicherheitsStart.starte(Path.of(pfad), new WindowsAnmeldeinformationen(), VerbindungsFabrik.TREIBER,
                Clock.systemDefaultZone());
        assertEquals(TESTDATENBANK, kontext.identitaet().datenbank());
        assertTrue(konfiguration.datenbankGuid().equalsIgnoreCase(kontext.identitaet().datenbankGuid()),
                "Ziel-GUID bestaetigt");
    }

    @AfterAll
    static void beende() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    /** Unumhuellte Verbindung der Leseanmeldung (nur Test, nur Testdatenbank) fuer serverseitige Nachweise. */
    private static Connection roheLeseverbindung() throws SQLException {
        Zugangsdaten z = new WindowsAnmeldeinformationen().lese(konfiguration.zugangsdatenZiel());
        Properties p = new Properties();
        p.setProperty("user", konfiguration.anmeldung());
        char[] pw = z.passwortKopie();
        try {
            p.setProperty("password", new String(pw));
        } finally {
            Arrays.fill(pw, '\0');
            z.loeschen();
        }
        Connection c = VerbindungsFabrik.TREIBER.verbinde(kontext.verbindungsFabrik().urlOhneGeheimnisse(), p);
        p.clear();
        DatenbankIdentitaet.lese(c).pruefeGegen(konfiguration);
        return c;
    }

    /**
     * ORD-DATA-01b: legt einen Altbestand-Datensatz direkt an (Testdatenbank), wie ihn der fruehere Downloadpfad
     * erzeugen konnte; der heutige Downloadpfad weist solche Zuordnungen ab.
     */
    private void altbestandOcr(int band, String name, int index, String text, String quelle) {
        try (Connection c = kontext.verbindungsFabrik().oeffneSchreibend();
             PreparedStatement ps = c.prepareStatement("INSERT INTO dbo.SeitenOCR (BandID, BildIndex, Dateiname, "
                     + "LogischeSeite, OCRText, OCRQuelle, OCRFormat) VALUES (?, ?, ?, ?, ?, ?, N'TXT')")) {
            ps.setInt(1, band);
            ps.setInt(2, index);
            ps.setString(3, name);
            ps.setString(4, String.valueOf(index));
            ps.setString(5, text);
            ps.setString(6, quelle);
            assertEquals(1, ps.executeUpdate());
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int zahl(Connection c, String sql, Object... parameter) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < parameter.length; i++) {
                ps.setObject(i + 1, parameter[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getInt(1);
            }
        }
    }

    // ------------------------------------------------------------------ Rechteprofile

    @Test
    void echteRechteprofileBeiderAnmeldungenEinschliesslichDiagrammDenys() throws Exception {
        assertTrue(kontext.warnungen().isEmpty(), kontext.warnungen().toString());
        String protokoll = Files.readString(kontext.protokoll().aktuelleDatei());
        assertTrue(protokoll.contains("RECHTE_BESTAETIGT_SCHREIBEN"), "Schreibprofil am Server bestaetigt");
        try (Connection c = DatabaseConnection.getConnection()) {
            assertThrows(SQLException.class, () -> c.prepareStatement("UPDATE dbo.Heft SET Ort = N'x'"),
                    "Leseverbindung bleibt im Java-Schutz");
        }
        try (Connection lesen = roheLeseverbindung(); Connection schreiben = kontext.verbindungsFabrik().oeffneSchreibend()) {
            EffektiveRechte.lese(lesen).pruefeLeseprofil();
            EffektiveRechte.leseSchreibprofil(schreiben).pruefeSchreibprofil();
            for (String d : DIAGRAMMOBJEKTE) {
                for (Connection c : List.of(lesen, schreiben)) {
                    assertEquals(0, zahl(c, "SELECT HAS_PERMS_BY_NAME(?, N'OBJECT', N'EXECUTE')", "dbo." + d),
                            "DENY EXECUTE " + d);
                }
            }
            assertEquals(0, zahl(lesen, "SELECT HAS_PERMS_BY_NAME(N'dbo.Heft', N'OBJECT', N'INSERT')"));
            assertEquals(1, zahl(schreiben, "SELECT HAS_PERMS_BY_NAME(N'dbo.Heft', N'OBJECT', N'INSERT')"));
            SQLException exec = assertThrows(SQLException.class, () -> zahl(lesen, "EXEC dbo.sp_helpdiagrams"));
            assertEquals(229, exec.getErrorCode(), "serverseitig verweigert: " + exec.getMessage());
        }
    }

    @Test
    void schreibversuchDerLeseanmeldungWirdServerseitigVerweigert() throws Exception {
        // Nur in der Testdatenbank (Zielbindung in starte()); WHERE 1 = 0 aendert auch bei Fehlkonfiguration nichts.
        try (Connection lesen = roheLeseverbindung()) {
            assertEquals(TESTDATENBANK, lesen.getCatalog());
            SQLException e = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = lesen.prepareStatement("UPDATE dbo.Heft SET Ort = Ort WHERE 1 = 0")) {
                    ps.executeUpdate();
                }
            });
            assertEquals(229, e.getErrorCode(), "Berechtigung verweigert (Fehler 229): " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ Loeschschutz

    @Test
    void bandUndHeftLoeschenSindFailClosed() {
        QuelleRepository q = new QuelleRepository();
        int band = q.insertBand(GEBIET, 1850);
        assertThrows(SchreibFehler.class, () -> q.insertBand(GEBIET, 1850), "Dublettenschutz");

        HeftRepository hr = new HeftRepository();
        hr.insert(heft(band, "1"));
        int heftId = hr.findByBand(band).get(0).getHeftID();

        SchreibFehler bandFehler = assertThrows(SchreibFehler.class, () -> q.deleteBand(band));
        assertEquals(SchreibFehler.Art.ZEILENZAHL, bandFehler.art());
        assertTrue(q.bandExistiert(GEBIET, 1850), "Band mit Heft bleibt erhalten");

        HeftEintrag e = new HeftEintrag();
        e.setHeftID(heftId);
        e.setHeftEintragTypID(1);
        e.setTitel("Testeintrag");
        e.setSeiteVon(1);
        e.setSeiteBis(2);
        assertDoesNotThrowChecked(() -> new HeftEintragRepository().insert(e));
        assertEquals(SchreibFehler.Art.ZEILENZAHL, assertThrows(SchreibFehler.class, () -> hr.delete(heftId)).art());
        assertFalse(hr.findByBand(band).isEmpty(), "Heft mit HeftEintrag bleibt erhalten");

        int leer = q.insertBand(GEBIET, 1851);
        assertDoesNotThrowChecked(() -> q.deleteBand(leer));
        assertFalse(q.bandExistiert(GEBIET, 1851), "Band ohne Abhaengigkeiten geloescht");
    }

    private static Heft heft(int band, String nummer) {
        Heft heft = new Heft();
        heft.setBandID(band);
        heft.setHeftNummer(nummer);
        heft.setSeiteVon(1);
        heft.setSeiteBis(4);
        heft.setIstAktiv(true);
        return heft;
    }

    /**
     * Zwei Sitzungen: Sitzung 1 legt unter Bandsperre ein Heft an und haelt die Transaktion offen; das
     * Loeschen des Bandes (Sitzung 2, Anwendungspfad) muss warten und danach fail closed scheitern.
     */
    @Test
    void konkurrierendesAnlegenGegenBandloeschenMitZweiSitzungen() throws Exception {
        QuelleRepository q = new QuelleRepository();
        int band = q.insertBand(GEBIET, 1880);
        CompletableFuture<Throwable> loeschen;
        try (Connection s1 = kontext.verbindungsFabrik().oeffneSchreibend()) {
            s1.setAutoCommit(false);
            assertEquals(1, zahl(s1, "SELECT COUNT(*) FROM dbo.Quelle WITH (UPDLOCK, HOLDLOCK) WHERE QuelleID = ?", band));
            try (PreparedStatement ps = s1.prepareStatement(
                    "INSERT INTO dbo.Heft (BandID, HeftNummer, SeiteVon, SeiteBis, IstAktiv, Sortierung) VALUES (?, N'K1', 1, 2, 1, 0)")) {
                ps.setInt(1, band);
                assertEquals(1, ps.executeUpdate());
            }
            loeschen = CompletableFuture.supplyAsync(() -> {
                try {
                    q.deleteBand(band);
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });
            Thread.sleep(2000);
            assertFalse(loeschen.isDone(), "Loeschen wartet auf die offene Anlage-Transaktion");
            s1.commit();
        }
        Throwable t = loeschen.get(60, TimeUnit.SECONDS);
        SchreibFehler sf = SchreibFehler.findeIn(t);
        assertTrue(sf != null && sf.art() == SchreibFehler.Art.ZEILENZAHL, "fail closed: " + t);
        assertTrue(q.bandExistiert(GEBIET, 1880), "Band bleibt erhalten");
        assertEquals(1, new HeftRepository().findByBand(band).size(), "Heft bleibt dem Band zugeordnet");
    }

    /**
     * Zwei Sitzungen, umgekehrte Reihenfolge: Sitzung 1 loescht den Band und haelt die Transaktion offen;
     * das Anlegen eines Heftes (Anwendungspfad) muss warten und danach ohne verwaistes Heft scheitern.
     */
    @Test
    void konkurrierendesBandloeschenGegenAnlegenMitZweiSitzungen() throws Exception {
        QuelleRepository q = new QuelleRepository();
        int band = q.insertBand(GEBIET, 1881);
        CompletableFuture<Throwable> anlegen;
        try (Connection s1 = kontext.verbindungsFabrik().oeffneSchreibend()) {
            s1.setAutoCommit(false);
            try (PreparedStatement ps = s1.prepareStatement("DELETE FROM dbo.Quelle WHERE QuelleID = ?")) {
                ps.setInt(1, band);
                assertEquals(1, ps.executeUpdate());
            }
            anlegen = CompletableFuture.supplyAsync(() -> {
                try {
                    new HeftRepository().insert(heft(band, "K2"));
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });
            Thread.sleep(2000);
            assertFalse(anlegen.isDone(), "Anlegen wartet auf die offene Loesch-Transaktion");
            s1.commit();
        }
        Throwable t = anlegen.get(60, TimeUnit.SECONDS);
        SchreibFehler sf = SchreibFehler.findeIn(t);
        assertTrue(sf != null && sf.art() == SchreibFehler.Art.ZEILENZAHL, "fail closed: " + t);
        assertFalse(q.bandExistiert(GEBIET, 1881));
        try (Connection s = kontext.verbindungsFabrik().oeffneSchreibend()) {
            assertEquals(0, zahl(s, "SELECT COUNT(*) FROM dbo.Heft WHERE BandID = ?", band), "kein verwaistes Heft");
        }
    }

    /** ORD-SEC-02b.2d (W6): Heft mit Band anlegen, HeftID zurueckgeben. */
    private static int heftMitBand(int jahr, String nummer) {
        int band = new QuelleRepository().insertBand(GEBIET, jahr);
        HeftRepository hr = new HeftRepository();
        hr.insert(heft(band, nummer));
        return hr.findByBand(band).get(0).getHeftID();
    }

    /**
     * ORD-SEC-02b.2d (W6): Sitzung 1 legt einen HeftEintrag an und haelt die Transaktion offen; das Loeschen
     * des Heftes (Sitzung 2, Anwendungspfad) muss warten und danach fail closed scheitern.
     */
    @Test
    void konkurrierendesHeftEintragAnlegenGegenHeftloeschenMitZweiSitzungen() throws Exception {
        int heftId = heftMitBand(1882, "H1");
        HeftRepository hr = new HeftRepository();
        CompletableFuture<Throwable> loeschen;
        try (Connection s1 = kontext.verbindungsFabrik().oeffneSchreibend()) {
            s1.setAutoCommit(false);
            try (PreparedStatement ps = s1.prepareStatement(
                    "INSERT INTO dbo.HeftEintrag (HeftID, HeftEintragTypID, Titel, SeiteVon) VALUES (?, 1, N'K-Eintrag', 1)")) {
                ps.setInt(1, heftId);
                assertEquals(1, ps.executeUpdate());
            }
            loeschen = CompletableFuture.supplyAsync(() -> {
                try {
                    hr.delete(heftId);
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });
            Thread.sleep(2000);
            assertFalse(loeschen.isDone(), "Heftloeschen wartet auf die offene Anlage-Transaktion");
            s1.commit();
        }
        Throwable t = loeschen.get(60, TimeUnit.SECONDS);
        SchreibFehler sf = SchreibFehler.findeIn(t);
        assertTrue(sf != null && sf.art() == SchreibFehler.Art.ZEILENZAHL, "fail closed: " + t);
        try (Connection s = kontext.verbindungsFabrik().oeffneSchreibend()) {
            assertEquals(1, zahl(s, "SELECT COUNT(*) FROM dbo.Heft WHERE HeftID = ?", heftId), "Heft bleibt erhalten");
            assertEquals(1, zahl(s, "SELECT COUNT(*) FROM dbo.HeftEintrag WHERE HeftID = ?", heftId));
        }
    }

    /**
     * ORD-SEC-02b.2d (W6): Sitzung 1 loescht das (leere) Heft und haelt die Transaktion offen; das Anlegen
     * eines HeftEintrags (Anwendungspfad) muss warten und danach ohne verwaisten Eintrag scheitern
     * (Schutz durch FK_HeftEintrag_Heft; die Anwendung verbucht den SQL-Fehler als Rollback).
     */
    @Test
    void konkurrierendesHeftloeschenGegenHeftEintragAnlegenMitZweiSitzungen() throws Exception {
        int heftId = heftMitBand(1883, "H2");
        CompletableFuture<Throwable> anlegen;
        try (Connection s1 = kontext.verbindungsFabrik().oeffneSchreibend()) {
            s1.setAutoCommit(false);
            try (PreparedStatement ps = s1.prepareStatement("DELETE FROM dbo.Heft WHERE HeftID = ?")) {
                ps.setInt(1, heftId);
                assertEquals(1, ps.executeUpdate());
            }
            anlegen = CompletableFuture.supplyAsync(() -> {
                HeftEintrag e = new HeftEintrag();
                e.setHeftID(heftId);
                e.setHeftEintragTypID(1);
                e.setTitel("K-Eintrag");
                e.setSeiteVon(1);
                e.setSeiteBis(1);
                try {
                    new HeftEintragRepository().insert(e);
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });
            Thread.sleep(2000);
            assertFalse(anlegen.isDone(), "Anlegen wartet auf die offene Loesch-Transaktion");
            s1.commit();
        }
        Throwable t = anlegen.get(60, TimeUnit.SECONDS);
        SchreibFehler sf = SchreibFehler.findeIn(t);
        assertTrue(sf != null && SchreibFehler.istNachweislichNichtGespeichert(sf), "fail closed: " + t);
        try (Connection s = kontext.verbindungsFabrik().oeffneSchreibend()) {
            assertEquals(0, zahl(s, "SELECT COUNT(*) FROM dbo.HeftEintrag WHERE HeftID = ?", heftId),
                    "kein verwaister HeftEintrag");
        }
        assertFalse(kontext.schreibjournal().istGesperrt(), "bestaetigter Rollback sperrt nicht");
    }

    // ------------------------------------------------------------------ Transaktionsrollback (W6)

    private static Map<String, SeitenMapping> mapping(SeitenMappingRepository m, int band) {
        return m.findByBandId(band).stream().collect(Collectors.toMap(SeitenMapping::getDateiname, x -> x));
    }

    /**
     * W6: Die Freigaben (MAPPING_ERWEITERN, MAPPING_SYNCHRONISIEREN) sind in der Testkonfiguration enthalten,
     * der Fehler entsteht daher am SQL Server. Die ersten Anweisungen sind gueltig und werden ausgefuehrt;
     * eine spaetere scheitert gezielt an der Spaltenlaenge Dateiname nvarchar(255). Erwartet wird der
     * Transaktionsrollback mit unveraenderten Zeilenwerten, nicht eine Freigabe-Ausnahme.
     * ORD-DATA-01d.2: frueher ueber eine frei gesetzte logische Seite provoziert; dieser Pfad ist entfallen.
     */
    @Test
    void transaktionsrollbackNachErfolgreicherTeilanweisung() {
        assertTrue(Schreibschutz.istErlaubt(Schreibeinstieg.MAPPING_ERWEITERN), "Freigabe vorhanden (W6)");
        assertTrue(Schreibschutz.istErlaubt(Schreibeinstieg.MAPPING_SYNCHRONISIEREN), "Freigabe vorhanden (W6)");
        QuelleRepository q = new QuelleRepository();
        int band = q.insertBand(GEBIET, 1860);
        SeitenMappingRepository m = new SeitenMappingRepository();
        m.initialisiereGrundmappingFuerBand(band, List.of("a.jpg", "b.jpg"));
        String zuLang = "d" + "x".repeat(300) + ".jpg";   // > nvarchar(255): INSERT scheitert am SQL Server
        Map<String, SeitenMapping> vorher = mapping(m, band);

        // Erweitern: c.jpg (Index 3) gelingt, die ueberlange Datei (Index 4) scheitert
        SchreibFehler e1 = assertThrows(SchreibFehler.class,
                () -> m.erweitereMappingFuerBandFallsNoetig(band, List.of("a.jpg", "b.jpg", "c.jpg", zuLang)));
        assertEquals(SchreibFehler.Art.NICHT_GESPEICHERT, e1.art(), "SQL-Fehler, keine Freigabe-Ausnahme: " + e1);
        assertNull(SicherheitsAusnahme.findeIn(e1));

        // Synchronisieren: Verschiebung (2 Zeilen) und Einfuegen von c.jpg gelingen, die ueberlange Datei scheitert
        SchreibFehler e2 = assertThrows(SchreibFehler.class,
                () -> m.synchronisiereMappingMitDateiliste(band, List.of("a.jpg", "b.jpg", "c.jpg", zuLang)));
        assertEquals(SchreibFehler.Art.NICHT_GESPEICHERT, e2.art(), "SQL-Fehler, keine Freigabe-Ausnahme: " + e2);

        Map<String, SeitenMapping> nachher = mapping(m, band);
        assertEquals(vorher.keySet(), nachher.keySet(), "kein Teilergebnis (c.jpg nicht gespeichert)");
        for (String d : vorher.keySet()) {
            assertEquals(vorher.get(d).getBildIndex(), nachher.get(d).getBildIndex(), "BildIndex " + d);
            assertEquals(vorher.get(d).getLogischeSeite(), nachher.get(d).getLogischeSeite(), "Seite " + d);
        }
        assertFalse(kontext.schreibjournal().istGesperrt(), "bestaetigter Rollback sperrt nicht");
    }

    @Test
    void mappingBereinigungUndNeuindizierungAtomar() {
        QuelleRepository q = new QuelleRepository();
        int band = q.insertBand(GEBIET, 1861);
        SeitenMappingRepository m = new SeitenMappingRepository();
        m.initialisiereGrundmappingFuerBand(band, List.of("a.jpg", "b.jpg", "c.jpg"));
        Map<String, Integer> ids = mapping(m, band).values().stream()
                .collect(Collectors.toMap(SeitenMapping::getDateiname, SeitenMapping::getMappingID));
        // b.jpg fehlt im Ordner (verwaist): Neuaufbau ohne Bereinigung wird abgelehnt, nichts verschoben
        assertEquals(SchreibFehler.Art.ZEILENZAHL, assertThrows(SchreibFehler.class,
                () -> m.synchronisiereBildIndexNachDateinamen(band, List.of("c.jpg", "a.jpg"))).art());
        assertEquals(1, mapping(m, band).get("a.jpg").getBildIndex());
        // falsch bestaetigte Liste: abgelehnt, nichts geloescht
        assertThrows(SchreibFehler.class, () -> m.bereinigeMapping(band, List.of(), List.of("c.jpg", "a.jpg"), true));
        assertEquals(3, m.countByBandId(band));
        SeitenMappingRepository.Bereinigung erg = m.bereinigeMapping(band, List.of("b.jpg"), List.of("c.jpg", "a.jpg"), true);
        assertEquals(1, erg.geloescht());
        assertEquals(2, erg.neuIndiziert());
        Map<String, SeitenMapping> nachher = mapping(m, band);
        assertEquals(1, nachher.get("c.jpg").getBildIndex());
        assertEquals(2, nachher.get("a.jpg").getBildIndex());
        // ORD-SEC-02b.2c: dieselben Datensaetze (MappingID) neu indiziert, genau der bestaetigte geloescht
        assertEquals(ids.get("a.jpg"), nachher.get("a.jpg").getMappingID());
        assertEquals(ids.get("c.jpg"), nachher.get("c.jpg").getMappingID());
        assertFalse(nachher.containsKey("b.jpg"));
    }

    /** Legt Mapping-Zeilen mit exakt vorgegebenen Dateinamen an (Sitzung mit eigenem Commit). */
    private static void mappingZeilen(int band, String... namen) throws SQLException {
        try (Connection s = kontext.verbindungsFabrik().oeffneSchreibend();
             PreparedStatement ps = s.prepareStatement("INSERT INTO dbo.SeitenMapping (BandID, BildIndex, Dateiname, "
                     + "LogischeSeite) VALUES (?, ?, ?, ?)")) {
            s.setAutoCommit(false);
            for (int i = 0; i < namen.length; i++) {
                ps.setInt(1, band);
                ps.setInt(2, i + 1);
                ps.setString(3, namen[i]);
                ps.setString(4, String.valueOf(i + 1));
                assertEquals(1, ps.executeUpdate());
            }
            s.commit();
        }
    }

    /**
     * ORD-SEC-02b.2c/2d (W6): Zuordnung ueber MappingID am echten Server - abweichende Gross-/Kleinschreibung,
     * Rand-Leerzeichen und Akzente; mehrdeutige Zeilen werden vor jeder Aenderung abgewiesen.
     */
    @Test
    void mappingZuordnungUeberMappingIdMitSchreibvarianten() throws Exception {
        SeitenMappingRepository m = new SeitenMappingRepository();
        int band = new QuelleRepository().insertBand(GEBIET, 1862);
        mappingZeilen(band, "Bild_A.JPG", "  bild_b.jpg ", "Café.jpg", "Cafe.jpg");
        Map<String, SeitenMapping> vorher = mapping(m, band);
        SeitenMappingRepository.Bereinigung erg = m.bereinigeMapping(band, List.of("Cafe.jpg"),
                List.of("Café.jpg", "BILD_B.JPG", "bild_a.jpg"), true);
        assertEquals(new SeitenMappingRepository.Bereinigung(1, 3), erg);
        Map<String, SeitenMapping> nachher = mapping(m, band);
        assertEquals(java.util.Set.of("Bild_A.JPG", "  bild_b.jpg ", "Café.jpg"), nachher.keySet(),
                "nur die bestaetigte Zeile geloescht, Dateinamen unveraendert");
        assertEquals(1, nachher.get("Café.jpg").getBildIndex());
        assertEquals(2, nachher.get("  bild_b.jpg ").getBildIndex());
        assertEquals(3, nachher.get("Bild_A.JPG").getBildIndex());
        for (String d : nachher.keySet()) {
            assertEquals(vorher.get(d).getMappingID(), nachher.get(d).getMappingID(), "gleicher Datensatz " + d);
        }

        int mehrdeutig = new QuelleRepository().insertBand(GEBIET, 1863);
        mappingZeilen(mehrdeutig, "x.jpg", " X.JPG");
        Map<String, SeitenMapping> m1 = mapping(m, mehrdeutig);
        SchreibFehler sf = assertThrows(SchreibFehler.class,
                () -> m.synchronisiereBildIndexNachDateinamen(mehrdeutig, List.of("x.jpg")));
        assertEquals(SchreibFehler.Art.ZEILENZAHL, sf.art());
        assertTrue(sf.getMessage().contains("Mehrdeutige Zuordnung"), sf.getMessage());
        Map<String, SeitenMapping> m2 = mapping(m, mehrdeutig);
        for (String d : m1.keySet()) {
            assertEquals(m1.get(d).getBildIndex(), m2.get(d).getBildIndex(), "unveraendert " + d);
        }
    }

    // ------------------------------------------------------------------ OCR

    @Test
    void ocrImportUndKorrekturBleibenErhalten() {
        int band = new QuelleRepository().insertBand(GEBIET, 1870);
        // ORD-SEC-02c.6f/ORD-DATA-01b.1: Originalersetzung erfordert das Mapping und erhaelt den BildIndex
        new SeitenMappingRepository().initialisiereGrundmappingFuerBand(band, List.of("s1.jpg"));
        SeitenOCRRepository r = new SeitenOCRRepository();
        SeitenOCR ocr = new SeitenOCR();
        ocr.setBandID(band);
        ocr.setBildIndex(1);
        ocr.setDateiname("s1.jpg");
        ocr.setLogischeSeite("1");
        ocr.setOcrText("Original A");
        ocr.setOcrQuelle("Test");
        ocr.setOcrFormat("TXT");
        assertEquals(SeitenOCRRepository.ImportErgebnis.NEU, r.insertOrUpdate(ocr));
        ocr.setOcrText("Original B");
        assertEquals(SeitenOCRRepository.ImportErgebnis.ORIGINAL_BEHALTEN, r.insertOrUpdate(ocr), "ORD-031");

        SeitenOCR gelesen = r.findByBandIdAndDateiname(band, "s1.jpg");
        assertEquals("Original A", gelesen.getOcrText());
        var arbeit = new de.kluecki.db.repository.OcrArbeitsstandRepository();
        var stand = arbeit.lade(gelesen.getSeitenOCRID());
        var bewertung = new de.kluecki.db.model.OcrSeitenstand.Bewertung(
                de.kluecki.db.model.OcrSeitenstand.Qualitaet.GUT,
                de.kluecki.db.model.OcrSeitenstand.Auffaelligkeit.SONSTIGES, "ä".repeat(900));
        var korrigiert = arbeit.speichereKorrektur(stand, "manuell korrigiert", bewertung);
        assertEquals(de.kluecki.ocr.OcrStatus.IN_BEARBEITUNG, korrigiert.gruppe());
        assertEquals(bewertung, korrigiert.bewertung());
        assertThrows(SchreibFehler.class, () -> arbeit.speichereKorrektur(stand, "veraltet", bewertung));
        var abgeschlossen = arbeit.abschliessen(korrigiert, korrigiert.korrektur(), bewertung);
        assertNotNull(abgeschlossen.geprueftAm());
        assertEquals(SchreibFehler.Art.ZEILENZAHL,
                assertThrows(SchreibFehler.class, () -> arbeit.speichereKorrektur(SchreibbetriebTest.ocrStand(-1, 0, null, null), "x", stand.bewertung())).art(), "ORD-020");

        ocr.setOcrText("Neues Original");
        assertTrue(r.ersetzeOriginalOcr(ocr, arbeit.lade(gelesen.getSeitenOCRID())), "E7: Korrektur gekennzeichnet");
        SeitenOCR nachher = r.findByBandIdAndDateiname(band, "s1.jpg");
        assertEquals("Neues Original", nachher.getOcrText());
        assertEquals("manuell korrigiert", nachher.getOcrTextKorrigiert());
        assertEquals(SeitenOCRRepository.STATUS_PRUEFEN, nachher.getOcrKorrekturStatus());
        assertEquals(1, nachher.getBildIndex(), "BildIndex unveraendert");
        var nachpruefen = arbeit.lade(nachher.getSeitenOCRID());
        assertNull(nachpruefen.geprueftAm());
        assertEquals(de.kluecki.db.model.OcrSeitenstand.Qualitaet.NICHT_BEWERTET, nachpruefen.bewertung().qualitaet());
        assertEquals(bewertung.bemerkung(), nachpruefen.bewertung().bemerkung());
        var historie = arbeit.historie(nachpruefen.id());
        assertTrue(historie.stream().anyMatch(e -> bewertung.bemerkung().equals(e.nachher())));
        var fassung = historie.stream().filter(e -> e.aktion().name().equals("KORREKTUR_GESPEICHERT")).findFirst().orElseThrow();
        assertNull(fassung.vorher());
        assertNull(arbeit.wiederherstellen(nachpruefen, fassung.id()).korrektur());
        try (Connection c = kontext.verbindungsFabrik().oeffneSchreibend();
             var update = c.prepareStatement("UPDATE dbo.OcrSeitenHistorie SET WertNachher = NULL WHERE 1 = 0");
             var delete = c.prepareStatement("DELETE FROM dbo.OcrSeitenHistorie WHERE 1 = 0")) {
            assertThrows(SQLException.class, update::executeUpdate);
            assertThrows(SQLException.class, delete::executeUpdate);
        } catch (SQLException e) {
            throw new AssertionError(e);
        }
        assertFalse(kontext.schreibjournal().istGesperrt(), "alle Vorgaenge abgeschlossen");
    }

    /**
     * ORD-SEC-02c.6f: TXT-Import speichert bei Neuanlage den 1-basierten Mapping-Index, nie den Listenindex der
     * Oberflaeche. ORD-DATA-01b.1: vorhandene Zeilen behalten BildIndex und logische Seite (einheitliche Regel).
     */
    @Test
    void txtImportUebernimmtBildIndexAusDemMapping() {
        int band = new QuelleRepository().insertBand(GEBIET, 1871);
        new SeitenMappingRepository().initialisiereGrundmappingFuerBand(band, List.of("t1.jpg", "t2.jpg", "t3.jpg"));
        SeitenOCRRepository r = new SeitenOCRRepository();

        // erste und weitere Bildseite (Oberflaeche liefert 0 bzw. 2)
        assertEquals(SeitenOCRRepository.ImportErgebnis.NEU, r.importiereTxt(txt(band, "t1.jpg", 0)));
        assertEquals(SeitenOCRRepository.ImportErgebnis.NEU, r.importiereTxt(txt(band, "t3.jpg", 2)));
        assertEquals(1, r.findByBandIdAndDateiname(band, "t1.jpg").getBildIndex());
        assertEquals(3, r.findByBandIdAndDateiname(band, "t3.jpg").getBildIndex());

        // vorhandener Datensatz mit abweichendem Index (Altfehler): Ergaenzen erhaelt den Index (sichtbar, ORD-DATA-01b.1)
        altbestandOcr(band, "t2.jpg", 1, " ", "Extern");   // ORD-DATA-01b: Download setzt keinen falschen Index mehr
        assertEquals(1, r.findByBandIdAndDateiname(band, "t2.jpg").getBildIndex(), "Ausgangslage falscher Index");
        assertEquals(SeitenOCRRepository.ImportErgebnis.ERGAENZT, r.importiereTxt(txt(band, "t2.jpg", 1)));
        assertEquals(1, r.findByBandIdAndDateiname(band, "t2.jpg").getBildIndex());
        assertNotNull(r.seitenabweichung(band, "t2.jpg"), "Abweichung wird gemeldet");

        // vorhandenes Original: ersetzen, Index bleibt
        r.ersetzeOriginalOcr(txt(band, "t3.jpg", 99), new de.kluecki.db.repository.OcrArbeitsstandRepository()
                .lade(r.findByBandIdAndDateiname(band, "t3.jpg").getSeitenOCRID()));
        assertEquals(3, r.findByBandIdAndDateiname(band, "t3.jpg").getBildIndex());

        // fehlendes Mapping: Abbruch ohne Datenaenderung
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> r.importiereTxt(txt(band, "fehlt.jpg", 3)));
        assertTrue(sf.getMessage().contains("keinen Eintrag"), sf.getMessage());
        assertNull(r.findByBandIdAndDateiname(band, "fehlt.jpg"), "nichts gespeichert");
        assertFalse(kontext.schreibjournal().istGesperrt(), "alle Vorgaenge abgeschlossen");
    }

    /**
     * ORD-SEC-02c.6h: Unter Latin1_General_CI_AS gilt 'straße.jpg' = 'strasse.jpg'. Ein solcher einzelner
     * Fremdtreffer wird im Mapping und bei der OCR-Zeile abgewiesen, auch bei der Originalersetzung; der
     * fremde OCR-Datensatz bleibt unveraendert.
     */
    @Test
    void kollationsgleicherFremdtrefferWirdNichtUeberschrieben() throws Exception {
        try (Connection c = roheLeseverbindung()) {
            Assumptions.assumeTrue(zahl(c, "SELECT CASE WHEN N'straße.jpg' COLLATE DATABASE_DEFAULT = N'strasse.jpg' "
                    + "THEN 1 ELSE 0 END") == 1, "Kollation behandelt ß und ss nicht als gleich");
        }
        SeitenMappingRepository m = new SeitenMappingRepository();
        SeitenOCRRepository r = new SeitenOCRRepository();

        // a) einziger Mapping-Treffer der Datenbank ist eine fremde Datei
        int bandA = new QuelleRepository().insertBand(GEBIET, 1872);
        m.initialisiereGrundmappingFuerBand(bandA, List.of("strasse.jpg"));
        for (boolean ersetzen : new boolean[]{false, true}) {
            SchreibFehler sf = assertThrows(SchreibFehler.class, () -> {
                if (ersetzen) {
                    r.ersetzeOriginalOcr(txt(bandA, "straße.jpg", 0), null);
                } else {
                    r.importiereTxt(txt(bandA, "straße.jpg", 0));
                }
            });
            assertTrue(sf.getMessage().contains("kollationsgleich, nicht identisch"), sf.getMessage());
        }
        assertNull(r.findByBandIdAndDateiname(bandA, "strasse.jpg"), "nichts angelegt");

        // b) Mapping identisch, einziger OCR-Treffer der Datenbank ist eine fremde Datei
        int bandB = new QuelleRepository().insertBand(GEBIET, 1873);
        m.initialisiereGrundmappingFuerBand(bandB, List.of("straße.jpg"));
        altbestandOcr(bandB, "strasse.jpg", 7, "fremdes Original", "Fremd");   // Altbestand ohne Mapping
        for (boolean ersetzen : new boolean[]{false, true}) {
            SchreibFehler sf = assertThrows(SchreibFehler.class, () -> {
                if (ersetzen) {
                    r.ersetzeOriginalOcr(txt(bandB, "straße.jpg", 0), null);
                } else {
                    r.importiereTxt(txt(bandB, "straße.jpg", 0));
                }
            });
            assertTrue(sf.getMessage().contains("kollationsgleich, nicht identisch"), sf.getMessage());
        }
        try (Connection c = roheLeseverbindung()) {
            assertEquals(1, zahl(c, "SELECT COUNT(*) FROM dbo.SeitenOCR WHERE BandID = ? AND Dateiname = N'strasse.jpg' "
                    + "COLLATE Latin1_General_BIN2 AND OCRText = N'fremdes Original' AND OCRQuelle = N'Fremd' AND BildIndex = 7",
                    bandB), "fremder OCR-Datensatz unveraendert");
            assertEquals(1, zahl(c, "SELECT COUNT(*) FROM dbo.SeitenOCR WHERE BandID = ?", bandB), "keine weitere Zeile");
        }
        // ORD-SEC-02c.6i: Anzeige und Mapping-Lesepfad liefern den fremden Datensatz nicht
        assertNull(r.findByBandIdAndDateiname(bandB, "straße.jpg"), "Anzeige: kein fremder OCR-Datensatz");
        assertEquals("fremdes Original", r.findByBandIdAndDateiname(bandB, "strasse.jpg").getOcrText());
        assertNull(m.findLogischeSeiteByBandIdAndDateiname(bandA, "straße.jpg"), "keine fremde logische Seite");
        assertFalse(kontext.schreibjournal().istGesperrt(), "alle Vorgaenge abgeschlossen");
    }

    /**
     * ORD-SEC-02c.6i: Gesamte TXT-OCR-Kette mit einer Identitaetsregel. Fuer identische Namen, abweichende
     * Gross-/Kleinschreibung, NFD/NFC und Rand-Leerraum zwischen Mapping und Bildliste gilt: Import legt
     * genau einen Datensatz mit BildIndex und logischer Seite des Mappings an, die Anzeige findet ihn,
     * die Korrektur trifft ihn, erneuter Import behaelt das Original, Originalersetzung erhaelt die
     * Korrektur und die Anzeige zeigt danach den ersetzten Stand.
     */
    @Test
    void txtOcrAblaufNutztDurchgaengigDieselbeDateinamenidentitaet() throws Exception {
        String[][] faelle = {
                {"a.jpg", "a.jpg"},                 // identisch
                {"B.JPG", "b.jpg"},                 // Gross-/Kleinschreibung
                {"é.jpg", "é.jpg"},      // Mapping NFD, Bildliste NFC
                {" c.jpg ", "c.jpg"}};              // Rand-Leerraum
        int band = new QuelleRepository().insertBand(GEBIET, 1874);
        SeitenMappingRepository m = new SeitenMappingRepository();
        m.initialisiereGrundmappingFuerBand(band, Arrays.stream(faelle).map(f -> f[0]).toList());
        SeitenOCRRepository r = new SeitenOCRRepository();

        for (int i = 0; i < faelle.length; i++) {
            String mappingName = faelle[i][0];
            String bild = faelle[i][1];
            int index = i + 1;
            String fall = "Fall '" + mappingName + "'/'" + bild + "'";

            assertEquals(String.valueOf(index), m.findLogischeSeiteByBandIdAndDateiname(band, bild), fall);
            assertNull(r.findByBandIdAndDateiname(band, bild), fall + ": vorher kein OCR");

            SeitenOCR neu = txt(band, bild, 0);
            neu.setLogischeSeite("Oberflaeche");
            assertEquals(SeitenOCRRepository.ImportErgebnis.NEU, r.importiereTxt(neu), fall);
            SeitenOCR angezeigt = r.findByBandIdAndDateiname(band, bild);
            assertEquals(index, angezeigt.getBildIndex(), fall + ": BildIndex aus dem Mapping");
            assertEquals(String.valueOf(index), angezeigt.getLogischeSeite(), fall + ": logische Seite aus dem Mapping");
            assertEquals(angezeigt.getSeitenOCRID(), r.findByBandIdAndDateiname(band, mappingName).getSeitenOCRID(),
                    fall + ": Mapping- und Bildname bezeichnen denselben Datensatz");

            var arbeit = new de.kluecki.db.repository.OcrArbeitsstandRepository();
            var stand = arbeit.lade(angezeigt.getSeitenOCRID());
            arbeit.speichereKorrektur(stand, "Korrektur " + index, stand.bewertung());
            SeitenOCR nochmal = txt(band, bild, 0);
            nochmal.setOcrText("zweiter Import");
            assertEquals(SeitenOCRRepository.ImportErgebnis.ORIGINAL_BEHALTEN, r.importiereTxt(nochmal), fall);

            SeitenOCR ersatz = txt(band, bild, 99);
            ersatz.setOcrText("Ersatz " + index);
            assertTrue(r.ersetzeOriginalOcr(ersatz, arbeit.lade(angezeigt.getSeitenOCRID())), fall + ": Korrektur gekennzeichnet");
            SeitenOCR nachher = r.findByBandIdAndDateiname(band, bild);
            assertEquals(angezeigt.getSeitenOCRID(), nachher.getSeitenOCRID(), fall);
            assertEquals("Ersatz " + index, nachher.getOcrText(), fall);
            assertEquals("Korrektur " + index, nachher.getOcrTextKorrigiert(), fall);
            assertEquals(SeitenOCRRepository.STATUS_PRUEFEN, nachher.getOcrKorrekturStatus(), fall);
            assertEquals(index, nachher.getBildIndex(), fall);
        }
        try (Connection c = roheLeseverbindung()) {
            assertEquals(faelle.length, zahl(c, "SELECT COUNT(*) FROM dbo.SeitenOCR WHERE BandID = ?", band),
                    "genau ein Datensatz je Bilddatei");
        }

        // fehlende Zuordnung: Abbruch ohne Datenaenderung
        assertThrows(SchreibFehler.class, () -> r.importiereTxt(txt(band, "fehlt.jpg", 0)));
        assertThrows(SchreibFehler.class, () -> r.ersetzeOriginalOcr(txt(band, "fehlt.jpg", 0), null));
        assertNull(r.findByBandIdAndDateiname(band, "fehlt.jpg"));
        assertFalse(kontext.schreibjournal().istGesperrt(), "alle Vorgaenge abgeschlossen");
    }

    /**
     * ORD-SEC-02c.6i: Zwei OCR-Datensaetze, die nach der Identitaetsregel dieselbe Datei bezeichnen
     * (Altbestand 'd.jpg' und ' d.jpg'): Anzeige liefert keinen von beiden, Import und Originalersetzung
     * brechen ohne Datenaenderung ab.
     */
    @Test
    void mehrdeutigeOcrZuordnungWirdWederAngezeigtNochGeschrieben() throws Exception {
        int band = new QuelleRepository().insertBand(GEBIET, 1875);
        new SeitenMappingRepository().initialisiereGrundmappingFuerBand(band, List.of("d.jpg"));
        SeitenOCRRepository r = new SeitenOCRRepository();
        for (String name : List.of("d.jpg", " d.jpg")) {
            altbestandOcr(band, name, 1, "Altbestand " + name, "Extern");   // Altbestand (frueherer Downloadpfad)
        }
        assertThrows(SeitenOCRRepository.MehrdeutigeZuordnung.class, () -> r.findByBandIdAndDateiname(band, "d.jpg"));
        for (boolean ersetzen : new boolean[]{false, true}) {
            SchreibFehler sf = assertThrows(SchreibFehler.class, () -> {
                if (ersetzen) {
                    r.ersetzeOriginalOcr(txt(band, "d.jpg", 0), null);
                } else {
                    r.importiereTxt(txt(band, "d.jpg", 0));
                }
            });
            assertTrue(sf.getMessage().contains("mehrdeutige Zuordnung"), sf.getMessage());
        }
        try (Connection c = roheLeseverbindung()) {
            assertEquals(2, zahl(c, "SELECT COUNT(*) FROM dbo.SeitenOCR WHERE BandID = ? AND OCRText LIKE N'Altbestand %' "
                    + "AND OCRQuelle = N'Extern' AND BildIndex = 1", band), "Altbestand unveraendert");
        }
        assertFalse(kontext.schreibjournal().istGesperrt(), "alle Vorgaenge abgeschlossen");
    }

    private static SeitenOCR txt(int band, String dateiname, int bildIndexAusOberflaeche) {
        SeitenOCR o = new SeitenOCR();
        o.setBandID(band);
        o.setBildIndex(bildIndexAusOberflaeche);
        o.setDateiname(dateiname);
        o.setLogischeSeite("1");
        o.setOcrText("Text " + dateiname);
        o.setOcrQuelle("Extern");
        o.setOcrFormat("TXT");
        return o;
    }

    @FunctionalInterface
    private interface Aktion {
        void ausfuehren() throws Exception;
    }

    private static void assertDoesNotThrowChecked(Aktion a) {
        try {
            a.ausfuehren();
        } catch (Exception e) {
            throw new AssertionError("unerwartete Ausnahme: " + e, e);
        }
    }
}
