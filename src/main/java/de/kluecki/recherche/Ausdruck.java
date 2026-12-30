package de.kluecki.recherche;

import java.util.List;
import java.util.stream.Collectors;

/** Zerlegte Suchanfrage. */
sealed interface Ausdruck {
    /** Die verstandene Anfrage mit ausgeschriebenen Operatoren und Klammern. */
    String lesbar();

    /** Verlangt der Ausdruck mindestens eine Fundstelle? */
    boolean verlangtFundstelle();

    record Begriff(Suchmuster muster) implements Ausdruck {
        @Override
        public String lesbar() {
            return "„" + muster.eingabe() + "“";
        }

        @Override
        public boolean verlangtFundstelle() {
            return true;
        }
    }

    record Und(List<Ausdruck> teile) implements Ausdruck {
        @Override
        public String lesbar() {
            return verbinde(teile, " UND ");
        }

        @Override
        public boolean verlangtFundstelle() {
            return teile.stream().anyMatch(Ausdruck::verlangtFundstelle);
        }
    }

    record Oder(List<Ausdruck> teile) implements Ausdruck {
        @Override
        public String lesbar() {
            return verbinde(teile, " ODER ");
        }

        @Override
        public boolean verlangtFundstelle() {
            return teile.stream().allMatch(Ausdruck::verlangtFundstelle);
        }
    }

    record Nicht(Ausdruck teil) implements Ausdruck {
        @Override
        public String lesbar() {
            return "NICHT " + geklammert(teil);
        }

        @Override
        public boolean verlangtFundstelle() {
            return false;
        }
    }

    record Nahe(Ausdruck links, Ausdruck rechts, int abstand) implements Ausdruck {
        @Override
        public String lesbar() {
            return geklammert(links) + " NAHE/" + abstand + " " + geklammert(rechts);
        }

        @Override
        public boolean verlangtFundstelle() {
            return true;
        }
    }

    private static String verbinde(List<Ausdruck> teile, String wort) {
        return teile.stream().map(Ausdruck::geklammert).collect(Collectors.joining(wort));
    }

    private static String geklammert(Ausdruck a) {
        return a instanceof Begriff || a instanceof Nicht ? a.lesbar() : "(" + a.lesbar() + ")";
    }
}
