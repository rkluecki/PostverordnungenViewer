package de.kluecki.db.repository;

import de.kluecki.db.DatabaseConnection;
import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibschutz;
import de.kluecki.ordinata.security.Schreibvorgang;

import de.kluecki.db.model.Heft;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class HeftRepository {

    // ORD-SEC-01a.3 (E4): keine langlebige Verbindung mehr. Jede Methode oeffnet ueber
    // DatabaseConnection eine vollstaendig gepruefte Verbindung (Identitaet und Rechte) und
    // schliesst Connection, Statement und ResultSet per try-with-resources.

    public List<Heft> findByBand(int bandID) {
        try {
            return ladeHefte(bandID);
        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
            return List.of();
        }
    }

    public List<Heft> ladeHefte(int bandID) throws SQLException {
        List<Heft> liste = new ArrayList<>();

        String sql = LeseAbfrage.HEFT_NACH_BAND.sql();

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setInt(1, bandID);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    Heft h = new Heft();

                    h.setHeftID(rs.getInt("HeftID"));
                    h.setBandID(rs.getInt("BandID"));
                    h.setHeftNummer(rs.getString("HeftNummer"));
                    h.setTitel(rs.getString("Titel"));

                    if (rs.getDate("AusgabeDatum") != null) {
                        h.setAusgabeDatum(rs.getDate("AusgabeDatum").toLocalDate());
                    }

                    h.setSeiteVon(rs.getInt("SeiteVon"));
                    h.setSeiteBis(rs.getInt("SeiteBis"));
                    h.setOrt(rs.getString("Ort"));
                    h.setBemerkung(rs.getString("Bemerkung"));
                    h.setSortierung(rs.getInt("Sortierung"));
                    h.setIstAktiv(rs.getBoolean("IstAktiv"));

                    liste.add(h);
                }
            }
        }

        return liste;
    }

    public void insert(Heft heft) {
        insert(heft, null);
    }

    /**
     * Legt ein Heft an. ORD-NAV-04 Schritt 7 (D1): Die Überschneidungsprüfung läuft im Schreibvorgang nach der
     * Bandsperre gegen die gesperrt gelesenen übrigen Hefte des Bands.
     *
     * @param bestaetigung ORD-NAV-04.4 (R1): die vom Nutzer bestätigten Übergangsseiten
     *                     ({@link Heftueberschneidung.Ergebnis#bestaetigung()} der Rückfrage) oder {@code null}
     */
    public void insert(Heft heft, String bestaetigung) {
        Schreibschutz.pruefe(Schreibeinstieg.HEFT_ANLEGEN);
        String sql = """
            INSERT INTO dbo.Heft
                (BandID, HeftNummer, Titel, AusgabeDatum,
                 SeiteVon, SeiteBis, Ort,Bemerkung, Sortierung, IstAktiv, MappingIDVon, MappingIDBis)
            VALUES
                (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

        // ORD-SEC-02b: Fehler werden weitergegeben; Band wird gegen gleichzeitiges Loeschen gesperrt (kein FK).
        Schreibvorgang.ausfuehren(Schreibeinstieg.HEFT_ANLEGEN,
                "Heft " + heft.getHeftNummer() + " in Band " + heft.getBandID(), v -> {
            Integer von = seitenangabe(heft.getSeiteVon());
            Integer bis = seitenangabe(heft.getSeiteBis());
            var referenz = FachlicheSeitenreferenz.aufloesen(v, heft.getBandID(), von, bis);
            pruefeUeberschneidung(v, heft.getBandID(), 0, von, bis, bestaetigung);
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {
                stmt.setInt(1, heft.getBandID());
                stmt.setString(2, heft.getHeftNummer());
                stmt.setString(3, heft.getTitel());

                if (heft.getAusgabeDatum() != null) {
                    stmt.setDate(4, java.sql.Date.valueOf(heft.getAusgabeDatum()));
                } else {
                    stmt.setNull(4, java.sql.Types.DATE);
                }

                FachlicheSeitenreferenz.bindeZahl(stmt, 5, von);
                FachlicheSeitenreferenz.bindeZahl(stmt, 6, bis);
                stmt.setString(7, heft.getOrt());
                stmt.setString(8, heft.getBemerkung());
                stmt.setInt(9, heft.getSortierung());
                stmt.setBoolean(10, heft.isIstAktiv());
                referenz.binde(stmt, 11);

                Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Heft anlegen");
            }
            v.detail("neu: Seiten " + heft.getSeiteVon() + "-" + heft.getSeiteBis() + ", Ort " + heft.getOrt());
            return null;
        });
    }

    public void update(Heft heft) {
        update(heft, null);
    }

    /**
     * Ändert ein Heft. ORD-NAV-04 Schritt 7 (D1, D1d): Ist der gespeicherte wirksame Bereich (unter Sperre gelesen)
     * unverändert, entfällt die Überschneidungsprüfung; ein bestehender Altkonflikt bleibt dann unverändert.
     *
     * @param bestaetigung ORD-NAV-04.4 (R1): die vom Nutzer bestätigten Übergangsseiten oder {@code null}
     */
    public void update(Heft heft, String bestaetigung) {
        Schreibschutz.pruefe(Schreibeinstieg.HEFT_AENDERN);

        String sql = """
           UPDATE dbo.Heft
           SET HeftNummer = ?,
               AusgabeDatum = ?,
               SeiteVon = ?,
               SeiteBis = ?,
               Ort = ?,
               Sortierung = ?,
               IstAktiv = ?, MappingIDVon = ?, MappingIDBis = ?
           WHERE HeftID = ? AND BandID = ?
        """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.HEFT_AENDERN, "Heft " + heft.getHeftID(), v -> {
            int band = FachlicheSeitenreferenz.bandDesElternobjekts(v, "dbo.Heft", "HeftID", heft.getHeftID());
            if (heft.getBandID() > 0 && band != heft.getBandID()) {
                throw new Schreibvorgang.FachlicheAblehnung("Das Heft gehoert zu einem anderen Band.");
            }
            Integer von = seitenangabe(heft.getSeiteVon());
            Integer bis = seitenangabe(heft.getSeiteBis());
            var referenz = FachlicheSeitenreferenz.aufloesen(v, band, von, bis);
            var gespeichert = v.leseAlleGesperrt("dbo.Heft", SEITENSPALTEN, "HeftID = ?", heft.getHeftID());
            if (gespeichert.size() != 1) {
                throw new Schreibvorgang.FachlicheAblehnung("Das Heft ist nicht (mehr) vorhanden.");
            }
            if (Heftueberschneidung.unveraendert(zahl(gespeichert.getFirst()[0]), zahl(gespeichert.getFirst()[1]),
                    von, bis)) {
                v.detail("Seitenbereich unveraendert: keine Ueberschneidungspruefung (D1d)");
            } else {
                pruefeUeberschneidung(v, band, heft.getHeftID(), von, bis, bestaetigung);
            }
            new Seitenbereich(heft.getSeiteVon(), heft.getSeiteBis()).pruefeKinder(v, Seitenbereich.Eltern.HEFT, heft.getHeftID());
            v.vorher("dbo.Heft", "HeftID = ?", heft.getHeftID());
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

                stmt.setString(1, heft.getHeftNummer());

                if (heft.getAusgabeDatum() != null) {
                    stmt.setDate(2, java.sql.Date.valueOf(heft.getAusgabeDatum()));
                } else {
                    stmt.setNull(2, java.sql.Types.DATE);
                }

                FachlicheSeitenreferenz.bindeZahl(stmt, 3, von);
                FachlicheSeitenreferenz.bindeZahl(stmt, 4, bis);
                stmt.setString(5, heft.getOrt());
                stmt.setInt(6, heft.getSortierung());

                stmt.setBoolean(7, heft.isIstAktiv());
                referenz.binde(stmt, 8);
                stmt.setInt(10, heft.getHeftID());
                stmt.setInt(11, band);
                Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Heft aendern (HeftID " + heft.getHeftID() + ")");
            }
            return null;
        });
    }

    private static Integer seitenangabe(int position) {
        return position == 0 ? null : position;
    }

    private static final List<String> SEITENSPALTEN = List.of("SeiteVon", "SeiteBis");
    private static final List<String> UEBERSCHNEIDUNGSSPALTEN = List.of("HeftID", "HeftNummer", "SeiteVon", "SeiteBis");

    private static Integer zahl(String wert) {
        return wert == null ? null : Integer.valueOf(wert.trim());
    }

    /**
     * ORD-NAV-04 Schritt 7 (D1): sperrt die übrigen Hefte des Bands bis Transaktionsende und ordnet den neuen Bereich
     * nach {@link Heftueberschneidung#pruefe} ein. Sperren werden immer abgelehnt, auch mit Bestätigung;
     * Übergangsseiten nur, wenn die Bestätigung genau die jetzt unter Sperre ermittelten nennt (ORD-NAV-04.4, R1);
     * bei neuen oder geänderten Konflikten ist eine erneute Bestätigung nötig. Aufruf nach der Bandsperre
     * ({@code FachlicheSeitenreferenz.aufloesen}).
     */
    static void pruefeUeberschneidung(Schreibvorgang v, int band, int heftId, Integer von, Integer bis,
                                      String bestaetigung) throws SQLException {
        if (von == null) return;   // Hefte ohne Anfangsseite werden nicht eingeordnet (NAV-03, 5.3)
        List<Heftueberschneidung.Heftbereich> andere = new ArrayList<>();
        for (String[] zeile : v.leseAlleGesperrt("dbo.Heft", UEBERSCHNEIDUNGSSPALTEN, "BandID = ? AND HeftID <> ?",
                band, heftId)) {
            andere.add(Heftueberschneidung.Heftbereich.aus(Integer.parseInt(zeile[0].trim()), zeile[1],
                    zahl(zeile[2]), zahl(zeile[3])));
        }
        var ergebnis = Heftueberschneidung.pruefe(von, bis == null ? von : bis, andere);
        if (ergebnis.gesperrt()) {
            throw new Schreibvorgang.FachlicheAblehnung(ergebnis.sperrmeldung());
        }
        if (ergebnis.brauchtBestaetigung()) {
            if (bestaetigung == null) {
                throw new Schreibvorgang.FachlicheAblehnung(ergebnis.fehlendeBestaetigung());
            }
            if (!ergebnis.bestaetigtDurch(bestaetigung)) {
                throw new Schreibvorgang.FachlicheAblehnung(ergebnis.geaenderteBestaetigung());
            }
            v.detail("Uebergangsseite bestaetigt: " + ergebnis.nachweis());
        }
    }

    public boolean hatHefteZuBand(int bandId) {

        String sql = LeseAbfrage.HEFT_ANZAHL_ZU_BAND.sql();

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setInt(1, bandId);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1) > 0;
                }
            }

        } catch (SQLException e) {
            // ORD-SEC-02b (ORD-006): fail closed - ohne bestimmtes Ergebnis kein Loeschen
            throw new IllegalStateException("Hefte zum Band konnten nicht geprueft werden.", e);
        }

        throw new IllegalStateException("Hefte zum Band konnten nicht geprueft werden (keine Ergebniszeile).");
    }

    /**
     * Loescht ein Heft nur, wenn keine HeftEintraege existieren. Die Pruefung erfolgt in derselben
     * Anweisung mit Bereichssperre (gegen gleichzeitiges Anlegen) und haengt nicht vom Fremdschluessel ab.
     */
    public void delete(int heftId) throws SQLException {
        Schreibschutz.pruefe(Schreibeinstieg.HEFT_LOESCHEN);
        String sql = """
        DELETE FROM dbo.Heft
        WHERE HeftID = ?
          AND NOT EXISTS (SELECT 1 FROM dbo.HeftEintrag WITH (UPDLOCK, HOLDLOCK) WHERE HeftID = ?)
    """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.HEFT_LOESCHEN, "Heft " + heftId, v -> {
            if (v.vorher("dbo.Heft", "HeftID = ?", heftId) != 1) {
                throw new Schreibvorgang.FachlicheAblehnung("Das Heft ist nicht (mehr) vorhanden.");
            }
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {
                stmt.setInt(1, heftId);
                stmt.setInt(2, heftId);
                if (stmt.executeUpdate() != 1) {
                    throw new Schreibvorgang.FachlicheAblehnung(
                            "Das Heft hat HeftEintraege und wurde nicht geloescht.");
                }
            }
            return null;
        });
    }

    public Heft findById(int heftId) throws Exception {

        String sql = LeseAbfrage.HEFT_NACH_ID.sql();

        try (Connection connection = DatabaseConnection.getConnection();
             var ps = connection.prepareStatement(sql)) {

            ps.setInt(1, heftId);

            try (var rs = ps.executeQuery()) {

                if (rs.next()) {

                    Heft heft = new Heft();

                    heft.setHeftID(rs.getInt("HeftID"));
                    heft.setBandID(rs.getInt("BandID"));
                    heft.setHeftNummer(rs.getString("HeftNummer"));
                    heft.setAusgabeDatum(rs.getDate("AusgabeDatum") != null
                            ? rs.getDate("AusgabeDatum").toLocalDate()
                            : null);
                    heft.setOrt(rs.getString("Ort"));
                    heft.setSeiteVon(rs.getInt("SeiteVon"));
                    heft.setSeiteBis(rs.getInt("SeiteBis"));

                    return heft;
                }
            }
        }

        return null;
    }
}