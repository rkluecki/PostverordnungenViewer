package de.kluecki.db;

import de.kluecki.ordinata.security.Betriebsmodus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** ORD-SEC-02c.10: Modusanzeige je Betriebsmodus. */
class ModusHinweisTest {

    private static final String ZIEL = "TEMPTEST · QuellenDB_TMP_X @ RONALD-PC SQLEXPRESS";

    @Test
    void regelbetriebOhneHinweisUndOhneTechnikImTitel() {
        assertFalse(ModusHinweis.sichtbar(Betriebsmodus.REGELBETRIEB));
        assertEquals("Ordinata 1.0", ModusHinweis.fenstertitel(Betriebsmodus.REGELBETRIEB, "Ordinata 1.0", ZIEL));
    }

    @Test
    void andereModiMitHinweisUndZielImTitel() {
        for (Betriebsmodus m : new Betriebsmodus[]{Betriebsmodus.NUR_LESEN, Betriebsmodus.KORREKTUR, Betriebsmodus.TEMPTEST}) {
            assertTrue(ModusHinweis.sichtbar(m), m.name());
            assertTrue(ModusHinweis.fenstertitel(m, "Ordinata 1.0", ZIEL).endsWith(ZIEL), m.name());
        }
    }

    @Test
    void farbenJeModus() {
        assertTrue(ModusHinweis.stil(Betriebsmodus.NUR_LESEN).contains("#f2c200"));
        assertTrue(ModusHinweis.stil(Betriebsmodus.KORREKTUR).contains("#e07000"));
        assertTrue(ModusHinweis.stil(Betriebsmodus.TEMPTEST).contains("#c00000"));
    }

    @Test
    void temptestZeigtZielidentitaet() {
        assertEquals(ZIEL, ModusHinweis.text(Betriebsmodus.TEMPTEST, ZIEL));
        assertEquals(Betriebsmodus.NUR_LESEN.anzeige(), ModusHinweis.text(Betriebsmodus.NUR_LESEN, ZIEL));
    }
}
