package de.kluecki.db.UI.gestaltung;

import javafx.scene.control.Labeled;

import java.util.List;

/**
 * ORD-R03: Gestaltung von Meldungszeilen in Fenstern (Erfolg, Warnung, Fehler, Information,
 * neutral). Ersetzt wechselnde Inline-Stile; die fachliche Fehlerbehandlung (ORD-085) bleibt
 * davon unberuehrt.
 */
public final class Meldungsstil {

    public enum Art {
        NEUTRAL("ord-meldung-neutral"),
        INFO("ord-meldung-info"),
        ERFOLG("ord-meldung-erfolg"),
        WARNUNG("ord-meldung-warnung"),
        FEHLER("ord-meldung-fehler");

        private final String stilklasse;

        Art(String stilklasse) {
            this.stilklasse = stilklasse;
        }

        public String stilklasse() {
            return stilklasse;
        }
    }

    private static final List<String> ALLE = List.of(
            Art.NEUTRAL.stilklasse(), Art.INFO.stilklasse(), Art.ERFOLG.stilklasse(),
            Art.WARNUNG.stilklasse(), Art.FEHLER.stilklasse());

    private Meldungsstil() {
    }

    /** Setzt Text und Meldungsart; vorherige Meldungsart wird entfernt. */
    public static void zeige(Labeled ziel, Art art, String text) {
        ziel.setText(text);
        setze(ziel, art);
    }

    /** Setzt nur die Meldungsart. */
    public static void setze(Labeled ziel, Art art) {
        Stilklassen.setze(ziel, "ord-meldung");
        Stilklassen.wechsle(ziel, ALLE, art.stilklasse());
    }
}
