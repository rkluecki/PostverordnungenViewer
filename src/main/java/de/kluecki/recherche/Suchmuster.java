package de.kluecki.recherche;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Ein Suchwort oder eine Wortfolge mit Platzhaltern. Zwischen zwei Buchstaben darf im Text eine Trennung mit
 * Strich liegen. Eine Trennung ohne Strich wird nur zwischen zwei ausgeschriebenen Buchstaben und nur unter den
 * Bedingungen von {@link #vermutungTraegt} angenommen.
 */
final class Suchmuster {
    private static final int EIN_ZEICHEN = -1;
    private static final int BELIEBIG = -2;
    private static final int LEERRAUM = -3;
    static final int MAX_PLATZHALTER = 4;

    private final String eingabe;
    private final int[] teile;
    private final boolean vornOffen;
    private final boolean hintenOffen;
    private final boolean langesS;
    private final String roh;
    /** Lage jedes Zeichens in der Eingabezeile. */
    private final int[] stellen;
    /** Zerlegung für die unscharfe Suche; leer bei Platzhaltern. */
    private final List<Baustein> bausteine;

    private enum Art { WORT, ZEICHEN, LEERRAUM }

    /**
     * Wort aus Buchstaben, einzelnes genau zu treffendes Zeichen (auch jedes Zeichen eines Worts mit Ziffern) oder
     * Leerraum; {@code von} und {@code bis} zählen in {@link #roh}.
     */
    private record Baustein(Art art, char[] zeichen, int von, int bis) {
    }

    /** @param zeichen Eingabe ohne Maskierung; {@code platzhalter[i]}: das Zeichen i wirkt als Platzhalter */
    Suchmuster(String eingabe, String zeichen, boolean[] platzhalter, int[] stellen) {
        this.eingabe = eingabe;
        List<Integer> t = new ArrayList<>();
        boolean fest = false;
        int sterne = 0;
        for (int i = 0; i < zeichen.length(); i++) {
            char c = zeichen.charAt(i);
            int teil = platzhalter[i] ? (c == '*' ? BELIEBIG : EIN_ZEICHEN)
                    : Character.isWhitespace(c) ? LEERRAUM : Vergleichstext.vergleichszeichen(c);
            fest |= teil >= 0;
            if (!t.isEmpty() && t.getLast() == teil && (teil == BELIEBIG || teil == LEERRAUM)) {
                continue;
            }
            t.add(teil);
        }
        while (!t.isEmpty() && t.getFirst() == LEERRAUM) {
            t.removeFirst();
        }
        while (!t.isEmpty() && t.getLast() == LEERRAUM) {
            t.removeLast();
        }
        if (!fest) {
            throw new UngueltigeSuchanfrage("„" + eingabe + "“ enthält kein festes Zeichen. Ein Suchwort braucht "
                    + "außer * und ? mindestens einen Buchstaben oder eine Ziffer.");
        }
        vornOffen = t.getFirst() == BELIEBIG;
        if (vornOffen) {
            t.removeFirst();
        }
        hintenOffen = t.getLast() == BELIEBIG;
        if (hintenOffen) {
            t.removeLast();
        }
        for (int teil : t) {
            sterne += teil == BELIEBIG ? 1 : 0;
        }
        if (sterne > MAX_PLATZHALTER) {
            throw new UngueltigeSuchanfrage("„" + eingabe + "“ enthält zu viele *. Innerhalb eines Suchworts sind "
                    + "höchstens " + MAX_PLATZHALTER + " erlaubt.");
        }
        teile = t.stream().mapToInt(Integer::intValue).toArray();
        langesS = zeichen.indexOf('ſ') >= 0;
        roh = zeichen;
        this.stellen = stellen;
        boolean mitPlatzhalter = false;
        for (boolean p : platzhalter) {
            mitPlatzhalter |= p;
        }
        bausteine = mitPlatzhalter ? List.of() : zerlege(zeichen);
    }

    private static List<Baustein> zerlege(String t) {
        List<Baustein> liste = new ArrayList<>();
        int i = 0;
        while (i < t.length()) {
            int j = i + 1;
            char c = t.charAt(i);
            if (Character.isWhitespace(c)) {
                while (j < t.length() && Character.isWhitespace(t.charAt(j))) j++;
                if (i > 0 && j < t.length()) {
                    liste.add(new Baustein(Art.LEERRAUM, null, i, j));
                }
            } else if (Character.isLetterOrDigit(c)) {
                while (j < t.length() && Character.isLetterOrDigit(t.charAt(j))) j++;
                if (t.substring(i, j).chars().allMatch(Character::isLetter)) {
                    liste.add(baustein(Art.WORT, t, i, j));
                } else {
                    for (int k = i; k < j; k++) liste.add(baustein(Art.ZEICHEN, t, k, k + 1));
                }
            } else {
                liste.add(baustein(Art.ZEICHEN, t, i, j));
            }
            i = j;
        }
        return liste;
    }

    private static Baustein baustein(Art art, String t, int von, int bis) {
        char[] z = new char[bis - von];
        for (int k = 0; k < z.length; k++) {
            z[k] = Vergleichstext.vergleichszeichen(t.charAt(von + k));
        }
        return new Baustein(art, z, von, bis);
    }

    /** Besteht der Begriff nur aus Wörtern, ohne Ziffern, Satzzeichen und Platzhalter? */
    boolean nurWoerter() {
        return !bausteine.isEmpty() && bausteine.stream().noneMatch(b -> b.art() == Art.ZEICHEN);
    }

    boolean hatPlatzhalter() {
        return bausteine.isEmpty();
    }

    /** Suchtext ohne Maskierung. */
    String wortlaut() {
        return roh;
    }

    // ---------------------------------------------------------------- Unscharfe Suche (ORD-166)

    /** Mindestlängen 4, 7 und 11 Buchstaben für 1, 2 und 3 Abweichungen. */
    static int hoechstens(int buchstaben) {
        return buchstaben < 4 ? 0 : buchstaben < 7 ? 1 : buchstaben < 11 ? 2 : 3;
    }

    /** Wörter mit herabgesetzter Toleranz, zur Anzeige. */
    List<String> herabgesetzt(int toleranz) {
        if (hatPlatzhalter()) {
            return List.of("„" + eingabe + "“: keine (Platzhalter)");
        }
        List<String> liste = new ArrayList<>();
        for (int i = 0; i < bausteine.size(); i++) {
            Baustein b = bausteine.get(i);
            if (b.art() == Art.WORT && hoechstens(b.zeichen().length) < toleranz) {
                int stufe = hoechstens(b.zeichen().length);
                liste.add("„" + roh.substring(b.von(), b.bis()) + "“: " + (stufe == 0 ? "keine" : "höchstens " + stufe)
                        + " (" + b.zeichen().length + " Buchstaben)");
            } else if (b.art() == Art.ZEICHEN && Character.isLetterOrDigit(b.zeichen()[0])) {
                int j = i;
                while (j + 1 < bausteine.size() && bausteine.get(j + 1).art() == Art.ZEICHEN
                        && Character.isLetterOrDigit(bausteine.get(j + 1).zeichen()[0])) j++;
                liste.add("„" + roh.substring(b.von(), bausteine.get(j).bis()) + "“: keine (Ziffern)");
                i = j;
            }
        }
        return liste;
    }

    /** Einzelnes Wort dieses Begriffs mit seiner Lage in der Eingabezeile, für den Suchassistenten. */
    record Einzelwort(Suchmuster muster, String text, int buchstaben, int von, int bis) {
    }

    List<Einzelwort> einzelwoerter() {
        return bausteine.stream().filter(b -> b.art() == Art.WORT).map(b -> {
            String t = roh.substring(b.von(), b.bis());
            return new Einzelwort(new Suchmuster(t, t, new boolean[t.length()],
                    java.util.Arrays.copyOfRange(stellen, b.von(), b.bis())), t, t.length(),
                    stellen[b.von()], stellen[b.bis() - 1] + 1);
        }).toList();
    }

    /**
     * Stellen mit mindestens einer Abweichung, unabhängig von besseren Fundstellen an derselben Stelle. Die
     * Toleranz gilt je Wort. Steht der gefundene Text innerhalb eines längeren Worts, muss der angeschnittene Rand
     * genau stimmen; sonst träfe jedes Wort, dem nur ein Randbuchstabe fehlt.
     */
    List<Stelle> aehnliche(Vergleichstext text, int toleranz, boolean ganzesWort, boolean vermutete,
                           boolean bruchstuecke) {
        int groesste = 0;
        for (Baustein b : bausteine) {
            groesste = Math.max(groesste, b.art() == Art.WORT ? hoechstens(b.zeichen().length) : 0);
        }
        return Math.min(groesste, toleranz) == 0 ? List.of()
                : new Naeherungslauf(text, toleranz, ganzesWort, vermutete, bruchstuecke).suche();
    }

    private final class Naeherungslauf {
        private static final int GROSS = 1 << 20;
        private final Vergleichstext text;
        private final char[] z;
        private final boolean ganzesWort;
        private final boolean vermutete;
        private final boolean bruchstuecke;
        private final Lauf lauf;
        private final int[] stufen = new int[bausteine.size()];
        private final int[][] zeilen = new int[bausteine.size()][];
        private List<Stelle> gefunden = List.of();

        Naeherungslauf(Vergleichstext text, int toleranz, boolean ganzesWort, boolean vermutete, boolean bruchstuecke) {
            this.text = text;
            this.z = text.z;
            this.ganzesWort = ganzesWort;
            this.vermutete = vermutete;
            this.bruchstuecke = bruchstuecke;
            this.lauf = new Lauf(text, ganzesWort, vermutete, bruchstuecke);
            for (int i = 0; i < stufen.length; i++) {
                if (bausteine.get(i).art() == Art.WORT) {
                    stufen[i] = Math.min(toleranz, hoechstens(bausteine.get(i).zeichen().length));
                    zeilen[i] = new int[bausteine.get(i).zeichen().length + 1];
                }
            }
        }

        List<Stelle> suche() {
            Baustein erster = bausteine.getFirst();
            char anfang = erster.zeichen()[0];
            for (int t = 0; t < text.n; t++) {
                boolean moeglich = erster.art() == Art.WORT
                        ? !ganzesWort && z[t] == anfang || text.wortanfang(t, bruchstuecke)
                        : (z[t] == anfang || text.istStrich(t, anfang))
                                && (!ganzesWort || t == 0 || !lauf.imSelbenWort(t - 1));
                if (moeglich) {
                    lauf.beginne(t);
                    weiter(0, t, 0);
                }
            }
            return gefunden;
        }

        private void weiter(int nr, int t, int summe) {
            if (nr == bausteine.size()) {
                if (!ganzesWort || t >= text.n || z[t - 1] == Vergleichstext.TRENNUNG || !lauf.imSelbenWort(t)) {
                    melde(t, summe);
                }
                return;
            }
            Baustein b = bausteine.get(nr);
            if (b.art() == Art.WORT) {
                wort(nr, b.zeichen(), t, summe);
            } else if (t < text.n) {
                if (b.art() == Art.LEERRAUM) {
                    if (z[t] == ' ' || z[t] == Vergleichstext.UMBRUCH) {
                        weiter(nr + 1, t + 1, summe);
                    }
                } else if (text.istStrich(t, b.zeichen()[0])) {
                    boolean leer = nr + 1 < bausteine.size() && bausteine.get(nr + 1).art() == Art.LEERRAUM;
                    weiter(leer ? nr + 2 : nr + 1, t + 1, summe);
                } else if (z[t] == b.zeichen()[0]) {
                    weiter(nr + 1, t + 1, summe);
                } else if (z[t] == Vergleichstext.TRENNUNG && nr > 0 && Character.isLetterOrDigit(b.zeichen()[0])
                        && bausteine.get(nr - 1).art() == Art.ZEICHEN
                        && Character.isLetterOrDigit(bausteine.get(nr - 1).zeichen()[0]) && t + 1 < text.n && z[t + 1] == b.zeichen()[0]) {
                    lauf.bruecke(t);   // getrenntes Wort mit Ziffern
                    weiter(nr + 1, t + 2, summe);
                    lauf.anzahl--;
                }
            }
        }

        /** Editierabstand zeichenweise ab {@code t}, nur im Band der erlaubten Abweichungen. */
        private void wort(int nr, char[] p, int t, int summe) {
            int k = stufen[nr];
            int m = p.length;
            int[] zeile = zeilen[nr];
            for (int j = 0; j <= m; j++) {
                zeile[j] = j <= k ? j : GROSS;
            }
            int gemerkt = lauf.anzahl;
            boolean umbruch = false;
            int i = 0;
            for (int q = t; q < text.n; q++) {
                char c = z[q];
                if (i > 0 && (c == Vergleichstext.TRENNUNG
                        || c == Vergleichstext.UMBRUCH && vermutete && !umbruch)) {
                    umbruch |= c == Vergleichstext.UMBRUCH;
                    lauf.bruecke(q);
                    continue;
                }
                i++;
                int von = Math.max(1, i - k);
                int bis = Math.min(m, i + k);
                if (!Vergleichstext.wortzeichen(c) || von > bis) {
                    break;
                }
                int schraeg = zeile[von - 1];
                int links = von == 1 ? i : GROSS;
                zeile[von - 1] = links;
                int kleinste = links;
                for (int j = von; j <= bis; j++) {
                    int neu = Math.min(schraeg + (p[j - 1] == c ? 0 : 1), Math.min(zeile[j], links) + 1);
                    schraeg = zeile[j];
                    zeile[j] = neu;
                    links = neu;
                    kleinste = Math.min(kleinste, neu);
                }
                if (kleinste > k) {
                    break;
                }
                if (bis == m && zeile[m] <= k) {
                    if (nr + 1 < bausteine.size()) {
                        weiter(nr + 1, q + 1, summe + zeile[m]);
                    } else if (q + 1 >= text.n || !lauf.imSelbenWort(q + 1) || !ganzesWort && c == p[m - 1]) {
                        melde(q + 1, summe + zeile[m]);
                    }
                }
            }
            lauf.anzahl = gemerkt;
        }

        private void melde(int ende, int abweichungen) {
            if (abweichungen == 0 || !lauf.vermutungTraegt(ende)) {
                return;   // ohne Abweichung findet es die genaue Suche
            }
            Stelle s = lauf.stelle(lauf.start, ende);
            String schreibung = text.original.substring(s.fund().start(), s.fund().ende())
                    .replaceAll("\\s*[\\r\\n\\u2028\\u2029]\\s*", " / ").replaceAll("\\s+", " ");
            if (gefunden.isEmpty()) {
                gefunden = new ArrayList<>();
            }
            gefunden.add(new Stelle(s.von(), s.bis(), s.fund().als(Klasse.NAEHERUNG, abweichungen, "„" + schreibung
                    + "“, " + abweichungen + (abweichungen == 1 ? " Abweichung" : " Abweichungen") + " von „"
                    + eingabe + "“")));
        }
    }

    /**
     * Ergänzt schwächere Fundstellen desselben Begriffs, soweit keine bessere sie enthält oder in ihnen liegt.
     * An einer Stelle steht damit nur die beste Erklärung.
     */
    static List<Stelle> ergaenze(List<Stelle> bessere, List<Stelle> weitere) {
        if (weitere.isEmpty()) {
            return bessere;
        }
        List<Stelle> alle = new ArrayList<>(bessere);
        weitere.stream().sorted(java.util.Comparator.comparingInt((Stelle s) -> s.fund().rang())
                .thenComparing(s -> s.fund().gruende().contains(Grund.VERMUTETE_TRENNUNG))
                .thenComparingInt(s -> s.von() - s.bis()).thenComparingInt(Stelle::von)).forEach(s -> {
                    for (Stelle a : alle) {
                        if (a.von() <= s.von() && a.bis() >= s.bis() || s.von() <= a.von() && s.bis() >= a.bis()) {
                            return;
                        }
                    }
                    alle.add(s);
                });
        return alle;
    }

    String eingabe() {
        return eingabe;
    }

    /** Fundstelle in Koordinaten des Vergleichstexts, zusätzlich zur Fundstelle im Original. */
    record Stelle(int von, int bis, Fundstelle fund) {
    }

    /**
     * Alle Fundstellen von links nach rechts, ohne Überlappung.
     *
     * @param bruchstuecke ein durch Trennstrich abgeteilter Wortteil gilt als ganzes Wort (wie bisher bei „exakt“);
     *                     bei NICHT nicht, sonst schlösse „Post“ auch „Post-⏎amt“ aus
     */
    List<Stelle> suche(Vergleichstext text, boolean ganzesWort, boolean vermutete, boolean bruchstuecke) {
        List<Stelle> stellen = List.of();
        Lauf lauf = new Lauf(text, ganzesWort, vermutete, bruchstuecke);
        int erstes = teile[0];
        int t = 0;
        while (t < text.n) {
            if (erstes >= 0 && text.z[t] != erstes && !text.istStrich(t, erstes)) {
                t++;
                continue;
            }
            if (ganzesWort && !vornOffen && t > 0 && lauf.imSelbenWort(t - 1)) {
                t++;
                continue;
            }
            lauf.beginne(t);
            int ende = lauf.passt(0, t);
            if (ende < 0) {
                t++;
                continue;
            }
            if (stellen.isEmpty()) {
                stellen = new ArrayList<>();
            }
            stellen.add(lauf.stelle(t, ende));
            // Auch innerhalb einer Phrase kann die nächste für NAHE nötige Fundstelle beginnen.
            t++;
        }
        return stellen;
    }

    private final class Lauf {
        private final Vergleichstext text;
        private final char[] z;
        private final boolean ganzesWort;
        private final boolean vermutete;
        private final boolean bruchstuecke;
        /** Stellen des Vergleichstexts, an denen eine Trennung innerhalb eines Worts überbrückt wurde. */
        private int[] bruecken = new int[4];
        private int anzahl;
        private int start;

        Lauf(Vergleichstext text, boolean ganzesWort, boolean vermutete, boolean bruchstuecke) {
            this.text = text;
            this.z = text.z;
            this.ganzesWort = ganzesWort;
            this.vermutete = vermutete;
            this.bruchstuecke = bruchstuecke;
        }

        boolean imSelbenWort(int t) {
            return Vergleichstext.wortzeichen(z[t]) || !bruchstuecke && z[t] == Vergleichstext.TRENNUNG;
        }

        void beginne(int t) {
            start = t;
            anzahl = 0;
        }

        private void bruecke(int t) {
            if (anzahl == bruecken.length) {
                bruecken = java.util.Arrays.copyOf(bruecken, anzahl * 2);
            }
            bruecken[anzahl++] = t;
        }

        /** Ende der Übereinstimmung ab Teil {@code u} und Stelle {@code t}, sonst -1. */
        int passt(int u, int t) {
            for (; u < teile.length; u++) {
                int teil = teile[u];
                if (teil == BELIEBIG) {
                    int gemerkt = anzahl;
                    for (int p = t; ; p++) {
                        int ende = passt(u + 1, p);
                        if (ende >= 0) {
                            return ende;
                        }
                        anzahl = gemerkt;
                        for (int b = t; b <= p && b < text.n; b++) {
                            if (z[b] == Vergleichstext.TRENNUNG) {
                                bruecke(b);
                            }
                        }
                        if (p >= text.n || !(Vergleichstext.wortzeichen(z[p]) || z[p] == Vergleichstext.TRENNUNG)) {
                            return -1;
                        }
                    }
                }
                if (t >= text.n) {
                    return -1;
                }
                if (u > 0 && imWort(teil) && imWort(teile[u - 1])) {
                    if (z[t] == Vergleichstext.TRENNUNG) {
                        bruecke(t++);
                    } else if (z[t] == Vergleichstext.UMBRUCH && vermutete && buchstabe(teil) && buchstabe(teile[u - 1])) {
                        bruecke(t++);
                    }
                    if (t >= text.n) {
                        return -1;
                    }
                }
                if (teil == LEERRAUM) {
                    if (z[t] != ' ' && z[t] != Vergleichstext.UMBRUCH) {
                        return -1;
                    }
                } else if (teil == EIN_ZEICHEN) {
                    if (!Vergleichstext.wortzeichen(z[t])) {
                        return -1;
                    }
                } else if (text.istStrich(t, teil)) {
                    if (u + 1 < teile.length && teile[u + 1] == LEERRAUM) {
                        u++;   // „Haupt- und“ über den Zeilenwechsel
                    }
                } else if (z[t] != teil) {
                    return -1;
                }
                t++;
            }
            if (ganzesWort && !hintenOffen && t < text.n && z[t - 1] != Vergleichstext.TRENNUNG && imSelbenWort(t)) {
                return -1;
            }
            return vermutungTraegt(t) ? t : -1;
        }

        /**
         * S8: keine beliebige Zusammenfügung. Je Wort höchstens ein Zeilenwechsel ohne Strich, zusammen mindestens
         * sechs Buchstaben der Fundstelle. Ein vollständig gefundener Wortteil braucht mindestens zwei Buchstaben,
         * ein angeschnittener mindestens drei.
         */
        private boolean vermutungTraegt(int ende) {
            for (int i = 0; i < anzahl; i++) {
                int b = bruecken[i];
                if (z[b] != Vergleichstext.UMBRUCH) {
                    continue;
                }
                int anfang = b;
                while (anfang > 0 && Character.isLetter(z[anfang - 1])) {
                    anfang--;
                }
                int schluss = b + 1;
                while (schluss < text.n && Character.isLetter(z[schluss])) {
                    schluss++;
                }
                int links = b - Math.max(anfang, start);
                int rechts = Math.min(schluss, ende) - b - 1;
                if (links < (start <= anfang ? 2 : 3) || rechts < (ende >= schluss ? 2 : 3) || links + rechts < 6) {
                    return false;
                }
                for (int j = 0; j < anzahl; j++) {
                    if (j != i && z[bruecken[j]] == Vergleichstext.UMBRUCH && bruecken[j] >= anfang - 1
                            && bruecken[j] <= schluss) {
                        return false;
                    }
                }
            }
            return true;
        }

        Stelle stelle(int von, int bis) {
            Set<Grund> gruende = EnumSet.noneOf(Grund.class);
            for (int i = von; i < bis; i++) {
                int p = text.pos[i];
                if (z[i] == ' ') {
                    String leer = text.original.substring(p, i + 1 < text.n ? text.pos[i + 1] : p + 1);
                    if (!leer.equals(" ")) {
                        gruende.add(leer.indexOf('\n') >= 0 || leer.indexOf('\r') >= 0
                                ? Grund.ZEILENUMBRUCH : Grund.LEERRAUM);
                    }
                } else if (z[i] == Vergleichstext.UMBRUCH) {
                    gruende.add(ueberbrueckt(i) ? Grund.VERMUTETE_TRENNUNG : Grund.ZEILENUMBRUCH);
                } else if (z[i] == Vergleichstext.TRENNUNG) {
                    if (ueberbrueckt(i)) {
                        gruende.add(Grund.TRENNUNG);
                    } else if (i + 1 < bis) {
                        gruende.add(Grund.ZEILENUMBRUCH);
                    }
                } else if (!langesS && text.original.charAt(p) == 'ſ') {
                    gruende.add(Grund.LANGES_S);
                }
            }
            int original = text.pos[von];
            int originalEnde = text.pos[bis - 1] + 1;
            if (langesS && gruende.isEmpty()
                    && !text.original.substring(original, originalEnde).toLowerCase(java.util.Locale.ROOT)
                            .equals(roh.toLowerCase(java.util.Locale.ROOT))
                    && java.util.Arrays.stream(teile).allMatch(t -> t >= 0 || t == LEERRAUM)) {
                gruende.add(Grund.LANGES_S);
            }
            // * am Rand: Markierung bis zur Wortgrenze derselben Zeile
            int a = von;
            while (vornOffen && a > 0 && Vergleichstext.wortzeichen(z[a - 1])) {
                a--;
            }
            int e = bis;
            while (hintenOffen && e < text.n && Vergleichstext.wortzeichen(z[e])) {
                e++;
            }
            return new Stelle(a, e, new Fundstelle(text.pos[a], text.pos[e - 1] + 1,
                    gruende.isEmpty() ? Grund.KEINE : java.util.Collections.unmodifiableSet(gruende)));
        }

        private boolean ueberbrueckt(int stelle) {
            for (int i = 0; i < anzahl; i++) {
                if (bruecken[i] == stelle) {
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean imWort(int teil) {
        return teil == EIN_ZEICHEN || teil == BELIEBIG || teil >= 0 && Character.isLetterOrDigit(teil);
    }

    private static boolean buchstabe(int teil) {
        return teil >= 0 && Character.isLetter(teil);
    }
}
