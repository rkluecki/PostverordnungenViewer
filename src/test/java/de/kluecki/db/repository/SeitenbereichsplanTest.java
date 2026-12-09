package de.kluecki.db.repository;

import de.kluecki.ordinata.security.Schreibvorgang;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SeitenbereichsplanTest {
    private static final List<Seitenbereichsplan.Seite> SEITEN = List.of(
            new Seitenbereichsplan.Seite(11, 1, "a.jpg"), new Seitenbereichsplan.Seite(12, 2, "b.jpg"),
            new Seitenbereichsplan.Seite(13, 3, "c.jpg"));
    private static final List<Seitenbereichsplan.Bereich> BEREICHE = List.of(
            new Seitenbereichsplan.Bereich("Heft", 7, 1, 2, 11, 12));

    @Test
    void einfuegungAendertBereichUndPlanBindetDateiliste() throws Exception {
        var plan = Seitenbereichsplan.erstelle(4, SEITEN, BEREICHE, List.of("a.jpg", "neu.jpg", "b.jpg", "c.jpg"),
                List.of(), true, true);
        assertEquals(1, plan.aenderungen().size());
        assertTrue(plan.aenderungen().getFirst().contains("N neu.jpg"));
        var anders = Seitenbereichsplan.erstelle(4, SEITEN, BEREICHE, List.of("a.jpg", "b.jpg", "c.jpg", "neu.jpg"),
                List.of(), true, true);
        assertTrue(anders.aenderungen().isEmpty());
        assertNotEquals(plan.hash(), anders.hash());
    }

    /** ORD-DATA-01d.4c (P2): lesbare Bereichsangabe mit Gedankenstrich und Pfeil, keine Ersatzzeichen. */
    @Test
    void bereichsaenderungIstLesbarDargestellt() throws Exception {
        var plan = Seitenbereichsplan.erstelle(4, SEITEN, BEREICHE, List.of("a.jpg", "neu.jpg", "b.jpg", "c.jpg"),
                List.of(), true, true);
        String text = plan.aenderungen().getFirst();
        assertEquals("Heft 7: Seiten 1–2 → 1–3\nBisher: M11 a.jpg, M12 b.jpg\nDanach: M11 a.jpg, N neu.jpg, M12 b.jpg",
                text);
        assertFalse(text.contains("?"), text);
    }

    /** ORD-DATA-01d.4c (P2): neue Dialog- und Bereichstexte ohne verlorene Umlaute (Ersatz-"?"). */
    @Test
    void neueTexteOhneVerloreneUmlaute() throws Exception {
        for (String datei : List.of("src/main/java/de/kluecki/db/PostverordnungenApp.java",
                "src/main/java/de/kluecki/db/repository/Seitenbereichsplan.java")) {
            String s = java.nio.file.Files.readString(java.nio.file.Path.of(datei), java.nio.charset.StandardCharsets.UTF_8);
            for (String kaputt : List.of("ge?ndert", "?ffnen", "Eintr?ge", "l?schen", "durchf?hren", "?ndern sich", "\"?\"", "\" ? \"")) {
                assertFalse(s.contains(kaputt), datei + ": " + kaputt);
            }
        }
    }

    @Test
    void vertauschteOderGeloeschteGrenzenWerdenVerweigert() {
        assertThrows(Schreibvorgang.FachlicheAblehnung.class,
                () -> Seitenbereichsplan.erstelle(4, SEITEN, BEREICHE, List.of("b.jpg", "a.jpg", "c.jpg"),
                        List.of(), true, false));
        assertThrows(Schreibvorgang.FachlicheAblehnung.class,
                () -> Seitenbereichsplan.erstelle(4, SEITEN, BEREICHE, List.of("a.jpg", "c.jpg"),
                        List.of("b.jpg"), true, false));
    }
}
