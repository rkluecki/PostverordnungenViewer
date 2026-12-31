package de.kluecki.recherche;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Geprüfte Suchanfrage. Vorrang von stark nach schwach: Klammern und Wortfolgen, NAHE, NICHT, UND (auch als
 * Leerzeichen), ODER. Operatoren gelten nur in Großbuchstaben und nicht in Anführungszeichen.
 */
public final class Suchanfrage {
    public static final int MAX_SUCHWOERTER = 50;
    public static final int STANDARDABSTAND = 5;
    public static final int MAX_ABSTAND = 100;
    public static final int MAX_TOLERANZ = 3;

    /**
     * @param ganzesWort           Wortgrenzen an beiden Enden, sonst auch Wortteile
     * @param vermuteteTrennungen  S8: Trennungen ohne Trennstrich mitsuchen
     * @param toleranz             ORD-166: höchste Zahl abweichender Buchstaben je Wort, 0 bis 3
     * @param varianten            ORD-167: belegte Varianten mitsuchen, sonst {@code null}
     */
    public record Optionen(boolean ganzesWort, boolean vermuteteTrennungen, int toleranz, Variantenwahl varianten) {
        public static final Optionen STANDARD = new Optionen(false, true);

        public Optionen {
            if (toleranz < 0 || toleranz > MAX_TOLERANZ) {
                throw new IllegalArgumentException("Toleranz " + toleranz);
            }
        }

        public Optionen(boolean ganzesWort, boolean vermuteteTrennungen) {
            this(ganzesWort, vermuteteTrennungen, 0, null);
        }
    }

    /** @param orte ausdrücklich gewählte OrtID je Suchwort in Vergleichsform */
    public record Variantenwahl(Variantenverzeichnis verzeichnis, Map<String, Integer> orte) {
        public Variantenwahl {
            orte = Map.copyOf(orte);
        }
    }

    private final String eingabe;
    /** {@code null} bei einem regulären Ausdruck. */
    private final Ausdruck ausdruck;
    private final RegulaererAusdruck regulaer;
    private final Optionen optionen;
    private final Map<Suchmuster, Variantenverzeichnis.Deutung> deutungen = new LinkedHashMap<>();

    private Suchanfrage(String eingabe, Ausdruck ausdruck, RegulaererAusdruck regulaer, Optionen optionen) {
        this.eingabe = eingabe;
        this.ausdruck = ausdruck;
        this.regulaer = regulaer;
        this.optionen = optionen;
        if (optionen.varianten() != null) {
            for (Suchmuster m : begriffe(ausdruck, true)) {
                if (!m.hatPlatzhalter()) {
                    deutungen.put(m, optionen.varianten().verzeichnis().deute(m.eingabe(), m.wortlaut(),
                            optionen.varianten().orte()));
                }
            }
        }
    }

    /** @throws UngueltigeSuchanfrage mit einer Meldung für die Anzeige am Suchfeld */
    public static Suchanfrage lies(String eingabe, Optionen optionen) {
        String text = eingabe == null ? "" : eingabe.strip();
        if (text.isEmpty()) {
            throw new UngueltigeSuchanfrage("Bitte einen Suchbegriff eingeben.");
        }
        Leser leser = new Leser(zerlege(text));
        Ausdruck a = leser.oder(false);
        if (leser.aktuell() != null) {
            throw new UngueltigeSuchanfrage("Zu dieser schließenden Klammer fehlt die öffnende Klammer.");
        }
        if (!a.verlangtFundstelle()) {
            throw new UngueltigeSuchanfrage("NICHT braucht ein Suchwort, das vorkommen muss, zum Beispiel "
                    + "„Lahr NICHT Offenburg“. Das gilt auch für jeden Teil einer ODER-Suche.");
        }
        return new Suchanfrage(text, a, null, optionen);
    }

