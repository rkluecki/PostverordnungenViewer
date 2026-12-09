package de.kluecki.db.repository;

import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibvorgang;
import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.InhaltTabellenEintrag;
import de.kluecki.db.model.Inhaltstyp;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

public class InhaltseinheitRepository {

    public void insert(
            int heftEintragId,
            int lfdNr,
            String ueberschrift,
            int inhaltstypId,
            int seiteVon,
            Integer seiteBis,
            String bemerkung
    ) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.INHALT_ANLEGEN);
        String sql = """
            INSERT INTO Inhaltseinheit
            (HeftEintragID, LfdNr, Ueberschrift, InhaltstypID, SeiteVon, SeiteBis, Bemerkung, IstUnsicher, ErstelltAm, BandID, MappingIDVon, MappingIDBis)
            VALUES (?, ?, ?, ?, ?, ?, ?, 0, SYSDATETIME(), ?, ?, ?)
        """;

        // ORD-SEC-02b: Fehler werden weitergegeben; HeftEintrag wird gesperrt (Inhaltseinheit.HeftEintragID ohne FK).
        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_ANLEGEN,
                "Inhaltseinheit " + heftEintragId + "/" + lfdNr, v -> {
            int band = FachlicheSeitenreferenz.bandDesElternobjekts(v, "dbo.HeftEintrag", "HeftEintragID", heftEintragId);
            var referenz = FachlicheSeitenreferenz.aufloesen(v, band, seiteVon, seiteBis);
            try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {

                ps.setInt(1, heftEintragId);
                ps.setInt(2, lfdNr);
                ps.setString(3, ueberschrift);
                ps.setInt(4, inhaltstypId);
                ps.setInt(5, seiteVon);

                if (seiteBis == null) {
                    ps.setNull(6, java.sql.Types.INTEGER);
                } else {
                    ps.setInt(6, seiteBis);
                }

                ps.setString(7, bemerkung);
                ps.setInt(8, band);
                referenz.binde(ps, 9);

                Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Inhaltseinheit anlegen");
            }
            v.detail("neu: " + ueberschrift + ", Seiten " + seiteVon + "-" + seiteBis);
            return null;
        });
    }

    public Integer findInhaltstypIdByName(String name) {

        String sql = LeseAbfrage.INHALTSTYP_ID_NACH_BEZEICHNUNG.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, name);

            ResultSet rs = ps.executeQuery();

            if (rs.next()) {
                return rs.getInt("InhaltstypID");
            }

        } catch (Exception ex) {
            ex.printStackTrace();
        }

        return null;
    }

    public List<InhaltTabellenEintrag> findByHeftEintragId(int heftEintragId) {

        List<InhaltTabellenEintrag> liste = new ArrayList<>();

        String sql = LeseAbfrage.INHALTSEINHEIT_NACH_HEFTEINTRAG.sql();

        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement ps = con.prepareStatement(sql)) {

            ps.setInt(1, heftEintragId);

            ResultSet rs = ps.executeQuery();

            while (rs.next()) {
                String nr = String.valueOf(rs.getInt("LfdNr"));
                String titel = rs.getString("Ueberschrift");

                int seiteVon = rs.getInt("SeiteVon");
                Integer seiteBis = (Integer) rs.getObject("SeiteBis");

                String seite;
                if (seiteBis == null || seiteBis == seiteVon) {
                    seite = String.valueOf(seiteVon);
                } else {
                    seite = seiteVon + "-" + seiteBis;
                }

                int inhaltstypId = rs.getInt("InhaltstypID");
                String typ = rs.getString("Typ");
                String beschreibung = rs.getString("Bemerkung");
                String gebiet = rs.getString("Gebiet");
                String bandJahr = String.valueOf(rs.getInt("BandJahr"));

                Inhaltstyp typObj = new Inhaltstyp(inhaltstypId, typ);

                liste.add(new InhaltTabellenEintrag(
                        nr,
                        titel,
                        seite,
                        typObj,
                        beschreibung,
                        gebiet,
                        bandJahr,
                        seiteVon,
                        seiteBis
                ));
            }

        } catch (Exception ex) {
            ex.printStackTrace();
        }

        return liste;
    }

    public void deleteByHeftEintragIdUndLfdNr(int heftEintragId, int lfdNr) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.INHALT_LOESCHEN);

        String sql = """
        DELETE FROM Inhaltseinheit
        WHERE HeftEintragID = ? AND LfdNr = ?
    """;

        // Abhaengige Kindzeilen (Person/Ort/Begriff/Koerperschaft, Unterinhalte) verhindert der FK (NO ACTION);
        // der Fehler wird weitergegeben (ORD-053).
        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_LOESCHEN,
                "Inhaltseinheit " + heftEintragId + "/" + lfdNr, v -> {
            v.vorher("dbo.Inhaltseinheit", "HeftEintragID = ? AND LfdNr = ?", heftEintragId, lfdNr);
            try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {

                ps.setInt(1, heftEintragId);
                ps.setInt(2, lfdNr);

                Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Inhaltseinheit loeschen");
            }
            return null;
        });
    }

    public void update(
            int heftEintragId,
            int lfdNr,
            String ueberschrift,
            int inhaltstypId,
            int seiteVon,
            Integer seiteBis,
            String bemerkung
         ) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.INHALT_AENDERN);

        String sql = """
        UPDATE Inhaltseinheit
        SET Ueberschrift = ?,
            InhaltstypID = ?,
            SeiteVon = ?,
            SeiteBis = ?,
            Bemerkung = ?, BandID = ?, MappingIDVon = ?, MappingIDBis = ?
        WHERE HeftEintragID = ? AND LfdNr = ? AND BandID = ?
    """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_AENDERN,
                 "Inhaltseinheit " + heftEintragId + "/" + lfdNr, v -> {
            int band = FachlicheSeitenreferenz.bandDesElternobjekts(v, "dbo.HeftEintrag", "HeftEintragID", heftEintragId);
            var referenz = FachlicheSeitenreferenz.aufloesen(v, band, seiteVon, seiteBis);
            v.vorher("dbo.Inhaltseinheit", "HeftEintragID = ? AND LfdNr = ?", heftEintragId, lfdNr);
            try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {

                ps.setString(1, ueberschrift);
                ps.setInt(2, inhaltstypId);
                ps.setInt(3, seiteVon);

                if (seiteBis == null) {
                    ps.setNull(4, java.sql.Types.INTEGER);
                } else {
                    ps.setInt(4, seiteBis);
                }

                ps.setString(5, bemerkung);

                ps.setInt(6, band);
                referenz.binde(ps, 7);
                ps.setInt(9, heftEintragId);
                ps.setInt(10, lfdNr);
                ps.setInt(11, band);

                Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Inhaltseinheit aendern");
            }
            return null;
        });
    }
}