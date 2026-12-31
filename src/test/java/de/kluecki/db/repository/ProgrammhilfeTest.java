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
        assertEquals(Programmhilfe.ABSCHNITTE, Programmhilfe.thema().getHilfeThemaID());
        assertEquals(Hilfeziel.H11_6, Hilfeziel.zuThema(Programmhilfe.ABSCHNITTE).orElseThrow());
        assertEquals(Hilfeziel.Gruppe.ERFASSUNG, Hilfeziel.H11_6.gruppe());
        assertEquals(1, Arrays.stream(Hilfeziel.values()).filter(z -> z.themaId() < 0).count());
    }
}