    /**
     * ORD-171: Die ganze Eingabe ist ein regulärer Ausdruck. Operatoren, Trennungen, Abweichungen und Varianten
     * wirken dabei nicht.
     *
     * @throws UngueltigeSuchanfrage mit einer Meldung für die Anzeige am Suchfeld
     */
    public static Suchanfrage regulaer(String eingabe) {
        String text = eingabe == null ? "" : eingabe.strip();
        if (text.isEmpty()) {
            throw new UngueltigeSuchanfrage("Bitte einen regulären Ausdruck eingeben.");
        }
        return new Suchanfrage(text, null, new RegulaererAusdruck(text), new Optionen(false, false));
    }

    public boolean istRegulaer() {
        return regulaer != null;
    }

    RegulaererAusdruck regulaer() {
        return regulaer;
    }

    public String eingabe() {
        return eingabe;
    }

    public Optionen optionen() {
        return optionen;
    }

    /** So wurde die Eingabe verstanden, mit Operatoren und Klammern. */
    public String verstanden() {
        return regulaer != null ? Klasse.MUSTER.text() : ausdruck.lesbar();
    }

    Ausdruck ausdruck() {
        return ausdruck;
    }

    /** Suchbegriffe von links nach rechts, auf Wunsch auch die mit NICHT ausgeschlossenen. */
    static List<Suchmuster> begriffe(Ausdruck a, boolean mitAusschluss) {
        return switch (a) {
            case Ausdruck.Begriff b -> List.of(b.muster());
            case Ausdruck.Und u -> begriffe(u.teile(), mitAusschluss);
            case Ausdruck.Oder o -> begriffe(o.teile(), mitAusschluss);
            case Ausdruck.Nahe n -> begriffe(List.of(n.links(), n.rechts()), mitAusschluss);
            case Ausdruck.Nicht n -> mitAusschluss ? begriffe(n.teil(), true) : List.of();
        };
    }

    private static List<Suchmuster> begriffe(List<Ausdruck> teile, boolean mitAusschluss) {
        return teile.stream().flatMap(t -> begriffe(t, mitAusschluss).stream()).toList();
    }

    Map<Suchmuster, Variantenverzeichnis.Deutung> deutungJeBegriff() {
        return deutungen;
    }

    /** Zuordnung der Suchbegriffe zu Orten, je Schreibweise einmal; leer ohne belegte Varianten. */
    public List<Variantenverzeichnis.Deutung> deutungen() {
        Map<String, Variantenverzeichnis.Deutung> je = new LinkedHashMap<>();
        deutungen.values().forEach(d -> je.putIfAbsent(d.schluessel(), d));
        return List.copyOf(je.values());
    }

    /** Wörter, für die weniger Abweichungen gelten als eingestellt; leer, wenn die Einstellung überall gilt. */
    public String toleranzhinweis() {
        if (optionen.toleranz() == 0) {
            return "";
        }
        var teile = new java.util.LinkedHashSet<String>();
        begriffe(ausdruck, false).forEach(m -> teile.addAll(m.herabgesetzt(optionen.toleranz())));
        if (begriffe(ausdruck, true).size() > begriffe(ausdruck, false).size()) {
            teile.add("nach NICHT: keine");
        }
        return teile.isEmpty() ? "" : "Weniger Abweichungen als eingestellt – " + String.join("; ", teile);
    }

    /** Ersetzt ein Suchwort an seiner Stelle; wäre es allein ein Operator, kommt es in Anführungszeichen. */
    String ersetze(int von, int bis, String wort) {
        boolean inWortfolge = eingabe.substring(0, von).chars().filter(c -> anfuehrung((char) c)).count() % 2 == 1;
        boolean allein = !inWortfolge && (von == 0 || Character.isWhitespace(eingabe.charAt(von - 1)) || eingabe.charAt(von - 1) == '(')
                && (bis == eingabe.length() || Character.isWhitespace(eingabe.charAt(bis)) || eingabe.charAt(bis) == ')');
        String neu = allein && operator(wort) != null ? "\"" + wort + "\"" : wort;
        return eingabe.substring(0, von) + neu + eingabe.substring(bis);
    }

    // ---------------------------------------------------------------- Zerlegung

    private enum Art { WORT, UND, ODER, NICHT, NAHE, AUF, ZU }

    private record Zeichenfolge(Art art, Suchmuster muster, int abstand) {
        static Zeichenfolge von(Art art) {
            return new Zeichenfolge(art, null, 0);
        }
    }

