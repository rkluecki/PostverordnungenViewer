package de.kluecki.ordinata.security;

import de.kluecki.db.repository.HilfeRepository;
import de.kluecki.db.repository.HilfeRepository.Loeschsperre;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ORD-R10.4.5c: Löschsperre im Hilfe-Editor vor dem DELETE (archivierte Schritte, geschützte Hinweise),
 * keine Kaskade, reguläres Löschen unverändert. Attrappen ohne Datenbank.
 */
class HilfeLoeschsperreTest {
    private static final String SCHRITTE = "SELECT COUNT(*) FROM dbo.HilfeSchritt WITH (UPDLOCK, HOLDLOCK) WHERE HilfeThemaID = ?";
    private static final String HINWEISE = "SELECT COUNT(*) FROM dbo.HilfeHinweis WITH (UPDLOCK, HOLDLOCK) WHERE HilfeSchrittID = ?";
    private static final String INAKTIV = " AND IstAktiv = 0";

    @TempDir
    Path tmp;

    @BeforeEach
    void zentraleSperreImTempDir() {
        Schreibjournal.zentraleWurzel = tmp.resolve("pd").resolve("Ordinata").resolve("Schreibsperre");
    }

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    @Test
    void gemischterBestandHatArchivvorrangUndJournalabschluss() throws Exception {
        var f = fake(SCHRITTE, 1, 3);
        for (int id : List.of(1, 2, 3, 4, 5, 6, 9)) {
            var fehler = assertThrows(RuntimeException.class, () -> new HilfeRepository().deleteThemaById(id));
            assertEquals(Loeschsperre.THEMA_ARCHIVIERT, Loeschsperre.in(fehler).orElseThrow().getMessage());
        }
        pruefeOhneAenderung(f);
        var journal = java.nio.file.Files.readAllLines(SicherheitsKontext.aktuell().schreibjournal().aktuelleDatei());
        assertEquals(7, journal.stream().filter(z -> z.contains("| ROLLBACK |") && z.contains("Loeschsperre")).count());
    }

    @Test
    void nurAktiveSchritteBleibenGeschuetzt() throws Exception {
        var f = fake(SCHRITTE, 0, 3);
        var fehler = assertThrows(RuntimeException.class, () -> new HilfeRepository().deleteThemaById(1));
        assertEquals(Loeschsperre.THEMA_SCHRITTE, Loeschsperre.in(fehler).orElseThrow().getMessage());
        pruefeOhneAenderung(f);
    }

    @Test
    void themaMitArchiviertenSchrittenWirdVorDemDeleteAbgewiesen() throws Exception {
        var f = fake(SCHRITTE, 2, 2);
        var fehler = assertThrows(RuntimeException.class, () -> new HilfeRepository().deleteThemaById(9));
        assertEquals(Loeschsperre.THEMA_ARCHIVIERT, Loeschsperre.in(fehler).orElseThrow().getMessage());
        pruefeOhneAenderung(f);
    }

    @Test
    void schrittMitGeschuetztenHinweisenWirdVorDemDeleteAbgewiesen() throws Exception {
        var f = fake(HINWEISE, 1, 1);
        var fehler = assertThrows(RuntimeException.class, () -> new HilfeRepository().deleteSchrittById(50));
        assertEquals(Loeschsperre.SCHRITT_GESCHUETZT, Loeschsperre.in(fehler).orElseThrow().getMessage());
        pruefeOhneAenderung(f);
    }

    @Test
    void schrittMitAktivenHinweisenErhaeltEigeneMeldung() throws Exception {
        var f = fake(HINWEISE, 0, 1);
        var fehler = assertThrows(RuntimeException.class, () -> new HilfeRepository().deleteSchrittById(50));
        assertEquals(Loeschsperre.SCHRITT_HINWEISE, Loeschsperre.in(fehler).orElseThrow().getMessage());
        pruefeOhneAenderung(f);
    }

    @Test
    void regulaerLoeschbareObjekteWerdenGeloescht() throws Exception {
        var f = fake(SCHRITTE, 0, 0);
        f.zeilen.put(HINWEISE, List.of(Map.of("n", 0)));
        new HilfeRepository().deleteThemaById(9);
        new HilfeRepository().deleteSchrittById(50);
        assertEquals(2, f.ausfuehrungen.stream().filter(a -> a.startsWith("DELETE")).count(), f.ausfuehrungen.toString());
        assertEquals(2, f.ereignisse.stream().filter("commit"::equals).count());
    }

    private static void pruefeOhneAenderung(SchreibFake f) {
        assertTrue(f.ausfuehrungen.stream().noneMatch(a -> a.startsWith("DELETE")), f.ausfuehrungen.toString());
        assertEquals(0, f.ereignisse.stream().filter("commit"::equals).count());
        assertTrue(f.ereignisse.contains("rollback"), f.ereignisse.toString());
    }

    private SchreibFake fake(String zaehlung, int inaktiv, int gesamt) throws Exception {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.zeilen.put(zaehlung + INAKTIV, List.of(Map.of("n", inaktiv)));   // spezifische Regel zuerst
        f.zeilen.put(zaehlung, List.of(Map.of("n", gesamt)));
        Path dateiCfg = new TestKonfiguration(tmp).setze("ordinata.modus", "KORREKTUR")
                .setze("db.login.schreiben", SchreibbetriebTest.SCHREIBER)
                .setze("zugangsdaten.ziel.schreiben", SchreibbetriebTest.ZIEL_SCHREIBEN)
                .setze("freigabe.einstiege", "HILFE_LOESCHEN")
                .setze("freigabe.bis", "2026-12-31").schreibeDatei();
        FakeJdbc lesen = FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
        ZugangsdatenQuelle quelle = ziel -> ziel.equals(SchreibbetriebTest.ZIEL_SCHREIBEN)
                ? new Zugangsdaten(SchreibbetriebTest.SCHREIBER, "geheim-Schreiben".toCharArray())
                : new Zugangsdaten(TestKonfiguration.LOGIN, "geheim-Lesen".toCharArray());
        SicherheitsStart.starte(dateiCfg, quelle, (url, p) -> url.contains("-Schreiben")
                ? f.verbindung() : lesen.verbindung(), SchreibRestkorrekturTest.HEUTE);
        return f;
    }
}
