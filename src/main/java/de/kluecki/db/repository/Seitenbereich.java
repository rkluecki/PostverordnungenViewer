package de.kluecki.db.repository;

import de.kluecki.ordinata.security.Schreibvorgang;
import de.kluecki.ordinata.security.Schreibvorgang.FachlicheAblehnung;

import java.sql.SQLException;
import java.util.List;

/** Eine fehlende Endseite bezeichnet eine einzelne Seite. */
public record Seitenbereich(int von, Integer bis) {
    private static final List<String> SPALTEN = List.of("SeiteVon", "SeiteBis");

    public int ende() {
        return bis == null ? von : bis;
    }

    public boolean enthaelt(Seitenbereich kind) {
        return von > 0 && von <= kind.von && kind.von <= kind.ende() && kind.ende() <= ende();
    }

    public boolean ueberschneidet(Seitenbereich anderer) {
        return von < anderer.ende() && ende() > anderer.von;
    }

    private static Seitenbereich gelesen(String[] zeile) throws FachlicheAblehnung {
        if (zeile[0] == null) {
            throw new FachlicheAblehnung("Die Anfangsseite fehlt. Bitte den gespeicherten Bereich prüfen.");
        }
        return new Seitenbereich(Integer.parseInt(zeile[0]), zeile[1] == null ? null : Integer.valueOf(zeile[1]));
    }

    // Aufruf nach der Band- und Elternsperre, in derselben Schreibtransaktion.
    void pruefeEltern(Schreibvorgang v, boolean inHeft, int id) throws SQLException {
        var zeilen = inHeft
                ? v.leseAlleGesperrt("dbo.Heft", SPALTEN, "HeftID = ?", id)
                : v.leseAlleGesperrt("dbo.HeftEintrag", SPALTEN, "HeftEintragID = ?", id);
        if (zeilen.size() != 1) {
            throw new FachlicheAblehnung("Der übergeordnete Datensatz fehlt oder ist nicht eindeutig.");
        }
        var eltern = gelesen(zeilen.getFirst());
        if (!eltern.enthaelt(this)) {
            String bezug = inHeft ? "des Hefts" : "des Hefteintrags";
            throw new FachlicheAblehnung("Anfangs- und Endseite müssen innerhalb " + bezug
                    + " liegen (Seiten " + eltern.von + " bis " + eltern.ende() + ").");
        }
    }

    void pruefeKinder(Schreibvorgang v, boolean heft, int id) throws SQLException {
        var zeilen = heft
                ? v.leseAlleGesperrt("dbo.HeftEintrag", SPALTEN, "HeftID = ?", id)
                : v.leseAlleGesperrt("dbo.Inhaltseinheit", SPALTEN, "HeftEintragID = ?", id);
        for (String[] zeile : zeilen) {
            var kind = gelesen(zeile);
            if (!enthaelt(kind)) {
                throw new FachlicheAblehnung((heft ? "Ein vorhandener Hefteintrag" : "Eine vorhandene Inhaltseinheit")
                        + " (Seiten " + kind.von + " bis " + kind.ende()
                        + ") liegt außerhalb des neuen Bereichs. Bitte die Grenzen prüfen.");
            }
        }
    }
}
