package de.kluecki.recherche;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
     * @param klasse       bei mehreren nötigen Suchwörtern die schwächste, bei ODER die beste
     * @param abweichungen Abweichungen der maßgeblichen Fundstelle, nur bei {@link Klasse#NAEHERUNG}
     * @param stellen      Fundstellen nach Position, nie leer
     * @param massgeblich  Stelle in {@code stellen}, die die Klasse begründet; dort beginnt die Anzeige
     * @param ausschluss   ein mit NICHT ausgeschlossenes Wort steht möglicherweise da, mit Klasse, sonst {@code null}
     */
    public record Auswertung(Klasse klasse, int abweichungen, String suchgrund, List<Fundstelle> stellen,
                             int massgeblich, Klasse ausschluss) {
        public boolean ausschlussVermutet() {
            return ausschluss != null;
        }

        int rang() {
            return Fundstelle.rang(klasse, abweichungen);
        }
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

        /** Bei Gleichstand die angezeigte Fassung. */
        public Auswertung beste() {
            return beide() && original.rang() < korrigiert.rang() ? original : auswertung();
        }
    }

    /** @param massgeblich Fundstellen, auf denen die Einstufung beruht; nur sie stehen im Suchgrund */
    private record Wertung(int rang, List<Suchmuster.Stelle> stellen, List<Suchmuster.Stelle> massgeblich) {
        Klasse klasse() {
            return Klasse.values()[rang / 1000];
        }
    }

    /** Was eine Auswertung berücksichtigt: für Treffer alles Eingeschaltete, für NICHT nur Gesichertes. */
    private enum Umfang { ALLES, GESICHERT }

    private static final class Lage {
        final List<Vergleichstext> fassungen;
        final Zeitraum zeit;
        Klasse ausschluss;

        Lage(List<Vergleichstext> fassungen, Zeitraum zeit) {
            this.fassungen = fassungen;
            this.zeit = zeit;
        }
    }

    private record Variante(Suchmuster muster, Variantenverzeichnis.Schreibweise schreibweise) {
    }

    private static final int MAX_SCHREIBWEISEN_IM_GRUND = 3;

    private final Suchanfrage anfrage;
    private final boolean ganzesWort;
    private final boolean vermutete;
    private final int toleranz;
    private final Map<Suchmuster, List<Variante>> varianten = new HashMap<>();

    public Suchkern(Suchanfrage anfrage) {
        this.anfrage = anfrage;
        this.ganzesWort = anfrage.optionen().ganzesWort();
        this.vermutete = anfrage.optionen().vermuteteTrennungen();
        this.toleranz = anfrage.optionen().toleranz();
        anfrage.deutungJeBegriff().forEach((muster, d) -> {
            if (!d.verwendet().isEmpty()) {
                varianten.put(muster, d.verwendet().stream().map(s -> new Variante(new Suchmuster(s.text(), s.text(),
                        new boolean[s.text().length()], new int[s.text().length()]), s)).toList());
            }
        });
    }

    public Suchanfrage anfrage() {
        return anfrage;
    }

    /** Ein einzelner Text; {@code null}, wenn die Anfrage nicht erfüllt ist. */
    public Auswertung werteAus(Suchtext text, Zeitraum zeit) {
        Vergleichstext v = text.vergleichstext();
        return werteAus(v, List.of(v), zeit);
    }

    Auswertung werteAus(Suchtext text) {
        return werteAus(text, Zeitraum.UNBEKANNT);
    }

    Seitentreffer werteSeiteAus(String original, String korrigiert) {
        return werteSeiteAus(original, korrigiert, Zeitraum.UNBEKANNT);
    }

    /**
     * OCR-Seite. Jede Fassung wird für sich ausgewertet; Wörter beider Fassungen werden nie zusammengezählt.
     * NICHT schließt die Seite aus, sobald das Wort in einer der Fassungen sicher steht.
     */
    public Seitentreffer werteSeiteAus(String original, String korrigiert, Zeitraum zeit) {
        return werteSeiteAus(Seitentext.aus(original, korrigiert), zeit);
    }

    Seitentreffer werteSeiteAus(Seitentext seite, Zeitraum zeit) {
        Vergleichstext o = seite.original();
        Vergleichstext k = seite.korrigiert();
        List<Vergleichstext> fassungen = seite.fassungen();
        Auswertung ao = o == null ? null : werteAus(o, fassungen, zeit);
        Auswertung ak = k == null ? null : werteAus(k, fassungen, zeit);
        if (ao == null && ak == null) {
            return null;
        }
        return new Seitentreffer(ao, ak);
    }

    /** Beide Fassungen einer Seite zum Vergleichen; {@code null}, wenn leer. */
    record Seitentext(Vergleichstext original, Vergleichstext korrigiert) {
        static Seitentext aus(String original, String korrigiert) {
            return new Seitentext(vergleichstext(original), vergleichstext(korrigiert));
        }

        private static Vergleichstext vergleichstext(String t) {
            return leer(t) ? null : new Vergleichstext(Suchtext.einheitlicheZeilenenden(t));
        }

        List<Vergleichstext> fassungen() {
            return original == null ? (korrigiert == null ? List.of() : List.of(korrigiert))
                    : korrigiert == null ? List.of(original) : List.of(original, korrigiert);
        }
    }

    public static boolean leer(String text) {
        return text == null || text.isBlank();
    }

    private Auswertung werteAus(Vergleichstext text, List<Vergleichstext> fassungen, Zeitraum zeit) {
        // ORD-SUCHE.02e, C (zurückgestellt): Ein erfolgloser ODER-Zweig kann den Hinweis auf ein
        // möglicherweise vorhandenes Ausschlusswort hinterlassen, z. B. bei (NICHT Prinzbach Lahr) ODER Porto.
        // Die Treffermenge bleibt korrekt.
        Lage lage = new Lage(fassungen, zeit);
        Wertung w = werte(anfrage.ausdruck(), text, Umfang.ALLES, true, lage);
        if (w == null || w.stellen().isEmpty()) {
            return null;
        }
        List<Fundstelle> stellen = eindeutig(w.stellen());
        List<Fundstelle> massgeblich = eindeutig(w.massgeblich());
        Fundstelle erste = massgeblich.stream().filter(f -> f.klasse() == w.klasse()).findFirst().orElseThrow();
        int stelle = 0;
        for (int i = 0; i < stellen.size(); i++) {
            if (stellen.get(i).start() == erste.start() && stellen.get(i).ende() == erste.ende()) {
                stelle = i;
            }
        }
        return new Auswertung(w.klasse(), w.rang() % 1000, suchgrund(w.klasse(), massgeblich), stellen, stelle,
                lage.ausschluss);
    }

    /** Nach Position; bei gleicher Position zählt die beste Erklärung, bei Gleichstand jeder ihrer Gründe. */
    private static List<Fundstelle> eindeutig(List<Suchmuster.Stelle> alle) {
        List<Fundstelle> stellen = new ArrayList<>();
        alle.stream().map(Suchmuster.Stelle::fund)
                .sorted(Comparator.comparingInt(Fundstelle::start).thenComparingInt(Fundstelle::ende)
                        .thenComparingInt(Fundstelle::rang))
                .forEach(f -> {
                    Fundstelle vorher = stellen.isEmpty() ? null : stellen.getLast();
                    if (vorher == null || vorher.start() != f.start() || vorher.ende() != f.ende()) {
                        stellen.add(f);
                    } else if (vorher.rang() == f.rang() && !(vorher.gruende().containsAll(f.gruende())
                            && vorher.zusatz().contains(f.zusatz()))) {
                        Set<Grund> gemeinsam = EnumSet.noneOf(Grund.class);
                        gemeinsam.addAll(vorher.gruende());
                        gemeinsam.addAll(f.gruende());
                        stellen.set(stellen.size() - 1, new Fundstelle(f.start(), f.ende(), f.klasse(),
                                Collections.unmodifiableSet(gemeinsam), f.abweichungen(),
                                vorher.zusatz().contains(f.zusatz()) ? vorher.zusatz()
                                        : vorher.zusatz() + "; " + f.zusatz()));
                    }
                });
        return List.copyOf(stellen);
    }

    /** Einstufung mit Begründung; verlangt die Anfrage weitere Suchwörter, wird auch deren Beleg genannt. */
    private static String suchgrund(Klasse klasse, List<Fundstelle> massgeblich) {
        StringBuilder t = new StringBuilder(suchgrundJe(klasse, massgeblich));
        for (Klasse k : List.of(Klasse.VARIANTE, Klasse.VERMUTET)) {
            if (k.compareTo(klasse) < 0 && massgeblich.stream().anyMatch(f -> f.klasse() == k)) {
                t.append(" · weiteres Suchwort: ").append(suchgrundJe(k, massgeblich));
            }
        }
        return t.toString();
    }

    private static String suchgrundJe(Klasse klasse, List<Fundstelle> massgeblich) {
        Set<Grund> gruende = EnumSet.noneOf(Grund.class);
        Set<String> zusaetze = new LinkedHashSet<>();
        massgeblich.stream().filter(f -> f.klasse() == klasse).forEach(f -> {
            gruende.addAll(f.gruende());
            if (!f.zusatz().isEmpty()) {
                zusaetze.add(f.zusatz());
            }
        });
        List<String> genannt = new ArrayList<>(zusaetze);
        if (klasse == Klasse.NAEHERUNG && genannt.size() > MAX_SCHREIBWEISEN_IM_GRUND) {
            int weitere = genannt.size() - MAX_SCHREIBWEISEN_IM_GRUND;
            genannt = new ArrayList<>(genannt.subList(0, MAX_SCHREIBWEISEN_IM_GRUND));
            genannt.add("und " + weitere + " weitere, siehe Fundstellen");
        }
        return Grund.suchgrund(klasse, genannt, gruende);
    }

    private Wertung werte(Ausdruck a, Vergleichstext text, Umfang umfang, boolean bruchstuecke, Lage lage) {
        switch (a) {
            case Ausdruck.Begriff b -> {
                return begriff(b.muster(), text, umfang, bruchstuecke, lage.zeit);
            }
            case Ausdruck.Und u -> {
                int rang = 0;
                List<Suchmuster.Stelle> alle = new ArrayList<>();
                List<Suchmuster.Stelle> massgeblich = new ArrayList<>();
                for (Ausdruck teil : u.teile()) {
                    Wertung w = werte(teil, text, umfang, bruchstuecke, lage);
                    if (w == null) {
                        return null;
                    }
                    rang = Math.max(rang, w.rang());
                    alle.addAll(w.stellen());
                    massgeblich.addAll(w.massgeblich());
                }
                return new Wertung(rang, alle, massgeblich);
            }
            case Ausdruck.Oder o -> {
                int rang = Integer.MAX_VALUE;
                List<Suchmuster.Stelle> alle = new ArrayList<>();
                List<Suchmuster.Stelle> massgeblich = new ArrayList<>();
                for (Ausdruck teil : o.teile()) {
                    Wertung w = werte(teil, text, umfang, bruchstuecke, lage);
                    if (w != null) {
                        if (w.rang() < rang) {
                            rang = w.rang();
                            massgeblich.clear();
                        }
                        alle.addAll(w.stellen());
                        if (w.rang() == rang) {
                            massgeblich.addAll(w.massgeblich());
                        }
                    }
                }
                return rang == Integer.MAX_VALUE ? null : new Wertung(rang, alle, massgeblich);
            }
            case Ausdruck.Nahe n -> {
                return nahe(n, text, umfang, bruchstuecke, lage);
            }
            case Ausdruck.Nicht n -> {
                for (Vergleichstext f : lage.fassungen) {
                    // nur gesicherte Fundstellen schließen aus; alles andere wird gemeldet statt angewandt
                    if (werte(n.teil(), f, Umfang.GESICHERT, false, lage) != null) {
                        return null;
                    }
                }
                for (Vergleichstext f : lage.fassungen) {
                    Wertung w = vermutete || toleranz > 0 || !varianten.isEmpty()
                            ? werte(n.teil(), f, Umfang.ALLES, false, new Lage(lage.fassungen, lage.zeit)) : null;
                    if (w != null && (lage.ausschluss == null || w.klasse().compareTo(lage.ausschluss) < 0)) {
                        lage.ausschluss = w.klasse();
                    }
                }
                return new Wertung(0, List.of(), List.of());
            }
        }
    }

    /** Alle Fundstellen eines Begriffs: genau, belegte Varianten, Näherungen – je Stelle nur die beste Erklärung. */
    private Wertung begriff(Suchmuster muster, Vergleichstext text, Umfang umfang, boolean bruchstuecke, Zeitraum zeit) {
        boolean alles = umfang == Umfang.ALLES;
        List<Suchmuster.Stelle> stellen = muster.suche(text, ganzesWort, alles && vermutete, bruchstuecke);
        for (Variante v : varianten.getOrDefault(muster, List.of())) {
            if (!alles && !v.schreibweise().schliesstAus(zeit)) {
                continue;
            }
            // Belegt ist genau diese Schreibweise, deshalb immer als ganzes Wort und nie zusätzlich unscharf.
            List<Suchmuster.Stelle> gefunden = v.muster().suche(text, true, alles && vermutete, false);
            if (!gefunden.isEmpty()) {
                String grund = v.schreibweise().begruendung(zeit);
                stellen = Suchmuster.ergaenze(stellen, gefunden.stream().map(s -> new Suchmuster.Stelle(s.von(),
                        s.bis(), s.fund().als(Klasse.VARIANTE, 0, grund))).toList());
            }
        }
        if (alles && toleranz > 0) {
            stellen = Suchmuster.ergaenze(stellen,
                    muster.aehnliche(text, toleranz, ganzesWort, vermutete, bruchstuecke));
        }
        if (stellen.isEmpty()) {
            return null;
        }
        int rang = stellen.stream().mapToInt(s -> s.fund().rang()).min().orElseThrow();
        return new Wertung(rang, stellen, stellen.stream().filter(s -> s.fund().rang() == rang).toList());
    }

    /** Wörter zwischen beiden Fundstellen, Reihenfolge beliebig; Teile desselben Worts zählen nicht als Paar. */
    private Wertung nahe(Ausdruck.Nahe n, Vergleichstext text, Umfang umfang, boolean bruchstuecke, Lage lage) {
        Wertung l = werte(n.links(), text, umfang, bruchstuecke, lage);
        Wertung r = l == null ? null : werte(n.rechts(), text, umfang, bruchstuecke, lage);
        if (r == null) {
            return null;
        }
        int rang = Integer.MAX_VALUE;
        List<Suchmuster.Stelle> alle = new ArrayList<>();
        List<Suchmuster.Stelle> massgeblich = new ArrayList<>();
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
                int paar = Math.max(a.fund().rang(), b.fund().rang());
                if (paar < rang) {
                    rang = paar;
                    massgeblich.clear();
                }
                if (paar == rang) {
                    massgeblich.add(a);
                    massgeblich.add(b);
                }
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
        return rang == Integer.MAX_VALUE ? null : new Wertung(rang, alle, massgeblich);
    }

    /** Kommt der Begriff für sich allein genau vor? Für den Suchassistenten. */
    boolean enthaelt(Suchmuster muster, Vergleichstext text) {
        return !muster.suche(text, ganzesWort, vermutete, true).isEmpty();
    }

    /** Textausschnitt um die maßgebliche Fundstelle. */
    public static String ausschnitt(String text, Auswertung auswertung) {
        Fundstelle f = auswertung.stellen().get(auswertung.massgeblich());
        int von = Math.max(0, f.start() - 60);
        int bis = Math.min(text.length(), f.ende() + 90);
        return (von > 0 ? "… " : "") + text.substring(von, bis).replaceAll("\\s+", " ").strip()
                + (bis < text.length() ? " …" : "");
    }
}
