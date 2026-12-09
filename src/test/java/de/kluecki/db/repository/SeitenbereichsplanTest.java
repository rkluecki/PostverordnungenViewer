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

    /** ORD-DATA-01d.4c F5: Neuaufbau ohne Einfuegen nur bei vollstaendigem Mapping. */
    @Test
    void neuaufbauOhneEinfuegenMitUngemapptenDateienWirdAbgewiesen() throws Exception {
        var ex = assertThrows(Schreibvorgang.FachlicheAblehnung.class,
                () -> Seitenbereichsplan.erstelle(4, SEITEN, BEREICHE, List.of("neu.jpg", "a.jpg", "b.jpg", "c.jpg"),
                        List.of(), true, false));
        assertTrue(ex.getMessage().contains("1 Bilddatei ohne Seitenmapping (neu.jpg)"), ex.getMessage());
        assertTrue(ex.getMessage().contains("zuerst das Seitenmapping ergaenzen"), ex.getMessage());
        // mit Bereinigungsliste (Mapping bereinigen mit Neuaufbau) ebenso
        assertThrows(Schreibvorgang.FachlicheAblehnung.class,
                () -> Seitenbereichsplan.erstelle(4, SEITEN, BEREICHE, List.of("neu.jpg", "a.jpg", "b.jpg"),
                        List.of("c.jpg"), true, false));
        // zulaessig: vollstaendiges Mapping, Ergaenzung mit Einfuegen, Verwaiste loeschen ohne Neuaufbau
        assertTrue(Seitenbereichsplan.erstelle(4, SEITEN, BEREICHE, List.of("a.jpg", "b.jpg", "c.jpg"),
                List.of(), true, false).aenderungen().isEmpty());
        assertEquals(1, Seitenbereichsplan.erstelle(4, SEITEN, BEREICHE, List.of("neu.jpg", "a.jpg", "b.jpg", "c.jpg"),
                List.of(), true, true).aenderungen().size());
        assertNotNull(Seitenbereichsplan.erstelle(4, SEITEN, List.of(), List.of("neu.jpg", "a.jpg", "b.jpg"),
                List.of("c.jpg"), false, false));
    }

    /** ORD-DATA-01d.4c.1 F5: ungueltige Listenplaetze werden in jedem Modus abgewiesen, nie uebersprungen. */
    @Test
    void ungueltigeListeneintraegeWerdenInJedemModusAbgewiesen() {
        List<List<String>> ungueltig = List.of(java.util.Arrays.asList("a.jpg", "", "b.jpg"),
                java.util.Arrays.asList("a.jpg", null, "b.jpg", "c.jpg"), java.util.Arrays.asList("a.jpg", " \t", "b.jpg", "c.jpg"),
                List.of("a.jpg", "b.jpg", "c.jpg", " A.JPG"));
        for (List<String> ordner : ungueltig) {
            for (boolean[] m : new boolean[][]{{true, false}, {true, true}, {false, false}}) {
                var ex = assertThrows(Schreibvorgang.FachlicheAblehnung.class,
                        () -> Seitenbereichsplan.erstelle(4, SEITEN, BEREICHE, ordner, List.of(), m[0], m[1]), ordner.toString());
                assertTrue(ex.getMessage().contains("leeren Eintrag") || ex.getMessage().contains("mehrfach"), ex.getMessage());
            }
        }
        var ex = assertThrows(Schreibvorgang.FachlicheAblehnung.class,
                () -> Seitenbereichsplan.pruefeDateiliste(java.util.Arrays.asList("a.jpg", "", "b.jpg")));
        assertTrue(ex.getMessage().contains("Position 2"), ex.getMessage());
    }

    /** ORD-DATA-01d.4c.1 F5: Mischfall verwaist + ungemappt nennt die richtige Arbeitsreihenfolge. */
    @Test
    void mischfallNenntArbeitsreihenfolge() {
        var ex = assertThrows(Schreibvorgang.FachlicheAblehnung.class,
                () -> Seitenbereichsplan.erstelle(4, SEITEN, List.of(), List.of("neu.jpg", "a.jpg", "b.jpg"),
                        List.of("c.jpg"), true, false));
        assertTrue(ex.getMessage().contains("1. zuerst die verwaisten Eintraege") && ex.getMessage().contains("2. danach"),
                ex.getMessage());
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
