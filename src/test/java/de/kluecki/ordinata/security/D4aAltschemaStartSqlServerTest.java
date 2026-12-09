package de.kluecki.ordinata.security;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-DATA-01d.4a (B2): Start gegen das reale, noch nicht migrierte Schema der Testdatenbank QuellenDB_TMP_D4A.
 * Erwartet: Ziel bestaetigt, kein stabiles Seitenschema, Lesebetrieb, Schreibsperre fuer alle Einstiege.
 * Nur mit {@code -Ptemptest -Dordinata.testkonfiguration=<ordinata-tmp-d4a.properties> -Dordinata.d4a.erwartung=ALTSCHEMA}.
 */
@Tag("tempTest")
class D4aAltschemaStartSqlServerTest {

    static final String TESTDATENBANK = "QuellenDB_TMP_D4A";
    private static SicherheitsKontext kontext;
    private static SicherheitsKonfiguration konfiguration;

    @BeforeAll
    static void starte() {
        String pfad = System.getProperty("ordinata.testkonfiguration");
        Assumptions.assumeTrue(pfad != null && !pfad.isBlank(), "Keine Testkonfiguration");
        Assumptions.assumeTrue("ALTSCHEMA".equals(System.getProperty("ordinata.d4a.erwartung")), "Nur in der Altschema-Phase");
        konfiguration = KonfigurationLader.lade(Path.of(pfad));
        assertEquals(TESTDATENBANK, konfiguration.datenbankName(), "nur gegen genau " + TESTDATENBANK);
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        kontext = SicherheitsStart.starte(Path.of(pfad), new WindowsAnmeldeinformationen(), VerbindungsFabrik.TREIBER,
                Clock.systemDefaultZone());
    }

    @AfterAll
    static void beende() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    @Test
    void zielUndGuidBestaetigt() {
        assertEquals(TESTDATENBANK, kontext.identitaet().datenbank());
        assertTrue(konfiguration.datenbankGuid().equalsIgnoreCase(kontext.identitaet().datenbankGuid()));
    }

    @Test
    void altschemaFuehrtZuLesebetriebUndSchreibsperre() {
        assertEquals(Betriebsmodus.REGELBETRIEB, konfiguration.modus(), "konfiguriert ist Schreibbetrieb");
        assertFalse(kontext.hatStabilesSeitenschema(), "Altschema erkannt");
        assertEquals(Betriebsmodus.NUR_LESEN, kontext.modus(), "effektiv nur lesend");
        for (Schreibeinstieg e : Schreibeinstieg.values()) {
            SicherheitsAusnahme a = assertThrows(SicherheitsAusnahme.class, () -> kontext.schreibSperre().pruefe(e),
                    "gesperrt: " + e);
            assertEquals(SicherheitsAusnahme.Art.SCHREIBSPERRE, a.art());
        }
    }
}
