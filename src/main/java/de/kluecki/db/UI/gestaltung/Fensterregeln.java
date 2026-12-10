package de.kluecki.db.UI.gestaltung;

import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.List;

/**
 * ORD-R03: Gemeinsame Fensterregeln (Designhandbuch §7). Reine Rechteckrechnung plus duenne
 * Anwendung auf eine {@link Stage}. In ORD-R03 bereitgestellt, aber noch an keinem Fenster
 * angewendet (Fenstergroessen aendern sich erst in R04b/R06/R08). Keine dauerhafte
 * Speicherung von Fensterlagen (ENT-R02-09: eigenes spaeteres Paket).
 */
public final class Fensterregeln {

    /** Hoechstzulaessige Mindestgroesse eines Fensters (1920 × 1080 bei 150 %). */
    public static final double MINDESTBREITE_GRENZE = 1200;
    public static final double MINDESTHOEHE_GRENZE = 640;

    private Fensterregeln() {
    }

    /** Begrenzt eine Wunschgroesse auf den Arbeitsbereich. Ergebnis: {breite, hoehe}. */
    public static double[] begrenzteGroesse(double breite, double hoehe, Rectangle2D arbeitsbereich) {
        return new double[] {
                Math.min(breite, arbeitsbereich.getWidth()),
                Math.min(hoehe, arbeitsbereich.getHeight())
        };
    }

    /** Verschiebt ein Fensterrechteck so, dass es vollstaendig im Arbeitsbereich liegt. */
    public static Rectangle2D inArbeitsbereich(Rectangle2D fenster, Rectangle2D arbeitsbereich) {
        double breite = Math.min(fenster.getWidth(), arbeitsbereich.getWidth());
        double hoehe = Math.min(fenster.getHeight(), arbeitsbereich.getHeight());
        double x = Math.max(arbeitsbereich.getMinX(),
                Math.min(fenster.getMinX(), arbeitsbereich.getMaxX() - breite));
        double y = Math.max(arbeitsbereich.getMinY(),
                Math.min(fenster.getMinY(), arbeitsbereich.getMaxY() - hoehe));
        return new Rectangle2D(x, y, breite, hoehe);
    }

    /** Mindestgroesse auf die Grenzwerte §7.1 kappen. Ergebnis: {breite, hoehe}. */
    public static double[] zulaessigeMindestgroesse(double breite, double hoehe) {
        return new double[] {
                Math.min(breite, MINDESTBREITE_GRENZE),
                Math.min(hoehe, MINDESTHOEHE_GRENZE)
        };
    }

    /**
     * Groesse und Lage einer Stage auf den Arbeitsbereich des Bildschirms begrenzen, auf dem
     * sie (ueberwiegend) liegt; ohne Treffer der Hauptbildschirm.
     */
    public static void begrenzeAufBildschirm(Stage stage) {
        Rectangle2D fenster = new Rectangle2D(
                Double.isNaN(stage.getX()) ? 0 : stage.getX(),
                Double.isNaN(stage.getY()) ? 0 : stage.getY(),
                Math.max(1, stage.getWidth()),
                Math.max(1, stage.getHeight()));
        List<Screen> treffer = Screen.getScreensForRectangle(fenster);
        Screen screen = treffer.isEmpty() ? Screen.getPrimary() : treffer.get(0);
        Rectangle2D ziel = inArbeitsbereich(fenster, screen.getVisualBounds());
        stage.setX(ziel.getMinX());
        stage.setY(ziel.getMinY());
        stage.setWidth(ziel.getWidth());
        stage.setHeight(ziel.getHeight());
    }
}
