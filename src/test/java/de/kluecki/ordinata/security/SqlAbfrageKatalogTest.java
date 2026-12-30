package de.kluecki.ordinata.security;

import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.repository.HeftEintragRepository;
import de.kluecki.db.repository.HeftRepository;
import de.kluecki.db.repository.HilfeRepository;
import de.kluecki.db.repository.InhaltseinheitRepository;
import de.kluecki.db.repository.InhaltstypRepository;
import de.kluecki.db.repository.OcrPruefungRepository;
import de.kluecki.db.repository.OrdinataOcrKontrolleRepository;
import de.kluecki.db.repository.QuelleRepository;
import de.kluecki.db.repository.SeitenMappingRepository;
import de.kluecki.db.repository.SeitenOCRRepository;
import de.kluecki.ocr.OcrDownloadService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SEC-01a.2 (E1): Zentraler SQL-Abfragekatalog. Ausschliesslich mit Treiberattrappe,
 * ohne Datenbank. Die erwarteten Kennungen, Objekte und Funktionen sind hier von Hand
 * festgelegt (Inventar) und nicht aus dem Katalog abgeleitet.
 */
class SqlAbfrageKatalogTest {

    private static final SqlAbfrageKatalog K = SqlAbfrageKatalog.STANDARD;

    /** Inventar der statischen Leseabfragen der Anwendung (46; ORD-DATA-01b: +OCRPRUEFUNG.OCR_ZU_BAND; ORD-DATA-01b.1: -SEITENOCR.VORHANDEN). */
    private static final Set<String> ERWARTET_ANWENDUNG = Set.of(
            "HEFTEINTRAG.NACH_HEFT", "HEFTEINTRAG.ANZAHL_ZU_HEFT", "HEFTEINTRAG.TITELSUCHE",
            "HEFTEINTRAG.TITELSUCHE_IM_BAND", "HEFTEINTRAG.TITELSUCHE_IM_GEBIET", "HEFTEINTRAGTYP.AKTIVE",
            "HEFT.NACH_BAND", "HEFT.ANZAHL_ZU_BAND", "HEFT.NACH_ID",
            "INHALTSTYP.ID_NACH_BEZEICHNUNG", "INHALTSEINHEIT.NACH_HEFTEINTRAG", "INHALTSEINHEIT.ABSCHNITTE", "INHALTSTYP.ALLE",
            "OCRPRUEFUNG.BAND", "OCRPRUEFUNG.BAND_ALT", "OCRPRUEFUNG.OCR_ZU_BAND", "OCRKONTROLLE.ALLE",
            "MAPPING.FACHLICHE_BEREICHE", "SICHERHEIT.STABILE_SEITENIDENTITAET", "SICHERHEIT.ABSCHNITT_SCHEMA",
            "QUELLE.ALLE", "BAND.ID_NACH_ZEITRAUM", "BAND.ID_NACH_JAHR", "HAUPTBAND.ID_NACH_ZEITRAUM",
            "HAUPTBAND.ID_NACH_JAHR", "HAUPTBAND.JAHRE_IM_GEBIET", "BAND.NAVIGATION_IM_GEBIET",
            "HAUPTBAENDE.IM_GEBIET", "UNTERBAENDE.ZU_BAND", "UNTERBAND.TITEL_ZU_BAND", "UNTERBAND.ANZAHL_ZU_BAND",
            "UNTERBAND.ANZAHL_NACH_TITEL", "BAND.ANZAHL_NACH_JAHR", "BAND.ANZAHL_IM_GEBIET",
            "HILFE.THEMEN_AKTIV", "HILFE.SCHRITTE_ZU_THEMA", "HILFE.HINWEISE_ZU_SCHRITT",
            "HILFE.THEMEN_AKTIV_EDITOR", "HILFE.SCHRITTE_ZU_THEMA_EDITOR",
            "SEITENMAPPING.NACH_BAND", "SEITENMAPPING.LOGISCHE_SEITE_NACH_BILDINDEX", "SEITENMAPPING.ANZAHL_ZU_BAND",
            "SEITENMAPPING.LOGISCHE_SEITEN_ZU_BAND","SEITENMAPPING.DATEINAME_NACH_LOGISCHER_SEITE",
            "SEITENMAPPING.DATEINAMEN_ZU_BAND",
            "SEITENOCR.DATEINAMEN_ZU_BAND", "SEITENOCR.NACH_ID", "OCRSUCHE.BAND", "OCRSUCHE.ALLE_GEBIETE",
            "OCRDOWNLOAD.SEITENMAPPING_ZU_BAND", "OCR.ARBEITSSTAND", "OCR.ARBEITSBEREICH",
            "OCR.HEFTGRENZEN", "OCR.HISTORIE", "OCR.HISTORISCHE_FASSUNG",
            "OCRSUCHE.BAENDE", "OCRSUCHE.BANDSEITEN", "HEFTEINTRAG.SUCHBESTAND", "INHALTSEINHEIT.SUCHBESTAND"); // ORD-SUCHE.02

    /** Nur aus einer gesperrten Schreibmethode erreichbar (synchronisiereMappingMitDateiliste). */
    private static final Set<String> NUR_AUS_SCHREIBMETHODE = Set.of("OCRPRUEFUNG.BAND_ALT", "SICHERHEIT.STABILE_SEITENIDENTITAET", "SICHERHEIT.ABSCHNITT_SCHEMA", "OCR.HISTORISCHE_FASSUNG"); // ORD-SEC-02b.1: MAX_BILDINDEX entfallen

