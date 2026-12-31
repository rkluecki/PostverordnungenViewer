package de.kluecki.recherche;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * ORD-171: regulärer Ausdruck mit fester Obergrenze der Rechenarbeit je Text.
 *
 * <p>{@code java.util.regex} lässt sich nicht von außen anhalten und kann exponentiell lange rechnen. Begrenzt wird
 * deshalb die Zahl der gelesenen Zeichen: Der Text zählt jeden Zugriff und beendet die Suche nach
 * {@link #MAX_SCHRITTE}. Das ist anders als eine Uhrzeitgrenze auf jedem Rechner und bei jeder Wiederholung gleich.
 *
 * <p>Das wirkt nur, wenn zwischen zwei Zeichenzugriffen nicht beliebig viel gerechnet wird. Der erlaubte
 * Sprachumfang stellt das sicher: Wiederholt werden darf nur, was mindestens ein Zeichen verbraucht, und jeder
 * Zweig einer Auswahl muss mindestens ein Zeichen verbrauchen. Rückverweise, Vor- und Rückschau entfallen.
 */
final class RegulaererAusdruck {
    static final int MAX_LAENGE = 500;
    static final int MAX_WIEDERHOLUNG = 1000;
    static final int MAX_TIEFE = 20;
    static final int MAX_SCHRITTE = 2_000_000;

    /** Der Text wurde nicht zu Ende geprüft; über Treffer ist nichts bekannt. */
    static final class Rechengrenze extends RuntimeException {
        Rechengrenze() {
            super("Rechengrenze des regulären Ausdrucks erreicht", null, false, false);
        }
    }

    private static final class Gezaehlt implements CharSequence {
        private final String text;
        private int rest = MAX_SCHRITTE;

        private final Runnable pruefeAbbruch;

        Gezaehlt(String text, Runnable pruefeAbbruch) {
            this.pruefeAbbruch = pruefeAbbruch;
            this.text = text;
        }

        @Override
        public char charAt(int i) {
            if ((rest & 1023) == 0) {
                pruefeAbbruch.run();
            }
            if (--rest < 0) {
                throw new Rechengrenze();
            }
            return text.charAt(i);
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public CharSequence subSequence(int von, int bis) {
            return text.substring(von, bis);
        }

        @Override
        public String toString() {
            return text;
        }
    }

    private final Pattern muster;

    /** @throws UngueltigeSuchanfrage bei Fehlern und nicht unterstützten Bestandteilen */
    RegulaererAusdruck(String eingabe) {
        if (eingabe.length() > MAX_LAENGE) {
            throw new UngueltigeSuchanfrage("Ein regulärer Ausdruck darf höchstens " + MAX_LAENGE + " Zeichen lang sein.");
        }
        new Pruefer(eingabe).pruefe();
        try {
            muster = Pattern.compile(eingabe, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
                    | Pattern.UNICODE_CHARACTER_CLASS | Pattern.MULTILINE);
        } catch (PatternSyntaxException e) {
            throw new UngueltigeSuchanfrage("Der reguläre Ausdruck ist nicht gültig (Stelle " + (e.getIndex() + 1) + ").");
        }
    }

    /**
     * Fundstellen im unveränderten Text, je Feld eines Eintrags für sich; leer ohne Treffer.
     *
     * @throws Rechengrenze wenn der Text nicht zu Ende geprüft werden konnte
     */
    List<Fundstelle> suche(Vergleichstext text) {
        return suche(text.original, text.gesperrt, () -> { });
    }

    List<Fundstelle> suche(String text, List<int[]> gesperrt, Runnable pruefeAbbruch) {
        pruefeAbbruch.run();
        List<Fundstelle> stellen = new ArrayList<>();
        try {
            Matcher m = muster.matcher(new Gezaehlt(text, pruefeAbbruch));
            int von = 0;
            for (int[] sperre : gesperrt) {
                sammle(m, von, sperre[0], stellen);
                von = Math.max(von, sperre[1]);
            }
            sammle(m, von, text.length(), stellen);
        } catch (StackOverflowError zuTief) {
            throw new Rechengrenze();   // sehr lange Wiederholung einer Gruppe
        }
        return List.copyOf(stellen);
    }

    private static void sammle(Matcher m, int von, int bis, List<Fundstelle> stellen) {
        if (von >= bis) {
            return;
        }
        m.region(von, bis);
        while (m.find()) {
            stellen.add(new Fundstelle(m.start(), m.end(), Klasse.MUSTER, Grund.KEINE, 0, ""));
        }
    }

    /** Lässt nur den Sprachumfang zu, für den die Schrittzählung die Rechenarbeit wirklich begrenzt. */
    private static final class Pruefer {
        private final String t;
        private int i;

        Pruefer(String t) {
            this.t = t;
        }

        void pruefe() {
            boolean leer = auswahl(0);
            if (i < t.length()) {
                throw fehler("Zu dieser schließenden Klammer fehlt die öffnende Klammer");
            }
            if (leer) {
                throw new UngueltigeSuchanfrage("Dieser reguläre Ausdruck träfe auch auf nichts zu und damit jede Seite. "
                        + "Mindestens ein Zeichen muss vorkommen.");
            }
        }

        /** @return kann die Auswahl ohne ein einziges Zeichen zutreffen? */
        private boolean auswahl(int tiefe) {
            if (tiefe > MAX_TIEFE) {
                throw fehler("Mehr als " + MAX_TIEFE + " Klammern ineinander sind nicht möglich");
            }
            boolean leer = folge(tiefe);
            boolean mehrere = false;
            while (i < t.length() && t.charAt(i) == '|') {
                mehrere = true;
                i++;
                leer |= folge(tiefe);
            }
            if (mehrere && leer) {
                throw fehler("Bei einer Auswahl mit | muss jede Seite mindestens ein Zeichen verlangen");
            }
            return leer;
        }

        private boolean folge(int tiefe) {
            boolean leer = true;
            while (i < t.length() && t.charAt(i) != '|' && t.charAt(i) != ')') {
                leer &= teil(tiefe);
            }
            return leer;
        }

        private boolean teil(int tiefe) {
            char c = t.charAt(i++);
            boolean leer = false;
            switch (c) {
                case '(' -> {
                    if (i < t.length() && t.charAt(i) == '?') {
                        if (!t.startsWith("?:", i)) {
                            throw fehler("Vorschau, Rückschau und Schalter mit (? werden nicht unterstützt");
                        }
                        i += 2;
                    }
                    leer = auswahl(tiefe + 1);
                    if (i >= t.length()) {
                        throw fehler("Die schließende Klammer fehlt");
                    }
                    i++;
                }
                case '[' -> klasse();
                case '\\' -> leer = maskiert(false);
                case '^', '$' -> leer = true;
                case '*', '+', '?', '{' -> {
                    i--;
                    throw fehler("Vor " + c + " fehlt, was wiederholt werden soll; als Zeichen bitte \\" + c + " schreiben");
                }
                default -> {
                    if (Character.isHighSurrogate(c) && i < t.length() && Character.isLowSurrogate(t.charAt(i))) {
                        i++;
                    }
                }
            }
            return wiederholung(leer);
        }

        private boolean wiederholung(boolean leer) {
            if (i >= t.length() || "*+?{".indexOf(t.charAt(i)) < 0) {
                return leer;
            }
            if (leer) {
                throw fehler("Wiederholt werden kann nur, was mindestens ein Zeichen verlangt");
            }
            char c = t.charAt(i++);
            boolean auchNull = c == '*' || c == '?';
            if (c == '{') {
                int ende = t.indexOf('}', i);
                String zahl = ende < 0 ? "" : t.substring(i, ende);
                if (!zahl.matches("[0-9]{1,4}(,([0-9]{1,4})?)?")) {
                    throw fehler("Nach { steht eine Anzahl, zum Beispiel {3} oder {2,5}");
                }
                String[] teile = zahl.split(",");
                int von = Integer.parseInt(teile[0]);
                int bis = teile.length > 1 ? Integer.parseInt(teile[1]) : von;
                if (von > bis || bis > MAX_WIEDERHOLUNG || bis == 0) {
                    throw fehler("Eine Anzahl reicht von klein nach groß und bis höchstens " + MAX_WIEDERHOLUNG);
                }
                auchNull = von == 0;
                i = ende + 1;
            }
            if (i < t.length() && t.charAt(i) == '?') {
                i++;   // so wenig wie möglich
            }
            if (i < t.length() && "*+?{".indexOf(t.charAt(i)) >= 0) {
                throw fehler("Zwei Wiederholungen hintereinander sind nicht möglich");
            }
            return auchNull;
        }

        private void klasse() {
            if (i < t.length() && t.charAt(i) == '^') {
                i++;
            }
            int anfang = i;
            while (i < t.length()) {
                char c = t.charAt(i++);
                if (c == ']') {
                    if (i - 1 == anfang) {
                        throw fehler("Zwischen den eckigen Klammern steht kein Zeichen");
                    }
                    return;
                }
                if (c == '\\') {
                    maskiert(true);
                } else if (c == '[' || c == '&' && i < t.length() && t.charAt(i) == '&') {
                    throw fehler("Innerhalb eckiger Klammern bitte \\[ und \\& schreiben");
                }
            }
            throw fehler("Die schließende eckige Klammer fehlt");
        }

        /** @return nur Wortgrenze, also ohne eigenes Zeichen? */
        private boolean maskiert(boolean inKlasse) {
            if (i >= t.length()) {
                throw fehler("Nach \\ fehlt ein Zeichen");
            }
            char c = t.charAt(i++);
            if ("dDwWsStn".indexOf(c) >= 0 || c < 128 && !Character.isLetterOrDigit(c)) {
                return false;
            }
            if (!inKlasse && (c == 'b' || c == 'B') && (i >= t.length() || t.charAt(i) != '{')) {
                return true;
            }
            if ((c == 'p' || c == 'P') && i < t.length() && t.charAt(i) == '{' && t.indexOf('}', i) > 0) {
                i = t.indexOf('}', i) + 1;
                return false;
            }
            throw fehler(Character.isDigit(c) ? "Rückverweise wie \\" + c + " werden nicht unterstützt"
                    : "\\" + c + " wird nicht unterstützt");
        }

        private UngueltigeSuchanfrage fehler(String text) {
            return new UngueltigeSuchanfrage("Regulärer Ausdruck, Stelle " + Math.min(i + 1, t.length()) + ": " + text + ".");
        }
    }
}
