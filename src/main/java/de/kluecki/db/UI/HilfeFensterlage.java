package de.kluecki.db.UI;

import javafx.geometry.Rectangle2D;

import java.util.Optional;

/**
 * ORD-R10.4.5c: Lage und Fensterzustand der Kurzhilfe. Dauerhaft gespeichert wird sie über den geprüften
 * Fensterzustandsspeicher der Anwendung (Version 4); hier liegt nur der Sitzungsstand. Keine eigene
 * Dateischreibstelle.
 */
public final class HilfeFensterlage {
    /** navigationsbreite in px; 0 = Standardbreite (ORD-R10.4.5bc.1). */
    public record Lage(Rectangle2D rechteck, boolean maximiert, double navigationsbreite) {}

    private static final HilfeFensterlage SITZUNG = new HilfeFensterlage();
    private Lage lage;

    HilfeFensterlage() {
    }

    public static HilfeFensterlage sitzung() {
        return SITZUNG;
    }

    public synchronized Optional<Lage> lade() {
        return Optional.ofNullable(lage);
    }

    public synchronized void speichere(Lage neu) {
        if (neu != null && neu.rechteck() != null && neu.rechteck().getWidth() > 0 && neu.rechteck().getHeight() > 0) {
            lage = neu;
        }
    }
}
