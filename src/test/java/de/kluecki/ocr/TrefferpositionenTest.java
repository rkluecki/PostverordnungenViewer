package de.kluecki.ocr;

import de.kluecki.ocr.Trefferpositionen.Fundstelle;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-R05.2: gemeinsame Fundstellenermittlung (bis R04c private Methoden des Hauptfensters), je Suchart. */
class TrefferpositionenTest {

    private static List<Integer> starts(String text, String begriff, String art) {
        return Trefferpositionen.ermittle(text, begriff, art).stream().map(Fundstelle::start).toList();
    }

    @Test
    void enthaeltFindetAlleVorkommenOhneGrossKleinschreibung() {
        assertEquals(List.of(0, 13, 22), starts("Postamt, das Postamt; POSTAMT", "postamt", "enthält"));
        assertEquals(List.of(0, 13, 22), starts("Postamt, das Postamt; POSTAMT", "postamt", null), "Standard ist enthält");
        assertEquals(7, Trefferpositionen.ermittle("Postamt", "Postamt", "enthält").getFirst().laenge());
    }

    @Test
    void exaktBeginntUndEndetBeachtenWortgrenzen() {
        String text = "Post Postamt Hauptpost post";
        assertEquals(List.of(0, 23), starts(text, "post", "exakt"));
        assertEquals(List.of(0, 5, 23), starts(text, "post", "beginnt mit"));
        assertEquals(List.of(0, 18, 23), starts(text, "post", "endet mit"));
    }

    @Test
    void alleWoerterLiefertFundstellenSortiertUndJeWort() {
        var stellen = Trefferpositionen.ermittle("Amtsblatt der Post; Post im Amtsblatt", "post amtsblatt",
                "enthält alle Wörter");
        assertEquals(List.of(0, 14, 20, 28), stellen.stream().map(Fundstelle::start).toList());
        assertEquals(List.of(9, 4, 4, 9), stellen.stream().map(Fundstelle::laenge).toList());
    }

    @Test
    void wildcardMitProzentUndUnterstrich() {
        var stellen = Trefferpositionen.ermittle("Porto, Porti und Post", "Port_", "Wildcard");
        assertEquals(List.of(0, 7), stellen.stream().map(Fundstelle::start).toList());
        assertEquals(List.of(0, 7, 17), starts("Porto, Porti und Post", "Po%", "Wildcard"));
    }

    @Test
    void leereEingabenLiefernKeineFundstellen() {
        assertTrue(Trefferpositionen.ermittle(null, "x", "enthält").isEmpty());
        assertTrue(Trefferpositionen.ermittle("text", " ", "enthält").isEmpty());
    }
}
