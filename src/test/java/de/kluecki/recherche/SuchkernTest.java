package de.kluecki.recherche;

import de.kluecki.recherche.Suchanfrage.Optionen;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-SUCHE.02: Suchlogik, Klassen, Fundstellen und Fassungsregeln (P1, P4, P5, P10). */
class SuchkernTest {

    @TestFactory
    List<DynamicTest> testfalldatei() throws IOException {
        List<DynamicTest> tests = new ArrayList<>();
        String datei = new String(SuchkernTest.class.getResourceAsStream("/recherche/testfaelle.txt").readAllBytes(),
                StandardCharsets.UTF_8);
        int nummer = 0;
        for (String zeile : datei.split("\\R")) {
            nummer++;
            if (zeile.isBlank() || zeile.startsWith("#")) {
                continue;
            }
            String[] f = zeile.split("\\|", -1);
            assertEquals(6, f.length, "Zeile " + nummer);
            for (int i = 0; i < f.length; i++) {
                f[i] = f[i].strip().replace('⏎', '\n');
            }
            tests.add(DynamicTest.dynamicTest(nummer + ": " + zeile, () -> {
                var kern = new Suchkern(Suchanfrage.lies(f[0],
                        new Optionen(f[1].contains("G"), !f[1].contains("O"),
                                f[1].matches(".*[123]") ? f[1].charAt(f[1].length() - 1) - '0' : 0, null)));
                var t = kern.werteSeiteAus(f[2], f[3]);
                if (f[4].equals("-")) {
                    assertNull(t);
                    return;
                }
                String ist = t == null ? "-" : t.auswertung().suchgrund()
                        + (t.fassung() == Suchkern.Fassung.KORRIGIERT ? " [K]" : "") + (t.beide() ? " [B]" : "")
                        + (t.auswertung().ausschluss() == Klasse.NAEHERUNG ? " [~]"
                        : t.auswertung().ausschlussVermutet() ? " [?]" : "");
                assertEquals(f[4], ist);
                String text = t.fassung() == Suchkern.Fassung.KORRIGIERT ? f[3] : f[2];
                assertEquals(f[5], t.auswertung().stellen().stream().map(s -> text.substring(s.start(), s.ende()))
                        .collect(Collectors.joining(" ; ")));
            }));
        }
        assertTrue(tests.size() > 130);
        return tests;
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "Lahr ODER Biberach Porto | „Lahr“ ODER („Biberach“ UND „Porto“)",
            "Lahr NICHT Offenburg | „Lahr“ UND NICHT „Offenburg“",
            "NICHT (A ODER B) C | NICHT („A“ ODER „B“) UND „C“",
            "Lahr NAHE Porto Post | („Lahr“ NAHE/5 „Porto“) UND „Post“",
            "NICHT A NAHE/2 B C | NICHT („A“ NAHE/2 „B“) UND „C“"})
    void verstandeneAnfrageZeigtVorrang(String eingabe, String erwartet) {
        assertEquals(erwartet, Suchanfrage.lies(eingabe, Optionen.STANDARD).verstanden());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "~~ | Bitte einen Suchbegriff", "(Lahr | schließende Klammer fehlt", "Lahr) | fehlt die öffnende",
            "() | Klammer ist leer", "\"Lahr | Anführungszeichen fehlt", "\" \" | kein Suchtext",
            "Lahr ODER | Nach ODER fehlt", "ODER Lahr | Vor ODER fehlt", "Lahr UND ODER Porto | Nach UND fehlt",
            "Lahr NAHE | Nach NAHE fehlt", "NAHE/3 Lahr | Vor NAHE fehlt", "Lahr NAHE/x Porto | Zahl der Wörter",
            "Lahr NAHE/101 Porto | Zahl der Wörter", "A NAHE B NAHE C | genau zwei", "(A B) NAHE C | nicht UND",
            "NICHT Lahr | vorkommen muss", "Lahr ODER NICHT Kehl | vorkommen muss",
            "Lahr NICHT (Kehl NICHT Porto) | doppelte Verneinung", "Lahr NICHT NICHT Kehl | Nach NICHT fehlt",
            "* | kein festes Zeichen", "\"* ?\" | kein festes Zeichen", "a*b*c*d*e*f | zu viele"})
    void ungueltigeAnfragenWerdenErklaert(String eingabe, String teil) {
        String meldung = assertThrows(UngueltigeSuchanfrage.class,
                () -> Suchanfrage.lies(eingabe, Optionen.STANDARD)).getMessage();
        assertTrue(meldung.contains(teil), meldung);
    }

    @Test
    void hoechstensFuenfzigWoerterOhneKuerzung() {
        Suchanfrage.lies("a ".repeat(50), Optionen.STANDARD);
        String m = assertThrows(UngueltigeSuchanfrage.class,
                () -> Suchanfrage.lies("a ".repeat(48) + "\"a b c\"", Optionen.STANDARD)).getMessage();
        assertTrue(m.contains("50") && m.contains("nichts weggelassen"), m);
    }

    @Test
    void feldnamenUndFeldgrenzenErzeugenKeineTreffer() {
        var text = new Suchtext().feld("Titel", "Verordnung Lahr").feld("Nummer", "Porto 5")
                .forschungsnotiz("Vermutung Kehl");
        assertNull(kern("Titel").werteAus(text), "Feldname ist kein Inhalt");
        assertNull(kern("\"Lahr Porto\"").werteAus(text), "Wortfolge nicht über Feldgrenzen");
        assertNull(kern("Lahr NAHE/100 Porto").werteAus(text), "Abstand nicht über Feldgrenzen");
        var treffer = kern("Lahr Porto").werteAus(text);
        assertEquals(List.of("Lahr", "Porto"), treffer.stellen().stream()
                .map(s -> text.text().substring(s.start(), s.ende())).toList());
        assertFalse(text.nurInNotiz(treffer.stellen()));
        assertTrue(text.nurInNotiz(kern("Kehl").werteAus(text).stellen()));
    }

    @Test
    void zeilenendenWerdenEinheitlichGezaehltUndAusschnittBleibtLesbar() {
        String original = "a\r\nb\rPrinz-\r\nbach";
        var t = kern("Prinzbach").werteSeiteAus(original, null).auswertung();
        String anzeige = Suchtext.einheitlicheZeilenenden(original);
        assertEquals("Prinz-\nbach", anzeige.substring(t.stellen().getFirst().start(), t.stellen().getFirst().ende()));
        assertEquals("a b Prinz- bach", Suchkern.ausschnitt(anzeige, t));
    }

    @Test
    void ueberlappendePhraseLiefertNurDasPassendePaar() {
        var a = kern("\"Post Post\" NAHE/0 Porto").werteSeiteAus("Post Post Post Porto", null);
        assertEquals(List.of(5, 15), a.auswertung().stellen().stream().map(Fundstelle::start).toList());
    }

    @Test
    void korrekturHatAnzeigevorrangUndOriginalBehaeltSeineKlasse() {
        var kern = kern("Prinzbach");
        var s = new Bestand.Seite(new Bestand.Seitenort(1, 1, "1.jpg", null), "Prinzbach", "Prinz\r\nbach");
        var t = Treffer.aus(new Bestand.Band(1, "Baden", 1850, null, null, null), s, kern);
        assertEquals(Treffer.Herkunft.OCR_KORRIGIERT, t.herkunft());
        assertEquals(Klasse.WOERTLICH, t.klasse());
        assertTrue(t.suchgrund().contains("Korrigiert: Trennung vermutet"));
        assertTrue(t.suchgrund().contains("Original: wörtlich"));
        assertTrue(t.ausschnitt().contains("Original: Prinzbach"));
        assertEquals(Klasse.VERMUTET, t.ocrFundstellen(kern, s.original(), s.korrigiert()).getFirst().klasse());
        var umgekehrt = kern.werteSeiteAus(s.korrigiert(), s.original());
        assertEquals(Klasse.VERMUTET, umgekehrt.original().klasse());
        assertEquals(Klasse.WOERTLICH, umgekehrt.auswertung().klasse());
        assertNull(kern.werteSeiteAus("Prinz\r\n \r\nbach", null));
    }

    @Test
    void identischeFundstellenBewertenBeideOderReihenfolgenGleich() {
        pruefeOder("Poſt", "Post", "Poſt", "wörtlich");
        pruefeOder("Prinz\nbach", "Prinzbach", "\"Prinz bach\"", "normalisiert: Zeilenumbruch");
        pruefeOder("Prinz-\nbach", "Prinzbach", "Prinz-bach",
                "normalisiert: am Zeilenende getrennt, Zeilenumbruch");
    }

    private static void pruefeOder(String text, String links, String rechts, String erwartet) {
        var band = new Bestand.Band(1, "Baden", 1850, null, null, null);
        var seite = new Bestand.Seite(new Bestand.Seitenort(1, 1, "1.jpg", null), text, null);
        for (String anfrage : List.of(links + " ODER " + rechts, rechts + " ODER " + links)) {
            var kern = kern(anfrage);
            var treffer = Treffer.aus(band, seite, kern);
            assertEquals(erwartet, treffer.suchgrund(), anfrage);
            var stellen = treffer.ocrFundstellen(kern, text, null);
            assertEquals(1, stellen.size(), anfrage);
            var stelle = stellen.getFirst();
            assertEquals(text, text.substring(stelle.start(), stelle.ende()));
            assertEquals(treffer.klasse(), stelle.klasse(), anfrage);
            assertEquals(erwartet, stelle.suchgrund(), anfrage);
        }
    }

    private static Suchkern kern(String anfrage) {
        return new Suchkern(Suchanfrage.lies(anfrage, Optionen.STANDARD));
    }
}
