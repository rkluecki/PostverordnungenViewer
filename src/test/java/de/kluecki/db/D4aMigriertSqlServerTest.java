package de.kluecki.db;

import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import de.kluecki.db.model.SeitenOCR;
import de.kluecki.db.repository.HeftEintragRepository;
import de.kluecki.db.repository.HeftRepository;
import de.kluecki.db.repository.InhaltseinheitRepository;
import de.kluecki.db.repository.OcrPruefentscheidungRepository;
import de.kluecki.db.repository.QuelleRepository;
import de.kluecki.db.repository.SeitenMappingRepository;
import de.kluecki.db.repository.SeitenOCRRepository;
import de.kluecki.ordinata.security.Betriebsmodus;
import de.kluecki.ordinata.security.D4aTestzugang;
import de.kluecki.ordinata.security.SchreibFehler;
import de.kluecki.ordinata.security.SicherheitsKonfiguration;
import de.kluecki.ordinata.security.SicherheitsKontext;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-DATA-01d.4a C1-C5: Produktpfade gegen das reale, migrierte Schema der Testdatenbank QuellenDB_TMP_D4A.
 * Jeder Test legt eigene synthetische Baende an (Gebiet D4A-C*-Zeitstempel). Nur mit
 * {@code -Ptemptest -Dordinata.testkonfiguration=<ordinata-tmp-d4a.properties> -Dordinata.d4a.erwartung=MIGRIERT}.
 * C3 setzt den nur in der Testdatenbank angelegten Trigger TR_D4A_C3_Verfaelschung voraus
 * ({@code -Dordinata.d4a.c3=TRIGGER}); C4 fordert ueber {@code -Dordinata.d4a.handshake=<Ordner>} eine externe
 * Sperrmomentaufnahme an (Dateien c4.blockiert / c4.fertig).
 */
@Tag("tempTest")
class D4aMigriertSqlServerTest {

    static final String TESTDATENBANK = "QuellenDB_TMP_D4A";
    private static final String LAUF = String.valueOf(System.currentTimeMillis());
    private static SicherheitsKontext kontext;
    private static int jahr = 1700;

    private final SeitenMappingRepository mapping = new SeitenMappingRepository();
    private final SeitenOCRRepository ocr = new SeitenOCRRepository();
    private final HeftRepository hefte = new HeftRepository();
    private final HeftEintragRepository eintraege = new HeftEintragRepository();
    private final InhaltseinheitRepository inhalte = new InhaltseinheitRepository();
    private final OcrPruefentscheidungRepository entscheidungen = new OcrPruefentscheidungRepository();

    @BeforeAll
    static void starte() {
        String pfad = System.getProperty("ordinata.testkonfiguration");
        Assumptions.assumeTrue(pfad != null && !pfad.isBlank(), "Keine Testkonfiguration");
        Assumptions.assumeTrue("MIGRIERT".equals(System.getProperty("ordinata.d4a.erwartung")), "Nur nach der Testmigration");
        SicherheitsKonfiguration k = D4aTestzugang.lade(Path.of(pfad));
        assertEquals(TESTDATENBANK, k.datenbankName(), "nur gegen genau " + TESTDATENBANK);
        kontext = D4aTestzugang.starte(Path.of(pfad));
        assertEquals(TESTDATENBANK, kontext.identitaet().datenbank());
        assertTrue(k.datenbankGuid().equalsIgnoreCase(kontext.identitaet().datenbankGuid()), "Ziel-GUID bestaetigt");
        assertTrue(kontext.hatStabilesSeitenschema(), "migriertes Schema erkannt");
        assertEquals(Betriebsmodus.REGELBETRIEB, kontext.modus(), "Schreibbetrieb");
    }

    @AfterAll
    static void beende() {
        D4aTestzugang.beende();
    }

    // ------------------------------------------------------------------ Hilfen

    private static synchronized int naechstesJahr() {
        return jahr++;
    }

    private static List<String> dateien(String praefix, int... nummern) {
        List<String> l = new ArrayList<>();
        for (int n : nummern) {
            l.add(String.format("%s-%s-%02d.jpg", praefix, LAUF, n));
        }
        return l;
    }

    private int band(String test, List<String> grund) {
        int band = new QuelleRepository().insertBand("D4A-" + test + "-" + LAUF, naechstesJahr());
        mapping.initialisiereGrundmappingFuerBand(band, grund);
        return band;
    }

