package de.kluecki.recherche;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Manuelle Lastmessung (kein Testlauf): synthetischer Bestand in der Größe aus M1 (212 Bände, 109.829 Seiten,
 * rund 205 Mio. Zeichen) ohne Datenbank. Aufruf: java -cp target/classes;target/test-classes ... SuchkernMessung
 */
public final class SuchkernMessung {
    public static void main(String[] args) {
        int baende = 212;
        int seitenGesamt = 109_829;
        int zeichen = 1870;
        var zufall = new Random(7);
        String[] w = new String[6000];
        for (int i = 0; i < w.length; i++) {
            var b = new StringBuilder();
            for (int k = 0; k < 3 + zufall.nextInt(9); k++) b.append((char) ('a' + zufall.nextInt(26)));
            w[i] = i % 4 == 0 ? Character.toUpperCase(b.charAt(0)) + b.substring(1) : b.toString();
        }
        w[17] = "Prinzbach";
        w[18] = "Lahr";
        w[19] = "Porto";
        List<String> vorrat = new ArrayList<>();
        for (int s = 0; s < 4000; s++) {
            var t = new StringBuilder();
            int zeile = 0;
            while (t.length() < zeichen) {
                String x = w[zufall.nextInt(w.length)];
                if (zeile + x.length() > 60 && x.length() > 5) {
                    int z = 2 + zufall.nextInt(x.length() - 3);
                    t.append(x, 0, z).append(zufall.nextInt(3) == 0 ? "\r\n" : "-\r\n").append(x.substring(z)).append(' ');
                    zeile = x.length() - z;
                } else {
                    t.append(x).append(' ');
                    zeile += x.length() + 1;
                }
            }
            vorrat.add(t.toString());
        }
        var bestand = new Bestand() {
            @Override public List<Band> baende() {
                List<Band> l = new ArrayList<>();
                for (int i = 0; i < baende; i++) l.add(new Band(i, "Gebiet " + i / 30, 1800 + i % 30, null, null, null));
                return l;
            }
            @Override public List<Eintrag> hefteintraege() { return List.of(); }
            @Override public List<Eintrag> inhalte() { return List.of(); }
            @Override public void seiten(int band, Consumer<Seite> v) {
                int von = (int) ((long) band * seitenGesamt / baende);
                int bis = (int) ((band + 1L) * seitenGesamt / baende);
                // new String: wie aus der Datenbank gelesen, jede Seite ein eigenes Objekt
                for (int i = von; i < bis; i++) {
                    v.accept(new Seite(new Seitenort(i + 1, i - von + 1, "s" + i + ".jpg", null),
                            new String(vorrat.get(i % vorrat.size()).toCharArray()), null));
                }
            }
            @Override public void close() { }
        };
        if (args.length > 0) {
            erweiterung(bestand, seitenGesamt, args[0]);
            return;
        }
        String[] anfragen = {"Prinzbach", "Prinzbach", "Lahr Prinzbach", "\"Lahr Prinzbach\"", "Pr*bach", "Lahr NAHE/5 Porto",
                "(Lahr ODER Porto) NICHT Prinzbach", "a b c d e f g h i j", "e"};
        for (String a : anfragen) {
            messe(bestand, seitenGesamt, a, Suchanfrage.Optionen.STANDARD);
        }
    }

    /** ORD-SUCHE.03: Toleranz, Varianten (Datei) und Nulltreffer mit Suchassistent. */
    private static void erweiterung(Bestand bestand, int seitenGesamt, String datei) {
        Suchanfrage.Variantenwahl v;
        try {
            v = new Suchanfrage.Variantenwahl(Variantenverzeichnis.lies(java.nio.file.Path.of(datei)), Map.of());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        messe(bestand, seitenGesamt, "Prinzbach", Suchanfrage.Optionen.STANDARD);
        for (int t = 1; t <= 3; t++) {
            messe(bestand, seitenGesamt, "Prinzbach", new Suchanfrage.Optionen(false, true, t, null));
        }
        messe(bestand, seitenGesamt, "Lahr", new Suchanfrage.Optionen(false, true, 1, null));
        messe(bestand, seitenGesamt, "Lahr Prinzbach Donaueschingen", new Suchanfrage.Optionen(false, true, 3, null));
        messe(bestand, seitenGesamt, "Prinzbach", new Suchanfrage.Optionen(false, true, 0, v));
        messe(bestand, seitenGesamt, "Prinzbach", new Suchanfrage.Optionen(false, true, 2, v));
        messe(bestand, seitenGesamt, "Donaueschingen", Suchanfrage.Optionen.STANDARD);
        messe(bestand, seitenGesamt, "Qxyz NAHE/5 Donaueschingen", new Suchanfrage.Optionen(false, true, 3, v));
    }

    private static void messe(Bestand bestand, int seitenGesamt, String a, Suchanfrage.Optionen o) {
            System.gc();
            long start = System.nanoTime();
            long[] erster = {0};
            var e = Suchlauf.starte(bestand, new Suchlauf.Auftrag(new Suchkern(Suchanfrage.lies(a, o)), EnumSet.of(Treffer.Quelle.OCR), b -> true, false, null), () -> { }, f -> {
                if (erster[0] == 0 && !f.neue().isEmpty()) erster[0] = System.nanoTime() - start;
            });
            long ende = System.nanoTime();
            System.gc();
            long mb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20;
            System.out.printf("Messung %-32s Abw. %d %s %6.2f s, erste Treffer %5.2f s, %,7d Treffer, belegt nach Lauf %d MB (davon Testvorrat ~%d MB)%n",
                    a, o.toleranz(), o.varianten() == null ? "      " : "+ Var.", (ende - start) / 1e9, erster[0] / 1e9, e.treffer().size(), mb, 4000L * 1870 >> 20);
            if (e.seiten() != seitenGesamt) throw new AssertionError(e.seiten());
    }
}
