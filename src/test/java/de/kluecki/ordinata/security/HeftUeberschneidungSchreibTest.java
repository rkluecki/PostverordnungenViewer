package de.kluecki.ordinata.security;

import de.kluecki.db.model.Heft;
import de.kluecki.db.repository.HeftRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * ORD-NAV-04 Schritt 7 – D1 im Schreibvorgang (AK55, AK61–AK63) und Absicherung gegen konkurrierende
 * Schreibvorgänge. Synthetischer Heftbestand in einer JDBC-Attrappe; <b>kein</b> Nachweis gegen SQL Server.
 * Die Sperrwirkung von {@code UPDLOCK, HOLDLOCK} auf der Bandzeile wird im Konkurrenztest nachgebildet.
 */
class HeftUeberschneidungSchreibTest {

    private static final int BAND = 7;
    private static final String UEBERSCHNEIDUNG = "SELECT HeftID, HeftNummer, SeiteVon, SeiteBis FROM dbo.Heft WITH (UPDLOCK, HOLDLOCK)";
    private static final String BANDSPERRE = "SELECT COUNT(*) FROM dbo.Quelle WITH (UPDLOCK, HOLDLOCK)";

    @TempDir
    Path tmp;

    /** Nachgebildete Tabelle dbo.Heft eines Bands (HeftID → Zeile). */
    private final List<Zeile> tabelle = Collections.synchronizedList(new ArrayList<>());
    private final ThreadLocal<SchreibFake> fakeDesThreads = new ThreadLocal<>();
    private SchreibFake hauptfake;
    /** HeftID des gerade geänderten Hefts (die Attrappe kennt keine Parameter); 0 beim Anlegen. */
    private volatile int geaendert;

    private record Zeile(int id, String nummer, Integer von, Integer bis) {
    }

    @BeforeEach
    void zentraleSperreImTempDir() {
        Schreibjournal.zentraleWurzel = tmp.resolve("pd").resolve("Ordinata").resolve("Schreibsperre");
    }

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    private void starte() throws Exception {
        hauptfake = fake(null);
        fakeDesThreads.set(hauptfake);
        Path dateiCfg = new TestKonfiguration(tmp).setze("ordinata.modus", "KORREKTUR")
                .setze("db.login.schreiben", SchreibbetriebTest.SCHREIBER)
                .setze("zugangsdaten.ziel.schreiben", SchreibbetriebTest.ZIEL_SCHREIBEN)
                .setze("freigabe.einstiege", "HEFT_ANLEGEN,HEFT_AENDERN")
                .setze("freigabe.bis", "2026-12-31").schreibeDatei();
        ZugangsdatenQuelle quelle = ziel -> ziel.equals(SchreibbetriebTest.ZIEL_SCHREIBEN)
                ? new Zugangsdaten(SchreibbetriebTest.SCHREIBER, "geheim-Schreiben".toCharArray())
                : new Zugangsdaten(TestKonfiguration.LOGIN, "geheim-Lesen".toCharArray());
        FakeJdbc lesen = FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
        SicherheitsStart.starte(dateiCfg, quelle, (url, p) -> url.contains("-Schreiben")
                ? fakeDesThreads.get().verbindung() : lesen.verbindung(), SchreibRestkorrekturTest.HEUTE);
    }

    private static Map<String, Object> zeile(Object... spaltenUndWerte) {
        Map<String, Object> z = new LinkedHashMap<>();
        for (int i = 0; i < spaltenUndWerte.length; i += 2) z.put((String) spaltenUndWerte[i], spaltenUndWerte[i + 1]);
        return z;
    }

