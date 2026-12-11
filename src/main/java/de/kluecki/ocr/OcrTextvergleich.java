package de.kluecki.ocr;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/** Wort- und zeichentreuer Vergleich mit begrenztem Aufwand bei stark abweichenden Fassungen. */
public final class OcrTextvergleich {
    private static final Pattern TEILE = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+|\\s+|[^\\p{L}\\p{M}\\p{N}\\s]",
            Pattern.UNICODE_CHARACTER_CLASS);
    private static final int MAX_SCHRITTE = 256;

    public enum Art { GLEICH, ENTFERNT, ERGAENZT }
    public record Abschnitt(Art art, String text) {}

    private OcrTextvergleich() {}

    public static List<Abschnitt> vergleiche(String original, String korrektur, Runnable pruefe) {
        var links = token(original);
        var rechts = token(korrektur);
        int start = 0;
        while (start < links.size() && start < rechts.size() && links.get(start).equals(rechts.get(start))) start++;
        int l = links.size(), r = rechts.size();
        while (l > start && r > start && links.get(l - 1).equals(rechts.get(r - 1))) { l--; r--; }
        var ergebnis = new ArrayList<Abschnitt>();
        fuegeAn(ergebnis, Art.GLEICH, String.join("", links.subList(0, start)));
        var a = links.subList(start, l);
        var b = rechts.subList(start, r);
        var schritte = myers(a, b, pruefe);
        if (schritte == null) {
            fuegeAn(ergebnis, Art.ENTFERNT, String.join("", a));
            fuegeAn(ergebnis, Art.ERGAENZT, String.join("", b));
        } else {
            var text = new StringBuilder();
            Art art = null;
            for (Abschnitt schritt : schritte) {
                if (art != schritt.art()) {
                    fuegeAn(ergebnis, art, text.toString());
                    text.setLength(0);
                    art = schritt.art();
                }
                text.append(schritt.text());
            }
            fuegeAn(ergebnis, art, text.toString());
        }
        fuegeAn(ergebnis, Art.GLEICH, String.join("", links.subList(l, links.size())));
        return List.copyOf(ergebnis);
    }

    private static List<String> token(String text) {
        return TEILE.matcher(text).results().map(java.util.regex.MatchResult::group).toList();
    }

    private static void fuegeAn(List<Abschnitt> ergebnis, Art art, String text) {
        if (!text.isEmpty()) ergebnis.add(new Abschnitt(art, text));
    }

    /** Myers: pro Distanz nur das jeweils weiteste Ende je Diagonale ablegen. */
    private static List<Abschnitt> myers(List<String> a, List<String> b, Runnable pruefe) {
        if (a.isEmpty() || b.isEmpty() || Math.abs(a.size() - b.size()) > MAX_SCHRITTE) return null;
        var spur = new ArrayList<int[]>();
        for (int d = 0; d <= MAX_SCHRITTE; d++) {
            pruefe.run();
            int[] jetzt = new int[d + 1];
            int[] vorher = d == 0 ? null : spur.getLast();
            spur.add(jetzt);
            for (int i = 0; i <= d; i++) {
                int k = 2 * i - d;
                int x = d == 0 ? 0 : einfuegen(vorher, i) ? vorher[i] : vorher[i - 1] + 1;
                int y = x - k;
                while (x < a.size() && y < b.size() && a.get(x).equals(b.get(y))) { x++; y++; }
                jetzt[i] = x;
                if (x >= a.size() && y >= b.size()) return rueckweg(spur, a, b);
            }
        }
        return null;
    }

    private static boolean einfuegen(int[] vorher, int i) {
        return i == 0 || i < vorher.length && vorher[i - 1] < vorher[i];
    }

    private static List<Abschnitt> rueckweg(List<int[]> spur, List<String> a, List<String> b) {
        int x = a.size(), y = b.size();
        var rueck = new ArrayList<Abschnitt>();
        for (int d = spur.size() - 1; d > 0; d--) {
            int k = x - y;
            int i = (k + d) / 2;
            int[] vorher = spur.get(d - 1);
            boolean ein = einfuegen(vorher, i);
            int px = vorher[ein ? i : i - 1];
            int py = px - (ein ? k + 1 : k - 1);
            while (x > px && y > py) { rueck.add(new Abschnitt(Art.GLEICH, a.get(--x))); y--; }
            if (ein) rueck.add(new Abschnitt(Art.ERGAENZT, b.get(--y)));
            else rueck.add(new Abschnitt(Art.ENTFERNT, a.get(--x)));
        }
        while (x > 0) rueck.add(new Abschnitt(Art.GLEICH, a.get(--x)));
        Collections.reverse(rueck);
        return rueck;
    }
}
