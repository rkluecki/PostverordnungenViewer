package de.kluecki.recherche;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** ORD-171, P8: Sprachumfang und wirksame Begrenzung der Rechenarbeit. */
class RegulaererAusdruckTest {
    private static List<String> treffer(String ausdruck, String text) {
        return new RegulaererAusdruck(ausdruck).suche(new Vergleichstext(text)).stream()
                .map(f -> text.substring(f.start(), f.ende())).toList();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '#', value = {
            "18[0-9]{2} # im Jahre 1865 # 1865", "Prin[tz]+bach # nach PRINTZBACH # PRINTZBACH",
            "\\bPost(amt|halter)\\b # Postamts Posthalter # Posthalter", "\\bÖl\\b # Ölung Öl # Öl",
            "Haus # im Hauſ # Hauſ", "\\w+ß\\b # großer Fuß # Fuß", "a{2,3}? # aaaa # aa;aa", "[^\\s\\]]+ # a]b # a;b",
            "(?:ab)+c # xababc # ababc", "\\p{Lu} # Ab # A;b", "10\\s?% # 10 % # 10 %"})
    void findet(String ausdruck, String text, String erwartet) {
        assertEquals(List.of(erwartet.split(";")), treffer(ausdruck, text));
    }

    @Test
    void zeilenanfangUndZeilenwechsel() {
        assertEquals(List.of("Lahr\nnach"), treffer("Lahr\\s+nach", "von Lahr\nnach Biberach"));
        assertEquals(List.of("Post", "Post"), treffer("^Post", "Post Post\nPost"));
        assertEquals(List.of(), treffer("a.b", "a\nb"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "a*", "a?|b", "(a|)", "()", "(a*)*x", "(a*)+x", "(a?){5}x", "\\b+a", "^*a", "(a)\\1",
            "(?=a)b", "(?<!a)b", "(?i)a", "(?<n>a)", "a**", "a*+", "a{2}{3}", "a{5,2}", "a{1001}", "a{0}b", "a{,3}", "*a", "+", "{2}",
            "(a", "a)", "[a", "[]", "[]a]", "[a[b]]", "[a&&b]", "a\\", "\\Qa", "\\Ga", "\\Aa", "\\za", "\\Ra", "\\Xa", "\\b{g}a",
            "\\p{Unsinn}", "[z-a]"})
    void weistAb(String ausdruck) {
        assertThrows(UngueltigeSuchanfrage.class, () -> Suchanfrage.regulaer(ausdruck));
    }

    @Test
    void laengeUndTiefeSindBegrenzt() {
        assertDoesNotThrow(() -> Suchanfrage.regulaer("a".repeat(500)));
        assertThrows(UngueltigeSuchanfrage.class, () -> Suchanfrage.regulaer("a".repeat(501)));
        assertThrows(UngueltigeSuchanfrage.class, () -> Suchanfrage.regulaer("(".repeat(21) + "a" + ")".repeat(21)));
    }

    /** Ohne Grenze rechneten diese Ausdrücke länger als Jahre. */
    @ParameterizedTest
    @ValueSource(strings = {"(x+x+)+y", "(x|xx)+y", "(x|x)+y", "(?:x{1,1000}){1,1000}y", "x*x*x*x*x*x*x*x*x*x*y",
            "((((x+)+)+)+)+y", "(x+?)+?y", "(.+)+\\d"})
    void unguenstigeAusdrueckeEndenAnDerRechengrenze(String ausdruck) {
        var r = new RegulaererAusdruck(ausdruck);
        var text = new Vergleichstext("x".repeat(3000));
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            long start = System.nanoTime();
            assertThrows(RegulaererAusdruck.Rechengrenze.class, () -> r.suche(text));
            System.out.println("Rechengrenze " + ausdruck + ": " + (System.nanoTime() - start) / 1_000_000 + " ms");
        });
    }

    /** Zufällige zulässige Ausdrücke: Jeder endet, mit Treffern oder an der Grenze; keiner entzieht sich der Zählung. */
    @Test
    void zufaelligeAusdrueckeEndenImmer() {
        var zufall = new Random(171);
        String[] teile = {"x", "x+", "x*", "x?", ".", "(", ")", "|", "\\b", "$", "^", "[xy]", "{1,9}", "+", "*", "?", "(?:", "y"};
        int geprueft = 0;
        int grenze = 0;
        long laengste = 0;
        var texte = List.of("x".repeat(400), "xy x\n".repeat(80) + "x");
        for (int n = 0; n < 60_000; n++) {
            var t = new StringBuilder();
            for (int i = 3 + zufall.nextInt(22); i > 0; i--) t.append(teile[zufall.nextInt(teile.length)]);
            RegulaererAusdruck r;
            try {
                r = new RegulaererAusdruck(t.toString());
            } catch (UngueltigeSuchanfrage abgewiesen) {
                continue;
            }
            geprueft++;
            for (String text : texte) {
                long start = System.nanoTime();
                try {
                    assertTimeoutPreemptively(Duration.ofSeconds(10), () -> r.suche(new Vergleichstext(text)), t.toString());
                } catch (RegulaererAusdruck.Rechengrenze e) {
                    grenze++;
                }
                laengste = Math.max(laengste, System.nanoTime() - start);
            }
        }
        System.out.println("Zufallsausdrücke: " + geprueft + ", Rechengrenze " + grenze + ", längste "
                + laengste / 1_000_000 + " ms");
        assertTrue(geprueft > 500, "" + geprueft);
    }

    @Test
    void eintraegeNurInnerhalbDerFelderUndOhneFeldnamen() {
        var kern = new Suchkern(Suchanfrage.regulaer("titel|taxe\\s+zwei|^Porto$"));
        assertNull(kern.werteAus(new Suchtext().feld("Titel", "Taxe").feld("Beschreibung", "zwei")));
        var text = new Suchtext().feld("Titel", "Taxe").feld("Beschreibung", "Porto");
        var a = kern.werteAus(text);
        assertEquals("Porto", text.text().substring(a.stellen().getFirst().start(), a.stellen().getFirst().ende()));
        assertEquals("regulärer Ausdruck", a.suchgrund());
    }

    @Test
    void sehrLangerTextBleibtBegrenztUndImMusterAbbrechbar() {
        String lang = "x".repeat(12_000_000);
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            var anfrage = Suchanfrage.regulaer("y");
            assertThrows(RegulaererAusdruck.Rechengrenze.class,
                    () -> new Suchkern(anfrage).werteSeiteAus(lang, null));
            int[] pruefungen = {0};
            var kern = new Suchkern(anfrage, () -> {
                if (++pruefungen[0] == 10) throw new java.util.concurrent.CancellationException();
            });
            assertThrows(java.util.concurrent.CancellationException.class,
                    () -> kern.werteSeiteAus(lang, null));
        });
    }

    @Test
    void zuAufwendigerAusdruckBeendetDenLaufUnvollstaendig() {
        var baende = List.of(new Bestand.Band(1, "Baden", 1838, null, null, null), new Bestand.Band(2, "Baden", 1839, null, null, null));
        int[] gelesen = {0};
        int[] seiten = {0};
        Bestand bestand = new Bestand() {
            @Override public List<Band> baende() { return baende; }
            @Override public List<Eintrag> hefteintraege() { return List.of(); }
            @Override public List<Eintrag> inhalte() { return List.of(); }
            @Override public void seiten(int bandId, java.util.function.Consumer<Seite> v) {
                gelesen[0]++;
                for (int i = 0; i < 30; i++) {
                    seiten[0]++;
                    v.accept(new Seite(new Seitenort(i, i, i + ".jpg", ""), "x".repeat(3000), null));
                }
            }
            @Override public void close() { }
        };
        var e = Suchlauf.starte(bestand, new Suchlauf.Auftrag(new Suchkern(Suchanfrage.regulaer("(x+x+)+y")),
                Set.of(Treffer.Quelle.OCR), b -> true, false, null), () -> { }, f -> { });
        assertFalse(e.vollstaendig());
        assertEquals(0, e.seiten(), "nicht zu Ende geprüfte Seiten gelten nicht als durchsucht");
        assertEquals(20, seiten[0], "auch der laufende Band muss stoppen");
        assertEquals(1, gelesen[0], "weitere Bände werden nicht mehr gelesen");
        assertNull(e.assistent());
        assertEquals(3, e.fehler().size());
        assertTrue(e.fehler().getFirst().grund().endsWith(": 20"));
    }
}
