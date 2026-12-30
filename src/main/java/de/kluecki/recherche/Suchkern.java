package de.kluecki.recherche;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Wertet eine {@link Suchanfrage} auf Texten aus, ohne Oberfläche und Datenbank. Treffer, Klasse, Suchgrund,
 * Ausschnitt und Markierung stammen aus derselben {@link Auswertung}. Unveränderlich und mehrfach verwendbar.
 */
public final class Suchkern {

    /** Fassung, in der ein OCR-Treffer angezeigt wird. */
    public enum Fassung { ORIGINAL, KORRIGIERT }

    /**
     * Ergebnis für einen Text.
     *
     * @param stellen            Fundstellen nach Position, nie leer
     * @param ausschlussVermutet ein mit NICHT ausgeschlossenes Wort steht möglicherweise da (vermutete Trennung)
     */
    public record Auswertung(Klasse klasse, String suchgrund, List<Fundstelle> stellen, boolean ausschlussVermutet) {
    }

    /** Beide Fassungen getrennt erhalten. Anzeige nach Korrekturvorrang, Sortierung nach bester Klasse. */
    public record Seitentreffer(Auswertung original, Auswertung korrigiert) {
        public boolean beide() {
            return original != null && korrigiert != null;
        }

        public Fassung fassung() {
            return korrigiert != null ? Fassung.KORRIGIERT : Fassung.ORIGINAL;
        }

        public Auswertung auswertung() {
            return korrigiert != null ? korrigiert : original;
        }

        public Klasse besteKlasse() {
            return beide() ? Klasse.bessere(original.klasse(), korrigiert.klasse()) : auswertung().klasse();
        }
    }

    private record Wertung(Klasse klasse, List<Suchmuster.Stelle> stellen) {
    }

    private final Suchanfrage anfrage;
    private final boolean ganzesWort;
    private final boolean vermutete;

    public Suchkern(Suchanfrage anfrage) {
        this.anfrage = anfrage;
        this.ganzesWort = anfrage.optionen().ganzesWort();
        this.vermutete = anfrage.optionen().vermuteteTrennungen();
    }

    public Suchanfrage anfrage() {
        return anfrage;
    }

    /** Ein einzelner Text; {@code null}, wenn die Anfrage nicht erfüllt ist. */
    public Auswertung werteAus(Suchtext text) {
        Vergleichstext v = text.vergleichstext();
        return werteAus(v, List.of(v));
    }

    /**
     * OCR-Seite. Jede Fassung wird für sich ausgewertet; Wörter beider Fassungen werden nie zusammengezählt.
     * NICHT schließt die Seite aus, sobald das Wort in einer der Fassungen sicher steht.
     */
    public Seitentreffer werteSeiteAus(String original, String korrigiert) {
        Vergleichstext o = leer(original) ? null : new Vergleichstext(Suchtext.einheitlicheZeilenenden(original));
        Vergleichstext k = leer(korrigiert) ? null : new Vergleichstext(Suchtext.einheitlicheZeilenenden(korrigiert));
        List<Vergleichstext> fassungen = o == null ? (k == null ? List.of() : List.of(k))
                : k == null ? List.of(o) : List.of(o, k);
        Auswertung ao = o == null ? null : werteAus(o, fassungen);
        Auswertung ak = k == null ? null : werteAus(k, fassungen);
        if (ao == null && ak == null) {
            return null;
        }
        return new Seitentreffer(ao, ak);
    }

    public static boolean leer(String text) {
        return text == null || text.isBlank();
    }

    private Auswertung werteAus(Vergleichstext text, List<Vergleichstext> fassungen) {
        // ORD-SUCHE.02e, C (zurückgestellt): Ein erfolgloser ODER-Zweig kann den Hinweis auf ein
        // möglicherweise vorhandenes Ausschlusswort hinterlassen, z. B. bei (NICHT Prinzbach Lahr) ODER Porto.
        // Die Treffermenge bleibt korrekt.
        boolean[] ausschluss = {false};
        Wertung w = werte(anfrage.ausdruck(), text, fassungen, vermutete, true, ausschluss);
        if (w == null || w.stellen().isEmpty()) {
            return null;
        }
        List<Fundstelle> stellen = new ArrayList<>();
        Set<Grund> gruende = EnumSet.noneOf(Grund.class);
        w.stellen().stream().map(Suchmuster.Stelle::fund)
                .sorted(Comparator.comparingInt(Fundstelle::start).thenComparingInt(Fundstelle::ende)
                        .thenComparing(Fundstelle::klasse))
                .forEach(f -> {
                    if (f.klasse() == w.klasse()) gruende.addAll(f.gruende());
                    if (stellen.isEmpty() || stellen.getLast().start() != f.start()
                            || stellen.getLast().ende() != f.ende()) {
                        stellen.add(f);
                    } else if (stellen.getLast().klasse() == f.klasse()
                            && !stellen.getLast().gruende().containsAll(f.gruende())) {
                        // Bei gleicher Position zählt die beste Klasse, bei Gleichstand jeder ihrer Gründe.
                        var gemeinsam = EnumSet.noneOf(Grund.class);
                        gemeinsam.addAll(stellen.removeLast().gruende());
                        gemeinsam.addAll(f.gruende());
                        stellen.add(new Fundstelle(f.start(), f.ende(), java.util.Collections.unmodifiableSet(gemeinsam)));
                    }
                });
        return new Auswertung(w.klasse(), Grund.suchgrund(w.klasse(), gruende), List.copyOf(stellen), ausschluss[0]);
    }