    private static List<Zeichenfolge> zerlege(String t) {
        List<Zeichenfolge> liste = new ArrayList<>();
        int woerter = 0;
        int i = 0;
        while (i < t.length()) {
            char c = t.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '(' || c == ')') {
                liste.add(Zeichenfolge.von(c == '(' ? Art.AUF : Art.ZU));
                i++;
            } else {
                boolean folge = anfuehrung(c);
                int j = folge ? i + 1 : i;
                StringBuilder zeichen = new StringBuilder();
                List<Boolean> platzhalter = new ArrayList<>();
                List<Integer> stellen = new ArrayList<>();
                boolean maskiert = false;
                while (j < t.length()) {
                    char d = t.charAt(j);
                    stellen.add(j);
                    if (d == '\\' && j + 1 < t.length() && "\\*?\"()".indexOf(t.charAt(j + 1)) >= 0) {
                        zeichen.append(t.charAt(j + 1));
                        platzhalter.add(false);
                        maskiert = true;
                        j += 2;
                        continue;
                    }
                    if (folge ? anfuehrung(d) : Character.isWhitespace(d) || d == '(' || d == ')' || anfuehrung(d)) {
                        break;
                    }
                    zeichen.append(d);
                    platzhalter.add(d == '*' || d == '?');
                    j++;
                }
                if (folge) {
                    if (j >= t.length()) {
                        throw new UngueltigeSuchanfrage("Das schließende Anführungszeichen fehlt.");
                    }
                    j++;
                }
                String wort = zeichen.toString();
                if (wort.isBlank()) {
                    throw new UngueltigeSuchanfrage("Zwischen den Anführungszeichen steht kein Suchtext.");
                }
                Zeichenfolge operator = folge || maskiert ? null : operator(wort);
                if (operator != null) {
                    liste.add(operator);
                } else {
                    woerter += wort.strip().split("\\s+").length;
                    if (woerter > MAX_SUCHWOERTER) {
                        throw new UngueltigeSuchanfrage("Die Suche ist auf höchstens " + MAX_SUCHWOERTER
                                + " Suchwörter begrenzt. Bitte die Eingabe kürzen; es wird nichts weggelassen.");
                    }
                    boolean[] p = new boolean[platzhalter.size()];
                    for (int k = 0; k < p.length; k++) {
                        p[k] = platzhalter.get(k);
                    }
                    liste.add(new Zeichenfolge(Art.WORT,
                            new Suchmuster(folge ? wort.strip() : t.substring(i, j), wort, p,
                                    stellen.stream().mapToInt(Integer::intValue).toArray()), 0));
                }
                i = j;
            }
        }
        return liste;
    }

    private static boolean anfuehrung(char c) {
        return c == '"' || c == '„' || c == '“' || c == '”' || c == '»' || c == '«';
    }

    private static Zeichenfolge operator(String wort) {
        switch (wort) {
            case "UND":
                return Zeichenfolge.von(Art.UND);
            case "ODER":
                return Zeichenfolge.von(Art.ODER);
            case "NICHT":
                return Zeichenfolge.von(Art.NICHT);
            case "NAHE":
                return new Zeichenfolge(Art.NAHE, null, STANDARDABSTAND);
            default:
                if (!wort.startsWith("NAHE/")) {
                    return null;
                }
                String zahl = wort.substring(5);
                if (!zahl.matches("\\d{1,3}") || Integer.parseInt(zahl) > MAX_ABSTAND) {
                    throw new UngueltigeSuchanfrage("Nach NAHE/ steht die Zahl der Wörter dazwischen, von 0 bis "
                            + MAX_ABSTAND + ", zum Beispiel „Lahr NAHE/5 Biberach“.");
                }
                return new Zeichenfolge(Art.NAHE, null, Integer.parseInt(zahl));
        }
    }

    // ---------------------------------------------------------------- Aufbau

    private static final class Leser {
        private final List<Zeichenfolge> liste;
        private int i;

        Leser(List<Zeichenfolge> liste) {
            this.liste = liste;
        }

        Art aktuell() {
            return i < liste.size() ? liste.get(i).art() : null;
        }

        Ausdruck oder(boolean inNicht) {
            List<Ausdruck> teile = new ArrayList<>(List.of(und(inNicht)));
            while (aktuell() == Art.ODER) {
                i++;
                teile.add(und(inNicht));
            }
            return teile.size() == 1 ? teile.getFirst() : new Ausdruck.Oder(List.copyOf(teile));
        }

        private Ausdruck und(boolean inNicht) {
            List<Ausdruck> teile = new ArrayList<>(List.of(nicht(inNicht)));
            while (true) {
                if (aktuell() == Art.UND) {
                    i++;
                } else if (aktuell() == null || aktuell() == Art.ODER || aktuell() == Art.ZU) {
                    break;
                }
                teile.add(nicht(inNicht));
            }
            return teile.size() == 1 ? teile.getFirst() : new Ausdruck.Und(List.copyOf(teile));
        }

        private Ausdruck nicht(boolean inNicht) {
            if (aktuell() != Art.NICHT) {
                return nahe(inNicht);
            }
            if (inNicht) {
                throw new UngueltigeSuchanfrage("NICHT innerhalb von NICHT ist nicht möglich. Bitte die Anfrage "
                        + "ohne doppelte Verneinung schreiben.");
            }
            i++;
            return new Ausdruck.Nicht(nahe(true));
        }

        private Ausdruck nahe(boolean inNicht) {
            Ausdruck links = einzeln(inNicht);
            if (aktuell() != Art.NAHE) {
                return links;
            }
            int abstand = liste.get(i++).abstand();
            Ausdruck rechts = einzeln(inNicht);
            if (aktuell() == Art.NAHE) {
                throw new UngueltigeSuchanfrage("NAHE verbindet genau zwei Angaben. Für mehrere Abstände bitte "
                        + "„(A NAHE/5 B) UND (B NAHE/5 C)“ schreiben.");
            }
            if (!fuerNahe(links) || !fuerNahe(rechts)) {
                throw new UngueltigeSuchanfrage("NAHE verbindet Wörter, Wortfolgen oder ODER-Gruppen, zum Beispiel "
                        + "„(Lahr ODER Biberach) NAHE/5 Porto“, aber nicht UND oder NICHT.");
            }
            return new Ausdruck.Nahe(links, rechts, abstand);
        }

        private static boolean fuerNahe(Ausdruck a) {
            return a instanceof Ausdruck.Begriff
                    || a instanceof Ausdruck.Oder oder && oder.teile().stream().allMatch(Leser::fuerNahe);
        }

        private Ausdruck einzeln(boolean inNicht) {
            Art art = aktuell();
            if (art == Art.WORT) {
                return new Ausdruck.Begriff(liste.get(i++).muster());
            }
            if (art == Art.AUF) {
                i++;
                if (aktuell() == Art.ZU) {
                    throw new UngueltigeSuchanfrage("Die Klammer ist leer.");
                }
                Ausdruck a = oder(inNicht);
                if (aktuell() != Art.ZU) {
                    throw new UngueltigeSuchanfrage("Die schließende Klammer fehlt.");
                }
                i++;
                return a;
            }
            if (i > 0) {
                Zeichenfolge vorher = liste.get(i - 1);
                if (vorher.art() != Art.WORT && vorher.art() != Art.ZU && vorher.art() != Art.AUF) {
                    throw new UngueltigeSuchanfrage("Nach " + vorher.art() + " fehlt ein Suchwort. Soll "
                            + vorher.art() + " selbst gesucht werden, bitte in Anführungszeichen setzen.");
                }
            }
            if (art == null || art == Art.ZU) {
                throw new UngueltigeSuchanfrage(art == null ? "Die schließende Klammer fehlt."
                        : "Zu dieser schließenden Klammer fehlt die öffnende Klammer.");
            }
            throw new UngueltigeSuchanfrage("Vor " + art + " fehlt ein Suchwort. Soll " + art
                    + " selbst gesucht werden, bitte in Anführungszeichen setzen.");
        }
    }
}
