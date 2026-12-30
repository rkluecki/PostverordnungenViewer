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

    /** Übergeordnete Ebene samt der Zeilen, deren Seitenbereich in ihr liegen muss (ORD-040.1: dritte Beziehung). */
    enum Eltern {
        HEFT("dbo.Heft", "HeftID", "des Hefts", "dbo.HeftEintrag", "HeftID", "Ein vorhandener Hefteintrag"),
        HEFTEINTRAG("dbo.HeftEintrag", "HeftEintragID", "des Hefteintrags",
                "dbo.Inhaltseinheit", "HeftEintragID", "Eine vorhandene Inhaltseinheit"),
        INHALTSEINHEIT("dbo.Inhaltseinheit", "InhaltseinheitID", "der Inhaltseinheit",
                "dbo.Inhaltseinheit", "ParentInhaltseinheitID", "Ein vorhandener Abschnitt");

        private final String tabelle;
        private final String schluessel;
        private final String bezug;
        private final String kindTabelle;
        private final String kindSpalte;
        private final String kindText;

        Eltern(String tabelle, String schluessel, String bezug, String kindTabelle, String kindSpalte, String kindText) {
            this.tabelle = tabelle;
            this.schluessel = schluessel;
            this.bezug = bezug;
            this.kindTabelle = kindTabelle;
            this.kindSpalte = kindSpalte;
            this.kindText = kindText;
        }
    }

    // Aufruf nach der Band- und Elternsperre, in derselben Schreibtransaktion.
    void pruefeEltern(Schreibvorgang v, Eltern ebene, int id) throws SQLException {
        var zeilen = v.leseAlleGesperrt(ebene.tabelle, SPALTEN, ebene.schluessel + " = ?", id);
        if (zeilen.size() != 1) {
            throw new FachlicheAblehnung("Der übergeordnete Datensatz fehlt oder ist nicht eindeutig.");
        }
        var eltern = gelesen(zeilen.getFirst());
        if (!eltern.enthaelt(this)) {
            throw new FachlicheAblehnung("Anfangs- und Endseite müssen innerhalb " + ebene.bezug
                    + " liegen (Seiten " + eltern.von + " bis " + eltern.ende() + ").");
        }
    }

    void pruefeKinder(Schreibvorgang v, Eltern ebene, int id) throws SQLException {
        for (String[] zeile : v.leseAlleGesperrt(ebene.kindTabelle, SPALTEN, ebene.kindSpalte + " = ?", id)) {
            var kind = gelesen(zeile);
            if (!enthaelt(kind)) {
                throw new FachlicheAblehnung(ebene.kindText + " (Seiten " + kind.von + " bis " + kind.ende()
                        + ") liegt außerhalb des neuen Bereichs. Bitte die Grenzen prüfen.");
            }
        }
    }
}
