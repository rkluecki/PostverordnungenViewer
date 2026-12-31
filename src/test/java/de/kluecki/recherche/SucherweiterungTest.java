package de.kluecki.recherche;

import de.kluecki.recherche.Suchanfrage.Optionen;
import de.kluecki.recherche.Suchanfrage.Variantenwahl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** ORD-SUCHE.03: Toleranz, belegte Varianten und Suchassistent mit ausschließlich synthetischen Daten. */
class SucherweiterungTest {
    private static final Bestand.Band BAND_1865 = new Bestand.Band(1, "Baden", 1865, null, null, null);

    private static String datei() throws IOException {
        return new String(SucherweiterungTest.class.getResourceAsStream("/recherche/ortsnamenvarianten.tsv")
                .readAllBytes(), StandardCharsets.UTF_8);
    }

    private static Variantenverzeichnis lies(String inhalt) throws IOException {
        return new Variantenverzeichnis("test.tsv", inhalt.getBytes(StandardCharsets.UTF_8));
    }

    private static Suchkern kern(String anfrage, int toleranz, Map<String, Integer> orte) throws IOException {
        return new Suchkern(Suchanfrage.lies(anfrage, new Optionen(false, true, toleranz,
                orte == null ? null : new Variantenwahl(lies(datei()), orte))));
    }

    private static Treffer treffer(Suchkern kern, String original, String korrigiert) {
        return Treffer.aus(BAND_1865, new Bestand.Seite(new Bestand.Seitenort(1, 1, "1.jpg", null), original,
                korrigiert), kern);
    }

    private static String grund(Suchkern kern, String text) {
        Treffer t = treffer(kern, text, null);
        return t == null ? null : t.suchgrund();
    }

    @Test
    void undMitZweiBelegenAnDerselbenStelle() throws IOException {
        var a = kern("Prinzbach Prinzboch", 1, null).werteSeiteAus("Prinzbach", null).original();
        assertEquals(Klasse.NAEHERUNG, a.klasse());
        assertEquals(1, a.abweichungen());
        assertEquals(1, a.stellen().size());
        assertEquals(a.klasse(), a.stellen().get(a.massgeblich()).klasse());
    }

    // ------------------------------------------------------------------ ORD-166

