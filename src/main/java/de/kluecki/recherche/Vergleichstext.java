package de.kluecki.recherche;

import java.util.List;

/**
 * Geglättete Fassung eines Texts, nur im Arbeitsspeicher. Jede Stelle verweist auf ihre Position im Original.
 * Kleinschreibung, langes ſ = s, Leerraumfolge = ein Leerzeichen. Zeilenwechsel im Wort bleiben als Zeichen
 * erhalten, damit der Suchkern sie je nach Anfrage als Wortgrenze oder als Trennung liest.
 */
final class Vergleichstext {
    /** Buchstabe, Trennstrich, Zeilenwechsel, Buchstabe. */
    static final char TRENNUNG = '\uE000';
    /** Buchstabe, Zeilenwechsel ohne Strich, Kleinbuchstabe: Leerraum oder vermutete Trennung. */
    static final char UMBRUCH = '\uE001';
    /** Nicht durchsuchbarer Bereich. */
    static final char SPERRE = '\uE002';

    /** Nachschlagen statt Bestimmen: wird je Seite mehrere tausend Mal gebraucht. */
    private static final boolean[] WORTZEICHEN = new boolean[1 << 16];

    static {
        for (int c = 0; c < WORTZEICHEN.length; c++) {
            WORTZEICHEN[c] = Character.isLetterOrDigit((char) c);
        }
    }

    final String original;
    final char[] z;
    final int[] pos;
    final int n;
    final List<int[]> gesperrt;
    private int[] wort;
    private byte[] anfang;

    Vergleichstext(String original) {
        this(original, List.of());
    }

    Vergleichstext(String original, List<int[]> gesperrt) {
        this.original = original;
        this.gesperrt = gesperrt;
        int laenge = original.length();
        z = new char[laenge];
        pos = new int[laenge];
        int k = 0;
        int i = 0;
        int sperre = 0;
        while (i < laenge) {
            while (sperre < gesperrt.size() && gesperrt.get(sperre)[1] <= i) {
                sperre++;
            }
            if (sperre < gesperrt.size() && gesperrt.get(sperre)[0] <= i) {
                z[k] = SPERRE;
                pos[k++] = i;
                i = gesperrt.get(sperre)[1];
                continue;
            }
            char c = original.charAt(i);
            pos[k] = i;
            if (Character.isWhitespace(c) || c == '\u00A0') {
                int j = i;
                int umbrueche = 0;
                while (j < laenge && (Character.isWhitespace(original.charAt(j)) || original.charAt(j) == '\u00A0')) {
                    if (istZeilenende(original.charAt(j))) umbrueche++;
                    if (original.charAt(j) == '\u2029') umbrueche += 2; // Absatzgrenze
                    j++;
                }
                z[k++] = umbrueche == 1 && i > 0 && Character.isLetter(original.charAt(i - 1)) && j < laenge
                        && Character.isLowerCase(original.charAt(j)) ? UMBRUCH : ' ';
                i = j;
                continue;
            }
            if (istTrennstrich(c) && i > 0 && Character.isLetter(original.charAt(i - 1))) {
                int j = fortsetzung(original, i);
                if (j > 0) {
                    z[k++] = TRENNUNG;
                    i = j;
                    continue;
                }
            }
            z[k++] = vergleichszeichen(c);
            i++;
        }
        n = k;
    }

    static char vergleichszeichen(char c) {
        if (c == 'ſ') {
            return 's';
        }
        return c >= TRENNUNG && c <= SPERRE ? '\uFFFD' : Character.toLowerCase(c);
    }

    private static boolean istZeilenende(char c) {
        return c == '\n' || c == '\r' || c == '\u2028';
    }

    /** Bindestrich, weiches Trennzeichen, ¬, doppelter Bindestrich der Fraktur (auch als = erfasst). */
    private static boolean istTrennstrich(char c) {
        return c == '-' || c == '\u00AD' || c == '\u00AC' || c == '\u2010' || c == '\u2E17' || c == '=';
    }

    /** Position des Buchstabens nach Trennstrich und Zeilenwechsel, sonst 0. */
    private static int fortsetzung(String t, int strich) {
        int j = strich + 1;
        boolean zeile = false;
        while (j < t.length() && Character.isWhitespace(t.charAt(j))) {
            zeile |= istZeilenende(t.charAt(j));
            j++;
        }
        return zeile && j < t.length() && Character.isLetter(t.charAt(j)) ? j : 0;
    }

    /** Steht an der Trennstelle der gesuchte Strich (Bindestrich für jedes Trennzeichen)? */
    boolean istStrich(int stelle, int gesucht) {
        return z[stelle] == TRENNUNG && (gesucht == '-' || gesucht == original.charAt(pos[stelle]));
    }

    /** Beginnt hier ein Wort? Einmal je Text bestimmt, weil die unscharfe Suche es je Suchwort und Stelle braucht. */
    boolean wortanfang(int stelle, boolean bruchstuecke) {
        if (anfang == null) {
            byte[] a = new byte[n];
            char vorher = ' ';
            for (int i = 0; i < n; i++) {
                a[i] = (byte) (!wortzeichen(z[i]) || wortzeichen(vorher) ? 0 : vorher == TRENNUNG ? 1 : 2);
                vorher = z[i];
            }
            anfang = a;
        }
        return anfang[stelle] == 2 || bruchstuecke && anfang[stelle] == 1;
    }

    static boolean wortzeichen(char c) {
        return WORTZEICHEN[c];
    }

    /** Sonderzeichen vor dem zweiten Wort tragen noch die Nummer des vorangehenden Worts. */
    int wortabstand(int erstesEndeExklusiv, int zweiterStart) {
        int differenz = wortnummer(zweiterStart) - wortnummer(erstesEndeExklusiv - 1);
        return wortzeichen(z[zweiterStart]) || z[zweiterStart] == TRENNUNG ? differenz - 1 : differenz;
    }

    /** Laufende Wortnummer je Stelle; ein sicher getrenntes Wort zählt als eines, Feldgrenzen trennen weit. */
    private int wortnummer(int stelle) {
        if (wort == null) {
            wort = new int[n];
            int nummer = 0;
            boolean imWort = false;
            for (int i = 0; i < n; i++) {
                if (wortzeichen(z[i])) {
                    if (!imWort) {
                        nummer++;
                        imWort = true;
                    }
                } else if (z[i] == SPERRE) {
                    nummer += 1_000_000;
                    imWort = false;
                } else if (z[i] != TRENNUNG) {
                    imWort = false;
                }
                wort[i] = nummer;
            }
        }
        return wort[stelle];
    }
}
