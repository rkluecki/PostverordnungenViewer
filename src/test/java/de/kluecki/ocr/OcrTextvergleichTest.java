package de.kluecki.ocr;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.stream.Collectors;

import static de.kluecki.ocr.OcrTextvergleich.Art.*;
import static org.junit.jupiter.api.Assertions.*;

class OcrTextvergleichTest {
    @Test void wortwechselMitUmlautenLeerraumUndZeichen() {
        var ergebnis = OcrTextvergleich.vergleiche("Ämter, alt!\r\n§ 3", "Ämter, neu!\r\n§ 3", () -> {});
        assertTrue(ergebnis.contains(new OcrTextvergleich.Abschnitt(ENTFERNT, "alt")));
        assertTrue(ergebnis.contains(new OcrTextvergleich.Abschnitt(ERGAENZT, "neu")));
        rekonstruktion("Ämter, alt!\r\n§ 3", "Ämter, neu!\r\n§ 3");
        rekonstruktion("Inhalt", "");
        rekonstruktion("", "Inhalt");
    }

    @Test void rekonstruiertLangeUndVieleUnterschiedlicheFassungen() {
        String lang = "Historischer Text mit Umläuten.\n".repeat(950);
        rekonstruktion(lang + " vorher " + lang, lang + " nachher " + lang);
        rekonstruktion("alt ".repeat(1200), "neu ".repeat(1200));
        var zufall = new Random(14);
        for (int i = 0; i < 250; i++) {
            var a = zufall.ints(i % 30, 0, 5).mapToObj(n -> "a" + n).collect(Collectors.joining(" "));
            var b = zufall.ints(i % 35, 0, 5).mapToObj(n -> "a" + n).collect(Collectors.joining(" "));
            rekonstruktion(a, b);
        }
    }

    private static void rekonstruktion(String a, String b) {
        var teile = OcrTextvergleich.vergleiche(a, b, () -> {});
        assertEquals(a, teile.stream().filter(t -> t.art() != ERGAENZT).map(OcrTextvergleich.Abschnitt::text)
                .collect(Collectors.joining()));
        assertEquals(b, teile.stream().filter(t -> t.art() != ENTFERNT).map(OcrTextvergleich.Abschnitt::text)
                .collect(Collectors.joining()));
    }
}
