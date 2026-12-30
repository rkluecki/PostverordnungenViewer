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

    /** @param zeichen Eingabe ohne Maskierung; {@code platzhalter[i]}: das Zeichen i wirkt als Platzhalter */
    Suchmuster(String eingabe, String zeichen, boolean[] platzhalter) {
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
