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
            new Seitenbereich(heft.getSeiteVon(), heft.getSeiteBis()).pruefeKinder(v, true, heft.getHeftID());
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