    /**
     * Attrappe mit Zugriff auf die nachgebildete Tabelle. {@code konkurrenz} bildet optional die Bandsperre nach
     * und fügt die geplante Zeile beim Commit ein, sofern das INSERT ausgeführt wurde.
     */
    private SchreibFake fake(Konkurrenz konkurrenz) {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        AtomicBoolean haeltSperre = new AtomicBoolean();
        AtomicBoolean eingefuegt = new AtomicBoolean();
        f.aenderungen = sql -> {
            if (sql.strip().startsWith("INSERT INTO dbo.Heft")) eingefuegt.set(true);
            return 1;
        };
        f.antwortFunktion = sql -> {
            String s = sql.strip();
            if (s.startsWith(BANDSPERRE)) {
                if (konkurrenz != null && konkurrenz.sperre != null && !haeltSperre.get()) {
                    konkurrenz.sperre.lock();
                    haeltSperre.set(true);
                }
                return List.of(zeile("n", 1));
            }
            if (s.startsWith("SELECT COUNT(*) FROM dbo.SeitenMapping")) return List.of(zeile("n", 0));
            if (s.startsWith("SELECT QuelleID FROM dbo.Quelle")) return List.of(zeile("QuelleID", BAND));
            if (s.startsWith("SELECT BandID FROM dbo.Heft")) return List.of(zeile("BandID", BAND));
            if (s.startsWith("SELECT SeiteVon, SeiteBis FROM dbo.Heft ")) {
                return gespeichert().stream().map(z -> zeile("SeiteVon", z.von(), "SeiteBis", z.bis())).toList();
            }
            if (s.startsWith("SELECT * FROM dbo.Heft")) {
                return gespeichert().stream().map(z -> zeile("HeftID", z.id(), "SeiteVon", z.von())).toList();
            }
            if (s.startsWith("SELECT SeiteVon, SeiteBis FROM dbo.HeftEintrag")) return List.of();
            if (s.startsWith(UEBERSCHNEIDUNG)) {
                List<Map<String, Object>> andere;
                synchronized (tabelle) {
                    andere = tabelle.stream().filter(z -> z.id() != geaendertFuer(konkurrenz))
                            .map(z -> zeile("HeftID", z.id(), "HeftNummer", z.nummer(), "SeiteVon", z.von(),
                                    "SeiteBis", z.bis())).toList();
                }
                if (konkurrenz != null) konkurrenz.nachDemLesen.run();
                return andere;
            }
            return null;
        };
        f.beimCommit = () -> {
            if (konkurrenz != null && eingefuegt.get()) tabelle.add(konkurrenz.geplant);
            if (haeltSperre.getAndSet(false)) konkurrenz.sperre.unlock();
        };
        f.beimRollback = () -> {
            if (haeltSperre.getAndSet(false)) konkurrenz.sperre.unlock();
        };
        return f;
    }

    private int geaendertFuer(Konkurrenz konkurrenz) {
        return konkurrenz == null ? geaendert : 0;
    }

    private List<Zeile> gespeichert() {
        synchronized (tabelle) {
            return tabelle.stream().filter(z -> z.id() == geaendert).toList();
        }
    }

    private static Heft heft(int id, String nummer, int von, int bis) {
        Heft h = new Heft();
        h.setHeftID(id);
        h.setBandID(BAND);
        h.setHeftNummer(nummer);
        h.setSeiteVon(von);
        h.setSeiteBis(bis);
        h.setIstAktiv(true);
        return h;
    }

    private void bestand(Zeile... zeilen) {
        tabelle.clear();
        tabelle.addAll(List.of(zeilen));
    }

    private List<String> aenderungen(String praefix) {
        return hauptfake.ausfuehrungen.stream().filter(a -> a.startsWith(praefix)).toList();
    }

    private String journal() throws Exception {
        try (Stream<Path> dateien = Files.walk(tmp)) {
            StringBuilder text = new StringBuilder();
            for (Path p : dateien.filter(p -> p.getFileName().toString().startsWith("schreibjournal-")).toList()) {
                text.append(Files.readString(p));
            }
            return text.toString();
        }
    }

    private static String meldung(Runnable aufruf) {
        return assertThrows(SchreibFehler.class, aufruf::run).getMessage();
    }