    /** Vollständigkeit: dieselben Wörter wie eine einfache Referenzrechnung ohne Abkürzungen. */
    @Test
    void unscharfeSucheFindetGenauDieWoerterDerReferenzrechnung() {
        var zufall = new Random(166);
        int treffer = 0;
        for (int lauf = 0; lauf < 4000; lauf++) {
            String muster = wort(zufall, 3 + zufall.nextInt(11));
            int toleranz = 1 + zufall.nextInt(3);
            int stufe = Math.min(toleranz, muster.length() < 4 ? 0 : muster.length() < 7 ? 1 : muster.length() < 11 ? 2 : 3);
            boolean ganz = zufall.nextBoolean();
            List<String> woerter = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                woerter.add(zufall.nextInt(3) == 0 ? wort(zufall, 2 + zufall.nextInt(12))
                        : veraendere(muster, zufall.nextInt(5), zufall));
            }
            var kern = new Suchkern(Suchanfrage.lies(muster, new Optionen(ganz, true, toleranz, null)));
            for (String w : woerter) {
                int kleinste = 99;
                for (int von = 0; von < w.length(); von++) {
                    for (int bis = von + 1; bis <= w.length(); bis++) {
                        boolean links = von == 0 || !ganz && w.charAt(von) == muster.charAt(0);
                        boolean rechts = bis == w.length() || !ganz && w.charAt(bis - 1) == muster.charAt(muster.length() - 1);
                        if (links && rechts) {
                            kleinste = Math.min(kleinste, abstand(muster, w.substring(von, bis)));
                        }
                    }
                }
                var ist = kern.werteSeiteAus("x, " + w + " .", null);
                String fall = muster + " ~" + toleranz + (ganz ? " G" : "") + " in " + w;
                if (kleinste > stufe) {
                    assertNull(ist, fall);
                } else {
                    treffer++;
                    assertNotNull(ist, fall);
                    assertEquals(kleinste, ist.auswertung().abweichungen(), fall);
                    assertEquals(kleinste == 0 ? Klasse.WOERTLICH : Klasse.NAEHERUNG, ist.auswertung().klasse(), fall);
                }
            }
        }
        assertTrue(treffer > 10_000, "aussagekräftige Fallzahl: " + treffer);
    }

    private static String wort(Random z, int laenge) {
        var b = new StringBuilder();
        for (int i = 0; i < laenge; i++) b.append((char) ('a' + z.nextInt(4)));
        return b.toString();
    }

    private static String veraendere(String s, int anzahl, Random z) {
        var b = new StringBuilder(s);
        for (int i = 0; i < anzahl; i++) {
            int p = z.nextInt(b.length());
            switch (z.nextInt(3)) {
                case 0 -> b.setCharAt(p, (char) ('a' + z.nextInt(4)));
                case 1 -> b.insert(p, (char) ('a' + z.nextInt(4)));
                default -> { if (b.length() > 2) b.deleteCharAt(p); }
            }
        }
        return b.toString();
    }

    private static int abstand(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            for (int j = 0; j <= b.length(); j++) {
                d[i][j] = i == 0 ? j : j == 0 ? i : Math.min(Math.min(d[i - 1][j], d[i][j - 1]) + 1,
                        d[i - 1][j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
        }
        return d[a.length()][b.length()];
    }

    @Test
    void toleranzNullIstStandardUndHerabsetzungWirdGenannt() {
        assertEquals(0, Optionen.STANDARD.toleranz());
        assertThrows(IllegalArgumentException.class, () -> new Optionen(false, true, 4, null));
        assertEquals("", Suchanfrage.lies("von Lahr", Optionen.STANDARD).toleranzhinweis());
        assertEquals("", Suchanfrage.lies("Donaueschingen", new Optionen(false, true, 3, null)).toleranzhinweis());
        assertEquals("Weniger Abweichungen als eingestellt – „von“: keine (3 Buchstaben); "
                        + "„Lahr“: höchstens 1 (4 Buchstaben); „1865“: keine (Ziffern); „Pr*bach“: keine (Platzhalter); "
                        + "nach NICHT: keine",
                Suchanfrage.lies("\"von Lahr 1865\" Pr*bach NICHT Kehl", new Optionen(false, true, 2, null)).toleranzhinweis());
    }

    @Test
    void anzeigeBeginntBeiDerMassgeblichenFundstelle() throws IOException {
        var a = kern("Prinzbach", 2, null).werteSeiteAus("Prinsbach, Prinzbach", null).auswertung();
        assertEquals(1, a.massgeblich());
        assertEquals("Prinsbach, Prinzbach", Suchkern.ausschnitt("Prinsbach, Prinzbach", a));
        assertEquals("Näherung: „Prinsbach“, 1 Abweichung von „Prinzbach“", a.stellen().getFirst().suchgrund());
        assertEquals("wörtlich", a.stellen().get(1).suchgrund());
    }

    @Test
    void wenigerAbweichungenStehenVornUndGenaueTrefferZuerst() throws IOException {
        var k = kern("Prinzbach", 2, Map.of());
        var liste = new ArrayList<>(List.of(treffer(k, "Prinspach", null), treffer(k, "Prinsbach", null),
                treffer(k, "Brunspach", null), treffer(k, "Prinz\nbach", null), treffer(k, "Prinz-\nbach", null),
                treffer(k, "Prinzbach", null)));
        liste.sort(Treffer.ORDNUNG);
        assertEquals(List.of(Klasse.WOERTLICH, Klasse.NORMALISIERT, Klasse.VERMUTET, Klasse.VARIANTE,
                Klasse.NAEHERUNG, Klasse.NAEHERUNG), liste.stream().map(Treffer::klasse).toList());
        assertEquals(List.of(0, 0, 0, 0, 1, 2), liste.stream().map(Treffer::abweichungen).toList());
    }

    // ------------------------------------------------------------------ ORD-167

    @Test
    void dateiNenntHerkunftVersionPruefsummeUndAbgewieseneAngaben() throws IOException {
        var s = lies(datei()).stand();
        assertEquals("Itinerarium (SYNTHETISCHE TESTDATEN), Version Test-1, exportiert am 2026-12-30T10:00:00", s.kurz());
        assertEquals(64, s.pruefsumme().length());
        assertEquals(6, s.orte());
        assertEquals(7, s.varianten());
        assertEquals(3, s.abgewiesen().size());
        assertTrue(s.abgewiesen().get(0).contains("„Brinsenpach“ zu Prinzbach (Baden, Ort 12) – ohne Quellenangabe"));
        assertTrue(s.abgewiesen().get(1).contains("Zeitraum endet vor seinem Beginn"));
        assertTrue(s.abgewiesen().get(2).contains("„Lohr“ zu Lahr (Baden, Ort 60) – ohne Quellenangabe"));
    }

    @Test
    void variantenNurAufWunschMitOrtZeitraumUndQuelle() throws IOException {
        assertNull(grund(kern("Prinzbach", 0, null), "von Brunspach"));
        assertEquals("belegte Variante: „Brunspach“ zu Prinzbach (Baden, Ort 12), belegt 1840–1870, Kanzlei, "
                + "Quelle: Testquelle B, S. 7", grund(kern("Prinzbach", 0, Map.of()), "von Brunspach"));
        assertEquals("belegte Variante: „Prinßbach“ zu Prinzbach (Baden, Ort 12), belegt 1800–1820, "
                        + "Quelle: Testquelle C · Jahr 1865 außerhalb des Belegzeitraums",
                grund(kern("Prinzbach", 0, Map.of()), "von Prinßbach"));
        assertNull(grund(kern("Prinzbach", 0, Map.of()), "von Brinsenpach"), "ohne Quelle keine Variante");
        assertNull(grund(kern("Prinzbach", 0, Map.of()), "Brunspacher"), "belegt ist nur das ganze Wort");
        assertEquals("belegte Variante: „Prinzbach“ ist der Ansetzungsname von Prinzbach (Baden, Ort 12); Suchwort "
                + "„Brunspach“ belegt 1650–1720, Quelle: Testquelle A, Bl. 3 / belegt 1840–1870, Kanzlei, "
                + "Quelle: Testquelle B, S. 7", grund(kern("Brunspach", 0, Map.of()), "Prinzbach"));
    }

    @Test
    void unbelegteSchreibungBleibtNaeherungUndWirdNieAlsVarianteBezeichnet() throws IOException {
        // „Prinßbach“ ist belegt und zugleich eine Abweichung entfernt: der Beleg geht vor.
        assertTrue(grund(kern("Prinzbach", 2, Map.of()), "Prinßbach").startsWith("belegte Variante: "));
        assertTrue(grund(kern("Prinzbach", 2, null), "Prinßbach").startsWith("Näherung: "));
        assertTrue(grund(kern("Prinzbach", 2, Map.of()), "Prinsbach").startsWith("Näherung: "));
        assertNull(grund(kern("Prinzbach", 2, Map.of()), "Brunspech"), "Varianten werden nicht zusätzlich unscharf gesucht");
        String gemischt = grund(kern("Prinzbach Offenburg", 2, Map.of()), "Brunspach Offenbnrg");
        assertTrue(gemischt.startsWith("Näherung: „Offenbnrg“, 1 Abweichung"), gemischt);
        assertTrue(gemischt.contains(" · weiteres Suchwort: belegte Variante: „Brunspach“"), gemischt);
    }

    @Test
    void mehrdeutigeNamenBrauchenEineAusdruecklicheWahl() throws IOException {
        var k = kern("Neustadt", 0, Map.of());
        var d = k.anfrage().deutungen().getFirst();
        assertTrue(d.offen());
        assertEquals(List.of(50, 51), d.orte().stream().map(Variantenverzeichnis.Ort::id).toList());
        assertNull(grund(k, "Nova Civitas"));
        assertTrue(grund(kern("Neustadt", 0, Map.of("neustadt", 50)), "Nova\nCivitas").endsWith("Quelle: Testquelle F; Zeilenumbruch"));
        assertNull(grund(kern("Neustadt", 0, Map.of("neustadt", 51)), "Nova Civitas"), "Variante des anderen Orts");
        assertTrue(kern("Neustadt", 0, Map.of("neustadt", 12)).anfrage().deutungen().getFirst().offen(), "fremde Wahl gilt nicht");

        // Eine Variante, die auch für einen anderen Ort steht, erst nach Ortswahl und mit Hinweis
        assertEquals(List.of("Brünßbach"), kern("Prinzbach", 0, Map.of()).anfrage().deutungen().getFirst().mehrdeutige());
        assertNull(grund(kern("Prinzbach", 0, Map.of()), "Brünßbach"));
        assertTrue(grund(kern("Prinzbach", 0, Map.of("prinzbach", 12)), "Brünßbach")
                .endsWith("Quelle: Testquelle D · Schreibweise auch für einen anderen Ort verzeichnet"));

        // Auch ein unbelegter Name eines anderen Orts verhindert die stillschweigende Zuordnung
        var lohr = kern("Lohr", 0, Map.of()).anfrage().deutungen().getFirst();
        assertTrue(lohr.offen() && lohr.wahlMoeglich());
        assertEquals(1, lohr.orte().size());
    }

    @Test
    void nichtSchliesstNurZeitlichPassendeVariantenAus() throws IOException {
        var k = kern("Lahr NICHT Prinzbach", 0, Map.of());
        assertNull(grund(k, "Lahr Brunspach"));
        assertEquals(VARIANTE_UNGESICHERT, grund(k, "Lahr Prinßbach"));
        assertEquals("wörtlich", grund(k, "Lahr Porto"));
    }

    @Test
    void nichtPrueftDenGanzenZeitraumDesBandfilters() throws IOException {
        var k = kern("Lahr NICHT Prinzbach", 0, Map.of());
        for (var band : List.of(new Bestand.Band(1, "Baden", 1865, 1700, null, null),
                new Bestand.Band(2, "Baden", 1865, null, 2000, null),
                new Bestand.Band(3, "Baden", null, 1866, 1864, null))) {
            var a = k.werteSeiteAus("Lahr Brunspach", null, band.zeitraum());
            assertNotNull(a);
            assertEquals(Klasse.VARIANTE, a.original().ausschluss());
        }
    }

    private static final String VARIANTE_UNGESICHERT = "wörtlich · ausgeschlossenes Wort möglicherweise vorhanden "
            + "(Variante zeitlich nicht gesichert oder unsicher getrennt)";

    // ORD-SUCHE.03b: fehlende oder nur teilweise passende Gültigkeit schließt nichts aus
    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            "1840-01-01, 1870-12-31, 1865, 1865, true",
            "1865-01-01, 1865-12-31, 1865, 1865, true",
            "1840-01-01, 1870-12-31, 1838, 1845, false",
            "1840-01-01, 1870-12-31, 1865, 1871, false",
            "1865-06-01, 1870-12-31, 1865, 1865, false",
            "1840-01-01, 1865-06-30, 1865, 1865, false",
            "1840-01-01, -, 1865, 1865, false",
            "-, 1870-12-31, 1865, 1865, false",
            "-, -, 1865, 1865, false",
            "1840-01-01, 1870-12-31, -, -, false"})
    void nurVollstaendigUmfassenderBelegzeitraumGiltSicher(java.time.LocalDate von, java.time.LocalDate bis,
                                                           Integer jahrVon, Integer jahrBis, boolean sicher) {
        var ort = new Variantenverzeichnis.Ort(12, "Prinzbach", "Baden");
        var beleg = new Variantenverzeichnis.Beleg(1, ort, "Brunspach", von, bis, "", "Testquelle");
        var zeit = new Zeitraum(jahrVon, jahrBis);
        assertEquals(sicher, new Variantenverzeichnis.Schreibweise("Brunspach", ort, List.of(beleg), false, false,
                "Prinzbach").schliesstAus(zeit));
        assertFalse(new Variantenverzeichnis.Schreibweise("Prinzbach", ort, List.of(beleg), true, false,
                "Brunspach").schliesstAus(zeit), "Ansetzungsname ohne verzeichnete Gültigkeit");
    }

    @Test
    void nichtMeldetVariantenOhneGueltigkeitUndSchliesstSichereFundstellenWeiterAus() throws IOException {
        var ohneZeitraum = kern("Lahr NICHT Neustadt", 0, Map.of("neustadt", 50));
        assertEquals(VARIANTE_UNGESICHERT, grund(ohneZeitraum, "Lahr \"Nova Civitas\""));
        assertNull(grund(ohneZeitraum, "Lahr Neustadt"), "wörtlich");
        assertNull(grund(ohneZeitraum, "Lahr Neu-\nstadt"), "normalisiert");
        var ansetzung = kern("Lahr NICHT Brunspach", 0, Map.of());
        assertEquals(VARIANTE_UNGESICHERT, grund(ansetzung, "Lahr Prinzbach"));
        assertNull(grund(ansetzung, "Lahr Brunspach"));
        assertTrue(grund(kern("Lahr NICHT Prinzbach", 2, Map.of()), "Lahr Prinsbach")
                .contains("nur ähnliche Schreibung"), "Näherung");
    }

    @Test
    void eintragsdatumGehtDemBandzeitraumVor() throws IOException {
        var e = new Bestand.Eintrag(Bestand.Stufe.HEFTEINTRAG, BAND_1865, 1, "1", 1, null, null, null, null,
                "Post nach Prinßbach", java.time.LocalDate.of(1810, 1, 1), null, null, 1, null);
        assertFalse(Treffer.aus(e, false, kern("Prinzbach", 0, Map.of())).suchgrund().contains("außerhalb"));
    }

    @Test
    void begruendungBleibtBeimNachladenJeFundstelleErhalten() throws IOException {
        var k = kern("Prinzbach", 1, Map.of());
        String text = "Prinsbach, Brunspach, Prinz\nbach, Prinz-\nbach, Prinzbach";
        Treffer t = treffer(k, text, null);
        assertEquals("wörtlich", t.suchgrund());
        var a = t.ocrAuswertung(k, text, null);
        assertEquals(4, a.massgeblich());
        assertEquals(List.of(Klasse.NAEHERUNG, Klasse.VARIANTE, Klasse.VERMUTET, Klasse.NORMALISIERT, Klasse.WOERTLICH),
                a.stellen().stream().map(Fundstelle::klasse).toList());
        assertEquals("Prinsbach|Brunspach|Prinz\nbach|Prinz-\nbach|Prinzbach", a.stellen().stream()
                .map(s -> text.substring(s.start(), s.ende())).collect(Collectors.joining("|")));
        assertTrue(a.stellen().get(1).suchgrund().contains("Quelle: Testquelle B"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "#Ortsnamenvarianten | #Andere | Kennung", "#Format\t1 | #Format\t2 | Dateiformat 2",
            "#Exportversion\tTest-1\\n | '' | Kopfangaben fehlen: Exportversion", "#Datensaetze\t11 | #Datensaetze\t12 | unvollständig",
            "2026-12-30T10:00:00 | gestern | Zeitpunkt", "1650-01-01 | 1650 | gültiges Datum",
            "\t2\tBrunspach | \t1\tBrunspach | mehrfach", "61\tLohr\tBayern | 60\tLohr\tBayern | zwei verschiedene Orte",
            "61\tLohr | x\tLohr | OrtID", "ZeitraumVon\tZeitraumBis | Von\tBis | Spaltenüberschriften",
            "\\tTestquelle C | '' | 9 Spalten"})
    void beschaedigteDateiWirdGanzAbgewiesen(String alt, String neu, String meldung) throws IOException {
        String a = alt.replace("\\t", "\t").replace("\\n", "\n");
        String inhalt = datei().replace("\r\n", "\n");
        assertTrue(inhalt.contains(a), a);
        String m = assertThrows(IOException.class, () -> lies(inhalt.replace(a, neu.replace("\\t", "\t")))).getMessage();
        assertTrue(m.contains(meldung), m);
    }

    @Test
    void falscheZeichenkodierungWirdErkannt() throws IOException {
        byte[] latin = datei().getBytes(StandardCharsets.ISO_8859_1);
        assertTrue(assertThrows(IOException.class, () -> new Variantenverzeichnis("x", latin)).getMessage().contains("UTF-8"));
        lies("\uFEFF" + datei().replace("\r\n", "\n").replace("\n", "\r\n"));
    }

    // ------------------------------------------------------------------ ORD-174

    private static Suchlauf.Ergebnis laufe(String anfrage, Optionen o, boolean defekt, String... seiten) {
        var bestand = new Bestand() {
            @Override public List<Band> baende() { return List.of(BAND_1865, new Band(2, "Baden", 1866, null, null, null)); }
            @Override public List<Eintrag> hefteintraege() { return List.of(); }
            @Override public List<Eintrag> inhalte() { return List.of(); }
            @Override public void seiten(int band, Consumer<Seite> v) {
                if (band == 2) {
                    if (defekt) throw new IllegalStateException("Testlesefehler");
                    return;
                }
                for (int i = 0; i < seiten.length; i++) {
                    v.accept(new Seite(new Seitenort(i + 1, i + 1, i + ".jpg", null), seiten[i], null));
                }
            }
            @Override public void close() { }
        };
        return Suchlauf.starte(bestand, new Suchlauf.Auftrag(new Suchkern(Suchanfrage.lies(anfrage, o)),
                EnumSet.of(Treffer.Quelle.OCR), b -> true, false, null), () -> { }, f -> { });
    }

    private static List<String> woerter(Suchlauf.Ergebnis e) {
        return e.assistent().jeSuchwort().stream().flatMap(v -> v.liste().stream()).map(Suchassistent.Vorschlag::wort).toList();
    }

    @Test
    void vorschlaegeStammenAusDemBestandUndSindKeineTreffer() {
        String[] seiten = {"Prinsbach und Prinsbach, Prins-\nbach", "von Prinspach", "Prinsbach", "Kehl"};
        var e = laufe("Prinzbach", Optionen.STANDARD, false, seiten);
        assertTrue(e.vollstaendig());
        assertEquals(List.of(), e.treffer());
        assertEquals(List.of("Prinsbach", "Prinspach"), woerter(e));
        var erster = e.assistent().jeSuchwort().getFirst().liste().getFirst();
        assertEquals(2, erster.vorkommen(), "Seiten, nicht Stellen");
        assertEquals(1, erster.abweichungen());
        for (var v : e.assistent().jeSuchwort().getFirst().liste()) {
            assertEquals(v.vorkommen(), laufe(v.neueAnfrage(), Optionen.STANDARD, false, seiten).treffer().size(),
                    "die gewählte Suche findet genau die genannten Seiten");
        }
    }

    @Test
    void keineVorschlaegeBeiTreffernFehlernOderAbbruch() {
        assertNull(laufe("Kehl", Optionen.STANDARD, false, "Kehl Kehb").assistent());
        var defekt = laufe("Prinzbach", Optionen.STANDARD, true, "Prinsbach");
        assertFalse(defekt.vollstaendig());
        assertTrue(defekt.treffer().isEmpty());
        assertNull(defekt.assistent(), "Lesefehler ist kein Nulltrefferergebnis");
        assertThrows(CancellationException.class, () -> Suchlauf.starte(null, new Suchlauf.Auftrag(
                new Suchkern(Suchanfrage.lies("Prinzbach", Optionen.STANDARD)), EnumSet.of(Treffer.Quelle.OCR), b -> true,
                false, null), () -> { throw new CancellationException(); }, f -> { }));
        var nichts = laufe("Prinzbach", Optionen.STANDARD, false, "ganz anderes").assistent();
        assertEquals(List.of(), nichts.jeSuchwort());
    }

    @Test
    void vorschlagErsetztNurDasBetroffeneWort() {
        var e = laufe("\"Lahr nach Prinzbach\" NICHT Kehl", Optionen.STANDARD, false, "Lahr nach Prinsbach");
        assertEquals("\"Lahr nach Prinsbach\" NICHT Kehl", e.assistent().jeSuchwort().getFirst().liste().getFirst().neueAnfrage());
        assertEquals(1, e.assistent().jeSuchwort().size(), "vorhandene Wörter brauchen keinen Vorschlag");
        assertEquals("(\"NICHT\" ODER Porto)", laufe("(Nichd ODER Porto)", Optionen.STANDARD, false, "NICHT")
                .assistent().jeSuchwort().getFirst().liste().getFirst().neueAnfrage(), "kein Operator durch Übernahme");
        var verbindung = laufe("Lahr Prinzbach", Optionen.STANDARD, false, "Lahr", "Prinzbach");
        assertTrue(verbindung.assistent().alleEinzelnVorhanden());
        assertEquals(List.of(), verbindung.assistent().jeSuchwort());
        var mitgesucht = laufe("Lahr Prinzbach", new Optionen(false, true, 1, null), false, "Lahr", "Prinsbach", "Prinspach");
        assertEquals(List.of(), mitgesucht.assistent().jeSuchwort(), "schon mitgesuchte Schreibung hilft nicht weiter");
        assertFalse(laufe("\"Lahr 1865\"", Optionen.STANDARD, false, "Lahr").assistent().alleEinzelnVorhanden());
    }

    @Test
    void hoechstensAchtVorschlaegeUndDerRestWirdGezaehlt() {
        var seiten = new TreeSet<String>();
        for (char c = 'a'; c <= 'l'; c++) seiten.add("Prin" + c + "bach");
        var v = laufe("Prinzbach", Optionen.STANDARD, false, seiten.toArray(String[]::new)).assistent().jeSuchwort().getFirst();
        assertEquals(8, v.liste().size());
        assertEquals(4, v.weitere());
    }
}
