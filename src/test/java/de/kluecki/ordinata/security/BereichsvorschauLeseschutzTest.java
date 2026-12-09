package de.kluecki.ordinata.security;

import de.kluecki.db.repository.SeitenMappingRepository;
import de.kluecki.db.repository.Seitenbereichsplan;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-DATA-01d.4a F3: Die Bereichsvorschau liest ueber die echte {@link SchreibgeschuetzteVerbindung} (unveraenderte
 * Erlaubnisliste). Bereichszeilen mit gesetzten und mit NULL-Grenzen muessen gelesen werden; NULL bleibt NULL.
 * Vor der Korrektur scheiterte die Vorschau an der nicht freigegebenen Methode ResultSet.getObject(int,Class).
 */
class BereichsvorschauLeseschutzTest {

    private static final int BAND = 7;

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

    private static Map<String, Object> zeile(Object... spaltenUndWerte) {
        Map<String, Object> z = new HashMap<>();
        for (int i = 0; i < spaltenUndWerte.length; i += 2) {
            z.put((String) spaltenUndWerte[i], spaltenUndWerte[i + 1]);
        }
        return z;
    }

    private Seitenbereichsplan vorschau(List<Map<String, Object>> bereiche, List<String> ordner) throws Exception {
        FakeJdbc lesen = FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
        lesen.mehrzeilig.put(LeseAbfrage.SEITENMAPPING_NACH_BAND.sql(), List.of(
                zeile("MappingID", 11, "BildIndex", 1, "Dateiname", "a.jpg"),
                zeile("MappingID", 12, "BildIndex", 2, "Dateiname", "b.jpg"),
                zeile("MappingID", 13, "BildIndex", 3, "Dateiname", "c.jpg")));
        lesen.mehrzeilig.put(LeseAbfrage.FACHLICHE_SEITENBEREICHE.sql(), bereiche);
        Path cfg = new TestKonfiguration(tmp).schreibeDatei();
        SicherheitsStart.starte(cfg, ziel -> new Zugangsdaten(TestKonfiguration.LOGIN, "geheim".toCharArray()),
                (url, p) -> lesen.verbindung(), SchreibRestkorrekturTest.HEUTE);
        return new SeitenMappingRepository().vorschau(BAND, ordner, List.of(), true, true);
    }

    @Test
    void vorschauLiestBereicheMitUndOhneGrenzenUeberDenLeseschutz() throws Exception {
        List<String> neu = List.of("x.jpg", "a.jpg", "b.jpg", "c.jpg");
        Seitenbereichsplan plan = vorschau(List.of(
                zeile("Typ", "Heft", "ID", 1, "SeiteVon", 1, "SeiteBis", 3, "MappingIDVon", 11, "MappingIDBis", 13),
                zeile("Typ", "HeftEintrag", "ID", 2, "SeiteVon", 2, "SeiteBis", null, "MappingIDVon", 12, "MappingIDBis", null),
                zeile("Typ", "Inhaltseinheit", "ID", 3, "SeiteVon", null, "SeiteBis", null, "MappingIDVon", null,
                        "MappingIDBis", null)), neu);
        assertFalse(plan.aenderungen().isEmpty(), "Bereiche mit Grenzen sind von der Einfuegung betroffen");
        assertTrue(plan.aenderungen().stream().noneMatch(a -> a.contains("Inhaltseinheit 3")),
                "Bereich ohne Grenzen (NULL) bleibt unberuehrt: " + plan.aenderungen());
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        // Gegenprobe: 0 statt NULL ist ein Wert (keine stille NULL-Umdeutung) und wird als inkonsistente Grenze abgewiesen
        IllegalStateException f = assertThrows(IllegalStateException.class, () -> vorschau(List.of(
                zeile("Typ", "HeftEintrag", "ID", 2, "SeiteVon", 2, "SeiteBis", 0, "MappingIDVon", 12, "MappingIDBis", 0)), neu));
        assertTrue(String.valueOf(f.getCause().getMessage()).contains("HeftEintrag 2"), String.valueOf(f.getCause()));
    }

    @Test
    void erlaubnislisteUnveraendert() {
        assertFalse(SchreibgeschuetzteVerbindung.ERGEBNIS_FREIGEGEBEN.contains("getObject(int,Class)"));
        assertEquals(26, SchreibgeschuetzteVerbindung.ERGEBNIS_FREIGEGEBEN.size());
    }
}
