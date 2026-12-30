package de.kluecki.ordinata.security;

import de.kluecki.db.model.OcrPruefungEintrag;
import de.kluecki.db.model.SeitenOCR;
import de.kluecki.db.repository.OcrPruefungRepository;
import de.kluecki.db.repository.SeitenMappingRepository;
import de.kluecki.db.repository.SeitenOCRRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * ORD-DATA-01b: Absicherung der Seitenzuordnung (Download-Schreibpfad, BildIndex-Neuaufbau, Mapping-Bereinigung,
 * OCR-Pruefung). Attrappen ohne Datenbank; Fallmuster aus der Bestandsaufnahme ORD-DATA-01a.
 * ORD-DATA-01b.1: BSB-Quellidentitaet, Ueberspringen nach Identitaetsregel, vollstaendiger Endzustand beim
 * Neuaufbau, einheitliche OCR-Schreibregel, kombinierte Pruefstatus. Kein Integrationsnachweis gegen SQL Server.
 */
class SeitenzuordnungAbsicherungTest {

    private static final int BAND = 7;

    @TempDir
    Path tmp;

    private SchreibFake schreibFake;

    @BeforeEach
    void zentraleSperreImTempDir() {
        Schreibjournal.zentraleWurzel = tmp.resolve("pd").resolve("Ordinata").resolve("Schreibsperre");
    }

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    private static FakeJdbc leseFake() {
        return FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
    }

    private SicherheitsKontext starteKorrektur(SchreibFake fake, String einstiege) throws Exception {
        return starteKorrektur(fake, leseFake(), einstiege);
    }

    private SicherheitsKontext starteKorrektur(SchreibFake fake, FakeJdbc lesen, String einstiege) throws Exception {
        schreibFake = fake;
        Path dateiCfg = new TestKonfiguration(tmp).setze("ordinata.modus", "KORREKTUR")
                .setze("db.login.schreiben", SchreibbetriebTest.SCHREIBER)
                .setze("zugangsdaten.ziel.schreiben", SchreibbetriebTest.ZIEL_SCHREIBEN)
                .setze("freigabe.einstiege", einstiege)
                .setze("freigabe.bis", "2026-12-31").schreibeDatei();
        ZugangsdatenQuelle quelle = ziel -> ziel.equals(SchreibbetriebTest.ZIEL_SCHREIBEN)
                ? new Zugangsdaten(SchreibbetriebTest.SCHREIBER, "geheim-Schreiben".toCharArray())
                : new Zugangsdaten(TestKonfiguration.LOGIN, "geheim-Lesen".toCharArray());
        return SicherheitsStart.starte(dateiCfg, quelle, (url, p) -> url.contains("-Schreiben")
                ? schreibFake.verbindung() : lesen.verbindung(), SchreibRestkorrekturTest.HEUTE);
    }

    private static Map<String, Object> zeile(Object... spaltenUndWerte) {
        Map<String, Object> z = new LinkedHashMap<>();
        for (int i = 0; i < spaltenUndWerte.length; i += 2) {
            z.put((String) spaltenUndWerte[i], spaltenUndWerte[i + 1]);
        }
        return z;
    }

    private static List<String> aenderungen(SchreibFake f, String praefix) {
        return f.ausfuehrungen.stream().filter(a -> a.startsWith(praefix)).toList();
    }

    private static String journal(SicherheitsKontext k) throws Exception {
        return Files.readString(k.schreibjournal().aktuelleDatei(), StandardCharsets.UTF_8);
    }

    // ======================================================================== Download-Schreibpfad

    /** Bestand fuer den OCR-Schreibpfad: Mapping-Zeilen {ID, Datei, Index, LogSeite}, OCR-Zeilen {ID, Datei}. */
    private SchreibFake ocrFake(List<Object[]> mapping, List<Object[]> ocr, String text, Integer ocrIndex) {
        return ocrFake(mapping, ocr, text, ocrIndex, ocrIndex == null ? null : String.valueOf(ocrIndex), List.of());
    }

    /** wie oben; {@code kollation}: Zeilen, die die Datenbank als gleichnamig behandelt ({ID, Datei}). */
    private SchreibFake ocrFake(List<Object[]> mapping, List<Object[]> ocr, String text, Integer ocrIndex,
                                String ocrSeite, List<Object[]> kollation) {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.zeilen.put("SELECT COUNT(*) FROM dbo.Quelle", List.of(Map.of("n", 1)));
        f.antwortFunktion = sql -> {
            if (sql.startsWith("SELECT MappingID, Dateiname, BildIndex, LogischeSeite FROM dbo.SeitenMapping")) {
                return mapping.stream().map(m -> zeile("MappingID", m[0], "Dateiname", m[1], "BildIndex", m[2],
                        "LogischeSeite", m[3])).toList();
            }
            if (sql.startsWith("SELECT MappingID, Dateiname FROM dbo.SeitenMapping")) {
                return List.of();   // kein kollationsgleicher Fremdtreffer
            }
            if (sql.startsWith("SELECT SeitenOCRID, Dateiname FROM dbo.SeitenOCR")) {
                if (sql.contains("AND Dateiname = ?")) {
                    return kollation.stream().map(o -> zeile("SeitenOCRID", o[0], "Dateiname", o[1])).toList();
                }
                return ocr.stream().map(o -> zeile("SeitenOCRID", o[0], "Dateiname", o[1])).toList();
            }
            if (sql.startsWith("SELECT SeitenOCRID FROM dbo.SeitenOCR")) {
                return ocr.stream().map(o -> zeile("SeitenOCRID", o[0])).toList();
            }
            if (sql.startsWith("SELECT OCRText FROM dbo.SeitenOCR")) {
                return List.of(zeile("OCRText", text));
            }
            if (sql.startsWith("SELECT BildIndex FROM dbo.SeitenOCR")) {
                return List.of(zeile("BildIndex", ocrIndex));
            }
            if (sql.startsWith("SELECT LogischeSeite FROM dbo.SeitenOCR")) {
                return List.of(zeile("LogischeSeite", ocrSeite));
            }
            if (sql.startsWith("UPDATE dbo.SeitenOCR")) {   // Originalersetzung (OUTPUT)
                return List.of(zeile("Gekennzeichnet", 0));
            }
            return null;
        };
        return f;
    }

    private static SeitenOCR download(String datei, int bildIndexDesAufrufers) {
        SeitenOCR o = new SeitenOCR();
        o.setBandID(BAND);
        o.setBildIndex(bildIndexDesAufrufers);
        o.setDateiname(datei);
        o.setLogischeSeite("falsch");
        o.setOcrText("neuer Text");
        o.setOcrQuelle("BLB");
        o.setOcrFormat("ALTO");
        return o;
    }

    @Test
    void erneuterDownloadLaesstBildIndexUndLogischeSeiteUnveraendert() throws Exception {
        // Band-36-Muster: vorhandene ALTO-Zeile liegt auf Index 5, das Mapping auf 3
        SchreibFake f = ocrFake(List.<Object[]>of(new Object[]{35220, "7484512.jpg", 3, "3"}),
                List.<Object[]>of(new Object[]{81344, "7484512.jpg"}), "vorhandener Text", 5);
        SicherheitsKontext k = starteKorrektur(f, "OCR_IMPORT");
        assertEquals(SeitenOCRRepository.ImportErgebnis.ORIGINAL_BEHALTEN,
                new SeitenOCRRepository().insertOrUpdate(download("7484512.jpg", 3)));
        List<String> updates = aenderungen(f, "UPDATE dbo.SeitenOCR");
        assertEquals(List.of("UPDATE dbo.SeitenOCR [neuer Text, BLB, ALTO, 81344]"), updates,
                "nur Fuellfelder, adressiert ueber die SeitenOCRID");
        String sql = f.sqlTexte.stream().filter(s -> s.startsWith("UPDATE dbo.SeitenOCR")).findFirst().orElseThrow();
        assertFalse(sql.contains("BildIndex") || sql.contains("LogischeSeite"), sql);
        assertTrue(sql.strip().endsWith("WHERE SeitenOCRID = ?"), sql);
        assertTrue(journal(k).contains("OCR: BildIndex 5, Seite 5; Mapping: BildIndex 3, Seite 3) und bleibt unveraendert"),
                journal(k));
    }

    @Test
    void neueDownloadzeileErhaeltIndexUndSeiteAusDemMapping() throws Exception {
        SchreibFake f = ocrFake(List.<Object[]>of(new Object[]{11, "a.jpg", 5, "5"}), List.of(), null, null);
        starteKorrektur(f, "OCR_IMPORT");
        assertEquals(SeitenOCRRepository.ImportErgebnis.NEU, new SeitenOCRRepository().insertOrUpdate(download("A.JPG", 99)));
        assertEquals(List.of("INSERT INTO dbo.SeitenOCR [7, 5, A.JPG, 5, neuer Text, BLB, ALTO, 11]"),
                aenderungen(f, "INSERT INTO dbo.SeitenOCR"), "Index und logische Seite 5 aus dem Mapping, nicht 99/falsch");
    }