    /** Dateiname -> {MappingID, BildIndex}; LogischeSeite muss je Zeile gleich BildIndex sein. */
    private static Map<String, int[]> seiten(int band) throws SQLException {
        Map<String, int[]> m = new LinkedHashMap<>();
        try (Connection c = D4aTestzugang.schreibend(kontext);
             PreparedStatement ps = c.prepareStatement("SELECT Dateiname, MappingID, BildIndex, LogischeSeite "
                     + "FROM dbo.SeitenMapping WHERE BandID = ? ORDER BY BildIndex")) {
            ps.setInt(1, band);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    assertEquals(String.valueOf(rs.getInt(3)), rs.getString(4), "LogischeSeite = BildIndex");
                    m.put(rs.getString(1), new int[]{rs.getInt(2), rs.getInt(3)});
                }
            }
        }
        return m;
    }

    private static List<String> zeilen(String sql, Object... p) throws SQLException {
        List<String> l = new ArrayList<>();
        try (Connection c = D4aTestzugang.schreibend(kontext); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < p.length; i++) {
                ps.setObject(i + 1, p[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                int n = rs.getMetaData().getColumnCount();
                while (rs.next()) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 1; i <= n; i++) {
                        sb.append(i > 1 ? "|" : "").append(rs.getString(i));
                    }
                    l.add(sb.toString());
                }
            }
        }
        return l;
    }

    /** Vollstaendiger Seitenstand eines Bandes (Mapping, OCR, Entscheidungen, Bereiche) fuer Vorher/Nachher. */
    private static List<String> stand(int band) throws SQLException {
        List<String> s = new ArrayList<>();
        s.addAll(zeilen("SELECT MappingID, Dateiname, BildIndex, LogischeSeite FROM dbo.SeitenMapping WHERE BandID = ? ORDER BY MappingID", band));
        s.addAll(zeilen("SELECT SeitenOCRID, MappingID, Dateiname, BildIndex, LogischeSeite, OCRText FROM dbo.SeitenOCR WHERE BandID = ? ORDER BY 1", band));
        s.addAll(zeilen("SELECT OcrPruefentscheidungID, MappingID, BildIndex, Entscheidungsart FROM dbo.OcrPruefentscheidung WHERE BandID = ? ORDER BY 1", band));
        for (String t : List.of("Heft", "HeftEintrag", "Inhaltseinheit")) {
            s.addAll(zeilen("SELECT '" + t + "', SeiteVon, SeiteBis, MappingIDVon, MappingIDBis FROM dbo." + t
                    + " WHERE BandID = ? ORDER BY 2, 3", band));
        }
        return s;
    }

    private void ocrImport(int band, String datei) {
        SeitenOCR o = new SeitenOCR();
        o.setBandID(band);
        o.setDateiname(datei);
        o.setOcrText("Text " + datei);
        o.setOcrQuelle("D4A-Test");
        o.setOcrFormat("TXT");
        assertEquals(SeitenOCRRepository.ImportErgebnis.NEU, ocr.insertOrUpdate(o));
    }

    private int heft(int band, String nummer, int von, int bis) {
        Heft h = new Heft();
        h.setBandID(band);
        h.setHeftNummer(nummer);
        h.setSeiteVon(von);
        h.setSeiteBis(bis);
        h.setIstAktiv(true);
        hefte.insert(h);
        return hefte.findByBand(band).stream().filter(x -> nummer.equals(x.getHeftNummer())).findFirst().orElseThrow()
                .getHeftID();
    }

    private int eintrag(int heftId, String titel, int von, int bis) throws Exception {
        HeftEintrag e = new HeftEintrag();
        e.setHeftID(heftId);
        e.setHeftEintragTypID(1);
        e.setTitel(titel);
        e.setSeiteVon(von);
        e.setSeiteBis(bis);
        eintraege.insert(e);
        return eintraege.findByHeft(heftId).stream().filter(x -> titel.equals(x.getTitel())).findFirst().orElseThrow()
                .getHeftEintragID();
    }

    private static HeftEintrag geladen(int heftId, int eintragId) {
        return new HeftEintragRepository().findByHeft(heftId).stream().filter(x -> x.getHeftEintragID() == eintragId)
                .findFirst().orElseThrow();
    }

    private static int journalZeilen() throws Exception {
        return Files.readAllLines(kontext.schreibjournal().aktuelleDatei()).size();
    }

    /** Eintragstypen aller ab {@code ab} begonnenen Vorgaenge, deren BEGINN-Text {@code marke} enthaelt. */
    private static List<String> journal(int ab, String marke) throws Exception {
        List<String> neu = Files.readAllLines(kontext.schreibjournal().aktuelleDatei());
        neu = neu.subList(ab, neu.size());
        List<String> ids = new ArrayList<>();
        for (String z : neu) {
            String[] f = z.split("\\s*\\|\\s*", -1);
            for (int i = 0; i + 2 < f.length; i++) {
                if ("BEGINN".equals(f[i]) && z.contains(marke)) {
                    ids.add(f[i + 1]);
                }
            }
        }
        List<String> typen = new ArrayList<>();
        for (String z : neu) {
            String[] f = z.split("\\s*\\|\\s*", -1);
            for (int i = 0; i + 1 < f.length; i++) {
                if (ids.contains(f[i + 1]) && f[i].matches("[A-Z]+")) {
                    typen.add(f[i]);
                }
            }
        }
        return typen;
    }

    private static String meldung(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable x = t; x != null; x = x.getCause()) {
            sb.append(x.getMessage()).append(" / ");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ C1

    @Test
    void c1EinfuegenAmAnfangInDerMitteAmEndeUndVerschiebenMitPositionskopienUndJournal() throws Exception {
        List<String> grund = dateien("C1", 2, 4, 6);
        int band = band("C1", grund);
        for (String d : grund) {
            ocrImport(band, d);
        }
        Map<String, int[]> vorher = seiten(band);
        entscheidungen.speichernOderAktualisieren(band, vorher.get(grund.get(1))[0], "OCR_GEPRUEFT", "C1", "D4A", true);
        int heft = heft(band, "C1", 1, 3);
        int eintrag = eintrag(heft, "C1-Eintrag", 2, 3);
        inhalte.insert(eintrag, 1, "C1-Inhalt", 1, 2, null, null);

        // Einfuegen am Anfang (01), in der Mitte (03, 05) und am Ende (07): bestaetigter Bereichsplan erforderlich
        List<String> neu = dateien("C1", 1, 2, 3, 4, 5, 6, 7);
        String plan = mapping.vorschau(band, neu, List.of(), true, true).hash();
        int j = journalZeilen();
        assertEquals(4, mapping.synchronisiereMappingMitDateiliste(band, neu, plan));
        List<String> typen = journal(j, "Mapping synchronisieren Band " + band);
        assertTrue(typen.contains("BEGINN") && typen.contains("COMMIT") && !typen.contains("ROLLBACK"), typen.toString());
        assertTrue(Files.readString(kontext.schreibjournal().aktuelleDatei()).contains("Bestaetigter Seitenbereichsplan " + plan));

        Map<String, int[]> nachher = seiten(band);
        for (int i = 0; i < neu.size(); i++) {
            assertEquals(i + 1, nachher.get(neu.get(i))[1], "Position " + neu.get(i));
        }
        for (String d : grund) {
            assertEquals(vorher.get(d)[0], nachher.get(d)[0], "MappingID stabil: " + d);
        }
        assertEquals(List.of("2|2", "4|4", "6|6"), zeilen("SELECT o.BildIndex, o.LogischeSeite FROM dbo.SeitenOCR o "
                + "JOIN dbo.SeitenMapping m ON m.MappingID = o.MappingID WHERE o.BandID = ? ORDER BY m.BildIndex", band));
        assertEquals(List.of("4"), zeilen("SELECT BildIndex FROM dbo.OcrPruefentscheidung WHERE BandID = ?", band));
        assertEquals(List.of("Heft|2|6", "HeftEintrag|4|6", "Inhaltseinheit|4|null"), List.of(
                "Heft|" + zeilen("SELECT CONCAT(SeiteVon, '|', SeiteBis) FROM dbo.Heft WHERE BandID = ?", band).get(0),
                "HeftEintrag|" + zeilen("SELECT CONCAT(SeiteVon, '|', SeiteBis) FROM dbo.HeftEintrag WHERE BandID = ?", band).get(0),
                "Inhaltseinheit|" + zeilen("SELECT SeiteVon, SeiteBis FROM dbo.Inhaltseinheit WHERE BandID = ?", band).get(0)));

        // Verschieben unter den echten UQ-Indizes: Tausch der Randseiten 01 <-> 07 (BildIndex und LogischeSeite)
        List<String> getauscht = new ArrayList<>(neu);
        getauscht.set(0, neu.get(6));
        getauscht.set(6, neu.get(0));
        String plan2 = mapping.vorschau(band, getauscht, List.of(), true, false).hash();
        mapping.synchronisiereBildIndexNachDateinamen(band, getauscht, plan2);
        Map<String, int[]> getauschtStand = seiten(band);
        assertEquals(1, getauschtStand.get(neu.get(6))[1]);
        assertEquals(7, getauschtStand.get(neu.get(0))[1]);
        assertEquals(nachher.get(neu.get(0))[0], getauschtStand.get(neu.get(0))[0], "MappingID stabil beim Tausch");

        // veralteter Plan: Vorschau, dann Bereichsaenderung, dann Bestaetigung -> Abweisung ohne Aenderung
        List<String> mitAcht = new ArrayList<>(dateien("C1", 8));
        mitAcht.addAll(getauscht);
        String alt = mapping.vorschau(band, mitAcht, List.of(), true, true).hash();
        HeftEintrag e = geladen(heft, eintrag);
        e.setSeiteVon(3);
        eintraege.update(e);
        List<String> vor = stand(band);
        SchreibFehler f = assertThrows(SchreibFehler.class, () -> mapping.synchronisiereMappingMitDateiliste(band, mitAcht, alt));
        assertTrue(meldung(f).contains("nicht fuer diesen Plan bestaetigt"), meldung(f));
        assertEquals(vor, stand(band), "veralteter Plan aendert nichts");
    }

    // ------------------------------------------------------------------ C2

    @Test
    void c2PruefentscheidungPerMergeUeberMappingIdAuchNachVerschiebung() throws Exception {
        List<String> grund = dateien("C2", 2, 3);
        int band = band("C2", grund);
        int id = seiten(band).get(grund.get(0))[0];
        entscheidungen.speichernOderAktualisieren(band, id, "OCR_GEPRUEFT", "neu", "D4A", false);
        entscheidungen.speichernOderAktualisieren(band, id, "OCR_GEPRUEFT", "geaendert", "D4A", true);
        assertEquals(List.of(id + "|1|geaendert|1"), zeilen("SELECT MappingID, BildIndex, Bemerkung, CONVERT(int, IstErledigt) "
                + "FROM dbo.OcrPruefentscheidung WHERE BandID = ?", band), "MERGE: eine Zeile, aktualisiert");

        List<String> neu = dateien("C2", 1, 2, 3);
        mapping.synchronisiereMappingMitDateiliste(band, neu, mapping.vorschau(band, neu, List.of(), true, true).hash());
        assertEquals(List.of(id + "|2"), zeilen("SELECT MappingID, BildIndex FROM dbo.OcrPruefentscheidung WHERE BandID = ?", band),
                "Entscheidung folgt der Seite");
        entscheidungen.speichernOderAktualisieren(band, id, "OCR_GEPRUEFT", "nach Verschiebung", "D4A", true);
        assertEquals(List.of(id + "|2|nach Verschiebung"), zeilen("SELECT MappingID, BildIndex, Bemerkung "
                + "FROM dbo.OcrPruefentscheidung WHERE BandID = ?", band), "MERGE trifft dieselbe Zeile");
        int neueSeite = seiten(band).get(neu.get(0))[0];
        entscheidungen.speichernOderAktualisieren(band, neueSeite, "OCR_GEPRUEFT", "Seite 1", "D4A", false);
        assertEquals(List.of(neueSeite + "|1", id + "|2"), zeilen("SELECT MappingID, BildIndex FROM dbo.OcrPruefentscheidung "
                + "WHERE BandID = ? ORDER BY BildIndex", band));
    }

    // ------------------------------------------------------------------ C3

    @Test
    void c3VerfaelschtePositionskopieFuehrtZuVollstaendigemRollback() throws Exception {
        Assumptions.assumeTrue("TRIGGER".equals(System.getProperty("ordinata.d4a.c3")), "Testtrigger nicht angefordert");
        // Dateinamen mit Praefix D4AC3: nur diese Zeilen verfaelscht der Testtrigger (AFTER UPDATE auf dbo.SeitenOCR)
        List<String> grund = dateien("D4AC3", 2, 3);
        int band = band("C3", grund);
        for (String d : grund) {
            ocrImport(band, d);
        }
        heft(band, "C3", 1, 2);
        List<String> neu = dateien("D4AC3", 1, 2, 3);
        String plan = mapping.vorschau(band, neu, List.of(), true, true).hash();
        List<String> vor = stand(band);
        int j = journalZeilen();
        SchreibFehler f = assertThrows(SchreibFehler.class, () -> mapping.synchronisiereMappingMitDateiliste(band, neu, plan));
        assertEquals(SchreibFehler.Art.ZEILENZAHL, f.art(), meldung(f));  // fachliche Ablehnung nach Rollback (Schreibvorgang.abbruchOhneAenderung)
        assertTrue(meldung(f).contains("OCR-Zeile widerspricht ihrer stabilen Seitenreferenz"), meldung(f));
        assertEquals(vor, stand(band), "Daten vollstaendig zurueckgerollt (Mapping, OCR, Entscheidungen, Bereiche)");
        List<String> typen = journal(j, "Mapping synchronisieren Band " + band);
        assertTrue(typen.contains("BEGINN") && typen.contains("ROLLBACK") && !typen.contains("COMMIT"), typen.toString());
        assertFalse(kontext.schreibjournal().istGesperrt(), "kontrollierter Rollback sperrt nicht");
    }

    // ------------------------------------------------------------------ C4

    @Test
    void c4KonkurrierendeSchreibvorgaengeBlockierenInFesterSperrreihenfolge() throws Exception {
        // Design (ORD-SEC-02b): je Datenbank genau eine schreibende Instanz (Instanzsperre) und in ihr genau ein
        // Schreibvorgang zugleich (Journal). Echte Nebenlaeufigkeit auf Datenbankebene entsteht daher nur mit
        // fremden Sitzungen; hier simuliert durch eine eigene Sitzung ("Halter") der Testanmeldung.
        int bandA = band("C4A", dateien("C4A", 1, 2, 3));
        int bandB = band("C4B", dateien("C4B", 1, 2));
        int heftA = heft(bandA, "C4A", 1, 3);
        int heftOhne = heft(bandA, "C4A-ohne", 0, 0);
        int eintragA = eintrag(heftA, "C4A-Eintrag", 2, 3);
        int heftB = heft(bandB, "C4B", 0, 0);
        List<String> neu = dateien("C4A", 0, 1, 2, 3);
        String plan = mapping.vorschau(bandA, neu, List.of(), true, true).hash();

        // (a) Mapping-Neuaufbau wartet hinter einer fremden Bandsperre (Sperrreihenfolge: zuerst dbo.Quelle)
        ExecutorService pool = Executors.newSingleThreadExecutor();
        CompletableFuture<Integer> grundmapping = null;
        try (Connection halter = D4aTestzugang.schreibend(kontext)) {
            halter.setAutoCommit(false);
            try (PreparedStatement ps = halter.prepareStatement(
                    "SELECT QuelleID FROM dbo.Quelle WITH (UPDLOCK, HOLDLOCK) WHERE QuelleID = ?")) {
                ps.setInt(1, bandA);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                }
            }
            try {
                long t0 = System.nanoTime();
                grundmapping = CompletableFuture.supplyAsync(() -> mapping.synchronisiereMappingMitDateiliste(bandA, neu, plan), pool);
                Thread.sleep(3000);
                assertFalse(grundmapping.isDone(), "Neuaufbau wartet (blockiert statt abzubrechen)");
                // (b) in derselben Instanz: zweiter Schreibvorgang waehrend des laufenden wird fail-closed abgewiesen
                List<String> vorB = stand(bandA);
                Heft h = hefte.findByBand(bandA).stream().filter(x -> x.getHeftID() == heftOhne).findFirst().orElseThrow();
                h.setOrt("C4-parallel");
                RuntimeException parallel = assertThrows(RuntimeException.class, () -> hefte.update(h));
                assertTrue(meldung(parallel).contains("gesperrt"), meldung(parallel));
                assertEquals(vorB, stand(bandA), "abgewiesener Parallelvorgang aendert nichts");
                String hs = System.getProperty("ordinata.d4a.handshake");
                if (hs != null && !hs.isBlank()) {
                    Path ordner = Path.of(hs);
                    Files.writeString(ordner.resolve("c4.blockiert"), "Band A=" + bandA + " B=" + bandB);
                    for (int i = 0; i < 120 && !Files.exists(ordner.resolve("c4.fertig")); i++) {
                        Thread.sleep(500);
                    }
                    assertTrue(Files.exists(ordner.resolve("c4.fertig")), "Sperrmomentaufnahme erstellt");
                }
                assertFalse(grundmapping.isDone(), "weiterhin blockiert");
                halter.rollback();
                assertEquals(1, grundmapping.get(60, TimeUnit.SECONDS));
                System.out.printf("C4 Bandsperre gehalten %.1f s; Neuaufbau danach abgeschlossen%n", (System.nanoTime() - t0) / 1e9);
            } finally {
                // nie mit offenem Vorgang enden: Halter freigeben und den Neuaufbau abschliessen lassen
                halter.rollback();
                if (grundmapping != null) {
                    try {
                        grundmapping.get(60, TimeUnit.SECONDS);
                    } catch (Exception ignoriert) {
                        // Ergebnis oben geprueft
                    }
                }
                pool.shutdown();
            }
        }
        assertEquals(List.of(heftA + "|2|4"), zeilen("SELECT HeftID, SeiteVon, SeiteBis FROM dbo.Heft WHERE HeftID = ?", heftA));
        assertFalse(kontext.schreibjournal().istGesperrt(), "kein offener Vorgang");

        // (c) fremde Zeilensperre auf einer Mapping-Zeile: Heftbearbeitung mit Seitenbereich wartet und laeuft danach durch
        try (Connection halter = D4aTestzugang.schreibend(kontext)) {
            halter.setAutoCommit(false);
            try (PreparedStatement ps = halter.prepareStatement(
                    "SELECT MappingID FROM dbo.SeitenMapping WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ? AND BildIndex = 1")) {
                ps.setInt(1, bandA);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                }
            }
            Heft h = hefte.findByBand(bandA).stream().filter(x -> x.getHeftID() == heftOhne).findFirst().orElseThrow();
            h.setSeiteVon(1);
            h.setSeiteBis(2);
            h.setOrt("C4-wartend");
            CompletableFuture<Void> bearbeitung = CompletableFuture.runAsync(() -> hefte.update(h));
            try {
                Thread.sleep(2000);
                assertFalse(bearbeitung.isDone(), "Heftbearbeitung wartet auf die Mapping-Zeile");
            } finally {
                halter.rollback();
                bearbeitung.get(60, TimeUnit.SECONDS);
            }
        }
        assertEquals(List.of("C4-wartend|1|2"), zeilen("SELECT CONCAT(Ort, '|', SeiteVon, '|', SeiteBis) FROM dbo.Heft WHERE HeftID = ?", heftOhne));

        // (d) Bandwechsel A -> B: Eintrag aus Band A in ein Heft von Band B wird abgewiesen
        HeftEintrag e = geladen(heftA, eintragA);
        e.setHeftID(heftB);
        SchreibFehler wechsel = assertThrows(SchreibFehler.class, () -> eintraege.update(e));
        assertTrue(meldung(wechsel).contains("anderen Band"), meldung(wechsel));

        // (e) zehn Runden echter Gleichzeitigkeit in der Instanz: je Vorgang Erfolg oder fail-closed-Abweisung,
        //     nie SQL-Fehler, Deadlock oder offener Vorgang
        List<String> b1 = dateien("C4B", 1, 2);
        List<String> b2 = dateien("C4B", 2, 1);
        int erfolge = 0;
        int abgewiesen = 0;
        for (int runde = 0; runde < 10; runde++) {
            List<String> ziel = runde % 2 == 0 ? b2 : b1;
            CyclicBarrier start = new CyclicBarrier(2);
            List<Throwable> fehler = java.util.Collections.synchronizedList(new ArrayList<>());
            int r = runde;
            Thread m = new Thread(() -> {
                try {
                    start.await();
                    mapping.synchronisiereBildIndexNachDateinamen(bandB, ziel, null);
                } catch (Throwable t) {
                    fehler.add(t);
                }
            });
            Thread h = new Thread(() -> {
                try {
                    start.await();
                    Heft x = hefte.findByBand(bandB).stream().filter(y -> y.getHeftID() == heftB).findFirst().orElseThrow();
                    x.setOrt("Runde " + r);
                    hefte.update(x);
                } catch (Throwable t) {
                    fehler.add(t);
                }
            });
            m.start();
            h.start();
            m.join(60_000);
            h.join(60_000);
            for (Throwable t : fehler) {
                assertTrue(meldung(t).contains("gesperrt") && !meldung(t).contains("1205"), "Runde " + r + ": " + meldung(t));
            }
            abgewiesen += fehler.size();
            erfolge += 2 - fehler.size();
            assertFalse(kontext.schreibjournal().istGesperrt(), "Runde " + r + ": kein offener Vorgang");
        }
        System.out.printf("C4 Gleichzeitigkeit: %d Vorgaenge erfolgreich, %d fail-closed abgewiesen%n", erfolge, abgewiesen);
        assertTrue(erfolge >= 10, "je Runde mindestens ein Vorgang erfolgreich");
    }

    /**
     * ORD-DATA-01d.4b C4: deterministischer Wechsel des Bandbezugs zwischen den beiden Sperrschritten von
     * {@code FachlicheSeitenreferenz.bandDesElternobjekts}. Halter A sperrt Band A; der Heftvorgang ermittelt Band A
     * und wartet auf dessen Sperre. Waehrenddessen setzt Halter A das Heft auf Band B und gibt frei. Halter B haelt
     * die ganze Zeit eine U-Sperre auf Band B: Der Vorgang darf Band B nie anfordern, sonst bliebe er haengen.
     */
    @Test
    void c4bBandbezugswechselZwischenDenSperrschrittenWirdErkanntUndZurueckgerollt() throws Exception {
        int bandA = band("C4bA", dateien("C4bA", 1, 2));
        int bandB = band("C4bB", dateien("C4bB", 1, 2));
        int heftX = heft(bandA, "C4b-X", 0, 0);
        Heft h = hefte.findByBand(bandA).stream().filter(x -> x.getHeftID() == heftX).findFirst().orElseThrow();
        h.setOrt("C4b-Vorgang");
        List<String> vorA = stand(bandA);
        List<String> vorB = stand(bandB);
        String heftVor = zeilen("SELECT CONCAT(HeftNummer, '|', COALESCE(Ort, '-'), '|', SeiteVon, '|', SeiteBis) FROM dbo.Heft WHERE HeftID = ?", heftX).get(0);
        int j = journalZeilen();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        CompletableFuture<Void> vorgang = null;
        try (Connection halterA = D4aTestzugang.schreibend(kontext); Connection halterB = D4aTestzugang.schreibend(kontext)) {
            halterA.setAutoCommit(false);
            halterB.setAutoCommit(false);
            for (Object[] s : new Object[][]{{halterA, bandA}, {halterB, bandB}}) {
                try (PreparedStatement ps = ((Connection) s[0]).prepareStatement(
                        "SELECT QuelleID FROM dbo.Quelle WITH (UPDLOCK, HOLDLOCK) WHERE QuelleID = ?")) {
                    ps.setInt(1, (Integer) s[1]);
                    try (ResultSet rs = ps.executeQuery()) {
                        assertTrue(rs.next());
                    }
                }
            }
            try {
                vorgang = CompletableFuture.runAsync(() -> hefte.update(h), pool);
                Thread.sleep(3000);
                assertFalse(vorgang.isDone(), "Vorgang wartet im ersten Sperrschritt auf Band A");
                String hs = System.getProperty("ordinata.d4a.handshake");
                if (hs != null && !hs.isBlank()) {
                    Path ordner = Path.of(hs);
                    Files.writeString(ordner.resolve("c4b.blockiert"), "Band A=" + bandA + " B=" + bandB + " Heft=" + heftX);
                    for (int i = 0; i < 120 && !Files.exists(ordner.resolve("c4b.fertig")); i++) {
                        Thread.sleep(500);
                    }
                    assertTrue(Files.exists(ordner.resolve("c4b.fertig")), "Sperrmomentaufnahme erstellt");
                }
                try (PreparedStatement ps = halterA.prepareStatement("UPDATE dbo.Heft SET BandID = ? WHERE HeftID = ? AND BandID = ?")) {
                    ps.setInt(1, bandB);
                    ps.setInt(2, heftX);
                    ps.setInt(3, bandA);
                    assertEquals(1, ps.executeUpdate(), "fremder Bandwechsel des Hefts");
                }
                long t0 = System.nanoTime();
                halterA.commit();
                // Band B bleibt von Halter B gesperrt: Der Vorgang muss ohne Sperranforderung auf Band B enden.
                CompletableFuture<Void> laufend = vorgang;
                ExecutionException ex = assertThrows(ExecutionException.class, () -> laufend.get(20, TimeUnit.SECONDS));
                System.out.printf("C4b Abweisung %.2f s nach Freigabe von Band A, Band B weiter fremd gesperrt: %s%n",
                        (System.nanoTime() - t0) / 1e9, meldung(ex.getCause()));
                assertTrue(meldung(ex).contains("Bandbezug hat sich waehrend der Bearbeitung geaendert"), meldung(ex));
                assertFalse(kontext.schreibjournal().istGesperrt(), "kein offener Vorgang");
            } finally {
                halterA.rollback();
                halterB.rollback();
                if (vorgang != null) {
                    try {
                        vorgang.get(60, TimeUnit.SECONDS);
                    } catch (Exception ignoriert) {
                        // Ergebnis oben geprueft
                    }
                }
                pool.shutdown();
            }
        }
        List<String> typen = journal(j, "Heft " + heftX);
        System.out.println("C4b Journal: " + typen);
        assertTrue(typen.contains("BEGINN") && typen.contains("ROLLBACK") && !typen.contains("COMMIT"), typen.toString());
        // einzige Aenderung: der fremde Bandwechsel; Ort und Seiten unveraendert, Seitenstand beider Baende unveraendert
        assertEquals(List.of(bandB + "|" + heftVor), zeilen("SELECT CONCAT(BandID, '|', HeftNummer, '|', COALESCE(Ort, '-'), '|', SeiteVon, '|', SeiteBis) FROM dbo.Heft WHERE HeftID = ?", heftX));
        assertEquals(vorA.stream().filter(z -> !z.startsWith("Heft|")).toList(), stand(bandA).stream().filter(z -> !z.startsWith("Heft|")).toList());
        List<String> nachB = new ArrayList<>(stand(bandB));
        assertTrue(nachB.containsAll(vorB) && nachB.size() == vorB.size() + 1, "Band B nur um das fremd verschobene Heft erweitert");
    }

    /**
     * ORD-DATA-01d.4b D: bereitet ausschliesslich in der Testdatenbank den Band D4A-D/1900 fuer die manuelle
     * Sichtpruefung vor (nur mit -Dordinata.d4a.d=VORBEREITEN). Drei gemappte Bilder, ein viertes ungemapptes Bild
     * vor den anderen (loest beim Oeffnen des Seitenmappings die Bereichsvorschau aus), Heft und Eintrag auf Seite 2-3.
     */
    @Test
    void dVorbereitungSichtpruefung() throws Exception {
        Assumptions.assumeTrue("VORBEREITEN".equals(System.getProperty("ordinata.d4a.d")), "nur auf Anforderung");
        java.util.Properties p = new java.util.Properties();
        try (var r = Files.newBufferedReader(Path.of(System.getProperty("ordinata.testkonfiguration")))) {
            p.load(r);
        }
        Path ordner = Path.of(p.getProperty("pfad.bilder"), "D4A-D", "1900");
        assertTrue(ordner.toString().contains("tmp-d4a"), "nur Testbildordner");
        Files.createDirectories(ordner);
        for (String n : List.of("D4AD-05.jpg", "D4AD-10.jpg", "D4AD-20.jpg", "D4AD-30.jpg")) {
            var bild = new java.awt.image.BufferedImage(400, 560, java.awt.image.BufferedImage.TYPE_INT_RGB);
            var g = bild.createGraphics();
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, 400, 560);
            g.setColor(java.awt.Color.BLACK);
            g.setFont(new java.awt.Font("SansSerif", java.awt.Font.BOLD, 48));
            g.drawString(n, 30, 280);
            g.dispose();
            javax.imageio.ImageIO.write(bild, "jpg", ordner.resolve(n).toFile());
        }
        int band = new QuelleRepository().insertBand("D4A-D", 1900);
        mapping.initialisiereGrundmappingFuerBand(band, List.of("D4AD-10.jpg", "D4AD-20.jpg", "D4AD-30.jpg"));
        int heftId = heft(band, "D-Heft", 2, 3);
        eintrag(heftId, "D-Eintrag", 2, 3);
        System.out.println("D Band=" + band + " Heft=" + heftId + " Ordner=" + ordner);
        stand(band).forEach(z -> System.out.println("D-VOR|" + z));
    }

    /**
     * ORD-DATA-01d.4c F5 am realen Server: Band 239 (D4A-D) hat das ungemappte Bild D4AD-05. BildIndex-Neuaufbau und
     * Mapping-Bereinigung mit Neuaufbau werden im Schreibpfad (ohne vorherige Vorschau) abgewiesen, Bestand unveraendert.
     */
    @Test
    void f5NeuaufbauMitUngemapptenBildernWirdImSchreibpfadAbgewiesen() throws Exception {
        Assumptions.assumeTrue("F5".equals(System.getProperty("ordinata.d4a.f5")), "nur auf Anforderung");
        int band = 239;
        assertEquals(List.of("D4A-D|1900"), zeilen("SELECT CONCAT(Land, '|', Jahr) FROM dbo.Quelle WHERE QuelleID = ?", band));
        List<String> ordner = List.of("D4AD-05.jpg", "D4AD-10.jpg", "D4AD-20.jpg", "D4AD-30.jpg");
        List<String> vor = stand(band);
        int j = journalZeilen();
        SchreibFehler a = assertThrows(SchreibFehler.class, () -> mapping.synchronisiereBildIndexNachDateinamen(band, ordner, null));
        SchreibFehler b = assertThrows(SchreibFehler.class, () -> mapping.bereinigeMapping(band, List.of(), ordner, true, null));
        for (SchreibFehler f : List.of(a, b)) {
            assertTrue(meldung(f).contains("ohne Seitenmapping (D4AD-05.jpg)") && meldung(f).contains("zuerst das Seitenmapping ergaenzen"), meldung(f));
        }
        RuntimeException vorschau = assertThrows(RuntimeException.class, () -> mapping.vorschau(band, ordner, List.of(), true, false));
        assertTrue(meldung(vorschau).startsWith("Im Bildordner liegt 1 Bilddatei ohne Seitenmapping"), meldung(vorschau));
        assertEquals(vor, stand(band), "Bestand unveraendert");
        List<String> typen = journal(j, "Band " + band);
        System.out.println("F5 Journal: " + typen + " / " + meldung(b));
        assertEquals(List.of("BEGINN", "ROLLBACK", "BEGINN", "ROLLBACK"), typen);
        assertFalse(kontext.schreibjournal().istGesperrt(), "kein offener Vorgang");
    }

    /** ORD-DATA-01d.4c.1 F5 am realen Server: Dateiliste mit leerem Platz wird in allen positionsgebenden Schreibpfaden abgewiesen. */
    @Test
    void f5LeererListenplatzWirdInAllenSchreibpfadenAbgewiesen() throws Exception {
        Assumptions.assumeTrue("F5".equals(System.getProperty("ordinata.d4a.f5")), "nur auf Anforderung");
        int band = 239;
        assertEquals(List.of("D4A-D|1900"), zeilen("SELECT CONCAT(Land, '|', Jahr) FROM dbo.Quelle WHERE QuelleID = ?", band));
        List<String> vor = stand(band);
        int j = journalZeilen();
        List<List<String>> listen = List.of(java.util.Arrays.asList("D4AD-05.jpg", "", "D4AD-10.jpg", "D4AD-20.jpg", "D4AD-30.jpg"),
                java.util.Arrays.asList("D4AD-05.jpg", "D4AD-10.jpg", null, "D4AD-20.jpg", "D4AD-30.jpg"),
                java.util.Arrays.asList("D4AD-05.jpg", "D4AD-10.jpg", "D4AD-20.jpg", "  ", "D4AD-30.jpg"));
        List<org.junit.jupiter.api.function.Executable> pfade = List.of(
                () -> mapping.synchronisiereMappingMitDateiliste(band, listen.get(0), null),
                () -> mapping.synchronisiereBildIndexNachDateinamen(band, listen.get(1), null),
                () -> mapping.bereinigeMapping(band, List.of(), listen.get(2), true, null),
                () -> mapping.initialisiereGrundmappingFuerBand(band, listen.get(0)),
                () -> mapping.erweitereMappingFuerBandFallsNoetig(band, listen.get(1)),
                () -> mapping.erweitereMappingFuerBandFallsNoetig(band, java.util.Arrays.asList("D4AD-05.jpg", "d4ad-05.JPG ")));
        for (var p : pfade) {
            SchreibFehler f = assertThrows(SchreibFehler.class, p);
            assertTrue(meldung(f).contains("leeren Eintrag") || meldung(f).contains("mehrfach"), meldung(f));
        }
        // 01d.4c.2: fehlende Liste fachlich abgewiesen (nicht stillschweigend ignoriert)
        for (org.junit.jupiter.api.function.Executable p : List.<org.junit.jupiter.api.function.Executable>of(
                () -> mapping.synchronisiereMappingMitDateiliste(band, null, null),
                () -> mapping.erweitereMappingFuerBandFallsNoetig(band, null))) {
            SchreibFehler f = assertThrows(SchreibFehler.class, p);
            assertTrue(meldung(f).contains("Die Dateiliste fehlt"), meldung(f));
        }
        RuntimeException vorschau = assertThrows(RuntimeException.class, () -> mapping.vorschau(band, listen.get(0), List.of(), true, true));
        assertTrue(meldung(vorschau).startsWith("Die Dateiliste enthaelt an Position 2 einen leeren Eintrag"), meldung(vorschau));
        assertEquals(vor, stand(band), "Bestand unveraendert");
        List<String> typen = journal(j, "Band " + band);
        System.out.println("F5.1 Journal: " + typen);
        assertEquals(8, java.util.Collections.frequency(typen, "ROLLBACK"), typen.toString());
        assertFalse(typen.contains("COMMIT"), typen.toString());
        assertFalse(kontext.schreibjournal().istGesperrt(), "kein offener Vorgang");
    }

    /**
     * ORD-DATA-01d.4d D3b/Mischfall/D4 ueber die Produktpfade der Oberflaeche (ohne UI) an Band 239. Erwartet D4AD-20.jpg
     * ausgelagert (verwaister, referenzierter Eintrag) und D4AD-05.jpg ungemappt; verschiebt D4AD-20.jpg danach zurueck.
     */
    @Test
    void d4dBediennachweiseUeberProduktpfade() throws Exception {
        Assumptions.assumeTrue("4D".equals(System.getProperty("ordinata.d4a.d")), "nur auf Anforderung");
        int band = 239;
        java.util.Properties p = new java.util.Properties();
        try (var r = Files.newBufferedReader(Path.of(System.getProperty("ordinata.testkonfiguration")))) {
            p.load(r);
        }
        Path ordner = Path.of(p.getProperty("pfad.bilder"), "D4A-D", "1900");
        Path ausgelagert = Path.of(p.getProperty("pfad.bilder")).getParent().resolve("ausgelagert").resolve("D4AD-20.jpg");
        assertTrue(ordner.toString().contains("tmp-d4a") && Files.exists(ausgelagert) && !Files.exists(ordner.resolve("D4AD-20.jpg")));
        List<String> mitLuecke = List.of("D4AD-05.jpg", "D4AD-10.jpg", "D4AD-30.jpg");
        List<String> verwaist = List.of("D4AD-20.jpg");
        assertEquals(verwaist, mapping.findeVerwaisteDateinamenZuBand(band, mitLuecke));
        List<String> vor = stand(band);
        int j = journalZeilen();

        // Mischfall: Bereinigen mit Neuaufbau und BildIndex-Neuaufbau nennen die Arbeitsreihenfolge
        RuntimeException mv = assertThrows(RuntimeException.class, () -> mapping.vorschau(band, mitLuecke, verwaist, true, false));
        SchreibFehler mb = assertThrows(SchreibFehler.class, () -> mapping.bereinigeMapping(band, verwaist, mitLuecke, true, null));
        SchreibFehler mi = assertThrows(SchreibFehler.class, () -> mapping.synchronisiereBildIndexNachDateinamen(band, mitLuecke, null));
        for (Throwable t : List.of(mv, mb, mi)) {
            assertTrue(meldung(t).contains("1. zuerst die verwaisten Eintraege"), meldung(t));
        }
        // Ergaenzen bei verwaistem Eintrag (W5) abgewiesen
        SchreibFehler me = assertThrows(SchreibFehler.class, () -> mapping.synchronisiereMappingMitDateiliste(band, mitLuecke, null));
        System.out.println("4D Mischfall: " + meldung(mb) + "\n4D Ergaenzen bei verwaist: " + meldung(me));

        // D3b: "Verwaiste loeschen" wie in der Oberflaeche (Vorschau ohne Neuaufbau, dann Bereinigung mit Planhash)
        String hash = null;
        try {
            var plan = mapping.vorschau(band, mitLuecke, verwaist, false, false);
            hash = plan.hash();
            System.out.println("4D D3b Vorschau: " + plan.aenderungen());
        } catch (RuntimeException ex) {
            System.out.println("4D D3b Vorschau abgewiesen: " + meldung(ex));
        }
        String h = hash;
        SchreibFehler d3b = assertThrows(SchreibFehler.class, () -> mapping.bereinigeMapping(band, verwaist, mitLuecke, false, h));
        System.out.println("4D D3b: " + meldung(d3b));
        assertEquals(vor, stand(band), "Mischfall und D3b aendern nichts");
        assertFalse(kontext.schreibjournal().istGesperrt());

        // Testdatei zurueck (umkehrbar, nur Testordner)
        Files.move(ausgelagert, ordner.resolve("D4AD-20.jpg"));
        List<String> voll = List.of("D4AD-05.jpg", "D4AD-10.jpg", "D4AD-20.jpg", "D4AD-30.jpg");

        // D4: erst BildIndex-Neuaufbau (F5-Abweisung), dann Ergaenzen mit Vorschau und Bestaetigung
        SchreibFehler f5 = assertThrows(SchreibFehler.class, () -> mapping.synchronisiereBildIndexNachDateinamen(band, voll, null));
        assertTrue(meldung(f5).contains("1 Bilddatei ohne Seitenmapping (D4AD-05.jpg)"), meldung(f5));
        var plan = mapping.vorschau(band, voll, List.of(), true, true);
        System.out.println("4D D4 Vorschau: " + plan.aenderungen());
        assertEquals(1, mapping.synchronisiereMappingMitDateiliste(band, voll, plan.hash()));
        List<String> nach = zeilen("SELECT CONCAT(MappingID, '|', Dateiname, '|', BildIndex, '|', LogischeSeite) FROM dbo.SeitenMapping WHERE BandID = ? ORDER BY BildIndex", band);
        System.out.println("4D D4 Mapping: " + nach);
        assertEquals(4, nach.size());
        assertTrue(nach.get(0).endsWith("|D4AD-05.jpg|1|1"), nach.get(0));
        assertEquals(List.of("114088|D4AD-10.jpg|2|2", "114089|D4AD-20.jpg|3|3", "114090|D4AD-30.jpg|4|4"), nach.subList(1, 4));
        assertEquals(List.of("3|4|114089|114090"), zeilen("SELECT CONCAT(SeiteVon, '|', SeiteBis, '|', MappingIDVon, '|', MappingIDBis) FROM dbo.Heft WHERE HeftID = 100"));
        assertEquals(List.of("3|4|114089|114090"), zeilen("SELECT CONCAT(SeiteVon, '|', SeiteBis, '|', MappingIDVon, '|', MappingIDBis) FROM dbo.HeftEintrag WHERE HeftEintragID = 359"));
        List<String> typen = journal(j, "Band " + band);
        System.out.println("4D Journal: " + typen);
        assertEquals(1, java.util.Collections.frequency(typen, "COMMIT"), typen.toString());
        assertFalse(kontext.schreibjournal().istGesperrt(), "kein offener Vorgang");
    }

    // ------------------------------------------------------------------ C5

    @Test
    void c5AuftragsfreigabeGrundmappingUndOcrImportGegenDenEchtenServer() throws Exception {
        List<String> grund = dateien("C5", 1, 2, 3);
        int band = new QuelleRepository().insertBand("D4A-C5-" + LAUF, naechstesJahr());
        PostverordnungenApp.GrundmappingSteuerung steuerung = new PostverordnungenApp.GrundmappingSteuerung();
        ExecutorService oberflaeche = Executors.newSingleThreadExecutor();
        List<String> ereignisse = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch gmHalt = new CountDownLatch(1);
        CountDownLatch gmEnde = new CountDownLatch(1);
        PostverordnungenApp.GrundmappingSteuerung.Rueckmeldung rueck = new PostverordnungenApp.GrundmappingSteuerung.Rueckmeldung() {
            public void fortschritt(PostverordnungenApp.GrundmappingAuftrag a, String text) {
            }

            public void erfolg(PostverordnungenApp.GrundmappingAuftrag a) {
                ereignisse.add("gm-erfolg");
                gmEnde.countDown();
            }

            public void fehler(PostverordnungenApp.GrundmappingAuftrag a, Throwable t) {
                ereignisse.add("gm-fehler " + meldung(t));
                gmEnde.countDown();
            }

            public void nachbewerten() {
                ereignisse.add("nachbewerten");
            }
        };
        try {
            // 1) Grundmapping belegt die Freigabe; OCR-Import wird nicht gestartet
            assertTrue(steuerung.starte(new PostverordnungenApp.GrundmappingAuftrag(band, grund), a -> {
                try {
                    gmHalt.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                mapping.initialisiereGrundmappingFuerBand(a.bandId(), a.dateinamen());
            }, oberflaeche, Thread::new, rueck));
            assertFalse(steuerung.starteOcrImport(() -> ereignisse.add("ocr-falsch"), oberflaeche, Thread::new,
                    () -> ereignisse.add("ocr-nachbewertung")), "OCR-Import waehrend Grundmapping ausgeschlossen");
            gmHalt.countDown();
            assertTrue(gmEnde.await(60, TimeUnit.SECONDS));
            oberflaeche.submit(() -> { }).get(10, TimeUnit.SECONDS);
            assertEquals(List.of("gm-erfolg"), ereignisse);
            assertFalse(steuerung.belegt(), "Freigabe nach Ende zurueckgegeben");
            Map<String, int[]> s = seiten(band);
            assertEquals(3, s.size());

            // 2) OCR-Abruf: MappingID beim Start festgehalten; Freigabe unmittelbar vor der Aktion (Schreibvorgang)
            int idSeite2 = s.get(grund.get(1))[0];
            CountDownLatch ocrHalt = new CountDownLatch(1);
            CountDownLatch ocrEnde = new CountDownLatch(1);
            AtomicReference<Object> ocrErgebnis = new AtomicReference<>();
            assertTrue(steuerung.starteOcrImport(() -> {
                try {
                    ocrHalt.await(30, TimeUnit.SECONDS);
                    SeitenOCR o = new SeitenOCR();
                    o.setBandID(band);
                    o.setDateiname(grund.get(1));
                    o.setOcrText("C5");
                    o.setOcrQuelle("D4A-Test");
                    o.setOcrFormat("TXT");
                    ocrErgebnis.set(ocr.insertOrUpdate(o, idSeite2));
                } catch (Throwable t) {
                    ocrErgebnis.set(t);
                } finally {
                    ocrEnde.countDown();
                }
            }, oberflaeche, Thread::new, () -> ereignisse.add("nachbewertung-nach-ocr")));
            assertFalse(steuerung.starte(new PostverordnungenApp.GrundmappingAuftrag(band, grund), a -> ereignisse.add("gm-falsch"),
                    oberflaeche, Thread::new, rueck), "Grundmapping waehrend OCR-Import ausgeschlossen");
            // Unterbrechung: zwischen Abruf und Import aendert ein Mapping-Neuaufbau die Positionen
            // (Auftragsfreigabe betrifft nur Grundmapping/OCR-Import; der Neuaufbau laeuft ueber den Schreibvorgang)
            List<String> neu = dateien("C5", 0, 1, 2, 3);
            mapping.synchronisiereMappingMitDateiliste(band, neu, mapping.vorschau(band, neu, List.of(), true, true).hash());
            ocrHalt.countDown();
            assertTrue(ocrEnde.await(60, TimeUnit.SECONDS));
            for (int i = 0; i < 50 && steuerung.belegt(); i++) {
                Thread.sleep(100);
            }
            oberflaeche.submit(() -> { }).get(10, TimeUnit.SECONDS);
            assertEquals(SeitenOCRRepository.ImportErgebnis.NEU, ocrErgebnis.get(), String.valueOf(ocrErgebnis.get()));
            assertEquals(List.of(idSeite2 + "|3|3"), zeilen("SELECT MappingID, BildIndex, LogischeSeite FROM dbo.SeitenOCR "
                    + "WHERE BandID = ?", band), "OCR landet auf der stabilen Seite (nach Verschiebung Position 3)");
            assertTrue(ereignisse.contains("nachbewertung-nach-ocr"), "angefordertes Grundmapping wird nachbewertet: " + ereignisse);
            assertFalse(steuerung.belegt());

            // 3) veraltete Freigabe: beim Abruf festgehaltene MappingID passt nicht mehr -> Abweisung ohne Aenderung
            List<String> vor = stand(band);
            SeitenOCR o = new SeitenOCR();
            o.setBandID(band);
            o.setDateiname(grund.get(2));
            o.setOcrText("C5-veraltet");
            o.setOcrQuelle("D4A-Test");
            o.setOcrFormat("TXT");
            SchreibFehler f = assertThrows(SchreibFehler.class, () -> ocr.insertOrUpdate(o, idSeite2));
            assertTrue(meldung(f).contains("seit Beginn des OCR-Abrufs geaendert"), meldung(f));
            assertEquals(vor, stand(band));
        } finally {
            oberflaeche.shutdownNow();
        }
    }
}
