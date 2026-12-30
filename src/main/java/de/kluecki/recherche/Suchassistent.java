package de.kluecki.recherche;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ORD-174: sammelt während eines Laufs ohne Treffer ähnlich geschriebene Wörter, die im durchsuchten Bestand
 * stehen. Die Vorschläge sind keine Treffer und werden nie mitgesucht; ein Vorschlag wirkt erst, wenn er
 * ausdrücklich gewählt und damit neu gesucht wird.
 */
public final class Suchassistent {
    static final int MAX_VORSCHLAEGE = 8;

    /**
     * @param wort         Schreibung aus dem Bestand; ein am Zeilenende mit Strich getrenntes Wort zusammengesetzt
     * @param vorkommen    Zahl der OCR-Seiten und Einträge mit diesem Wort
     * @param neueAnfrage  bisherige Eingabe mit diesem Wort an Stelle des Suchworts
     */
    public record Vorschlag(String wort, int abweichungen, int vorkommen, String neueAnfrage) {
    }

    /** @param weitere nicht gezeigte ähnliche Schreibungen */
    public record Vorschlaege(String suchwort, List<Vorschlag> liste, int weitere) {
    }

    /**
     * @param alleEinzelnVorhanden jedes gesuchte Wort kommt vor, nur nicht in der verlangten Verbindung
     */
    public record Befund(List<Vorschlaege> jeSuchwort, boolean alleEinzelnVorhanden) {
    }

    private static final class Zaehler {
        final String wort;
        final int abweichungen;
        int vorkommen;

        Zaehler(String wort, int abweichungen) {
            this.wort = wort;
            this.abweichungen = abweichungen;
        }
    }

    private static final class Gesucht {
        final Suchmuster muster;
        /** {@code null} bei einem Begriff mit Platzhaltern oder ohne reines Wort: nur Vorkommen prüfen. */
        final Suchmuster.Einzelwort wort;
        final Map<String, Zaehler> aehnliche = new HashMap<>();
        boolean vorhanden;

        Gesucht(Suchmuster muster, Suchmuster.Einzelwort wort) {
            this.muster = muster;
            this.wort = wort;
        }
    }

    private final Suchkern kern;
    /** Besteht die Anfrage nur aus einem Begriff, steht dessen Fehlen auf jeder Seite ohne Treffer schon fest. */
    private final boolean einBegriff;
    private final List<Gesucht> gesucht = new ArrayList<>();
    /** Nur dann lässt sich sagen, dass jedes gesuchte Wort einzeln vorkommt. */
    private boolean allesEinzelnPruefbar = true;

    Suchassistent(Suchkern kern) {
        this.kern = kern;
        this.einBegriff = kern.anfrage().ausdruck() instanceof Ausdruck.Begriff;
        for (Suchmuster m : Suchanfrage.begriffe(kern.anfrage().ausdruck(), false)) {
            var woerter = m.einzelwoerter();
            if (woerter.isEmpty()) {
                gesucht.add(new Gesucht(m, null));
            } else {
                boolean einWort = woerter.size() == 1 && m.nurWoerter();
                allesEinzelnPruefbar &= m.nurWoerter();
                woerter.forEach(w -> gesucht.add(new Gesucht(einWort ? m : w.muster(), w)));
            }
        }
    }

    /** Eine OCR-Seite oder ein Eintrag; ein Wort in beiden Fassungen zählt einmal. */
    void sammle(List<Vergleichstext> fassungen) {
        for (Gesucht g : gesucht) {
            if (g.vorhanden) {
                continue;
            }
            Set<String> hier = new HashSet<>();
            for (Vergleichstext text : fassungen) {
                if (!(einBegriff && gesucht.size() == 1) && kern.enthaelt(g.muster, text)) {
                    g.vorhanden = true;
                    break;
                }
                if (g.wort == null) {
                    continue;
                }
                for (Suchmuster.Stelle s : g.wort.muster().aehnliche(text, Suchanfrage.MAX_TOLERANZ, true, false, false)) {
                    if (s.fund().abweichungen() <= kern.anfrage().optionen().toleranz()) {
                        g.vorhanden = true;   // wird bereits mitgesucht und kann als Vorschlag nichts Neues finden
                        break;
                    }
                    StringBuilder wort = new StringBuilder();
                    boolean nurBuchstaben = true;
                    for (int i = s.von(); i < s.bis(); i++) {
                        if (text.z[i] != Vergleichstext.TRENNUNG) {
                            wort.append(text.original.charAt(text.pos[i]));
                            nurBuchstaben &= Character.isLetter(text.z[i]);
                        }
                    }
                    String schluessel = Variantenverzeichnis.schluessel(wort.toString());
                    if (nurBuchstaben && hier.add(schluessel)) {
                        g.aehnliche.computeIfAbsent(schluessel,
                                x -> new Zaehler(wort.toString(), s.fund().abweichungen())).vorkommen++;
                    }
                }
            }
            if (g.vorhanden) {
                g.aehnliche.clear();
            }
        }
    }

    Befund befund() {
        List<Vorschlaege> liste = new ArrayList<>();
        Set<String> gezeigt = new HashSet<>();
        for (Gesucht g : gesucht) {
            if (g.vorhanden || g.aehnliche.isEmpty() || !gezeigt.add(Variantenverzeichnis.schluessel(g.wort.text()))) {
                continue;
            }
            liste.add(new Vorschlaege(g.wort.text(), g.aehnliche.values().stream()
                    .sorted(Comparator.comparingInt((Zaehler z) -> z.abweichungen)
                            .thenComparing(z -> -z.vorkommen).thenComparing(z -> z.wort))
                    .limit(MAX_VORSCHLAEGE)
                    .map(z -> new Vorschlag(z.wort, z.abweichungen, z.vorkommen,
                            kern.anfrage().ersetze(g.wort.von(), g.wort.bis(), z.wort))).toList(),
                    Math.max(0, g.aehnliche.size() - MAX_VORSCHLAEGE)));
        }
        return new Befund(List.copyOf(liste), allesEinzelnPruefbar && gesucht.size() > 1
                && gesucht.stream().allMatch(g -> g.vorhanden));
    }
}
