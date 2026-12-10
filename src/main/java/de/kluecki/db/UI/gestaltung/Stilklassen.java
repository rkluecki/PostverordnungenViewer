package de.kluecki.db.UI.gestaltung;

import javafx.scene.Node;

import java.util.Collection;

/**
 * ORD-R03: Namen der Style-Klassen aus {@code ordinata.css}. Java vergibt nur diese Klassen,
 * keine Farbwerte (Designhandbuch §1.2).
 */
public final class Stilklassen {

    public static final String FENSTERTITEL = "ord-fenstertitel";
    public static final String BEREICHSTITEL = "ord-bereichstitel";
    public static final String FELDTITEL = "ord-feldtitel";
    public static final String HINWEIS = "ord-hinweis";
    public static final String KURSIV = "ord-kursiv";
    public static final String OCR_TEXT = "ord-ocr-text";
    public static final String PRIMAER = "ord-primaer";
    public static final String SEGMENT = "ord-segment";
    public static final String WERKZEUGLEISTE = "ord-werkzeugleiste";
    public static final String TABELLE = "ord-tabelle";
    public static final String FORMULAR = "ord-formular";
    public static final String GEPLANT = "ord-geplant";
    public static final String GEPLANT_ETIKETT = "ord-geplant-etikett";

    public static final String ZEILE_FEHLER = "ord-zeile-fehler";
    public static final String ZEILE_AKTUELL = "ord-zeile-aktuell";

    private Stilklassen() {
    }

    /** Fuegt Klassen hinzu, ohne Doppelungen zu erzeugen. */
    public static void setze(Node knoten, String... klassen) {
        for (String klasse : klassen) {
            if (!knoten.getStyleClass().contains(klasse)) {
                knoten.getStyleClass().add(klasse);
            }
        }
    }

    /**
     * Wechselnde Zustandsklasse (z. B. in wiederverwendeten Tabellenzellen): entfernt alle
     * Klassen aus {@code gruppe} und setzt danach {@code aktiv}, sofern nicht {@code null}.
     */
    public static void wechsle(Node knoten, Collection<String> gruppe, String aktiv) {
        knoten.getStyleClass().removeAll(gruppe);
        if (aktiv != null) {
            knoten.getStyleClass().add(aktiv);
        }
    }
}
