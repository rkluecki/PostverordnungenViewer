package de.kluecki.db.repository;

import de.kluecki.ordinata.security.Schreibvorgang;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;

/** Loest Positionsangaben innerhalb des bereits laufenden Schreibvorgangs zu stabilen Seiten auf. */
record FachlicheSeitenreferenz(Integer von, Integer bis) {

    /** Elternobjekte mit Bandbezug; Tabelle und Schluessel werden nie aus Eingaben gebildet. */
    private static final java.util.Map<String, String> ELTERNOBJEKTE = java.util.Map.of(
            "dbo.Heft", "HeftID", "dbo.HeftEintrag", "HeftEintragID");

    /**
     * ORD-DATA-01d.4c (P3): einheitliche Sperrreihenfolge wie in den Mapping-Pfaden. Zuerst wird der Band ermittelt
     * und gesperrt (Unterabfrage ohne gehaltene Zeilensperre), danach das Elternobjekt gesperrt und unter beiden Sperren
     * gegengeprueft. So haelt kein Schreibvorgang eine Elternzeile, waehrend er auf die Bandsperre wartet.
     */
    static int bandDesElternobjekts(Schreibvorgang v, String tabelle, String schluessel, int id)
            throws SQLException {
        if (!schluessel.equals(ELTERNOBJEKTE.get(tabelle))) {
            throw new IllegalArgumentException("Kein freigegebenes Elternobjekt: " + tabelle + "." + schluessel);
        }
        String bandDesObjekts = "(SELECT e.BandID FROM " + tabelle + " e WHERE e." + schluessel + " = ?)";
        var gesperrterBand = v.leseGesperrt("dbo.Quelle", "QuelleID", "QuelleID = " + bandDesObjekts, id);
        if (!gesperrterBand.vorhanden() || gesperrterBand.wert() == null) {
            throw new Schreibvorgang.FachlicheAblehnung("Das uebergeordnete Objekt hat keinen gueltigen Bandbezug.");
        }
        var band = v.leseGesperrt(tabelle, "BandID", schluessel + " = ?", id);
        if (!band.vorhanden() || band.wert() == null) {
            throw new Schreibvorgang.FachlicheAblehnung("Das uebergeordnete Objekt hat keinen gueltigen Bandbezug.");
        }
        int bandId = Integer.parseInt(gesperrterBand.wert().trim());
        if (bandId != Integer.parseInt(band.wert().trim())) {
            throw new Schreibvorgang.FachlicheAblehnung("Der Bandbezug hat sich waehrend der Bearbeitung geaendert. "
                    + "Bitte neu laden.");
        }
        return bandId;
    }

    static FachlicheSeitenreferenz aufloesen(Schreibvorgang v, int band, Integer von, Integer bis)
            throws SQLException {
        v.sichereBand(band);
        if ((von == null && bis != null) || (von != null && von < 1)
                || (bis != null && (bis < 1 || (von != null && von > bis)))) {
            throw new Schreibvorgang.FachlicheAblehnung("Der Seitenbereich ist ungueltig.");
        }
        if (von == null || v.sperreUndZaehle("dbo.SeitenMapping", "BandID = ?", band) == 0) {
            return new FachlicheSeitenreferenz(null, null);
        }
        return new FachlicheSeitenreferenz(mappingId(v, band, von),
                bis == null ? null : mappingId(v, band, bis));
    }

    private static int mappingId(Schreibvorgang v, int band, int position) throws SQLException {
        var seite = v.leseGesperrt("dbo.SeitenMapping", "MappingID", "BandID = ? AND BildIndex = ?", band, position);
        if (!seite.vorhanden() || seite.wert() == null) {
            throw new Schreibvorgang.FachlicheAblehnung("Die Seite " + position + " ist im Band nicht gemappt.");
        }
        return Integer.parseInt(seite.wert());
    }

    void binde(PreparedStatement stmt, int ersterParameter) throws SQLException {
        bindeZahl(stmt, ersterParameter, von);
        bindeZahl(stmt, ersterParameter + 1, bis);
    }

    static void bindeZahl(PreparedStatement stmt, int parameter, Integer wert) throws SQLException {
        if (wert == null) {
            stmt.setNull(parameter, Types.INTEGER);
        } else {
            stmt.setInt(parameter, wert);
        }
    }
}