    // ------------------------------------------------------------------ AK55: Anlegen

    @Test
    void ak55UebergangsseiteOhneBestaetigungWirdAbgelehntMitBestaetigungGespeichert() throws Exception {
        bestand(new Zeile(1, "I", 1, 6), new Zeile(3, "III", 13, 20));
        starte();
        HeftRepository repo = new HeftRepository();

        String text = meldung(() -> repo.insert(heft(0, "II", 6, 12)));
        assertTrue(text.contains("nicht bestätigt") && text.contains("Heft I (S. 1–6)"), text);
        assertTrue(aenderungen("INSERT INTO dbo.Heft").isEmpty(), "kein Datensatz ohne Bestätigung");
        assertTrue(hauptfake.ereignisse.contains("rollback"));

        repo.insert(heft(0, "II", 6, 13), "UEBERGANGSSEITE HeftID 1 S. 6-6; UEBERGANGSSEITE HeftID 3 S. 13-13");   // D1b: beide Übergangsseiten mit einer Bestätigung
        assertEquals(1, aenderungen("INSERT INTO dbo.Heft").size());
        assertTrue(hauptfake.ereignisse.contains("commit"));
        assertTrue(journal().contains("Uebergangsseite bestaetigt: UEBERGANGSSEITE HeftID 1 S. 6-6; "
                + "UEBERGANGSSEITE HeftID 3 S. 13-13"), journal());
    }

    /** Eine beliebige, nicht passende Bestätigung: Sperren bleiben trotzdem gesperrt. */
    private static final String JEDE = "UEBERGANGSSEITE HeftID 1 S. 6-6";

    // ------------------------------------------------------------------ ORD-NAV-04.4 (R1): gebundene Bestätigung

    @Test
    void r1BestaetigungGiltNurFuerDieAngezeigtenUebergangsseiten() throws Exception {
        bestand(new Zeile(1, "I", 1, 6), new Zeile(3, "III", 13, 20));
        starte();
        HeftRepository repo = new HeftRepository();
        // bestätigt wurde nur S. 6 mit Heft I; gespeichert werden soll 6–13 (zusätzlich S. 13 mit Heft III)
        String text = meldung(() -> repo.insert(heft(0, "II", 6, 13), "UEBERGANGSSEITE HeftID 1 S. 6-6"));
        assertTrue(text.contains("seit der Bestätigung geändert") && text.contains("Heft III (S. 13–20)"), text);
        assertTrue(meldung(() -> repo.insert(heft(0, "II", 6, 12), "UEBERGANGSSEITE HeftID 3 S. 6-6"))
                .contains("seit der Bestätigung geändert"), "andere Heft-ID");
        assertTrue(aenderungen("INSERT INTO dbo.Heft").isEmpty(), "keine Speicherung mit fremder Bestätigung");
        repo.insert(heft(0, "II", 6, 12), "UEBERGANGSSEITE HeftID 1 S. 6-6");
        assertEquals(1, aenderungen("INSERT INTO dbo.Heft").size());
    }

    @Test
    void r1NeuerKonfliktDurchFremdeSitzungVerlangtErneuteBestaetigung() throws Exception {
        bestand(new Zeile(1, "I", 1, 6));
        starte();
        HeftRepository repo = new HeftRepository();
        String angezeigt = "UEBERGANGSSEITE HeftID 1 S. 6-6";   // Rückfrage für 6–12 vor der fremden Änderung
        tabelle.add(new Zeile(4, "IV", 12, 20));                 // fremde Sitzung: neue Übergangsseite S. 12
        String text = meldung(() -> repo.insert(heft(0, "II", 6, 12), angezeigt));
        assertTrue(text.contains("Heft IV (S. 12–20)") && text.contains("neu bestätigen"), text);
        assertTrue(aenderungen("INSERT INTO dbo.Heft").isEmpty());
        repo.insert(heft(0, "II", 6, 12), "UEBERGANGSSEITE HeftID 1 S. 6-6; UEBERGANGSSEITE HeftID 4 S. 12-12");
        assertEquals(1, aenderungen("INSERT INTO dbo.Heft").size());
        assertTrue(journal().contains("Uebergangsseite bestaetigt: UEBERGANGSSEITE HeftID 1 S. 6-6; "
                + "UEBERGANGSSEITE HeftID 4 S. 12-12"), journal());
    }