    /** Inventar der referenzierten Datenbankobjekte (ohne Schemapraefix). */
    private static final Set<String> ERWARTET_OBJEKTE = Set.of(
            "Heft", "HeftEintrag", "HeftEintragTyp", "HilfeHinweis", "HilfeSchritt", "HilfeThema",
            "Inhaltseinheit", "Inhaltstyp", "OcrPruefentscheidung", "OrdinataOcrKontrolle", "Quelle",
            "SeitenMapping", "SeitenOCR", "OcrSeitenbewertung", "OcrSeitenHistorie");

    /** Ohne Schemapraefix referenziert: Aufloesung ueber das Standardschema der Anmeldung (E2/E3 pruefen). */
    private static final Set<String> ERWARTET_OHNE_SCHEMA = Set.of(
            "Heft", "HeftEintrag", "HeftEintragTyp", "HilfeSchritt", "HilfeThema", "Inhaltseinheit", "Inhaltstyp",
            "Quelle", "SeitenMapping");

    /** Inventar der verwendeten SQL-Funktionen. */
    private static final Set<String> ERWARTET_FUNKTIONEN = Set.of(
            "COALESCE", "COUNT", "ISNULL", "LOWER", "LTRIM", "MAX", "RTRIM");

    @TempDir
    Path tmp;

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    // ------------------------------------------------------------------------------------------
    // Vollstaendigkeit und Aufbau
    // ------------------------------------------------------------------------------------------

    @Test
    void katalogUmfasstGenauDasInventar() {
        Set<String> anwendung = Arrays.stream(LeseAbfrage.values())
                .filter(a -> a.abfrage().bereich() == RegistrierteAbfrage.Bereich.ANWENDUNG)
                .map(LeseAbfrage::kennung).collect(Collectors.toCollection(TreeSet::new));
        assertEquals(new TreeSet<>(ERWARTET_ANWENDUNG), anwendung);
        Set<String> pruefung = Arrays.stream(LeseAbfrage.values())
                .filter(a -> a.abfrage().bereich() == RegistrierteAbfrage.Bereich.VERBINDUNGSPRUEFUNG)
                .map(LeseAbfrage::kennung).collect(Collectors.toSet());
        assertEquals(Set.of("SICHERHEIT.IDENTITAET", "SICHERHEIT.RECHTE"), pruefung);
        assertEquals(List.of(OcrGebietssuche.FORM), K.formen());
        assertEquals(1 + OcrGebietssuche.MAX_SUCHWOERTER, OcrGebietssuche.FORM.alleVarianten().size());
        assertEquals(ERWARTET_ANWENDUNG.size() + 2 + 1 + OcrGebietssuche.MAX_SUCHWOERTER, K.alle().size());
        for (RegistrierteAbfrage a : K.alle()) {
            assertSame(a, K.abfrage(a.kennung()));
            assertEquals(RegistrierteAbfrage.Zugriffsart.LESEN, a.zugriffsart());
        }
    }

    /** ORD-SEC-01a.4 (E3): Das Leserechteprofil umfasst genau die vom Katalog referenzierten Tabellen. */
    @Test
    void sollTabellenDesRechteprofilsEntsprechenDemInventar() {
        assertEquals(new TreeSet<>(ERWARTET_OBJEKTE), new TreeSet<>(EffektiveRechte.SOLL_TABELLEN));
        assertEquals(ERWARTET_OBJEKTE.size(), EffektiveRechte.SOLL_TABELLEN.size());
    }

    /** ORD-SEC-01a.4: Die Schutzhuelle setzt je Katalogeintrag das Abfragezeitlimit (15 s, OCR-Suche 30 s). */
    @Test
    void schutzhuelleSetztZeitlimitJeKatalogeintrag() throws Exception {
        FakeJdbc treiber = new FakeJdbc();
        Connection c = SchreibgeschuetzteVerbindung.umhuelle(treiber.verbindung(), s -> { });
        for (RegistrierteAbfrage a : K.alle()) {
            if (a.bereich() != RegistrierteAbfrage.Bereich.ANWENDUNG) {
                continue;
            }
            int erwartet = a.kennung().startsWith("OCRSUCHE.") ? 30 : 15;
            assertEquals(erwartet, a.zeitlimitSekunden(), a.kennung());
            try (java.sql.PreparedStatement ps = c.prepareStatement(a.sql())) {
                assertEquals(erwartet, treiber.zeitlimits.get(a.sql()), a.kennung());
            }
        }
        assertTrue(K.alle().stream().anyMatch(a -> a.zeitlimitSekunden() == 30), "OCR-Suche vorhanden");
    }

