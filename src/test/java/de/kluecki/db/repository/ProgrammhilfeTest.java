package de.kluecki.db.repository;

import de.kluecki.db.UI.Hilfeziel;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** ORD-180 */
class ProgrammhilfeTest {
    @Test
    void abschnittshilfeOhneDatenbankUndEindeutigZugeordnet() {
        // Der Abruf darf keine Verbindung öffnen: im Test ist keine eingerichtet
        var inhalt = new HilfeRepository().ladeKurzhilfeThema(Programmhilfe.ABSCHNITTE, () -> { });
        assertEquals(8, inhalt.size());
        for (int i = 0; i < inhalt.size(); i++) {
            assertEquals(i + 1, inhalt.get(i).schritt().getReihenfolge());
            assertFalse(inhalt.get(i).schritt().getText().isBlank());
            for (var h : inhalt.get(i).hinweise()) {
                assertTrue(Set.of("INFO", "WICHTIG", "TIPP").contains(h.getTyp()), h.getTyp());
            }
        }
        assertEquals(6, inhalt.stream().mapToInt(x -> x.hinweise().size()).sum());
        assertEquals(Programmhilfe.ABSCHNITTE, Programmhilfe.themen().getLast().getHilfeThemaID());
        assertEquals(Hilfeziel.H11_6, Hilfeziel.zuThema(Programmhilfe.ABSCHNITTE).orElseThrow());
        assertEquals(Hilfeziel.Gruppe.ERFASSUNG, Hilfeziel.H11_6.gruppe());
        assertEquals(2, Arrays.stream(Hilfeziel.values()).filter(z -> z.themaId() < 0).count());
    }

    /** ORD-189 */
    @Test
    void quellenstrukturhilfeOhneDatenbankUndEindeutigZugeordnet() {
        var inhalt = new HilfeRepository().ladeKurzhilfeThema(Programmhilfe.QUELLENSTRUKTUR, () -> { });
        assertEquals(7, inhalt.size());
        assertEquals(7, inhalt.stream().mapToInt(x -> x.hinweise().size()).sum());
        assertTrue(inhalt.stream().allMatch(x -> x.schritt().getHilfeThemaID() == Programmhilfe.QUELLENSTRUKTUR));
        assertTrue(inhalt.getFirst().schritt().getText().startsWith("Wählen Sie Gebiet und Band"));
        assertEquals(Hilfeziel.H03_1, Hilfeziel.zuThema(Programmhilfe.QUELLENSTRUKTUR).orElseThrow());
        assertEquals("H03.1", Hilfeziel.H03_1.kennung());
        assertEquals(Hilfeziel.Gruppe.GRUNDLAGEN, Hilfeziel.H03_1.gruppe());
        assertEquals(Programmhilfe.QUELLENSTRUKTUR, Programmhilfe.themen().getFirst().getHilfeThemaID());
    }
}
