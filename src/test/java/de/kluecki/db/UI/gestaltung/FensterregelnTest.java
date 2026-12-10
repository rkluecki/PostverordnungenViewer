package de.kluecki.db.UI.gestaltung;

import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** ORD-R03: Fensterregeln als reine Rechteckrechnung (ohne JavaFX-Toolkit). */
class FensterregelnTest {

    /** 1920 × 1080 bei 150 %: logischer Arbeitsbereich ca. 1280 × 680. */
    private static final Rectangle2D ARBEITSBEREICH_150 = new Rectangle2D(0, 0, 1280, 680);

    @Test
    void groesseWirdAufArbeitsbereichBegrenzt() {
        assertArrayEquals(new double[] {1280, 680},
                Fensterregeln.begrenzteGroesse(1550, 850, ARBEITSBEREICH_150));
        assertArrayEquals(new double[] {760, 600},
                Fensterregeln.begrenzteGroesse(760, 600, ARBEITSBEREICH_150));
    }

    @Test
    void fensterWirdInDenArbeitsbereichVerschoben() {
        Rectangle2D r = Fensterregeln.inArbeitsbereich(
                new Rectangle2D(1000, 500, 600, 400), ARBEITSBEREICH_150);
        assertEquals(new Rectangle2D(680, 280, 600, 400), r);
    }

    @Test
    void fensterAufZweitemMonitorBleibtDort() {
        Rectangle2D zweiter = new Rectangle2D(1280, 0, 1280, 680);
        Rectangle2D r = Fensterregeln.inArbeitsbereich(new Rectangle2D(1400, 100, 800, 500), zweiter);
        assertEquals(new Rectangle2D(1400, 100, 800, 500), r);
    }

    @Test
    void zuGrossesFensterWirdVerkleinertUndAnDenUrsprungGesetzt() {
        Rectangle2D r = Fensterregeln.inArbeitsbereich(
                new Rectangle2D(-50, -20, 1550, 950), ARBEITSBEREICH_150);
        assertEquals(new Rectangle2D(0, 0, 1280, 680), r);
    }

    @Test
    void mindestgroesseHoechstens1200x640() {
        assertArrayEquals(new double[] {1200, 640}, Fensterregeln.zulaessigeMindestgroesse(1250, 700));
        assertArrayEquals(new double[] {800, 500}, Fensterregeln.zulaessigeMindestgroesse(800, 500));
    }
    @org.junit.jupiter.api.Test
    void fehlenderZweitmonitorFaelltAufHauptfensterMonitorZurueck() {
        Rectangle2D links = new Rectangle2D(-1200, 0, 1200, 680);
        Rectangle2D rechts = new Rectangle2D(0, 0, 1280, 680);
        var gespeicherteLage = new Rectangle2D(2000, 200, 900, 600);
        var hauptlage = new Rectangle2D(-1000, 10, 800, 600);
        var ziel = Fensterregeln.wiederherstellen(gespeicherteLage, hauptlage, java.util.List.of(links, rechts), rechts);
        org.junit.jupiter.api.Assertions.assertTrue(links.contains(ziel));
    }
}