    /** Keine Leseabfrage steht ausserhalb des Katalogs; jede Anwendungsabfrage wird verwendet. */
    @Test
    void keineLeseabfrageAusserhalbDesKatalogsUndKeineVerwaistenEintraege() throws Exception {
        Path quellen = Path.of("src/main/java");
        String kern = "de/kluecki/ordinata/security/".replace('/', java.io.File.separatorChar);
        Pattern textblock = Pattern.compile("\"\"\"(.*?)\"\"\"", Pattern.DOTALL);
        Pattern literal = Pattern.compile("\"((?:[^\"\\\\\\n]|\\\\.)*)\"");
        Pattern lesend = Pattern.compile("^\\s*(SELECT|WITH)\\b", Pattern.CASE_INSENSITIVE);
        List<String> verstoesse = new ArrayList<>();
        StringBuilder alleNutzer = new StringBuilder();
        try (Stream<Path> s = Files.walk(quellen)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java") && !x.toString().contains(kern)).toList()) {
                String code = Files.readString(p, StandardCharsets.UTF_8);
                alleNutzer.append(code);
                String ohneBloecke = textblock.matcher(code).replaceAll(m -> {
                    if (lesend.matcher(m.group(1)).find()) {
                        verstoesse.add(p.getFileName() + ": Textblock " + m.group(1).strip().split("\\s+")[0]);
                    }
                    return "\"\"";
                });
                Matcher m = literal.matcher(ohneBloecke);
                while (m.find()) {
                    if (lesend.matcher(m.group(1)).find()) {
                        verstoesse.add(p.getFileName() + ": " + m.group(1));
                    }
                }
            }
        }
        assertTrue(verstoesse.isEmpty(), "Leseabfragen ausserhalb des Katalogs: " + verstoesse);
        for (LeseAbfrage a : LeseAbfrage.values()) {
            if (a.abfrage().bereich() == RegistrierteAbfrage.Bereich.ANWENDUNG) {
                String nutzer = a == LeseAbfrage.STABILE_SEITENIDENTITAET_SCHEMA || a == LeseAbfrage.ABSCHNITT_SCHEMA
                        ? Files.readString(quellen.resolve("de/kluecki/ordinata/security/SicherheitsStart.java"))
                        : alleNutzer.toString();
                assertTrue(nutzer.contains("LeseAbfrage." + a.name() + "."), "verwaister Eintrag " + a);
            }
        }
        assertTrue(alleNutzer.indexOf("OcrGebietssuche.alleWoerter(") >= 0);
        assertTrue(alleNutzer.indexOf("OcrGebietssuche.einzelmuster()") >= 0);
    }

    /**
     * Alle fachlichen Lesezugriffe ueber den echten Pfad Repository -> DatabaseConnection ->
     * VerbindungsFabrik -> Schutzhuelle -> Attrappe: keine Abweisung, und genau die
     * registrierten Abfragen erreichen den Treiber.
     */
    @Test
    void alleFachlichenLesezugriffeLaufenUeberDenKatalog() throws Exception {
        FakeJdbc treiber = starte();
        int vorher = treiber.sqlTexte.size();

        Connection c = DatabaseConnection.getConnection();
        HeftEintragRepository he = new HeftEintragRepository();
        he.findByHeft(1);
        // ORD-SEC-02b: Attrappe liefert keine Zeile -> fail closed (Ausnahme statt false)
        assertThrows(IllegalStateException.class, () -> he.hatEintraegeZuHeft(1));
        he.findByTitelContains("Post");
        he.findByTitelContainsAndBandId("Post", 2);
        he.findByTitelContainsAndGebiet("Post", "Bayern");
        he.findAllTypen();
        HeftRepository h = new HeftRepository();
        h.findByBand(2);
        assertThrows(IllegalStateException.class, () -> h.hatHefteZuBand(2));
        h.findById(3);
        InhaltseinheitRepository ie = new InhaltseinheitRepository();
        ie.findInhaltstypIdByName("Verordnung");
        ie.findByHeftEintragId(4);
        ie.findAbschnitte(5);
        new InhaltstypRepository().findAllInhaltstypen();
        new OcrPruefungRepository().pruefeBand(2, "OFFEN");
        new OrdinataOcrKontrolleRepository(c).findAll();
        QuelleRepository q = new QuelleRepository();
        q.findAll();
        q.findBandId("Bayern", "1850-1871");
        q.findBandId("Bayern", "1850");
        q.findHauptbandId("Bayern", "1850-1871");
        q.findHauptbandId("Bayern", "1850");
        q.findBandTitelByGebiet("Bayern");
        q.findBandNavigationByGebiet("Bayern");
        q.findHauptbaendeByGebiet("Bayern");
        q.findUnterbaendeByParentId(2);
        q.findUnterbandTitelByParentId(2);
        q.hatUnterbaende(2);
        q.unterbandExistiert(2, "Teil 1");
        assertThrows(IllegalStateException.class, () -> q.bandExistiert("Bayern", 1850));
        assertThrows(IllegalStateException.class, () -> q.hatBaenderZuGebiet("Bayern"));
        HilfeRepository hi = new HilfeRepository();
        hi.findAllThemen();
        hi.findSchritteByThemaId(1);
        hi.findHinweiseBySchrittId(1);
        hi.findAlleThemen();
        hi.findSchritteZuThema(1);
        SeitenMappingRepository sm = new SeitenMappingRepository();
        sm.findByBandId(2);
        // 01d.4c F5: Neuaufbau ohne Einfuegen verlangt vollstaendiges Mapping; hier nur die Lesezugriffe der Vorschau
        sm.vorschau(2, List.of("a.jpg"), List.of(), true, true);
        sm.findLogischeSeiteByBandIdAndBildIndex(2, 1);
        sm.countByBandId(2);
        sm.findLogischeSeiteByBandIdAndDateiname(2, "a.jpg");
        sm.findDateinameByBandIdAndLogischeSeite(2, "1");
        sm.findeVerwaisteDateinamenZuBand(2, List.of("a.jpg"));
        sm.findeNichtGemappteDateinamenZuBand(2, List.of("a.jpg"));
        SeitenOCRRepository so = new SeitenOCRRepository();
        // ORD-SEC-02c.6i: ein identischer Kandidat, damit auch der Datensatz nach SeitenOCRID gelesen wird
        treiber.antwort(LeseAbfrage.SEITENOCR_DATEINAMEN_ZU_BAND.sql(), java.util.Map.of("SeitenOCRID", 7, "Dateiname", " A.JPG"));
        so.findByBandIdAndDateiname(2, "a.jpg");
        so.existsByBandIdAndDateiname(2, "a.jpg");
        so.sucheOcrText(2, "Post", "enthält", 0, 50);
        so.sucheOcrTextAlleGebiete("Post", "enthält", 0, 50);
        so.sucheOcrTextImGebiet("Bayern", "Post", "enthält", 1850, 1871, 0, 50);
        so.sucheOcrTextImGebiet("Bayern", "Post Amt Brief", "enthält alle Wörter", null, null, 0, 50);
        try (var bestand = new de.kluecki.db.repository.RechercheRepository(new de.kluecki.db.repository.OcrSuchabbruch())) {
            bestand.baende();
            bestand.hefteintraege();
            bestand.inhalte();
            bestand.seiten(2, s -> { });
        }
        var arbeit = new de.kluecki.db.repository.OcrArbeitsstandRepository();
        arbeit.lade(7);
        treiber.antwort(LeseAbfrage.OCR_HEFTGRENZEN.sql(), java.util.Map.of("MappingIDVon", 2, "MappingIDBis", 3));
        assertThrows(IllegalArgumentException.class, () -> arbeit.ladeBereich(2, 1));
        arbeit.historie(7);
        Method laden = OcrDownloadService.class.getDeclaredMethod("ladeSeitenMappings", int.class);
        laden.setAccessible(true);
        laden.invoke(new OcrDownloadService(), 2);

        Set<String> erreicht = new TreeSet<>();
        for (String sql : treiber.sqlTexte.subList(vorher, treiber.sqlTexte.size())) {
            RegistrierteAbfrage a = K.erkenne(sql);
            assertNotNull(a, "nicht registrierter Text am Treiber: " + sql);
            if (a.bereich() == RegistrierteAbfrage.Bereich.ANWENDUNG) {
                erreicht.add(a.kennung()); // Pruefabfragen laufen vor der Freigabe auf der Treiberverbindung
            }
        }
        Set<String> erwartet = new TreeSet<>(ERWARTET_ANWENDUNG);
        erwartet.removeAll(NUR_AUS_SCHREIBMETHODE);
        erwartet.add("OCRSUCHE.GEBIET");
        erwartet.add("OCRSUCHE.GEBIET_ALLE_WOERTER[3]");
        assertEquals(erwartet, erreicht);
        assertFalse(protokoll().contains("SCHREIBSPERRE_JDBC"), "keine Abweisung fachlicher Lesezugriffe erwartet");
    }

    // ------------------------------------------------------------------------------------------
    // Unbekannte Kennungen, manipulierte Texte, dynamische Bestandteile
    // ------------------------------------------------------------------------------------------

    @Test
    void unbekannteAbfragekennungenWerdenAbgewiesen() {
        for (String kennung : new String[]{"HEFT.UNBEKANNT", "", null, "heft.nach_band", "HEFT.NACH_BAND ",
                "OCRSUCHE.GEBIET_ALLE_WOERTER[51]", "OCRSUCHE.GEBIET_ALLE_WOERTER[0]", "SELECT 1"}) {
            SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, () -> K.abfrage(kennung));
            assertEquals(SicherheitsAusnahme.Art.ABFRAGEKATALOG, e.art());
        }
        assertEquals(LeseAbfrage.HEFT_NACH_BAND.sql(), K.abfrage("HEFT.NACH_BAND").sql());
    }

    @Test
    void manipulierteAbfragenErreichenDenTreiberNicht() {
        String basis = LeseAbfrage.HEFT_NACH_BAND.sql();
        String ocr = OcrGebietssuche.alleWoerter(3).sql();
        String einzel = OcrGebietssuche.einzelmuster().sql();
        List<String> manipuliert = new ArrayList<>(List.of(
                basis + " ", " " + basis, basis.replace("?", "1"), basis + "; DELETE FROM dbo.Heft",
                basis.replace("WHERE", "/* x */ WHERE"), basis.toLowerCase(), basis.replace("= ?", "= ? OR 1 = 1"),
                basis.replace("FROM dbo.Heft", "FROM dbo.Quelle"), basis.replace("\n", "\r\n"),
                ocr.replaceFirst("s\\.OCRText LIKE \\?", "s.OCRText LIKE '%x%'"),
                ocr.replace(") OR (", ") OR 1 = 1 OR ("),
                einzel.replace("s.OCRText LIKE ? OR", "s.OCRText LIKE ? OR 1 = 1 OR"),
                einzel.replace("ORDER BY", "UNION SELECT 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13 ORDER BY"),
                einzel.replace("s.OCRText LIKE ? OR s.OCRTextKorrigiert LIKE ?", mehrwortBedingung(51)),
                einzel.replace("s.OCRText LIKE ? OR s.OCRTextKorrigiert LIKE ?", "1 = 0"),
                LeseAbfrage.QUELLE_ALLE.sql().replace("FROM Quelle", "FROM dbo.Quelle"),
                "SELECT HeftID FROM dbo.Heft WHERE BandID = ?"));
        manipuliert.add(einzel.replace("s.OCRText LIKE ? OR s.OCRTextKorrigiert LIKE ?", mehrwortBedingung(3)
                .replace("AND s.OCRTextKorrigiert", "OR s.OCRTextKorrigiert")));
        FakeJdbc treiber = new FakeJdbc();
        List<String> abgewiesen = new ArrayList<>();
        Connection c = SchreibgeschuetzteVerbindung.umhuelle(treiber.verbindung(), abgewiesen::add);
        for (String sql : manipuliert) {
            assertNull(K.erkenne(sql), sql);
            assertThrows(SQLException.class, () -> c.prepareStatement(sql), sql);
            assertThrows(SQLException.class, () -> c.prepareStatement(sql, java.sql.ResultSet.TYPE_FORWARD_ONLY,
                    java.sql.ResultSet.CONCUR_READ_ONLY), sql);
        }
        assertTrue(treiber.sqlTexte.isEmpty(), "manipulierte Abfrage erreichte den Treiber");
        assertEquals(2 * manipuliert.size(), abgewiesen.size());
        assertNull(K.erkenne(null));
    }

    @Test
    void dynamischeFormKenntNurIhreEndlichenVarianten() {
        assertThrows(IllegalArgumentException.class, () -> OcrGebietssuche.alleWoerter(0));
        assertThrows(IllegalArgumentException.class, () -> OcrGebietssuche.alleWoerter(-1));
        assertThrows(IllegalArgumentException.class,
                () -> OcrGebietssuche.alleWoerter(OcrGebietssuche.MAX_SUCHWOERTER + 1));
        for (int n = 1; n <= OcrGebietssuche.MAX_SUCHWOERTER; n++) {
            RegistrierteAbfrage v = OcrGebietssuche.alleWoerter(n);
            assertEquals(v, K.erkenne(v.sql()));
            assertEquals("OCRSUCHE.GEBIET_ALLE_WOERTER[" + n + "]", v.kennung());
            assertEquals(7 + 2 * n, v.parameter().size());
            assertEquals(2 * n, v.sql().split("LIKE \\?", -1).length - 1);
            assertTrue(SqlLeseKlassifizierer.istLesend(v.sql()));
        }
        // Die Vorlage selbst (mit Platzhalter %s) ist keine registrierte Abfrage
        assertNull(K.erkenne(OcrGebietssuche.einzelmuster().sql()
                .replace("s.OCRText LIKE ? OR s.OCRTextKorrigiert LIKE ?", "%s")));
    }

    // ------------------------------------------------------------------------------------------
    // Parameter
    // ------------------------------------------------------------------------------------------

    /** Tatsaechlich gebundene Werte der Mehrwortsuche (ueber den echten Repository-Pfad). */
    @Test
    void ocrMehrwortsucheBindetAlleWerteAlsParameter() throws Exception {
        FakeJdbc treiber = starte();
        new SeitenOCRRepository().sucheOcrTextImGebiet("Bayern", "Post  Amt", "enthält alle Wörter", 1850, 1871, 10, 50);
        assertEquals(List.of("setString(1)=Bayern", "setObject(2)=1850", "setObject(3)=1850", "setObject(4)=1871",
                "setObject(5)=1871", "setString(6)=%Post%", "setString(7)=%Amt%", "setString(8)=%Post%",
                // ORD-REST-04 (ORD-008): Offset zaehlt gefilterte Treffer; SQL liest ab Zeile 0 bis Offset + Limit
                "setString(9)=%Amt%", "setInt(10)=0", "setInt(11)=60"), treiber.bindungen);
        String sql = treiber.sqlTexte.get(treiber.sqlTexte.size() - 1);
        assertEquals(OcrGebietssuche.alleWoerter(2).sql(), sql);
        assertFalse(sql.contains("Post") || sql.contains("Bayern") || sql.contains("1850"));

        treiber.bindungen.clear();
        String boese = "x'; DELETE FROM dbo.Heft --";
        new SeitenOCRRepository().sucheOcrTextImGebiet("Bayern", boese, "enthält", null, null, 0, 50);
        assertEquals(List.of("setString(1)=Bayern", "setObject(2)=null", "setObject(3)=null", "setObject(4)=null",
                "setObject(5)=null", "setString(6)=%" + boese + "%", "setString(7)=%" + boese + "%",
                "setInt(8)=0", "setInt(9)=50"), treiber.bindungen);
        assertEquals(OcrGebietssuche.einzelmuster().sql(), treiber.sqlTexte.get(treiber.sqlTexte.size() - 1));
        assertFalse(protokoll().contains("SCHREIBSPERRE_JDBC"));
    }

    @Test
    void unzulaessigeBindungenErreichenDenTreiberNicht() throws SQLException {
        FakeJdbc treiber = new FakeJdbc();
        List<String> abgewiesen = new ArrayList<>();
        Connection c = SchreibgeschuetzteVerbindung.umhuelle(treiber.verbindung(), abgewiesen::add);

        PreparedStatement ganzzahl = c.prepareStatement(LeseAbfrage.HEFT_NACH_BAND.sql());
        PreparedStatement ocr = c.prepareStatement(OcrGebietssuche.einzelmuster().sql());
        int vorher = treiber.aufrufe.size();
        assertThrows(SQLException.class, () -> ganzzahl.setString(1, "1"));
        assertThrows(SQLException.class, () -> ganzzahl.setInt(0, 1));
        assertThrows(SQLException.class, () -> ganzzahl.setInt(2, 1));
        assertThrows(SQLException.class, () -> ganzzahl.setObject(1, 1));
        assertThrows(SQLException.class, () -> ganzzahl.setObject(1, null));
        assertThrows(SQLException.class, () -> ganzzahl.setLong(1, 1L));
        assertThrows(SQLException.class, () -> ganzzahl.setNull(1, java.sql.Types.INTEGER));
        assertThrows(SQLException.class, () -> ocr.setObject(2, 1850L));
        assertThrows(SQLException.class, () -> ocr.setObject(2, "1850"));
        assertThrows(SQLException.class, () -> ocr.setObject(1, "Bayern"));
        assertThrows(SQLException.class, () -> ocr.setInt(1, 5));
        assertThrows(SQLException.class, () -> ocr.setString(2, "1850"));
        assertThrows(SQLException.class, () -> ocr.setString(10, "x"));
        assertEquals(vorher, treiber.aufrufe.size(), "unzulaessige Bindung erreichte den Treiber");
        assertEquals(13, abgewiesen.size());

        ganzzahl.setInt(1, 2);
        ocr.setString(1, "Bayern");
        ocr.setObject(2, 1850);
        ocr.setObject(3, null);
        ocr.setInt(4, 1871);
        ocr.clearParameters();
        assertEquals(List.of("setInt(1)=2", "setString(1)=Bayern", "setObject(2)=1850", "setObject(3)=null",
                "setInt(4)=1871"), treiber.bindungen);
    }

    // ------------------------------------------------------------------------------------------
    // Abgrenzung: Pruefabfragen, Schreibfunktionen, Katalogaufbau
    // ------------------------------------------------------------------------------------------

    @Test
    void pruefabfragenDesCoreSindInDerAnwendungNichtZulaessig() {
        FakeJdbc treiber = new FakeJdbc();
        Connection c = SchreibgeschuetzteVerbindung.umhuelle(treiber.verbindung(), s -> { });
        for (LeseAbfrage a : List.of(LeseAbfrage.SICHERHEIT_IDENTITAET, LeseAbfrage.SICHERHEIT_RECHTE)) {
            assertNotNull(K.erkenne(a.sql()));
            assertThrows(SQLException.class, () -> c.prepareStatement(a.sql()));
        }
        assertTrue(treiber.sqlTexte.isEmpty());
    }

    /** Jede schreibende SQL-Anweisung der Repositories bleibt unregistriert und wird vor dem Treiber abgewiesen. */
    @Test
    void schreibendeAnweisungenBleibenGesperrt() throws Exception {
        Pattern textblock = Pattern.compile("\"\"\"\\R(.*?)\"\"\"", Pattern.DOTALL);
        Pattern literal = Pattern.compile("\"((?:INSERT|UPDATE|DELETE|MERGE)\\b[^\"]*)\"");
        Pattern schreibend = Pattern.compile("^\\s*(INSERT|UPDATE|DELETE|MERGE|IF\\s+EXISTS)\\b",
                Pattern.CASE_INSENSITIVE);
        List<String> texte = new ArrayList<>();
        try (Stream<Path> s = Files.walk(Path.of("src/main/java/de/kluecki/db/repository"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).toList()) {
                String code = Files.readString(p, StandardCharsets.UTF_8);
                Matcher m = textblock.matcher(code);
                while (m.find()) {
                    if (schreibend.matcher(m.group(1)).find()) {
                        texte.add(m.group(1).stripIndent());
                    }
                }
                Matcher l = literal.matcher(code);
                while (l.find()) {
                    texte.add(l.group(1));
                }
            }
        }
        // ORD-SEC-02b: 37 (SeitenOCR-Import getrennt in UPDATE/INSERT, Hilfe-Reihenfolge in einer Transaktion)
        // ORD-SEC-02b.1: 36 (Mapping-Neuaufbau gemeinsam: Loeschen, Verschieben, Einfuegen, Positionieren)
        // ORD-DATA-01b: 39 (OCR-Update getrennt nach TXT/Download; Neuaufbau fuehrt SeitenOCR und
        //               OcrPruefentscheidung mit)
        // ORD-DATA-01b.1: 38 (einheitliche OCR-Schreibregel: ein gemeinsames Update ohne Seitenangaben)
        // ORD-DATA-01d.2: 37 (UPDATE LogischeSeite entfernt, E-D1)
        // ORD-040.1: 44 (Reihenfolgetausch der Abschnitte)
        assertEquals(44, texte.size(), "Anzahl schreibender SQL-Texte in den Repositories hat sich geaendert");
        FakeJdbc treiber = new FakeJdbc();
        Connection c = SchreibgeschuetzteVerbindung.umhuelle(treiber.verbindung(), s -> { });
        for (String sql : texte) {
            assertNull(K.erkenne(sql), sql);
            assertThrows(SQLException.class, () -> c.prepareStatement(sql), sql);
        }
        assertTrue(treiber.sqlTexte.isEmpty(), "schreibende Anweisung erreichte den Treiber");
    }

    @Test
    void katalogWeistUngueltigeEintraegeBeimAufbauAb() {
        String sql = "SELECT HeftID FROM dbo.Heft WHERE BandID = ?";
        List<RegistrierteAbfrage.ParameterTyp> eins = List.of(RegistrierteAbfrage.ParameterTyp.GANZZAHL);
        RegistrierteAbfrage gut = lesend("TEST.GUT", sql, eins);
        assertNotNull(new SqlAbfrageKatalog(List.of(gut), List.of()).erkenne(sql));

        RegistrierteAbfrage schreibend = new RegistrierteAbfrage("TEST.SCHREIBEN",
                "UPDATE dbo.Heft SET Ort = ? WHERE HeftID = ?", List.of(RegistrierteAbfrage.ParameterTyp.TEXT,
                RegistrierteAbfrage.ParameterTyp.GANZZAHL), RegistrierteAbfrage.Zugriffsart.SCHREIBEN,
                RegistrierteAbfrage.Bereich.ANWENDUNG);
        List<List<RegistrierteAbfrage>> ungueltig = List.of(
                List.of(schreibend),
                List.of(lesend("TEST.LOESCHEN", "DELETE FROM dbo.Heft WHERE HeftID = ?", eins)),
                List.of(lesend("TEST.WARTEN", "SELECT 1 WAITFOR DELAY '00:00:05'", List.of())),
                List.of(gut, lesend("TEST.GUT", sql + " ORDER BY HeftID", eins)),
                List.of(gut, lesend("TEST.ANDERS", sql, eins)),
                List.of(lesend("TEST.ZU_WENIG", sql, List.of())),
                List.of(lesend("TEST.ZU_VIEL", sql, List.of(RegistrierteAbfrage.ParameterTyp.GANZZAHL,
                        RegistrierteAbfrage.ParameterTyp.TEXT))),
                List.of(lesend("test.klein", sql, eins)),
                List.of(lesend("OHNEPUNKT", sql, eins)));
        for (List<RegistrierteAbfrage> eintraege : ungueltig) {
            assertThrows(IllegalArgumentException.class, () -> new SqlAbfrageKatalog(eintraege, List.of()),
                    eintraege.toString());
        }
    }

    @Test
    void platzhalterInLiteralenUndBezeichnernZaehlenNicht() {
        assertEquals(1, SqlAbfrageKatalog.zaehlePlatzhalter("SELECT '?' AS [a?], \"b?\" FROM t WHERE x = ?"));
        assertEquals(2, SqlAbfrageKatalog.zaehlePlatzhalter("SELECT 'it''s ?' FROM t WHERE x = ? AND y = ?"));
    }

    // ------------------------------------------------------------------------------------------
    // Inventar referenzierter Objekte und Funktionen
    // ------------------------------------------------------------------------------------------

    @Test
    void referenzierteObjekteUndFunktionenEntsprechenDemInventar() {
        Pattern objekt = Pattern.compile("\\b(?:FROM|JOIN)\\s+((?:dbo\\.)?)(\\w+)", Pattern.CASE_INSENSITIVE);
        Pattern aufruf = Pattern.compile("\\b([A-Za-z_]+)\\s*\\(");
        Set<String> keineFunktion = Set.of("IN", "AS", "ON", "AND", "OR", "NOT", "EXISTS", "VALUES", "OVER", "FROM",
                "WHERE", "SELECT");
        Set<String> objekte = new TreeSet<>();
        Set<String> ohneSchema = new TreeSet<>();
        Set<String> funktionen = new TreeSet<>();
        for (RegistrierteAbfrage a : K.alle()) {
            if (a.bereich() != RegistrierteAbfrage.Bereich.ANWENDUNG) {
                continue;
            }
            if (a.kennung().equals("SICHERHEIT.STABILE_SEITENIDENTITAET")) {
                Matcher system = Pattern.compile("\\bsys\\.([a-z_]+)").matcher(a.sql());
                Set<String> katalogsicht = new TreeSet<>();
                while (system.find()) {
                    katalogsicht.add(system.group(1));
                }
                assertEquals(Set.of("columns", "tables", "schemas", "key_constraints", "foreign_keys", "check_constraints"), katalogsicht);
                continue;
            }
            if (a.kennung().equals("SICHERHEIT.ABSCHNITT_SCHEMA")) {
                Matcher system = Pattern.compile("\\bsys\\.([a-z_]+)").matcher(a.sql());
                Set<String> katalogsicht = new TreeSet<>();
                while (system.find()) {
                    katalogsicht.add(system.group(1));
                }
                assertEquals(Set.of("tables", "schemas", "columns", "computed_columns", "check_constraints", "extended_properties", "indexes", "index_columns",
                        "foreign_keys", "foreign_key_columns"), katalogsicht);
                continue;
            }
            Matcher m = objekt.matcher(a.sql());
            while (m.find()) {
                objekte.add(m.group(2));
                if (m.group(1).isEmpty()) {
                    ohneSchema.add(m.group(2));
                }
            }
            Matcher f = aufruf.matcher(a.sql());
            while (f.find()) {
                String name = f.group(1).toUpperCase();
                if (!keineFunktion.contains(name)) {
                    funktionen.add(name);
                }
            }
        }
        assertEquals(new TreeSet<>(ERWARTET_OBJEKTE), objekte);
        assertEquals(new TreeSet<>(ERWARTET_OHNE_SCHEMA), ohneSchema);
        assertEquals(new TreeSet<>(ERWARTET_FUNKTIONEN), funktionen);
    }

    // ------------------------------------------------------------------------------------------
    // K02: gemeinsamer unveraenderlicher Textindex
    // ------------------------------------------------------------------------------------------

    @Test
    void gemeinsamerTextindexIstVollstaendigEindeutigUndUnveraenderlich() {
        java.util.Map<String, RegistrierteAbfrage> index = K.textindex();
        assertEquals(ERWARTET_ANWENDUNG.size() + 2 + 1 + OcrGebietssuche.MAX_SUCHWOERTER, index.size());
        index.forEach((text, a) -> assertEquals(text, a.sql()));
        assertEquals(index.size(), K.alle().stream().map(RegistrierteAbfrage::kennung).distinct().count());
        assertEquals(new java.util.HashSet<>(index.values()), new java.util.HashSet<>(K.alle()));
        for (LeseAbfrage a : LeseAbfrage.values()) {
            assertSame(a.abfrage(), index.get(a.sql()));
        }
        for (RegistrierteAbfrage v : OcrGebietssuche.FORM.alleVarianten()) {
            assertEquals(v, index.get(v.sql()));
        }
        RegistrierteAbfrage beliebig = LeseAbfrage.HEFT_NACH_ID.abfrage();
        assertThrows(UnsupportedOperationException.class, () -> index.put("SELECT 1", beliebig));
        assertThrows(UnsupportedOperationException.class, () -> index.remove(beliebig.sql()));
        assertThrows(UnsupportedOperationException.class, index::clear);
        assertThrows(UnsupportedOperationException.class, () -> K.alle().remove(beliebig));
        assertThrows(UnsupportedOperationException.class, () -> K.alle().clear());
    }

    @Test
    void eindeutigkeitGiltUeberStatischeUndDynamischeAbfragenGemeinsam() {
        RegistrierteAbfrage einzel = OcrGebietssuche.einzelmuster();
        RegistrierteAbfrage gleicherText = lesend("TEST.GLEICHER_TEXT", einzel.sql(), einzel.parameter());
        RegistrierteAbfrage gleicheKennung = lesend("OCRSUCHE.GEBIET", "SELECT HeftID FROM dbo.Heft", List.of());
        for (RegistrierteAbfrage a : List.of(gleicherText, gleicheKennung)) {
            assertThrows(IllegalArgumentException.class,
                    () -> new SqlAbfrageKatalog(List.of(a), List.of(OcrGebietssuche.FORM)), a.kennung());
        }
        DynamischeAbfrageForm doppelt = einfacheForm(new ArrayList<>(List.of(
                lesend("TEST.A", "SELECT HeftID FROM dbo.Heft", List.of()),
                lesend("TEST.B", "SELECT HeftID FROM dbo.Heft", List.of()))));
        assertThrows(IllegalArgumentException.class, () -> new SqlAbfrageKatalog(List.of(), List.of(doppelt)));
        DynamischeAbfrageForm nichtLesend = einfacheForm(new ArrayList<>(List.of(
                lesend("TEST.C", "DELETE FROM dbo.Heft", List.of()))));
        assertThrows(IllegalArgumentException.class, () -> new SqlAbfrageKatalog(List.of(), List.of(nichtLesend)));
    }

    /** Freigegeben wird nur, was beim Aufbau im Index stand; spaetere Varianten einer Form nicht. */
    @Test
    void keineFreigabeentscheidungAusserhalbDesIndex() throws SQLException {
        List<RegistrierteAbfrage> varianten = new ArrayList<>(List.of(
                lesend("TEST.FORM[1]", "SELECT HeftID FROM dbo.Heft", List.of())));
        SqlAbfrageKatalog katalog = new SqlAbfrageKatalog(List.of(), List.of(einfacheForm(varianten)));
        String spaet = "SELECT HeftID FROM dbo.Heft WHERE BandID = ?";
        varianten.add(lesend("TEST.FORM[2]", spaet, List.of(RegistrierteAbfrage.ParameterTyp.GANZZAHL)));
        assertNull(katalog.erkenne(spaet));
        FakeJdbc treiber = new FakeJdbc();
        Connection c = SchreibgeschuetzteVerbindung.umhuelle(treiber.verbindung(), s -> { }, katalog);
        assertThrows(SQLException.class, () -> c.prepareStatement(spaet));
        assertTrue(treiber.sqlTexte.isEmpty());
        assertNotNull(c.prepareStatement("SELECT HeftID FROM dbo.Heft"));
    }

    // ------------------------------------------------------------------------------------------
    // OCR-Grenzfaelle ueber den Repository-Pfad (1, 50, 51 Suchwoerter)
    // ------------------------------------------------------------------------------------------

    @Test
    void ocrMehrwortsucheGrenzfaelleUeberDenRepositoryPfad() throws Exception {
        FakeJdbc treiber = starte();
        SeitenOCRRepository repo = new SeitenOCRRepository();

        repo.sucheOcrTextImGebiet("Bayern", "Post", "enthält alle Wörter", null, null, 0, 50);
        assertEquals(OcrGebietssuche.alleWoerter(1).sql(), treiber.sqlTexte.get(treiber.sqlTexte.size() - 1));
        assertEquals(9, treiber.bindungen.size());

        treiber.bindungen.clear();
        String fuenfzig = java.util.stream.IntStream.rangeClosed(1, 50).mapToObj(i -> "w" + i)
                .collect(Collectors.joining(" "));
        repo.sucheOcrTextImGebiet("Bayern", fuenfzig, "enthält alle Wörter", null, null, 0, 50);
        assertEquals(OcrGebietssuche.alleWoerter(50).sql(), treiber.sqlTexte.get(treiber.sqlTexte.size() - 1));
        assertEquals(7 + 100, treiber.bindungen.size());
        assertEquals("setString(6)=%w1%", treiber.bindungen.get(5));
        assertEquals("setString(56)=%w1%", treiber.bindungen.get(55));
        assertEquals("setString(105)=%w50%", treiber.bindungen.get(104));

        int texteVorher = treiber.sqlTexte.size();
        int signaturenVorher = treiber.signaturen.size();
        assertThrows(IllegalArgumentException.class, () -> repo.sucheOcrTextImGebiet("Bayern", fuenfzig + " w51",
                "enthält alle Wörter", null, null, 0, 50));
        assertEquals(texteVorher, treiber.sqlTexte.size(), "51 Woerter erreichten den Treiber");
        assertEquals(signaturenVorher, treiber.signaturen.size(), "51 Woerter oeffneten eine Verbindung");
        assertFalse(protokoll().contains("SCHREIBSPERRE_JDBC"));
    }

    // ------------------------------------------------------------------------------------------

    private static DynamischeAbfrageForm einfacheForm(List<RegistrierteAbfrage> varianten) {
        return () -> varianten;
    }

    private FakeJdbc starte() throws Exception {
        FakeJdbc treiber = FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
        Path datei = new TestKonfiguration(tmp).schreibeDatei();
        SicherheitsStart.starte(datei, TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN),
                (url, p) -> treiber.verbindung(), Clock.systemDefaultZone());
        return treiber;
    }

    private String protokoll() throws Exception {
        return Files.readString(SicherheitsKontext.aktuell().protokoll().aktuelleDatei(), StandardCharsets.UTF_8);
    }

    private static RegistrierteAbfrage lesend(String kennung, String sql, List<RegistrierteAbfrage.ParameterTyp> p) {
        return new RegistrierteAbfrage(kennung, sql, p, RegistrierteAbfrage.Zugriffsart.LESEN,
                RegistrierteAbfrage.Bereich.ANWENDUNG);
    }

    private static String mehrwortBedingung(int n) {
        String original = String.join(" AND ", java.util.Collections.nCopies(n, "s.OCRText LIKE ?"));
        String korrigiert = String.join(" AND ", java.util.Collections.nCopies(n, "s.OCRTextKorrigiert LIKE ?"));
        return "(" + original + ") OR (" + korrigiert + ")";
    }
}