    @Test
    void ak55SperreWirdAuchMitBestaetigungAbgelehntUndNenntAlleKonflikte() throws Exception {
        bestand(new Zeile(1, "I", 1, 6), new Zeile(3, "III", 13, 20));
        starte();
        HeftRepository repo = new HeftRepository();
        String text = meldung(() -> repo.insert(heft(0, "X", 4, 15), JEDE));
        assertTrue(text.contains("Heft I (S. 1–6) in 3 Seiten") && text.contains("Heft III (S. 13–20) in 3 Seiten"), text);
        assertTrue(meldung(() -> repo.insert(heft(0, "X", 6, 6), JEDE)).contains("liegt vollständig in Heft I"));
        assertTrue(meldung(() -> repo.insert(heft(0, "X", 13, 20), JEDE)).contains("denselben Bereich"));
        assertTrue(aenderungen("INSERT INTO dbo.Heft").isEmpty());
        repo.insert(heft(0, "II", 7, 12));   // AK46: regulär, ohne Bestätigung
        assertEquals(1, aenderungen("INSERT INTO dbo.Heft").size());
    }

    @Test
    void pruefungLaeuftNachDerBandsperreUnterSperreUndVorDemSchreiben() throws Exception {
        bestand(new Zeile(1, "I", 1, 6));
        starte();
        new HeftRepository().insert(heft(0, "II", 7, 12));
        List<String> sql = hauptfake.sqlTexte.stream().map(String::strip).toList();
        int band = indexVon(sql, BANDSPERRE);
        int pruefung = indexVon(sql, UEBERSCHNEIDUNG);
        int schreiben = indexVon(sql, "INSERT INTO dbo.Heft");
        assertTrue(band >= 0 && band < pruefung && pruefung < schreiben, sql.toString());
        assertTrue(sql.get(pruefung).endsWith("WHERE BandID = ? AND HeftID <> ?"), sql.get(pruefung));
        assertFalse(hauptfake.ereignisse.subList(0, hauptfake.ereignisse.indexOf("update")).contains("commit"),
                "Prüfung und Schreiben in derselben Transaktion");
    }

    private static int indexVon(List<String> sql, String praefix) {
        for (int i = 0; i < sql.size(); i++) if (sql.get(i).startsWith(praefix)) return i;
        return -1;
    }

    // ------------------------------------------------------------------ AK53, AK61–AK63: Ändern und Altbestand

    @Test
    void ak53AendernUnterliegtDenselbenRegeln() throws Exception {
        bestand(new Zeile(1, "I", 1, 6), new Zeile(2, "II", 7, 12));
        starte();
        geaendert = 1;
        HeftRepository repo = new HeftRepository();
        assertTrue(meldung(() -> repo.update(heft(1, "I", 1, 7))).contains("nicht bestätigt"));
        assertTrue(meldung(() -> repo.update(heft(1, "I", 1, 8), JEDE)).contains("in 2 Seiten"));
        assertTrue(aenderungen("UPDATE dbo.Heft").isEmpty());
        repo.update(heft(1, "I", 1, 7), "UEBERGANGSSEITE HeftID 2 S. 7-7");
        repo.update(heft(1, "I a", 1, 6));   // nur Nummer, konfliktfrei
        assertEquals(2, aenderungen("UPDATE dbo.Heft").size());
    }

