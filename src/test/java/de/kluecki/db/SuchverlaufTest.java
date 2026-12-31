package de.kluecki.db;

import de.kluecki.db.Suchverlauf.Einstellungen;
import de.kluecki.recherche.Treffer;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** ORD-172 */
class SuchverlaufTest {
    static Suchverlauf.Eintrag eintrag(String eingabe) {
        return new Suchverlauf.Eintrag(LocalDateTime.of(2026, 12, 31, 9, 40, 5), "14 Treffer, abgebrochen",
                new Einstellungen(eingabe, false, Set.of(Treffer.Quelle.OCR, Treffer.Quelle.ABSCHNITTE),
                        Recherchearbeitsplatz.Suchbereich.GEBIET, "Baden\t=,\n%", "1865", "", true, false, true, 3, true,
                        "ab12", Map.of("lahr", 7, "a=b", -3)));
    }

    @Test
    void ablageformErhaeltAlleEinstellungen() {
        var liste = List.of(eintrag("„Lahr“ NAHE/5 \"100 % ſ\" \\* + & = \u00A0"), eintrag("(x|y)+\\s"));
        assertEquals(liste, Suchverlauf.ausText(Suchverlauf.alsText(liste)));
        assertEquals(List.of(), Suchverlauf.ausText(Suchverlauf.alsText(List.of())));
    }

    @Test
    void beschaedigteZeilenEntfallenOhneDieUebrigen() {
        String gut = Suchverlauf.alsText(List.of(eintrag("Lahr")));
        String text = String.join("\n", "Unsinn", gut.replace("GEBIET", "XY"), gut.replace("1865", "18"),
                gut.replace("2026-12-31", "x"), gut.replace("Lahr", "%zz"), gut);
        assertEquals(List.of(eintrag("Lahr")), Suchverlauf.ausText(text));
    }

    @Test
    void hoechstensFuenfzigNeuesteZuerstUndUeberlangeNicht() {
        var verlauf = new Suchverlauf();
        for (int i = 0; i < 60; i++) {
            verlauf.merke(eintrag("Wort" + i).einstellungen(), "1 Treffer");
        }
        assertEquals(50, verlauf.eintraege().size());
        assertEquals("Wort59", verlauf.eintraege().getFirst().einstellungen().eingabe());
        assertEquals("Wort10", verlauf.eintraege().getLast().einstellungen().eingabe());
        verlauf.merke(eintrag("Wort20").einstellungen(), "2 Treffer");
        assertEquals(50, verlauf.eintraege().size());
        assertEquals("2 Treffer", verlauf.eintraege().getFirst().ergebnis());
        verlauf.merke(eintrag("x".repeat(Suchverlauf.MAX_LAENGE + 1)).einstellungen(), "");
        assertEquals("Wort20", verlauf.eintraege().getFirst().einstellungen().eingabe());
    }
}
