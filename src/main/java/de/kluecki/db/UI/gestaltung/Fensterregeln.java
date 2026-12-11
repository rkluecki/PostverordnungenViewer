package de.kluecki.db.UI.gestaltung;

import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;

/**
 * ORD-R03: Gemeinsame Fensterregeln (Designhandbuch §7). Reine Rechteckrechnung plus duenne
 * Anwendung auf eine {@link Stage}. In ORD-R03 bereitgestellt, aber noch an keinem Fenster
 * angewendet (Fenstergroessen aendern sich erst in R04b/R06/R08). Keine dauerhafte
 * Speicherung von Fensterlagen (ENT-R02-09: eigenes spaeteres Paket).
 */
public final class Fensterregeln {

    static Rectangle2D arbeitsflaeche(Window besitzer) {
        var standard = Screen.getPrimary().getVisualBounds();
        if (besitzer == null || !besitzer.isShowing()) return standard;
        var lage = new Rectangle2D(besitzer.getX(), besitzer.getY(), besitzer.getWidth(), besitzer.getHeight());
        var flaechen = Screen.getScreens().stream().map(Screen::getVisualBounds).toList();
        return arbeitsbereichFuer(lage, null, flaechen, standard);
    }

    static void begrenzeAufArbeitsflaeche(Window fenster, Rectangle2D flaeche) {
        var ort = new Rectangle2D(fenster.getX(), fenster.getY(), fenster.getWidth(), fenster.getHeight());
        var ziel = inArbeitsbereich(ort, flaeche);
        fenster.setWidth(ziel.getWidth());
        fenster.setHeight(ziel.getHeight());
        fenster.setX(ziel.getMinX());
        fenster.setY(ziel.getMinY());
    }

    /** Positioniert ein Fenster ohne gespeicherte Lage auf dem Monitor seines Besitzers. */
    public static void platziereStartfenster(Stage stage, double breite, double hoehe,
                                          double mindestbreite, double mindesthoehe) {
        var flaeche = arbeitsflaeche(stage.getOwner());
        var groesse = begrenzteGroesse(breite, hoehe, flaeche);
        var minimum = zulaessigeMindestgroesse(mindestbreite, mindesthoehe);
        stage.setMinWidth(Math.min(minimum[0], groesse[0]));
        stage.setMinHeight(Math.min(minimum[1], groesse[1]));
        stage.setWidth(groesse[0]);
        stage.setHeight(groesse[1]);
        stage.setX(flaeche.getMinX() + (flaeche.getWidth() - groesse[0]) / 2);
        stage.setY(flaeche.getMinY() + (flaeche.getHeight() - groesse[1]) / 2);
    }

    /** Hoechstzulaessige Mindestgroesse eines Fensters (1920 × 1080 bei 150 %). */
    public static final double MINDESTBREITE_GRENZE = 1200;
    public static final double MINDESTHOEHE_GRENZE = 640;

    private Fensterregeln() {
    }

    /** Stellt das Hauptfenster für eine ausdrückliche Navigation aus einem Nebenfenster wieder her. */
    public static void aktiviereHauptfenster(Stage haupt) {
        haupt.setIconified(false);
        haupt.toFront();
        haupt.requestFocus();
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

    public static Rectangle2D wiederherstellen(Rectangle2D lage, Rectangle2D haupt,
            List<Rectangle2D> bildschirme, Rectangle2D standard) {
        Rectangle2D arbeitsbereich = arbeitsbereichFuer(lage, haupt, bildschirme, standard);
        Rectangle2D rechteck = lage == null
                ? new Rectangle2D(arbeitsbereich.getMinX() + 40, arbeitsbereich.getMinY() + 60, 1080, 420)
                : lage;
        return inArbeitsbereich(rechteck, arbeitsbereich);
    }

    public static Rectangle2D arbeitsbereichFuer(Rectangle2D lage, Rectangle2D haupt,
            List<Rectangle2D> bildschirme, Rectangle2D standard) {
        Rectangle2D arbeitsbereich = besterBildschirm(lage, bildschirme);
        if (arbeitsbereich == null) arbeitsbereich = besterBildschirm(haupt, bildschirme);
        return arbeitsbereich == null ? standard : arbeitsbereich;
    }

    private static Rectangle2D besterBildschirm(Rectangle2D lage, List<Rectangle2D> bildschirme) {
        if (lage == null) return null;
        Rectangle2D bester = null;
        double groessteFlaeche = 0;
        for (Rectangle2D monitor : bildschirme) {
            double breite = Math.max(0, Math.min(monitor.getMaxX(), lage.getMaxX())
                    - Math.max(monitor.getMinX(), lage.getMinX()));
            double hoehe = Math.max(0, Math.min(monitor.getMaxY(), lage.getMaxY())
                    - Math.max(monitor.getMinY(), lage.getMinY()));
            if (breite * hoehe > groessteFlaeche) {
                groessteFlaeche = breite * hoehe;
                bester = monitor;
            }
        }
        return bester;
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