    @Test
    void mehrdeutigesOderFehlendesMappingWirdImDownloadAbgewiesen() throws Exception {
        List<List<Object[]>> faelle = List.of(
                List.<Object[]>of(new Object[]{32432, "6926069.jpg", 24, "24"}, new Object[]{32433, "6926069.jpg", 25, "25"}),
                List.<Object[]>of(new Object[]{1, "6926068.jpg", 23, "23"}));
        for (List<Object[]> mapping : faelle) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = ocrFake(mapping, List.<Object[]>of(new Object[]{32414, "6926069.jpg"}), "Text", 25);
            starteKorrektur(f, "OCR_IMPORT");
            SchreibFehler sf = assertThrows(SchreibFehler.class,
                    () -> new SeitenOCRRepository().insertOrUpdate(download("6926069.jpg", 24)));
            assertEquals(SchreibFehler.Art.ZEILENZAHL, sf.art());
            assertTrue(sf.getMessage().contains("mehrdeutige Zuordnung") || sf.getMessage().contains("keinen Eintrag"),
                    sf.getMessage());
            assertTrue(f.ausfuehrungen.isEmpty(), "keine Aenderung: " + f.ausfuehrungen);
            assertTrue(SchreibFehler.istNachweislichNichtGespeichert(sf), "Download zaehlt den Fall und faehrt fort");
        }
    }

    @Test
    void jpegZeileWirdNichtUeberJpgMappingGeschrieben() throws Exception {
        // OCR-ID-33489-Muster: TXT-Zeile 6926069.jpeg, Mapping nur 6926069.jpg
        SchreibFake f = ocrFake(List.<Object[]>of(new Object[]{32432, "6926069.jpg", 24, "24"}),
                List.<Object[]>of(new Object[]{33489, "6926069.jpeg"}), "Text", 23);
        starteKorrektur(f, "OCR_IMPORT");
        SchreibFehler sf = assertThrows(SchreibFehler.class,
                () -> new SeitenOCRRepository().insertOrUpdate(download("6926069.jpeg", 24)));
        assertTrue(sf.getMessage().contains("keinen Eintrag"), sf.getMessage());
        assertTrue(f.ausfuehrungen.isEmpty());
    }

    // ======================================================================== BildIndex-Neuaufbau

    /** Bestand: Mapping a(1), b(2), c(3); abhaengige Zeilen frei waehlbar. */
    private SchreibFake neuaufbauFake(List<Map<String, Object>> mapping, List<Map<String, Object>> ocr,
                                      List<Map<String, Object>> entscheidungen, List<Map<String, Object>> hefte) {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.zeilen.put("SELECT COUNT(*) FROM dbo.Quelle", List.of(Map.of("n", 1)));
        f.antwortFunktion = sql -> {
            boolean nachgefuehrt = f.ausfuehrungen.stream().anyMatch(a -> a.startsWith("UPDATE o SET") || a.startsWith("UPDATE p SET"));
            if (sql.startsWith("SELECT MappingID, Dateiname, BildIndex, LogischeSeite FROM dbo.SeitenMapping")) {
                var nach = spieleMappingNach(mapping, f.ausfuehrungen);
                return mapping.stream().map(m -> {
                    String index = nach.get((Integer) m.get("MappingID"))[0];
                    return zeile("MappingID", m.get("MappingID"), "Dateiname", m.get("Dateiname"),
                            "BildIndex", index, "LogischeSeite", index);
                }).toList();
            }
            if (sql.startsWith("SELECT MappingID, Dateiname, BildIndex, LogischeSeite FROM dbo.SeitenOCR")) {
                var nach = spieleMappingNach(mapping, f.ausfuehrungen);
                return ocr.stream().map(o -> {
                    var seite = mapping.stream().filter(m -> SeitenMappingRepository.schluessel((String) m.get("Dateiname"))
                            .equals(SeitenMappingRepository.schluessel((String) o.get("Dateiname")))).findFirst();
                    Integer id = seite.map(m -> (Integer) m.get("MappingID")).orElse(null);
                    Object index = nachgefuehrt && id != null ? nach.get(id)[0] : o.get("BildIndex");
                    return zeile("MappingID", id, "Dateiname", o.get("Dateiname"), "BildIndex", index, "LogischeSeite", index);
                }).toList();
            }
            if (sql.startsWith("SELECT MappingID, BildIndex FROM dbo.OcrPruefentscheidung")) {
                var nach = spieleMappingNach(mapping, f.ausfuehrungen);
                return entscheidungen.stream().map(e -> {
                    Integer id = mapping.stream().filter(m -> m.get("BildIndex").equals(e.get("BildIndex")))
                            .map(m -> (Integer) m.get("MappingID")).findFirst().orElse(null);
                    Object index = nachgefuehrt && id != null ? nach.get(id)[0] : e.get("BildIndex");
                    return zeile("MappingID", id, "BildIndex", index);
                }).toList();
            }
            if (sql.startsWith("SELECT COUNT(*) FROM dbo.SeitenOCR")) {
                return List.of(Map.of("n", ocr.size()));
            }
            if (sql.startsWith("SELECT COUNT(*) FROM dbo.OcrPruefentscheidung")) {
                return List.of(Map.of("n", entscheidungen.size()));
            }
            if (sql.startsWith("SELECT MappingID, Dateiname, BildIndex FROM dbo.SeitenMapping")) {
                return mapping;
            }
            if (sql.equals(LeseAbfrage.SEITENMAPPING_DATEINAMEN_ZU_BAND.sql())) {   // Mapping erweitern
                return mapping;
            }
            if (sql.startsWith("SELECT COUNT(*) FROM dbo.SeitenMapping WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ?")) {
                long eingefuegt = f.ausfuehrungen.stream().filter(a -> a.startsWith("INSERT INTO dbo.SeitenMapping")).count();
                return List.of(Map.of("n", sql.contains("AND (") ? 0 : mapping.size() + (int) eingefuegt));
            }
            if (sql.startsWith("SELECT SeitenOCRID, Dateiname, BildIndex FROM dbo.SeitenOCR")) {
                return ocr;
            }
            if (sql.startsWith("SELECT SeitenOCRID, Dateiname FROM dbo.SeitenOCR")) {
                return ocr.stream().map(o -> zeile("SeitenOCRID", o.get("SeitenOCRID"), "Dateiname", o.get("Dateiname")))
                        .toList();
            }
            if (sql.startsWith("SELECT OcrPruefentscheidungID, BildIndex FROM dbo.OcrPruefentscheidung")) {
                return entscheidungen;
            }
            if (sql.startsWith("SELECT HeftID, SeiteVon, SeiteBis, MappingIDVon, MappingIDBis FROM dbo.Heft")
                    || sql.startsWith("SELECT SeiteVon, SeiteBis, MappingIDVon, MappingIDBis FROM dbo.Heft")) {
                return hefte.stream().map(h -> {
                    Object von = h.get("SeiteVon");
                    Object bis = h.get("SeiteBis");
                    Object idVon = mapping.stream().filter(m -> m.get("BildIndex").equals(von))
                            .map(m -> m.get("MappingID")).findFirst().orElse(null);
                    Object idBis = mapping.stream().filter(m -> m.get("BildIndex").equals(bis))
                            .map(m -> m.get("MappingID")).findFirst().orElse(null);
                    if (sql.startsWith("SELECT SeiteVon")) {
                        return zeile("SeiteVon", von, "SeiteBis", bis, "MappingIDVon", idVon, "MappingIDBis", idBis);
                    }
                    return zeile("HeftID", h.get("HeftID"), "SeiteVon", von, "SeiteBis", bis,
                            "MappingIDVon", idVon, "MappingIDBis", idBis);
                }).toList();
            }
            if (sql.startsWith("SELECT HeftID, SeiteVon, SeiteBis FROM dbo.Heft")) {
                return hefte;
            }
            return null;
        };
        f.aenderungen = sql -> sql.startsWith("UPDATE o SET") ? ocr.size()
                : sql.startsWith("UPDATE p SET") ? entscheidungen.size()
                : sql.contains("BildIndex = BildIndex + ?") ? mapping.size() : 1;
        return f;
    }

    private static List<Map<String, Object>> abc() {
        return List.of(zeile("MappingID", 11, "Dateiname", "a.jpg", "BildIndex", 1),
                zeile("MappingID", 12, "Dateiname", "b.jpg", "BildIndex", 2),
                zeile("MappingID", 13, "Dateiname", "c.jpg", "BildIndex", 3));
    }

    private static Map<String, Object> ocr(int id, String datei, Integer index) {
        return zeile("SeitenOCRID", id, "Dateiname", datei, "BildIndex", index);
    }

    private static Map<String, Object> pe(int id, int index) {
        return zeile("OcrPruefentscheidungID", id, "BildIndex", index);
    }

    @Test
    void indexverschiebungFuehrtOcrUndPruefentscheidungenInDerselbenTransaktionMit() throws Exception {
        SchreibFake f = neuaufbauFake(abc(),
                List.of(ocr(101, "A.JPG", 1), ocr(102, "b.jpg", 2), ocr(103, " c.jpg", 3)),
                List.of(pe(201, 3), pe(202, 1)),
                List.of(zeile("HeftID", 1, "SeiteVon", 1, "SeiteBis", 1)));   // Bezug vor der ersten Verschiebung
        SicherheitsKontext k = starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        assertEquals(3, new SeitenMappingRepository().synchronisiereBildIndexNachDateinamen(BAND,
                List.of("a.jpg", "c.jpg", "b.jpg")));
        // ORD-DATA-01d.2: BildIndex und LogischeSeite der OCR-Zeile gemeinsam
        assertEquals(1, aenderungen(f, "UPDATE o SET").size());
        assertEquals(1, aenderungen(f, "UPDATE p SET").size());
        assertTrue(f.sqlTexte.stream().anyMatch(sql -> sql.contains("m.MappingID = o.MappingID")));
        assertTrue(f.sqlTexte.stream().anyMatch(sql -> sql.contains("m.MappingID = p.MappingID")));
        assertEquals(1, f.ereignisse.stream().filter("commit"::equals).count(), "eine Transaktion");
        assertTrue(journal(k).contains("OCR-Positionskopien: 3"), journal(k));
    }

    // ======================================================================== ORD-DATA-01d.2 / ORD-105

    /**
     * Spielt die ausgefuehrten Mapping-Anweisungen auf einer Tabelle im Speicher nach (Ausgangsbestand mit
     * LogischeSeite = BildIndex) und prueft nach <em>jeder</em> Anweisung die beiden eindeutigen Indizes
     * UX (BandID, BildIndex) und UX (BandID, LogischeSeite). Liefert den Endzustand MappingID -> {Index, Seite}.
     * Ersetzt keinen Test am echten SQL Server (Reihenfolge innerhalb einer Anweisung wird nicht nachgebildet).
     */
    private static Map<Integer, String[]> spieleMappingNach(List<Map<String, Object>> bestand, List<String> ausfuehrungen) {
        Map<Integer, String[]> t = new java.util.TreeMap<>();
        for (Map<String, Object> z : bestand) {
            String i = String.valueOf(z.get("BildIndex"));
            t.put((Integer) z.get("MappingID"), new String[]{i, i});
        }
        int neueId = 1000;
        for (String a : ausfuehrungen) {
            if (!a.startsWith("UPDATE dbo.SeitenMapping") && !a.startsWith("INSERT INTO dbo.SeitenMapping")) {
                continue;
            }
            String[] p = a.substring(a.indexOf('[') + 1, a.lastIndexOf(']')).split(", ");
            if (a.startsWith("INSERT")) {                       // [Band, Index, Datei, Seite]
                t.put(neueId++, new String[]{p[1], p[3]});
            } else if (p.length == 3) {                         // Stufe 1: [Verschiebung, Verschiebung, Band]
                int v = Integer.parseInt(p[0]);
                for (String[] w : t.values()) {
                    int alt = Integer.parseInt(w[0]);
                    w[0] = String.valueOf(alt + v);
                    w[1] = String.valueOf(alt + Integer.parseInt(p[1]));
                }
            } else if (p.length == 4) {                         // Positionieren: [Index, Seite, MappingID, Band]
                t.put(Integer.parseInt(p[2]), new String[]{p[0], p[1]});
            } else {
                fail("unerwartete Mapping-Anweisung (alte Form ohne LogischeSeite?): " + a);
            }
            for (int spalte = 0; spalte < 2; spalte++) {
                Set<String> werte = new HashSet<>();
                for (String[] w : t.values()) {
                    assertTrue(werte.add(w[spalte]), (spalte == 0 ? "UX BildIndex" : "UX LogischeSeite")
                            + " verletzt nach: " + a);
                }
            }
        }
        return t;
    }

    @Test
    void ord105_einfuegungMittenImBandVerletztKeinenEindeutigenIndexUndHaeltPositionsgleichheit() throws Exception {
        SchreibFake f = neuaufbauFake(abc(), List.of(), List.of(), List.of());
        starteKorrektur(f, "MAPPING_SYNCHRONISIEREN");
        assertEquals(1, new SeitenMappingRepository().synchronisiereMappingMitDateiliste(BAND,
                List.of("a.jpg", "x.jpg", "b.jpg", "c.jpg")));
        assertTrue(f.sqlTexte.stream().anyMatch(s -> s.contains("SET BildIndex = BildIndex + ?,")
                && s.contains("LogischeSeite = CONVERT(nvarchar(20), BildIndex + ?)")), "Stufe 1 verschiebt beide Spalten");
        Map<Integer, String[]> ende = spieleMappingNach(abc(), f.ausfuehrungen);
        assertEquals(4, ende.size());
        for (Map.Entry<Integer, String[]> e : ende.entrySet()) {
            assertEquals(e.getValue()[0], e.getValue()[1], "LogischeSeite = BildIndex fuer MappingID " + e.getKey());
        }
        assertEquals("2", ende.get(1000)[0], "x.jpg auf Position 2");
        assertEquals(List.of("1", "3", "4"), List.of(ende.get(11)[0], ende.get(12)[0], ende.get(13)[0]));
        assertTrue(f.sqlTexte.stream().anyMatch(s -> s.contains("LogischeSeite <> CONVERT(nvarchar(20), BildIndex)")),
                "Abschlusspruefung auf Positionsgleichheit");
        assertEquals(1, f.ereignisse.stream().filter("commit"::equals).count());
    }

    @Test
    void f5FehlendeListenWerdenInAllenPositionspfadenAbgewiesen() throws Exception {
        pruefeUngueltigePositionsliste("GRUNDMAPPING", null,
                SeitenMappingRepository::initialisiereGrundmappingFuerBand, "Dateiliste fehlt");
        pruefeUngueltigePositionsliste("MAPPING_SYNCHRONISIEREN", null,
                SeitenMappingRepository::synchronisiereMappingMitDateiliste, "Dateiliste fehlt");
        pruefeUngueltigePositionsliste("BILDINDEX_NEUAUFBAU", null,
                SeitenMappingRepository::synchronisiereBildIndexNachDateinamen, "Dateiliste fehlt");
        pruefeUngueltigePositionsliste("MAPPING_EINTRAG_LOESCHEN,BILDINDEX_NEUAUFBAU", null,
                (r, band, liste) -> r.bereinigeMapping(band, List.of(), liste, true), "Dateiliste fehlt");
    }

    @Test
    void f5ErweiternVerwirftUngueltigeListenVorDemEinfuegen() throws Exception {
        var erweitern = (Positionsaufruf) SeitenMappingRepository::erweitereMappingFuerBandFallsNoetig;
        pruefeUngueltigePositionsliste("MAPPING_ERWEITERN", null, erweitern, "Dateiliste fehlt");
        for (String leer : java.util.Arrays.asList(null, "", " \t")) {
            pruefeUngueltigePositionsliste("MAPPING_ERWEITERN", java.util.Arrays.asList("a.jpg", leer, "b.jpg"),
                    erweitern, "Position 2");
        }
        pruefeUngueltigePositionsliste("MAPPING_ERWEITERN", List.of("a.jpg", " A.JPG"), erweitern, "mehrfach");
    }

    @FunctionalInterface
    private interface Positionsaufruf {
        void ausfuehren(SeitenMappingRepository repository, int band, List<String> dateien);
    }

    private void pruefeUngueltigePositionsliste(String einstieg, List<String> dateien,
                                               Positionsaufruf aufruf, String meldung) throws Exception {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        SchreibFake f = neuaufbauFake(List.of(), List.of(), List.of(), List.of());
        starteKorrektur(f, einstieg);
        SchreibFehler fehler = assertThrows(SchreibFehler.class,
                () -> aufruf.ausfuehren(new SeitenMappingRepository(), BAND, dateien));
        assertTrue(fehler.getMessage().contains(meldung), fehler::getMessage);
        assertTrue(f.ausfuehrungen.isEmpty());
        assertTrue(f.ereignisse.contains("rollback"));
        assertFalse(f.ereignisse.contains("commit"));
    }

    @Test
    void ord105_einfuegungAmAnfangUndAmEndeSowieReineVerschiebungHaltenPositionsgleichheit() throws Exception {
        record Fall(String einstieg, List<String> dateien, boolean synchronisieren, int neu) {
        }
        for (Fall fall : List.of(
                new Fall("MAPPING_SYNCHRONISIEREN", List.of("0.jpg", "a.jpg", "b.jpg", "c.jpg"), true, 1),
                new Fall("MAPPING_SYNCHRONISIEREN", List.of("a.jpg", "b.jpg", "c.jpg", "z.jpg"), true, 1),
                new Fall("BILDINDEX_NEUAUFBAU", List.of("c.jpg", "a.jpg", "b.jpg"), false, 0))) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauFake(abc(), List.of(), List.of(), List.of());
            starteKorrektur(f, fall.einstieg());
            SeitenMappingRepository r = new SeitenMappingRepository();
            if (fall.synchronisieren()) {
                r.synchronisiereMappingMitDateiliste(BAND, fall.dateien());
            } else {
                r.synchronisiereBildIndexNachDateinamen(BAND, fall.dateien());
            }
            Map<Integer, String[]> ende = spieleMappingNach(abc(), f.ausfuehrungen);
            assertEquals(3 + fall.neu(), ende.size(), fall.dateien().toString());
            for (String[] w : ende.values()) {
                assertEquals(w[0], w[1], fall.dateien() + ": LogischeSeite = BildIndex");
            }
        }
    }

    @Test
    void ord105_reineVerschiebungFuehrtAuchDieLogischeSeiteDerOcrMit() throws Exception {
        SchreibFake f = neuaufbauFake(abc(), List.of(ocr(101, "a.jpg", 1), ocr(103, "c.jpg", 3)), List.of(), List.of());
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        new SeitenMappingRepository().synchronisiereBildIndexNachDateinamen(BAND, List.of("c.jpg", "a.jpg", "b.jpg"));
        assertEquals(1, aenderungen(f, "UPDATE o SET").size());
        assertTrue(f.sqlTexte.stream().anyMatch(sql -> sql.contains("SET BildIndex = m.BildIndex, LogischeSeite = m.LogischeSeite")
                && sql.contains("m.MappingID = o.MappingID")));
    }

    @Test
    void einzeleintragUebernimmtKeineFremdeLogischeSeite() throws Exception {
        SchreibFake f = neuaufbauFake(abc(), List.of(), List.of(), List.of());
        starteKorrektur(f, "MAPPING_EINTRAG_ANLEGEN");
        de.kluecki.db.model.SeitenMapping neu = new de.kluecki.db.model.SeitenMapping();
        neu.setBandID(BAND);
        neu.setBildIndex(4);
        neu.setDateiname("d.jpg");
        neu.setLogischeSeite("XIV");
        new SeitenMappingRepository().insert(neu);
        List<String> inserts = f.ausfuehrungen.stream()
                .filter(a -> a.startsWith("INSERT") && a.contains("SeitenMapping")).toList();
        assertEquals(1, inserts.size(), inserts.toString());
        assertTrue(inserts.get(0).endsWith("[7, 4, d.jpg, 4]"), "logische Seite = BildIndex, Vorgabe ignoriert: " + inserts);
    }

    @Test
    void freieBearbeitungDerLogischenSeiteIstDeaktiviert() throws Exception {
        assertTrue(Schreibeinstieg.LOGISCHE_SEITE_AENDERN.istInEntwicklungsphaseDeaktiviert());
        assertTrue(java.util.Arrays.stream(SeitenMappingRepository.class.getDeclaredMethods())
                .noneMatch(m -> m.getName().equals("updateLogischeSeite")), "kein Schreibpfad fuer freie logische Seite");
        String app = Files.readString(Path.of("src/main/java/de/kluecki/db/PostverordnungenApp.java"), StandardCharsets.UTF_8);
        assertFalse(app.contains("colLogisch.setOnEditCommit"), "Spalte nicht bearbeitbar");
        assertTrue(app.contains("colLogisch.setEditable(false)"));
        // jede Mapping-Schreibanweisung, die BildIndex setzt, setzt auch LogischeSeite
        String repo = Files.readString(Path.of("src/main/java/de/kluecki/db/repository/SeitenMappingRepository.java"),
                StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(UPDATE dbo\\.SeitenMapping|UPDATE dbo\\.SeitenOCR|INSERT INTO (dbo\\.)?SeitenMapping)(.*?)\"\"\"",
                java.util.regex.Pattern.DOTALL).matcher(repo);
        int anzahl = 0;
        while (m.find()) {
            if (m.group(3).contains("BildIndex")) {
                anzahl++;
                assertTrue(m.group(3).contains("LogischeSeite"), "ohne LogischeSeite: " + m.group());
            }
        }
        assertEquals(6, anzahl, "Schreibanweisungen mit BildIndex im Mapping-Repository");
    }

    @Test
    void inkonsistenteOcrWirdAuchOhneIndexaenderungAbgewiesen() throws Exception {
        SchreibFake f = neuaufbauFake(abc(), List.of(ocr(103, "c.jpg", 5), ocr(104, "x.jpg", 9)),
                List.of(), List.of());
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        erwarteAbweisung(f, "unveraenderte Reihenfolge", "OCR-Zeile widerspricht", () ->
                new SeitenMappingRepository().synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "b.jpg", "c.jpg")));
    }

    @Test
    void neuaufbauWirdBeiNichtEindeutigMitfuehrbarenBezuegenKontrolliertVerweigert() throws Exception {
        record Fall(String name, List<Map<String, Object>> ocr, List<Map<String, Object>> pe,
                    List<Map<String, Object>> hefte, String meldung) {
        }
        List<Fall> faelle = List.of(
                new Fall("OCR mit bereits abweichendem Index (Band 36)", List.of(ocr(103, "c.jpg", 5)), List.of(), List.of(),
                        "OCR-Zeile widerspricht"),
                new Fall("mehrdeutige OCR-Zuordnung", List.of(ocr(106, "b.jpg", 2), ocr(107, " B.JPG", 2)), List.of(),
                        List.of(), "OCR-Zeile widerspricht"),
                new Fall("OCR ohne Index", List.of(ocr(105, "b.jpg", null)), List.of(), List.of(),
                        "OCR-Zeile widerspricht"),
                new Fall("Heftbezug im verschobenen Bereich", List.of(), List.of(),
                        List.of(zeile("HeftID", 5, "SeiteVon", 1, "SeiteBis", 2)), "fuer diesen Plan bestaetigt"));
        for (Fall fall : faelle) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauFake(abc(), fall.ocr(), fall.pe(), fall.hefte());
            starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
            SchreibFehler sf = assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                    .synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "c.jpg", "b.jpg")), fall.name());
            assertEquals(SchreibFehler.Art.ZEILENZAHL, sf.art(), fall.name());
            assertTrue(sf.getMessage().contains(fall.meldung()), fall.name() + ": " + sf.getMessage());
            assertTrue(f.ausfuehrungen.isEmpty(), fall.name() + ": nichts verschoben " + f.ausfuehrungen);
        }
    }

    @Test
    void doppelteMappingZeileBleibtUnaufgeloest() throws Exception {
        // Band-126-Muster: Neuaufbau weist ab, bevor abhaengige Zeilen gelesen werden
        SchreibFake f = neuaufbauFake(List.of(zeile("MappingID", 32432, "Dateiname", "6926069.jpg", "BildIndex", 24),
                zeile("MappingID", 32433, "Dateiname", "6926069.jpg", "BildIndex", 25)), List.of(), List.of(), List.of());
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        SchreibFehler sf = assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                .synchronisiereBildIndexNachDateinamen(BAND, List.of("6926069.jpg")));
        assertTrue(sf.getMessage().contains("Mapping-Positionsregel"), sf.getMessage());
        assertTrue(f.ausfuehrungen.isEmpty());
    }

    @Test
    void verwaisteMappingZeileMitOcrOderEntscheidungWirdNichtGeloescht() throws Exception {
        List<Map<String, Object>> mapping = List.of(zeile("MappingID", 11, "Dateiname", "a.jpg", "BildIndex", 1),
                zeile("MappingID", 12, "Dateiname", "6953112.jpg", "BildIndex", 2));
        for (boolean mitOcr : new boolean[]{true, false}) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauFake(mapping, mitOcr ? List.of(ocr(301, "6953112.jpg", 2)) : List.of(),
                    mitOcr ? List.of() : List.of(pe(401, 2)), List.of());
            starteKorrektur(f, "MAPPING_EINTRAG_LOESCHEN,BILDINDEX_NEUAUFBAU");
            SchreibFehler sf = assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                    .bereinigeMapping(BAND, List.of("6953112.jpg"), List.of("a.jpg"), true));
            assertTrue(sf.getMessage().contains(mitOcr ? "OCR 301" : "Pruefentscheidung 401"), sf.getMessage());
            assertTrue(f.ausfuehrungen.isEmpty(), "nichts geloescht: " + f.ausfuehrungen);
        }
    }

    // ======================================================================== OCR-Pruefung

    private static OcrPruefungEintrag seite(int index, String datei, Boolean erledigt) {
        OcrPruefungEintrag e = new OcrPruefungEintrag();
        e.setBandID(BAND);
        e.setBildIndex(index);
        e.setDateiname(datei);
        e.setLogischeSeite(String.valueOf(index));
        e.setIstErledigt(erledigt);
        if (erledigt != null) {
            e.setEntscheidungsart("LEERE_SEITE");
        }
        return e;
    }

    private static OcrPruefungRepository.OcrZeile oz(int id, String datei, Integer index, boolean ohneText) {
        return new OcrPruefungRepository.OcrZeile(id, datei, index, "BLB", "ALTO", ohneText);
    }

    private static Map<String, String> status(List<OcrPruefungEintrag> l) {
        Map<String, String> m = new LinkedHashMap<>();
        for (OcrPruefungEintrag e : l) {
            m.put(e.getBildIndex() + ":" + e.getDateiname(), e.getOcrStatus() + "/" + e.getSeitenOCRID());
        }
        return m;
    }

    @Test
    void ocrPruefungOrdnetUeberDieDateiidentitaetStattUeberIndexgleichheitZu() {
        List<OcrPruefungEintrag> seiten = new ArrayList<>(List.of(
                seite(3, "7484512.jpg", null),       // OCR liegt auf Index 5 (Band 36)
                seite(4, "7484513.jpg", null),       // OCR auf Index 4 gehoert einer fremden Datei
                seite(5, "A.JPG", null),             // Schreibweise abweichend, Index gleich
                seite(6, "leer.jpg", null),
                seite(24, "6926069.jpg", true),      // doppelt im Mapping
                seite(25, "6926069.jpg", null),
                seite(26, "x.jpg", null)));          // nur x.jpeg vorhanden
        List<OcrPruefungRepository.OcrZeile> ocr = List.of(
                oz(81344, "7484512.jpg", 5, false), oz(81343, "7484511.jpg", 4, false), oz(1, " a.jpg", 5, false),
                oz(2, "leer.jpg", 6, true), oz(32414, "6926069.jpg", 25, false), oz(33489, "x.jpeg", 26, false));
        Map<String, String> erwartet = new LinkedHashMap<>();
        erwartet.put("3:7484512.jpg", OcrPruefungRepository.STATUS_INDEX_ABWEICHEND + "/81344");
        erwartet.put("4:7484513.jpg", OcrPruefungRepository.STATUS_KEIN_OCR + "/null");
        erwartet.put("6:leer.jpg", OcrPruefungRepository.STATUS_LEER + "/2");
        erwartet.put("24:6926069.jpg", OcrPruefungRepository.STATUS_MAPPING_MEHRDEUTIG + "/null");
        erwartet.put("25:6926069.jpg", OcrPruefungRepository.STATUS_MAPPING_MEHRDEUTIG + "/null");
        erwartet.put("26:x.jpg", OcrPruefungRepository.STATUS_KEIN_OCR + "/null");
        assertEquals(erwartet, status(OcrPruefungRepository.bewerte(seiten, ocr, "ALLE")),
                "5:A.JPG ist zutreffend vorhanden und wird nicht gelistet");
    }

    @Test
    void ocrPruefungFiltertAnsichtWieBisher() {
        List<OcrPruefungEintrag> seiten = List.of(seite(1, "a.jpg", null), seite(2, "b.jpg", false), seite(3, "c.jpg", true));
        assertEquals(List.of(1, 2), OcrPruefungRepository.bewerte(seiten, List.of(), "OFFEN").stream()
                .map(OcrPruefungEintrag::getBildIndex).toList());
        assertEquals(List.of(3), OcrPruefungRepository.bewerte(seiten, List.of(), "GEKLAERT").stream()
                .map(OcrPruefungEintrag::getBildIndex).toList());
        assertEquals(3, OcrPruefungRepository.bewerte(seiten, List.of(), "ALLE").size());
        assertOcrOhneMehrdeutigkeit();
    }

    private static void assertOcrOhneMehrdeutigkeit() {
        List<OcrPruefungEintrag> l = OcrPruefungRepository.bewerte(List.of(seite(1, "d.jpg", null)),
                List.of(oz(1, "d.jpg", 1, false), oz(2, " d.jpg", 1, false)), "ALLE");
        assertEquals(OcrPruefungRepository.STATUS_OCR_MEHRDEUTIG, l.get(0).getOcrStatus());
    }

    // ======================================================================== ORD-DATA-01b.1

    /** BSB-Abrufpfad ohne Netz: protokolliert die angefragten URLs und liefert eine einzeilige hOCR-Seite. */
    private static final class BsbOhneNetz extends de.kluecki.ocr.OcrDownloadService {
        final List<String> urls = new ArrayList<>();

        @Override
        protected String ladeHocr(String url) {
            urls.add(url);
            return "<div class='ocr_page'><span class='ocr_line'><span class='ocrx_word'>Wort</span></span></div>";
        }
    }

    private static Map<String, Object> mz(int index, String datei) {
        return zeile("MappingID", datei.equals("strasse.jpg") ? 43 : 41,
                "BildIndex", index, "Dateiname", datei, "LogischeSeite", String.valueOf(index));
    }

    @Test
    void bsbAbrufWeistKonkurrierendeDateinamensstaemmeAbUndLaedtNurEindeutigeSeiten() throws Exception {
        FakeJdbc lesen = leseFake();
        lesen.mehrzeilig.put(LeseAbfrage.OCRDOWNLOAD_SEITENMAPPING_ZU_BAND.sql(),
                List.of(mz(1, "100.jpg"), mz(2, "100.jpeg"), mz(3, "102.jpg"), mz(4, " 103.JPG"), mz(5, "103.jpg")));
        SchreibFake f = ocrFake(List.<Object[]>of(new Object[]{41, "102.jpg", 3, "3"}), List.of(), null, null);
        starteKorrektur(f, lesen, "OCR_IMPORT");
        BsbOhneNetz bsb = new BsbOhneNetz();
        List<String> meldungen = new ArrayList<>();
        de.kluecki.ocr.OcrDownloadService.OcrDownloadErgebnis erg =
                bsb.downloadUndImportiereBsbOcrFuerBand(BAND, "bsb00000001", false, meldungen::add);
        assertEquals(List.of("https://api.digitale-sammlungen.de/ocr/bsb00000001/102"), bsb.urls,
                "kein Abruf fuer konkurrierende Staemme 100 (.jpg/.jpeg) und 103 (doppelt)");
        assertEquals(4, erg.fehler(), String.join("\n", meldungen));
        assertEquals(1, erg.erfolgreich(), String.join("\n", meldungen));
        assertEquals(List.of("INSERT INTO dbo.SeitenOCR [7, 3, 102.jpg, 3, Wort, BSB/MDZ Digitale Sammlungen / bsb00000001, hOCR, 41]"),
                aenderungen(f, "INSERT INTO dbo.SeitenOCR"));
        assertTrue(meldungen.stream().filter(m -> m.contains("keine eindeutige BSB-Quellidentitaet")).count() == 4,
                String.join("\n", meldungen));
    }

    @Test
    void bsbAbrufVerwirftSeitDownloadErsetzteMappingId() throws Exception {
        FakeJdbc lesen = leseFake();
        lesen.mehrzeilig.put(LeseAbfrage.OCRDOWNLOAD_SEITENMAPPING_ZU_BAND.sql(), List.of(mz(3, "102.jpg")));
        SchreibFake f = ocrFake(List.<Object[]>of(new Object[]{42, "102.jpg", 3, "3"}), List.of(), null, null);
        starteKorrektur(f, lesen, "OCR_IMPORT");
        List<String> meldungen = new ArrayList<>();
        var ergebnis = new BsbOhneNetz().downloadUndImportiereBsbOcrFuerBand(
                BAND, "bsb00000001", false, meldungen::add);
        assertEquals(1, ergebnis.fehler());
        assertTrue(meldungen.stream().anyMatch(m -> m.contains("seit Beginn des OCR-Abrufs")));
        assertTrue(f.ausfuehrungen.isEmpty());
    }

    @Test
    void ueberspringenWertetNurDieIdentischeDateiAus() throws Exception {
        String sql = LeseAbfrage.SEITENOCR_DATEINAMEN_ZU_BAND.sql();
        Map<List<String>, Object> faelle = new LinkedHashMap<>();
        faelle.put(List.of("Straße.jpg"), false);          // kollationsgleicher Fremdtreffer (Latin1_General_CI_AS)
        faelle.put(List.of("strasse.jpeg"), false);        // andere Endung
        faelle.put(List.of(" STRASSE.JPG"), true);         // identisch nach der Normalisierungsregel
        faelle.put(List.of("strasse.jpg", "Strasse.JPG"), "mehrdeutig");
        for (Map.Entry<List<String>, Object> fall : faelle.entrySet()) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            FakeJdbc lesen = leseFake();
            List<Map<String, Object>> zeilen = new ArrayList<>();
            for (String d : fall.getKey()) {
                zeilen.add(zeile("SeitenOCRID", zeilen.size() + 1, "Dateiname", d));
            }
            lesen.mehrzeilig.put(sql, zeilen);
            starteKorrektur(SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0), lesen, "OCR_IMPORT");
            if (fall.getValue() instanceof Boolean erwartet) {
                assertEquals(erwartet, new SeitenOCRRepository().existsByBandIdAndDateiname(BAND, "strasse.jpg"),
                        fall.getKey().toString());
            } else {
                assertThrows(SeitenOCRRepository.MehrdeutigeZuordnung.class,
                        () -> new SeitenOCRRepository().existsByBandIdAndDateiname(BAND, "strasse.jpg"));
            }
        }
    }

    @Test
    void bsbAbrufMitUeberspringenUeberspringtKeinenKollationsgleichenFremdtreffer() throws Exception {
        FakeJdbc lesen = leseFake();
        lesen.mehrzeilig.put(LeseAbfrage.OCRDOWNLOAD_SEITENMAPPING_ZU_BAND.sql(), List.of(mz(3, "strasse.jpg")));
        lesen.mehrzeilig.put(LeseAbfrage.SEITENOCR_DATEINAMEN_ZU_BAND.sql(),
                List.of(zeile("SeitenOCRID", 5, "Dateiname", "Straße.jpg")));
        SchreibFake f = ocrFake(List.<Object[]>of(new Object[]{43, "strasse.jpg", 3, "3"}),
                List.<Object[]>of(new Object[]{5, "Straße.jpg"}), "fremder Text", 3, "3",
                List.<Object[]>of(new Object[]{5, "Straße.jpg"}));
        starteKorrektur(f, lesen, "OCR_IMPORT");
        BsbOhneNetz bsb = new BsbOhneNetz();
        List<String> meldungen = new ArrayList<>();
        de.kluecki.ocr.OcrDownloadService.OcrDownloadErgebnis erg =
                bsb.downloadUndImportiereBsbOcrFuerBand(BAND, "bsb00000001", true, meldungen::add);
        assertEquals(1, bsb.urls.size(), "nicht wegen 'Straße.jpg' uebersprungen: " + meldungen);
        assertEquals(1, erg.fehler(), String.join("\n", meldungen));
        assertTrue(f.ausfuehrungen.isEmpty(), "Fremdzeile nicht ueberschrieben: " + f.ausfuehrungen);
    }

    /** Mapping a(1), c(3); Index 2 ist frei (Muster Band 19/75: Luecke mit verwaister Entscheidung). */
    private static List<Map<String, Object>> aLueckeC() {
        return List.of(zeile("MappingID", 11, "Dateiname", "a.jpg", "BildIndex", 1),
                zeile("MappingID", 13, "Dateiname", "c.jpg", "BildIndex", 3));
    }

    @Test
    void einfuegungB2ZwischenA1UndC3WirdBeiVerwaisterEntscheidungAufIndex2Verweigert() throws Exception {
        record Fall(String name, List<Map<String, Object>> ocr, List<Map<String, Object>> pe,
                    List<Map<String, Object>> hefte, String meldung) {
        }
        List<Fall> faelle = List.of(
                new Fall("verwaiste Entscheidung 2 erhielte b.jpg", List.of(), List.of(pe(74, 2)), List.of(),
                        "Pruefentscheidung widerspricht"),
                new Fall("OCR b.jpg ohne Mapping mit anderem Index", List.of(ocr(301, "b.jpg", 7)), List.of(), List.of(),
                        "OCR-Zeile widerspricht"),
                new Fall("Heftbezug auf Position 2 (vorhandene Indizes unveraendert)", List.of(), List.of(),
                        List.of(zeile("HeftID", 5, "SeiteVon", 2, "SeiteBis", 2)), "Bereichsgrenzen"));
        for (Fall fall : faelle) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauFake(aLueckeC(), fall.ocr(), fall.pe(), fall.hefte());
            starteKorrektur(f, "MAPPING_SYNCHRONISIEREN");
            SchreibFehler sf = assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                    .synchronisiereMappingMitDateiliste(BAND, List.of("a.jpg", "b.jpg", "c.jpg")), fall.name());
            assertEquals(SchreibFehler.Art.ZEILENZAHL, sf.art(), fall.name());
            assertTrue(sf.getMessage().contains(fall.meldung()), fall.name() + ": " + sf.getMessage());
            assertTrue(f.ausfuehrungen.isEmpty(), fall.name() + ": nichts geaendert " + f.ausfuehrungen);
            assertFalse(f.ereignisse.contains("commit"), fall.name());
        }
    }

    @Test
    void einfuegungOhneBetroffeneBezuegeWirdAusgefuehrt() throws Exception {
        SchreibFake f = neuaufbauFake(aLueckeC(), List.of(ocr(302, "c.jpg", 3)),
                List.of(), List.of(zeile("HeftID", 1, "SeiteVon", 1, "SeiteBis", 1)));
        starteKorrektur(f, "MAPPING_SYNCHRONISIEREN");
        new SeitenMappingRepository().synchronisiereMappingMitDateiliste(BAND, List.of("a.jpg", "b.jpg", "c.jpg"));
        assertEquals(1, aenderungen(f, "INSERT INTO dbo.SeitenMapping").size());
        assertTrue(f.ereignisse.contains("commit"));
    }

    /** ORD-040.1a (B1): Abschnitte {ID, Nr, von, bis} der Inhaltseinheit 21 (S. 1-2) nach der Umordnung. */
    private SchreibFake neuaufbauMitAbschnitten(Object[]... abschnitte) {
        SchreibFake f = neuaufbauFake(abc(), List.of(), List.of(), List.of());
        var bisher = f.antwortFunktion;
        f.antwortFunktion = sql -> {
            if (sql.startsWith("SELECT ParentInhaltseinheitID FROM dbo.Inhaltseinheit")) {
                return java.util.Arrays.stream(abschnitte).map(a -> zeile("ParentInhaltseinheitID", 21)).toList();
            }
            if (sql.startsWith("SELECT InhaltseinheitID, LfdNr, SeiteVon, SeiteBis FROM dbo.Inhaltseinheit")) {
                return java.util.Arrays.stream(abschnitte).map(a -> zeile("InhaltseinheitID", a[0], "LfdNr", a[1],
                        "SeiteVon", a[2], "SeiteBis", a[3])).toList();
            }
            if (sql.startsWith("SELECT SeiteVon, SeiteBis FROM dbo.Inhaltseinheit") && sql.endsWith("InhaltseinheitID = ?")) {
                return List.of(zeile("SeiteVon", 1, "SeiteBis", 2));
            }
            return bisher.apply(sql);
        };
        return f;
    }

    @Test
    void umordnungMitUnzulaessigenAbschnittenWirdVollstaendigZurueckgenommen() throws Exception {
        record Fall(String meldung, Object[][] abschnitte) {
        }
        for (Fall fall : List.of(
                new Fall("innerhalb der Inhaltseinheit", new Object[][]{{31, 1, 2, 3}}),
                new Fall("Abschnitt Nr. 2", new Object[][]{{31, 1, 1, 2}, {32, 2, 1, 2}}))) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauMitAbschnitten(fall.abschnitte());
            starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
            SchreibFehler sf = assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                    .synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "c.jpg", "b.jpg")));
            assertTrue(sf.getMessage().contains(fall.meldung()) && sf.getMessage().contains("neue Seitenreihenfolge"), sf.getMessage());
            assertTrue(f.ereignisse.contains("rollback") && !f.ereignisse.contains("commit"), f.ereignisse.toString());
        }
    }

    @Test
    void umordnungMitGrenzseiteUndMehrerenAufEinerSeiteBleibtZulaessig() throws Exception {
        SchreibFake f = neuaufbauMitAbschnitten(new Object[]{31, 1, 1, 2}, new Object[]{32, 2, 2, null}, new Object[]{33, 3, 2, 2});
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        new SeitenMappingRepository().synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "c.jpg", "b.jpg"));
        assertTrue(f.ereignisse.contains("commit"));
    }

    @Test
    void neuaufbauMitVerwaisterEntscheidungWirdAbgewiesen() throws Exception {
        SchreibFake f = neuaufbauFake(abc(), List.of(), List.of(pe(9, 9)), List.of());
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        erwarteAbweisung(f, "verwaiste Entscheidung", "Pruefentscheidung widerspricht", () ->
                new SeitenMappingRepository().synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "c.jpg", "b.jpg")));
    }

    @Test
    void fehlerWaehrendDerMitfuehrungRolltDenGesamtenNeuaufbauZurueck() throws Exception {
        SchreibFake f = neuaufbauFake(abc(), List.of(ocr(102, "b.jpg", 2), ocr(103, "c.jpg", 3)), List.of(), List.of());
        f.aenderungen = sql -> sql.startsWith("UPDATE o SET") ? 0
                : sql.contains("BildIndex = BildIndex + ?") ? 3 : 1;
        SicherheitsKontext k = starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                .synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "c.jpg", "b.jpg")));
        assertTrue(f.ereignisse.contains("rollback"), f.ereignisse.toString());
        assertFalse(f.ereignisse.contains("commit"), f.ereignisse.toString());
        assertFalse(aenderungen(f, "UPDATE dbo.SeitenMapping").isEmpty(), "Mapping war bereits verschoben (Rollback noetig)");
        assertFalse(k.schreibjournal().istGesperrt());
    }

    private static SeitenOCR txt(String datei) {
        SeitenOCR o = new SeitenOCR();
        o.setBandID(BAND);
        o.setBildIndex(99);
        o.setDateiname(datei);
        o.setLogischeSeite("falsch");
        o.setOcrText("Text");
        o.setOcrQuelle("Extern");
        o.setOcrFormat("TXT");
        return o;
    }

    @Test
    void txtUebernahmeUndOriginalersetzungErhaltenAbweichendeSeitenangaben() throws Exception {
        SchreibFake f = ocrFake(List.<Object[]>of(new Object[]{35220, "7484512.jpg", 3, "3"}),
                List.<Object[]>of(new Object[]{81344, "7484512.jpg"}), "vorhandener Text", 5, "XII", List.of());
        SicherheitsKontext k = starteKorrektur(f, "OCR_IMPORT,OCR_ORIGINAL_ERSETZEN");
        SeitenOCRRepository repo = new SeitenOCRRepository();
        assertEquals(SeitenOCRRepository.ImportErgebnis.ORIGINAL_BEHALTEN, repo.importiereTxt(txt("7484512.jpg")));
        var alt = SchreibbetriebTest.ocrStand(81344, 35220, "vorhandener Text", null);
        SchreibbetriebTest.arbeitsstand(f, alt);
        assertFalse(repo.ersetzeOriginalOcr(txt("7484512.jpg"), alt));
        List<String> sql = f.sqlTexte.stream().filter(s -> s.startsWith("UPDATE dbo.SeitenOCR")).toList();
        assertEquals(2, sql.size(), sql.toString());
        assertTrue(sql.stream().noneMatch(s -> s.contains("BildIndex") || s.contains("LogischeSeite")), sql.toString());
        assertTrue(sql.stream().allMatch(s -> s.strip().endsWith("SeitenOCRID = ?")), sql.toString());
        String hinweis = "OCR: BildIndex 5, Seite XII; Mapping: BildIndex 3, Seite 3) und bleibt unveraendert";
        String j = journal(k);
        assertEquals(2, j.split(java.util.regex.Pattern.quote(hinweis), -1).length - 1, j);
        assertTrue(j.contains("Seitenzuordnung unveraendert"), j);
        assertEquals(null, SeitenOCRRepository.abweichung(3, "3", 3, "3"));
    }

    @Test
    void ocrPruefungZeigtGleichzeitigeAuffaelligkeiten() {
        List<OcrPruefungEintrag> seiten = new ArrayList<>(List.of(
                seite(3, "leer.jpg", null),       // leere OCR auf abweichendem Index
                seite(4, "ohne.jpg", null),       // leere OCR ohne Index
                seite(5, "gut.jpg", null),
                seite(24, "d.jpg", null),         // Mapping doppelt und OCR doppelt
                seite(25, "d.jpg", null)));
        List<OcrPruefungRepository.OcrZeile> ocr = List.of(oz(1, "leer.jpg", 7, true), oz(2, "ohne.jpg", null, true),
                oz(3, "gut.jpg", 5, false), oz(4, "d.jpg", 24, false), oz(5, " D.JPG", 25, false));
        String t = OcrPruefungRepository.TRENNER;
        Map<String, String> erwartet = new LinkedHashMap<>();
        erwartet.put("3:leer.jpg", OcrPruefungRepository.STATUS_LEER + t + OcrPruefungRepository.STATUS_INDEX_ABWEICHEND + "/1");
        erwartet.put("4:ohne.jpg", OcrPruefungRepository.STATUS_LEER + t + OcrPruefungRepository.STATUS_INDEX_ABWEICHEND + "/2");
        String doppelt = OcrPruefungRepository.STATUS_MAPPING_MEHRDEUTIG + t + OcrPruefungRepository.STATUS_OCR_MEHRDEUTIG + "/null";
        erwartet.put("24:d.jpg", doppelt);
        erwartet.put("25:d.jpg", doppelt);
        assertEquals(erwartet, status(OcrPruefungRepository.bewerte(seiten, ocr, "ALLE")));
    }

    // ---------------------------------------------------- ORD-DATA-01b.1 Nachtrag: abweichende OCR-Zuordnungen

    private static List<Map<String, Object>> mappingZeilen(Object... idDateiIndex) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (int i = 0; i < idDateiIndex.length; i += 3) {
            l.add(zeile("MappingID", idDateiIndex[i], "Dateiname", idDateiIndex[i + 1], "BildIndex", idDateiIndex[i + 2]));
        }
        return l;
    }

    private void erwarteAbweisung(SchreibFake f, String name, String meldung,
                                  org.junit.jupiter.api.function.Executable aufruf) {
        SchreibFehler sf = assertThrows(SchreibFehler.class, aufruf, name);
        assertEquals(SchreibFehler.Art.ZEILENZAHL, sf.art(), name);
        assertTrue(sf.getMessage().contains(meldung), name + ": " + sf.getMessage());
        assertTrue(f.ausfuehrungen.isEmpty(), name + ": nichts geaendert " + f.ausfuehrungen);
        assertFalse(f.ereignisse.contains("commit"), name);
    }

    @Test
    void einfuegungAmGespeichertenIndexEinerAbweichendenOcrWirdVerweigert() throws Exception {
        // Mapping a@1, c@3; OCR a@2 (abweichend); Einfuegung b@2 - a bleibt auf 1, aber Index 2 erhielte b
        record Fall(String name, List<Map<String, Object>> ocr) {
        }
        for (Fall fall : List.of(new Fall("OCR a@2", List.of(ocr(501, "a.jpg", 2))),
                new Fall("OCR ohne Mapping x@2", List.of(ocr(502, "x.jpg", 2))))) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauFake(aLueckeC(), fall.ocr(), List.of(), List.of());
            starteKorrektur(f, "MAPPING_SYNCHRONISIEREN");
            erwarteAbweisung(f, fall.name(), "OCR-Zeile widerspricht", () -> new SeitenMappingRepository()
                    .synchronisiereMappingMitDateiliste(BAND, List.of("a.jpg", "b.jpg", "c.jpg")));
        }
    }

    @Test
    void wechselDerSeitenidentitaetAmGespeichertenOcrIndexWirdVerweigert() throws Exception {
        // a bleibt auf 1; b und c tauschen - am gespeicherten Index 3 wechselt c -> b
        record Fall(String name, List<Map<String, Object>> ocr) {
        }
        for (Fall fall : List.of(new Fall("OCR a@3 (abweichend, eigene Seite unveraendert)", List.of(ocr(511, "a.jpg", 3))),
                new Fall("OCR ohne Mapping x@3", List.of(ocr(512, "x.jpg", 3))),
                new Fall("OCR b@3 (abweichend, Seite wandert)", List.of(ocr(513, "b.jpg", 3))))) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauFake(abc(), fall.ocr(), List.of(), List.of());
            starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
            erwarteAbweisung(f, fall.name(), "OCR-Zeile widerspricht", () -> new SeitenMappingRepository()
                    .synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "c.jpg", "b.jpg")));
        }
        // bisher unbelegte Position wird belegt: Mapping a@1, b@3 -> a@1, b@2; OCR a@2 (Index 2 war leer)
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        SchreibFake f = neuaufbauFake(mappingZeilen(11, "a.jpg", 1, 12, "b.jpg", 3), List.of(ocr(514, "a.jpg", 2)),
                List.of(), List.of());
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        erwarteAbweisung(f, "unbelegt -> belegt", "OCR-Zeile widerspricht", () -> new SeitenMappingRepository()
                .synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "b.jpg")));
        // belegte Position wird frei: Mapping a@1, b@2, c@4 (Luecke 3) -> b wandert nicht, c auf 3; OCR a@4
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        f = neuaufbauFake(mappingZeilen(11, "a.jpg", 1, 12, "b.jpg", 2, 13, "c.jpg", 4), List.of(ocr(515, "a.jpg", 4)),
                List.of(), List.of());
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        erwarteAbweisung(f, "belegt -> unbelegt", "OCR-Zeile widerspricht", () -> new SeitenMappingRepository()
                .synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "b.jpg", "c.jpg")));
    }

    @Test
    void entfernungDerSeiteAmGespeichertenIndexEinerAbweichendenOcrWirdVerweigert() throws Exception {
        // Mapping a@1, x@2 (verwaist); OCR a@2: Loeschen von x entfernt die Seite am gespeicherten Index
        for (boolean neuIndizieren : new boolean[]{false, true}) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauFake(mappingZeilen(11, "a.jpg", 1, 12, "x.jpg", 2), List.of(ocr(521, "a.jpg", 2)),
                    List.of(), List.of());
            starteKorrektur(f, "MAPPING_EINTRAG_LOESCHEN,BILDINDEX_NEUAUFBAU");
            erwarteAbweisung(f, "neuIndizieren=" + neuIndizieren, "OCR-Zeile widerspricht", () ->
                    new SeitenMappingRepository().bereinigeMapping(BAND, List.of("x.jpg"), List.of("a.jpg"), neuIndizieren));
        }
    }

    @Test
    void abweichendeOcrAusserhalbDerBetroffenenPositionenWirdAbgewiesen() throws Exception {
        SchreibFake f = neuaufbauFake(abc(), List.of(ocr(531, "a.jpg", 5)), List.of(), List.of());
        starteKorrektur(f, "BILDINDEX_NEUAUFBAU");
        erwarteAbweisung(f, "abweichende OCR ausserhalb", "OCR-Zeile widerspricht", () ->
                new SeitenMappingRepository().synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "c.jpg", "b.jpg")));
    }

    // ---------------------------------------------------- ORD-DATA-01b.2: gemeinsame Regel fuer alle Mapping-Schreibpfade

    @Test
    void grundmappingOhneVorhandeneReferenzenWirdAngelegt() throws Exception {
        SchreibFake f = neuaufbauFake(List.of(), List.of(), List.of(), List.of());
        starteKorrektur(f, "GRUNDMAPPING");
        new SeitenMappingRepository().initialisiereGrundmappingFuerBand(BAND, List.of("a.jpg", "b.jpg", "c.jpg"));
        assertEquals(3, aenderungen(f, "INSERT INTO dbo.SeitenMapping").size(), f.ausfuehrungen.toString());
        assertTrue(f.ereignisse.contains("commit"));
        // teilweise vorhanden: gleiche Datei an gleicher Position wird uebersprungen
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        f = neuaufbauFake(mappingZeilen(11, "a.jpg", 1), List.of(ocr(1, "a.jpg", 1)), List.of(), List.of());
        starteKorrektur(f, "GRUNDMAPPING");
        new SeitenMappingRepository().initialisiereGrundmappingFuerBand(BAND, List.of("A.JPG", "b.jpg", "c.jpg"));
        assertEquals(2, aenderungen(f, "INSERT INTO dbo.SeitenMapping").size(), f.ausfuehrungen.toString());
    }

    @Test
    void grundmappingMitAbweichendenOcrZeilenWirdVerweigert() throws Exception {
        record Fall(String name, List<Map<String, Object>> ocr, String meldung) {
        }
        for (Fall fall : List.of(
                new Fall("OCR a@2, Grundmapping legt a auf 1", List.of(ocr(601, "a.jpg", 2)), "neu eingefuegt auf 1"),
                new Fall("OCR x@2 ohne Mapping, Index 2 erhielte b", List.of(ocr(602, "x.jpg", 2)), "Seite am Index 2 wechselt"),
                new Fall("doppelte OCR-Zuordnung", List.of(ocr(603, "a.jpg", 1), ocr(604, " A.jpg", 1)), "mehrdeutige OCR-Zeile"))) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauFake(List.of(), fall.ocr(), List.of(), List.of());
            starteKorrektur(f, "GRUNDMAPPING");
            erwarteAbweisung(f, fall.name(), fall.meldung(), () -> new SeitenMappingRepository()
                    .initialisiereGrundmappingFuerBand(BAND, List.of("a.jpg", "b.jpg")));
        }
    }

    @Test
    void grundmappingMitVorhandenenPruefentscheidungen() throws Exception {
        SchreibFake f = neuaufbauFake(List.of(), List.of(), List.of(pe(74, 2)), List.of());
        starteKorrektur(f, "GRUNDMAPPING");
        erwarteAbweisung(f, "Entscheidung auf 2 erhielte b", "verwaisten Pruefentscheidungen",
                () -> new SeitenMappingRepository().initialisiereGrundmappingFuerBand(BAND, List.of("a.jpg", "b.jpg")));
        // Im stabilen Schema darf auch eine ausserhalb liegende Entscheidung keinen fehlenden Bezug haben.
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        SchreibFake verwaist = neuaufbauFake(List.of(), List.of(), List.of(pe(75, 9)), List.of());
        starteKorrektur(verwaist, "GRUNDMAPPING");
        assertThrows(SchreibFehler.class, () -> new SeitenMappingRepository()
                .initialisiereGrundmappingFuerBand(BAND, List.of("a.jpg", "b.jpg")));
        assertTrue(verwaist.ereignisse.contains("rollback"));
        assertFalse(verwaist.ereignisse.contains("commit"));
    }

    @Test
    void grundmappingBeiUnklarerSeitenidentitaetWirdVerweigert() throws Exception {
        record Fall(String name, List<Map<String, Object>> mapping, List<String> dateien, String meldung) {
        }
        for (Fall fall : List.of(
                new Fall("Position 1 mit anderer Datei belegt", mappingZeilen(11, "a.jpg", 1), List.of("b.jpg", "a.jpg"),
                        "Position 1 ist belegt"),
                new Fall("Datei bereits an anderer Position", mappingZeilen(11, "a.jpg", 3), List.of("a.jpg"),
                        "bereits an Position 3"),
                new Fall("Doppelzeile im Bestand (Band 126)", mappingZeilen(32432, "6926069.jpg", 24, 32433, "6926069.jpg", 25),
                        List.of("x.jpg"), "mehrfach gemappt"))) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauFake(fall.mapping(), List.of(), List.of(), List.of());
            starteKorrektur(f, "GRUNDMAPPING");
            erwarteAbweisung(f, fall.name(), fall.meldung(), () -> new SeitenMappingRepository()
                    .initialisiereGrundmappingFuerBand(BAND, fall.dateien()));
        }
    }

    /** Alle Methoden mit Mapping-SQL, das Zeilen anlegt, loescht oder die Seitenposition aendert. */
    private static final Map<String, List<String>> MAPPING_SCHREIBPFADE = Map.of(
            "insert", List.of("pruefeEinfuegung("),
            "initialisiereGrundmappingFuerBand", List.of("pruefeEinfuegung("),
            "erweitereMappingFuerBandFallsNoetig", List.of("pruefeEinfuegung("),
            "bereinigeMapping", List.of("pruefeVerwaisteOhneBezuege(", "pruefeAbweichendeOcrAnGeloeschtenIndizes("),
            "positioniere", List.of("leseBestand("));

    @Test
    void saemtlicheMappingSchreibpfadeUnterliegenDerGemeinsamenRegel() throws Exception {
        java.util.regex.Pattern schreibSql = java.util.regex.Pattern.compile(
                "(INSERT\\s+INTO|DELETE\\s+FROM|UPDATE)\\s+(dbo\\.)?SeitenMapping\\b([^\"]*?)(WHERE|VALUES|SELECT|\"\"\")",
                java.util.regex.Pattern.DOTALL);
        java.util.regex.Pattern member = java.util.regex.Pattern.compile(
                "\\n    (?:public|private|protected|static)\\b[^\\n;=(]*\\s(\\w+)\\s*\\(");
        Map<String, String> gefunden = new java.util.TreeMap<>();
        List<String> fremd = new ArrayList<>();
        try (var dateien = Files.walk(Path.of("src/main/java"))) {
            for (Path d : dateien.filter(x -> x.toString().endsWith(".java")).toList()) {
                String text = Files.readString(d, StandardCharsets.UTF_8);
                java.util.regex.Matcher m = schreibSql.matcher(text);
                while (m.find()) {
                    boolean nurLogischeSeite = m.group(1).equals("UPDATE") && !m.group(3).contains("BildIndex");
                    if (nurLogischeSeite) {
                        continue;   // updateLogischeSeite: aendert weder Zeilenbestand noch Position
                    }
                    if (!d.endsWith("SeitenMappingRepository.java")) {
                        fremd.add(d + ": " + m.group(1));
                        continue;
                    }
                    java.util.regex.Matcher mm = member.matcher(text.substring(0, m.start()));
                    String name = null;
                    int start = 0;
                    while (mm.find()) {
                        name = mm.group(1);
                        start = mm.start();
                    }
                    java.util.regex.Matcher naechstes = member.matcher(text);
                    int ende = naechstes.find(m.end()) ? naechstes.start() : text.length();
                    gefunden.put(name, text.substring(start, ende));
                }
            }
        }
        assertTrue(fremd.isEmpty(), "Mapping-Schreib-SQL ausserhalb des Repositorys: " + fremd);
        assertEquals(new java.util.TreeSet<>(MAPPING_SCHREIBPFADE.keySet()), gefunden.keySet(),
                "vollstaendige Liste der Mapping-Schreibpfade");
        for (Map.Entry<String, List<String>> e : MAPPING_SCHREIBPFADE.entrySet()) {
            for (String pruefung : e.getValue()) {
                String rumpf = gefunden.get(e.getKey());
                assertTrue(rumpf.contains(pruefung), e.getKey() + " ruft " + pruefung + " nicht auf");
                assertTrue(rumpf.indexOf(pruefung) < rumpf.indexOf("executeUpdate"),
                        e.getKey() + ": Pruefung vor der ersten Aenderung");
            }
        }
        String repo = Files.readString(Path.of("src/main/java/de/kluecki/db/repository/SeitenMappingRepository.java"),
                StandardCharsets.UTF_8);
        assertEquals(3, repo.split("positioniere\\(v, ", -1).length - 1, "positioniere nur aus den drei Neuaufbaupfaden");
    }

    @Test
    void jederMappingSchreibpfadVerweigertEineVerwaisteEntscheidungAnDerBetroffenenPosition() throws Exception {
        // Bestand a@1, Entscheidung 74 auf dem freien Index 2; jeder Pfad wuerde Index 2 belegen bzw. veraendern
        record Pfad(String einstiege, List<Map<String, Object>> mapping,
                    org.junit.jupiter.api.function.Executable aufruf) {
        }
        SeitenMappingRepository r = new SeitenMappingRepository();
        de.kluecki.db.model.SeitenMapping b2 = new de.kluecki.db.model.SeitenMapping();
        b2.setBandID(BAND);
        b2.setBildIndex(2);
        b2.setDateiname("b.jpg");
        b2.setLogischeSeite("2");
        List<Map<String, Object>> a1 = mappingZeilen(11, "a.jpg", 1);
        Map<String, Pfad> pfade = new LinkedHashMap<>();
        pfade.put("insert", new Pfad("MAPPING_EINTRAG_ANLEGEN", a1, () -> r.insert(b2)));
        pfade.put("initialisiereGrundmappingFuerBand", new Pfad("GRUNDMAPPING", a1,
                () -> r.initialisiereGrundmappingFuerBand(BAND, List.of("a.jpg", "b.jpg"))));
        pfade.put("erweitereMappingFuerBandFallsNoetig", new Pfad("MAPPING_ERWEITERN", a1,
                () -> r.erweitereMappingFuerBandFallsNoetig(BAND, List.of("a.jpg", "b.jpg"))));
        pfade.put("synchronisiereMappingMitDateiliste", new Pfad("MAPPING_SYNCHRONISIEREN", a1,
                () -> r.synchronisiereMappingMitDateiliste(BAND, List.of("a.jpg", "b.jpg"))));
        pfade.put("synchronisiereBildIndexNachDateinamen", new Pfad("BILDINDEX_NEUAUFBAU",
                mappingZeilen(11, "a.jpg", 1, 12, "b.jpg", 3),
                () -> r.synchronisiereBildIndexNachDateinamen(BAND, List.of("a.jpg", "b.jpg"))));
        pfade.put("bereinigeMapping", new Pfad("MAPPING_EINTRAG_LOESCHEN,BILDINDEX_NEUAUFBAU",
                mappingZeilen(11, "a.jpg", 1, 12, "x.jpg", 2),
                () -> r.bereinigeMapping(BAND, List.of("x.jpg"), List.of("a.jpg"), true)));
        for (Map.Entry<String, Pfad> e : pfade.entrySet()) {
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            SchreibFake f = neuaufbauFake(e.getValue().mapping(), List.of(), List.of(pe(74, 2)), List.of());
            starteKorrektur(f, e.getValue().einstiege());
            SchreibFehler sf = assertThrows(SchreibFehler.class, e.getValue().aufruf(), e.getKey());
            assertEquals(SchreibFehler.Art.ZEILENZAHL, sf.art(), e.getKey() + ": " + sf.getMessage());
            assertTrue(f.ausfuehrungen.isEmpty(), e.getKey() + ": nichts geaendert " + f.ausfuehrungen);
            assertFalse(f.ereignisse.contains("commit"), e.getKey());
        }
    }

    // ======================================================================== ORD-DATA-01d.4c (P1)

    @Test
    void p1_platzhalterzaehlungUndStrengeBindung() throws Exception {
        assertEquals(2, SchreibFake.platzhalter("SELECT '?', N'a''?', [b?] FROM t WHERE x = ? -- ?" + (char) 10
                + "/* ? */ AND y = ?"));
        java.util.Set<Integer> elf = new HashSet<>();
        for (int i = 1; i <= 11; i++) {
            elf.add(i);
        }
        String merge = "MERGE t USING (SELECT ? a, ? b, ? c) q ON 1 = 1 WHEN MATCHED THEN UPDATE SET d = ?, e = ?, f = ?, g = ? "
                + "WHEN NOT MATCHED THEN INSERT (d, e, f, g) VALUES (?, ?, ?, ?);";
        SchreibFake.pruefeBindung(merge, elf);
        // Befund 01d.4b P1: INSERT-Gruppe auf 9..12 statt 8..11 gebunden
        java.util.Set<Integer> alt = new HashSet<>(List.of(1, 2, 3, 4, 5, 6, 7, 9, 10, 11, 12));
        assertThrows(java.sql.SQLException.class, () -> SchreibFake.pruefeBindung(merge, alt));
        elf.remove(8);
        assertThrows(java.sql.SQLException.class, () -> SchreibFake.pruefeBindung(merge, elf), "fehlender Parameter");
    }

    @Test
    void p1_pruefentscheidungSpeichernBindetAlleElfParameterUeberMappingId() throws Exception {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.zeilen.put("SELECT COUNT(*) FROM dbo.Quelle", List.of(Map.of("n", 1)));
        f.zeilen.put("SELECT BildIndex FROM dbo.SeitenMapping", List.of(Map.of("BildIndex", 3)));
        starteKorrektur(f, "OCR_PRUEFENTSCHEIDUNG");
        new de.kluecki.db.repository.OcrPruefentscheidungRepository()
                .speichernOderAktualisieren(BAND, 55, "GEPRUEFT", "Bem", "Quelle X", true);
        String sql = f.sqlTexte.stream().filter(t -> t.strip().startsWith("MERGE dbo.OcrPruefentscheidung")).findFirst()
                .orElseThrow();
        assertEquals(11, SchreibFake.platzhalter(sql));
        List<String> merge = aenderungen(f, "MERGE dbo.OcrPruefentscheidung");
        assertEquals(List.of("MERGE dbo.OcrPruefentscheidung AS ziel [" + BAND + ", 55, 3, GEPRUEFT, Bem, Quelle X, true, "
                + "GEPRUEFT, Bem, Quelle X, true]"), merge);
        assertTrue(f.ereignisse.contains("commit"), f.ereignisse.toString());
        assertFalse(f.ereignisse.contains("rollback"), f.ereignisse.toString());
    }

    @Test
    void p1_pruefentscheidungFuerFremdeOderGeloeschteSeiteWirdAbgewiesen() throws Exception {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.zeilen.put("SELECT COUNT(*) FROM dbo.Quelle", List.of(Map.of("n", 1)));
        starteKorrektur(f, "OCR_PRUEFENTSCHEIDUNG");
        var repo = new de.kluecki.db.repository.OcrPruefentscheidungRepository();
        assertThrows(RuntimeException.class, () -> repo.speichernOderAktualisieren(BAND, 56, "GEPRUEFT", null, null, true));
        assertTrue(aenderungen(f, "MERGE").isEmpty());
        assertFalse(f.ereignisse.contains("commit"), f.ereignisse.toString());
    }

    // ======================================================================== ORD-DATA-01d.4c (P3)

    private SchreibFake inhaltFake(java.util.function.Function<String, List<Map<String, Object>>> sonder) {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.antwortFunktion = sql -> {
            List<Map<String, Object>> a = sonder.apply(sql);
            if (a != null) {
                return a;
            }
            if (sql.startsWith("SELECT QuelleID FROM dbo.Quelle")) {
                return List.of(Map.of("QuelleID", BAND));
            }
            if (sql.startsWith("SELECT COUNT(*) FROM dbo.Quelle")) {
                return List.of(Map.of("n", 1));
            }
            if (sql.startsWith("SELECT COUNT(*) FROM dbo.SeitenMapping")) {
                return List.of(Map.of("n", 0));     // ungemappter Band: keine MappingID
            }
            if (sql.startsWith("SELECT SeiteVon, SeiteBis FROM dbo.HeftEintrag")) {
                var grenzen = new java.util.LinkedHashMap<String, Object>();
                grenzen.put("SeiteVon", 1);
                grenzen.put("SeiteBis", 100);
                return List.of(grenzen);
            }
            if (sql.startsWith("SELECT BandID FROM dbo.HeftEintrag")) {
                return List.of(Map.of("BandID", BAND));
            }
            return null;
        };
        return f;
    }

    @Test
    void p3_bandWirdVorDemElternobjektGesperrtUndGegengeprueft() throws Exception {
        SchreibFake f = inhaltFake(sql -> null);
        starteKorrektur(f, "INHALT_ANLEGEN");
        new de.kluecki.db.repository.InhaltseinheitRepository().insert(4, 1, "Ue", 2, 5, null, null);
        List<String> t = f.sqlTexte.stream().map(String::strip).toList();
        int bandSperre = indexVon(t, "SELECT QuelleID FROM dbo.Quelle WITH (UPDLOCK, HOLDLOCK) WHERE QuelleID = (SELECT e.BandID "
                + "FROM dbo.HeftEintrag e WHERE e.HeftEintragID = ?)");
        int elternSperre = indexVon(t, "SELECT BandID FROM dbo.HeftEintrag WITH (UPDLOCK, HOLDLOCK)");
        assertTrue(bandSperre >= 0 && bandSperre < elternSperre, t.toString());
        for (int i = 0; i < bandSperre; i++) {
            assertFalse(t.get(i).contains("FROM dbo.HeftEintrag WITH (UPDLOCK"), "Elternzeile vor dem Band gesperrt: " + t.get(i));
        }
        assertEquals(1, aenderungen(f, "INSERT INTO Inhaltseinheit").size());
        assertTrue(f.ereignisse.contains("commit"));
    }

    @Test
    void p3_bandwechselWirdOhneSperreDesZweitenBandesZurueckgerollt() throws Exception {
        SchreibFake f = inhaltFake(sql -> sql.startsWith("SELECT BandID FROM dbo.HeftEintrag")
                ? List.of(Map.of("BandID", BAND + 1)) : null);
        starteKorrektur(f, "INHALT_ANLEGEN");
        var fehler = assertThrows(RuntimeException.class,
                () -> new de.kluecki.db.repository.InhaltseinheitRepository().insert(4, 1, "Ue", 2, 5, null, null));
        assertTrue(fehler.getMessage().contains("Bandbezug hat sich"), fehler::getMessage);
        List<String> bandsperren = f.sqlTexte.stream().map(String::strip)
                .filter(sql -> sql.contains("FROM dbo.Quelle WITH (UPDLOCK, HOLDLOCK)")).toList();
        assertEquals(List.of("SELECT QuelleID FROM dbo.Quelle WITH (UPDLOCK, HOLDLOCK) "
                + "WHERE QuelleID = (SELECT e.BandID FROM dbo.HeftEintrag e WHERE e.HeftEintragID = ?)"), bandsperren);
        assertTrue(aenderungen(f, "INSERT").isEmpty());
        assertTrue(f.ereignisse.contains("rollback"));
        assertFalse(f.ereignisse.contains("commit"));
    }

    @Test
    void p3_elternobjektOhneBandWirdAbgewiesenBevorEtwasGesperrtWird() throws Exception {
        SchreibFake f = inhaltFake(sql -> sql.startsWith("SELECT QuelleID FROM dbo.Quelle")
                ? List.of() : null);
        starteKorrektur(f, "INHALT_ANLEGEN");
        assertThrows(RuntimeException.class,
                () -> new de.kluecki.db.repository.InhaltseinheitRepository().insert(4, 1, "Ue", 2, 5, null, null));
        assertTrue(f.sqlTexte.stream().noneMatch(x -> x.contains("FROM dbo.HeftEintrag WITH (UPDLOCK")));
        assertTrue(aenderungen(f, "INSERT").isEmpty());
    }

    private static int indexVon(List<String> texte, String praefix) {
        for (int i = 0; i < texte.size(); i++) {
            if (texte.get(i).startsWith(praefix)) {
                return i;
            }
        }
        return -1;
    }
}