    @Test
    void ak61AltkonfliktBleibtBeiAenderungOhneEinflussAufDenSeitenbereichUnveraendert() throws Exception {
        // synthetischer Altkonflikt: Heft II (5–12) überschneidet Heft I (1–8) in 4 Seiten
        bestand(new Zeile(1, "I", 1, 8), new Zeile(2, "II", 5, 12));
        starte();
        geaendert = 2;
        new HeftRepository().update(heft(2, "II neu", 5, 12));
        assertEquals(1, aenderungen("UPDATE dbo.Heft").size());
        assertFalse(hauptfake.sqlTexte.stream().anyMatch(s -> s.strip().startsWith(UEBERSCHNEIDUNG)),
                "D1d: keine Überschneidungsprüfung bei unverändertem Bereich");
        assertTrue(journal().contains("Seitenbereich unveraendert"), journal());
        assertEquals(List.of(new Zeile(1, "I", 1, 8), new Zeile(2, "II", 5, 12)), tabelle, "keine Bereinigung");
    }

    @Test
    void ak62GeaenderterBereichMussDenAltkonfliktBeheben() throws Exception {
        bestand(new Zeile(1, "I", 1, 8), new Zeile(2, "II", 5, 12));
        starte();
        geaendert = 2;
        HeftRepository repo = new HeftRepository();
        assertTrue(meldung(() -> repo.update(heft(2, "II", 6, 12), JEDE)).contains("in 3 Seiten"), "fortbestehend: gesperrt");
        assertTrue(meldung(() -> repo.update(heft(2, "II", 8, 12))).contains("nicht bestätigt"), "Übergangsseite bleibt");
        assertTrue(aenderungen("UPDATE dbo.Heft").isEmpty());
        repo.update(heft(2, "II", 8, 12), "UEBERGANGSSEITE HeftID 1 S. 8-8");
        repo.update(heft(2, "II", 9, 12));
        assertEquals(2, aenderungen("UPDATE dbo.Heft").size());
    }

    @Test
    void ak63LeereEndseiteGleichAnfangsseiteGiltAlsUnveraendert() throws Exception {
        // Altkonflikt: einseitiges Heft II (S. 6, Endseite leer) liegt in Heft I (1–8)
        bestand(new Zeile(1, "I", 1, 8), new Zeile(2, "II", 6, null));
        starte();
        geaendert = 2;
        new HeftRepository().update(heft(2, "II", 6, 6));
        assertEquals(1, aenderungen("UPDATE dbo.Heft").size());
        assertFalse(hauptfake.sqlTexte.stream().anyMatch(s -> s.strip().startsWith(UEBERSCHNEIDUNG)));
        String text = meldung(() -> new HeftRepository().update(heft(2, "II", 6, 7)));
        assertTrue(text.contains("liegt vollständig in Heft I"), text);
    }

    // ------------------------------------------------------------------ Konkurrenz

    /** Ein Schreibvorgang mit optional nachgebildeter Bandsperre ({@code sperre} null = keine Sperre). */
    private static final class Konkurrenz {
        final ReentrantLock sperre;
        final Zeile geplant;
        Runnable nachDemLesen = () -> {};

        Konkurrenz(ReentrantLock sperre, Zeile geplant) {
            this.sperre = sperre;
            this.geplant = geplant;
        }
    }

    private static String kette(Throwable t) {
        StringBuilder text = new StringBuilder();
        for (Throwable x = t; x != null; x = x.getCause()) text.append(" <- ").append(x);
        return text.toString();
    }

    private static Throwable fehler(Future<?> lauf) throws InterruptedException {
        try {
            lauf.get(10, TimeUnit.SECONDS);
            return null;
        } catch (java.util.concurrent.ExecutionException e) {
            return e.getCause();
        } catch (java.util.concurrent.TimeoutException e) {
            fail("Schreibvorgang hängt");
            return null;
        }
    }

    private static final Zeile FREMD = new Zeile(11, "B", 10, 15);