    private Wertung werte(Ausdruck a, Vergleichstext text, List<Vergleichstext> fassungen, boolean vermutungen,
                          boolean bruchstuecke, boolean[] ausschluss) {
        switch (a) {
            case Ausdruck.Begriff b -> {
                List<Suchmuster.Stelle> s = b.muster().suche(text, ganzesWort, vermutungen, bruchstuecke);
                return s.isEmpty() ? null : new Wertung(beste(s), s);
            }
            case Ausdruck.Und u -> {
                Klasse klasse = Klasse.WOERTLICH;
                List<Suchmuster.Stelle> alle = new ArrayList<>();
                for (Ausdruck teil : u.teile()) {
                    Wertung w = werte(teil, text, fassungen, vermutungen, bruchstuecke, ausschluss);
                    if (w == null) {
                        return null;
                    }
                    klasse = Klasse.schwaechere(klasse, w.klasse());
                    alle.addAll(w.stellen());
                }
                return new Wertung(klasse, alle);
            }
            case Ausdruck.Oder o -> {
                Klasse klasse = null;
                List<Suchmuster.Stelle> alle = new ArrayList<>();
                for (Ausdruck teil : o.teile()) {
                    Wertung w = werte(teil, text, fassungen, vermutungen, bruchstuecke, ausschluss);
                    if (w != null) {
                        klasse = klasse == null ? w.klasse() : Klasse.bessere(klasse, w.klasse());
                        alle.addAll(w.stellen());
                    }
                }
                return klasse == null ? null : new Wertung(klasse, alle);
            }
            case Ausdruck.Nahe n -> {
                return nahe(n, text, fassungen, vermutungen, bruchstuecke, ausschluss);
            }
            case Ausdruck.Nicht n -> {
                for (Vergleichstext f : fassungen) {
                    // nur sichere Fundstellen schließen aus; eine vermutete wird gemeldet statt angewandt
                    if (werte(n.teil(), f, fassungen, false, false, ausschluss) != null) {
                        return null;
                    }
                }
                for (Vergleichstext f : fassungen) {
                    if (vermutete && !ausschluss[0]
                            && werte(n.teil(), f, fassungen, true, false, new boolean[1]) != null) {
                        ausschluss[0] = true;
                    }
                }
                return new Wertung(Klasse.WOERTLICH, List.of());
            }
        }
    }

    /** Wörter zwischen beiden Fundstellen, Reihenfolge beliebig; Teile desselben Worts zählen nicht als Paar. */
    private Wertung nahe(Ausdruck.Nahe n, Vergleichstext text, List<Vergleichstext> fassungen, boolean vermutungen,
                         boolean bruchstuecke, boolean[] ausschluss) {
        Wertung l = werte(n.links(), text, fassungen, vermutungen, bruchstuecke, ausschluss);
        Wertung r = l == null ? null : werte(n.rechts(), text, fassungen, vermutungen, bruchstuecke, ausschluss);
        if (r == null) {
            return null;
        }
        Klasse klasse = null;
        List<Suchmuster.Stelle> alle = new ArrayList<>();
        boolean[] rechtsDabei = new boolean[r.stellen().size()];
        for (Suchmuster.Stelle a : l.stellen()) {
            boolean dabei = false;
            for (int i = 0; i < rechtsDabei.length; i++) {
                Suchmuster.Stelle b = r.stellen().get(i);
                Suchmuster.Stelle erste = a.von() <= b.von() ? a : b;
                Suchmuster.Stelle zweite = erste == a ? b : a;
                int dazwischen = text.wortabstand(erste.bis(), zweite.von());
                if (zweite.von() < erste.bis() || dazwischen < 0 || dazwischen > n.abstand()) {
                    continue;
                }
                Klasse paar = Klasse.schwaechere(a.fund().klasse(), b.fund().klasse());
                klasse = klasse == null ? paar : Klasse.bessere(klasse, paar);
                dabei = true;
                rechtsDabei[i] = true;
            }
            if (dabei) {
                alle.add(a);
            }
        }
        for (int i = 0; i < rechtsDabei.length; i++) {
            if (rechtsDabei[i]) {
                alle.add(r.stellen().get(i));
            }
        }
        return klasse == null ? null : new Wertung(klasse, alle);
    }

    private static Klasse beste(List<Suchmuster.Stelle> stellen) {
        Klasse beste = Klasse.VERMUTET;
        for (Suchmuster.Stelle s : stellen) {
            beste = Klasse.bessere(beste, s.fund().klasse());
        }
        return beste;
    }

    /** Textausschnitt um die erste Fundstelle der Trefferklasse. */
    public static String ausschnitt(String text, Auswertung auswertung) {
        Fundstelle f = auswertung.stellen().stream().filter(s -> s.klasse() == auswertung.klasse())
                .findFirst().orElse(auswertung.stellen().getFirst());
        int von = Math.max(0, f.start() - 60);
        int bis = Math.min(text.length(), f.ende() + 90);
        return (von > 0 ? "… " : "") + text.substring(von, bis).replaceAll("\\s+", " ").strip()
                + (bis < text.length() ? " …" : "");
    }
}