    /**
     * Fremde Datenbanksitzung (z. B. SSMS) legt Heft B (10–15) an, während Ordinata Heft A (7–12) speichert.
     * Mit Sperre hält die fremde Sitzung die Bandzeile zuerst; Ordinata wartet an {@code sichereBand} und liest
     * danach den neuen Stand. Ohne Sperre (Gegenprobe) schreibt die fremde Sitzung nach dem Lesen von Ordinata.
     */
    private Throwable anlegenGegenFremdeSitzung(boolean mitSperre) throws Exception {
        bestand(new Zeile(1, "I", 1, 6));
        starte();
        ReentrantLock sperre = mitSperre ? new ReentrantLock(true) : null;
        var a = new Konkurrenz(sperre, new Zeile(10, "A", 7, 12));
        if (!mitSperre) a.nachDemLesen = () -> tabelle.add(FREMD);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            if (mitSperre) sperre.lock();   // die fremde Sitzung sperrt die Bandzeile
            Future<?> ordinata = pool.submit(() -> {
                fakeDesThreads.set(fake(a));
                new HeftRepository().insert(heft(0, "A", 7, 12));
                return null;
            });
            if (mitSperre) {
                long ende = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!sperre.hasQueuedThreads()) {
                    assertTrue(System.nanoTime() < ende, "Ordinata wartet nicht an der Bandsperre");
                    Thread.sleep(2);
                }
                tabelle.add(FREMD);   // fremde Sitzung schreibt und gibt frei (Commit)
                sperre.unlock();
            }
            return fehler(ordinata);
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void fremdeSitzungUnterBandsperreFuehrtZurAblehnungStattZurUeberschneidung() throws Exception {
        Throwable ergebnis = anlegenGegenFremdeSitzung(true);
        assertTrue(ergebnis instanceof SchreibFehler, kette(ergebnis));
        assertTrue(ergebnis.getMessage().contains("Heft B (S. 10–15) in 3 Seiten"), ergebnis.getMessage());
        assertEquals(List.of(1, 11), tabelle.stream().map(Zeile::id).toList(), "keine Überschneidung entstanden");
    }

    @Test
    void gegenprobeOhneBandsperreEntstuendeEineUnzulaessigeUeberschneidung() throws Exception {
        Throwable ergebnis = anlegenGegenFremdeSitzung(false);
        assertEquals(null, ergebnis, () -> kette(ergebnis));
        assertEquals(List.of(1, 10, 11), tabelle.stream().map(Zeile::id).sorted().toList(),
                "die Nachbildung erkennt das Fehlen der Sperre");
    }

    @Test
    void zweiterSchreibvorgangDerselbenInstanzWirdAbgewiesenSolangeDerErsteOffenIst() throws Exception {
        bestand(new Zeile(1, "I", 1, 6));
        starte();
        var a = new Konkurrenz(null, new Zeile(10, "A", 7, 12));
        CountDownLatch gelesen = new CountDownLatch(1);
        CountDownLatch weiter = new CountDownLatch(1);
        a.nachDemLesen = () -> {
            gelesen.countDown();
            try {
                if (!weiter.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Test wartet zu lange");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        };
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> erster = pool.submit(() -> {
                fakeDesThreads.set(fake(a));
                new HeftRepository().insert(heft(0, "A", 7, 12));
                return null;
            });
            assertTrue(gelesen.await(5, TimeUnit.SECONDS));
            RuntimeException zweiter = assertThrows(RuntimeException.class,
                    () -> new HeftRepository().insert(heft(0, "B", 10, 15)));
            assertTrue(zweiter.getMessage().contains("gesperrt"), zweiter.getMessage());
            assertTrue(aenderungen("INSERT INTO dbo.Heft").isEmpty(), "der zweite Vorgang schreibt nicht");
            weiter.countDown();
            assertEquals(null, fehler(erster));
        } finally {
            weiter.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertEquals(List.of(1, 10), tabelle.stream().map(Zeile::id).toList());
    }
}
