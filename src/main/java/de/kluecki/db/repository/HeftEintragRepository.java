/*
 * Neue Zielstruktur / Repository
 *
 * Zweck:
 * Zugriff auf HeftEintrag Daten.
 *
 * Rolle im Projekt:
 * Zentrale Datenstruktur der neuen Architektur.
 *
 * Später:
 * Soll die alte Veröffentlichungslogik ablösen.
 */

package de.kluecki.db.repository;

import de.kluecki.db.DatabaseConnection;
import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibvorgang;
import de.kluecki.db.model.HeftEintrag;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import de.kluecki.db.model.HeftEintragTyp;

public class HeftEintragRepository {

    // ORD-SEC-01a.3 (E4): keine langlebige Verbindung mehr. Jede Methode oeffnet ueber
    // DatabaseConnection eine vollstaendig gepruefte Verbindung (Identitaet und Rechte) und
    // schliesst Connection, Statement und ResultSet per try-with-resources.

    public List<HeftEintrag> findByHeft(int heftID) {

        List<HeftEintrag> liste = new ArrayList<>();

        String sql = LeseAbfrage.HEFTEINTRAG_NACH_HEFT.sql();

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {

            ps.setInt(1, heftID);

            try (ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {

                    HeftEintrag he = new HeftEintrag();

                    he.setHeftEintragID(rs.getInt("HeftEintragID"));
                    he.setHeftID(rs.getInt("HeftID"));
                    he.setHeftEintragTypID(rs.getInt("HeftEintragTypID"));
                    he.setTypBezeichnung(rs.getString("TypBezeichnung"));

                    he.setNro(rs.getString("Nro"));
                    he.setTitel(rs.getString("Titel"));

                    Date d = rs.getDate("Datum");

                    if (d != null) {
                        he.setDatum(d.toLocalDate());
                    }

                    he.setSeiteVon(rs.getInt("SeiteVon"));

                    int seiteBis = rs.getInt("SeiteBis");

                    if (!rs.wasNull()) {
                        he.setSeiteBis(seiteBis);
                    }

                    he.setSortierung(rs.getInt("Sortierung"));

                    he.setBemerkung(rs.getString("Bemerkung"));

                    he.setForschungsnotiz(rs.getString("Forschungsnotiz"));

                    he.setIstAktiv(rs.getBoolean("IstAktiv"));

                    liste.add(he);
                }
            }

        } catch (SQLException e) {
            throw de.kluecki.db.Lesefehler.alsAusnahme("Hefteinträge", e);
        }

        return liste;
    }

    public void insert(HeftEintrag eintrag) throws Exception {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HEFTEINTRAG_ANLEGEN);

        String sql = """
            INSERT INTO HeftEintrag
            (HeftID, HeftEintragTypID, Nro, Titel, Datum, SeiteVon, SeiteBis, Forschungsnotiz, BandID, MappingIDVon, MappingIDBis)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.HEFTEINTRAG_ANLEGEN,  "HeftEintrag in Heft " + eintrag.getHeftID(), v -> {
            int band = bandDesHefts(v, eintrag);
            var referenz = FachlicheSeitenreferenz.aufloesen(v, band, eintrag.getSeiteVon(), eintrag.getSeiteBis());
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {
                stmt.setInt(1, eintrag.getHeftID());
                stmt.setInt(2, eintrag.getHeftEintragTypID());
                stmt.setString(3, eintrag.getNro());
                stmt.setString(4, eintrag.getTitel());

                if (eintrag.getDatum() != null) {
                    stmt.setDate(5, java.sql.Date.valueOf(eintrag.getDatum()));
                } else {
                    stmt.setNull(5, java.sql.Types.DATE);
                }

                stmt.setInt(6, eintrag.getSeiteVon());
                FachlicheSeitenreferenz.bindeZahl(stmt, 7, eintrag.getSeiteBis());
                stmt.setString(8, eintrag.getForschungsnotiz());
                stmt.setInt(9, band);
                referenz.binde(stmt, 10);

                Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "HeftEintrag anlegen");
            }
            v.detail("neu: Titel " + eintrag.getTitel() + ", Seiten " + eintrag.getSeiteVon() + "-" + eintrag.getSeiteBis());
            return null;
        });
    }

    public void update(HeftEintrag eintrag) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HEFTEINTRAG_AENDERN);

        String sql = """
            UPDATE dbo.HeftEintrag
            SET HeftID = ?,
                HeftEintragTypID = ?,
                Nro = ?,
                Titel = ?,
                Datum = ?,
                SeiteVon = ?,
                SeiteBis = ?,
                Forschungsnotiz = ?, BandID = ?, MappingIDVon = ?, MappingIDBis = ?
            WHERE HeftEintragID = ? AND BandID = ?
            """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.HEFTEINTRAG_AENDERN, "HeftEintrag " + eintrag.getHeftEintragID(), v -> {
            int band = bandDesHefts(v, eintrag);
            var bestand = v.leseGesperrt("dbo.HeftEintrag", "BandID", "HeftEintragID = ?", eintrag.getHeftEintragID());
            if (!bestand.vorhanden() || bestand.wert() == null) {
                throw new Schreibvorgang.FachlicheAblehnung("Der HeftEintrag ist nicht mehr vorhanden oder hat keinen Bandbezug.");
            }
            if (Integer.parseInt(bestand.wert().trim()) != band) {
                throw new Schreibvorgang.FachlicheAblehnung("Ein HeftEintrag kann nicht in einen anderen Band verschoben werden.");
            }
            var referenz = FachlicheSeitenreferenz.aufloesen(v, band, eintrag.getSeiteVon(), eintrag.getSeiteBis());
            new Seitenbereich(eintrag.getSeiteVon(), eintrag.getSeiteBis())
                    .pruefeKinder(v, Seitenbereich.Eltern.HEFTEINTRAG, eintrag.getHeftEintragID());
            v.vorher("dbo.HeftEintrag", "HeftEintragID = ?", eintrag.getHeftEintragID());
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

            stmt.setInt(1, eintrag.getHeftID());
            stmt.setInt(2, eintrag.getHeftEintragTypID());

            stmt.setString(3, eintrag.getNro());
            stmt.setString(4, eintrag.getTitel());

            if (eintrag.getDatum() != null) {
                stmt.setDate(5, Date.valueOf(eintrag.getDatum()));
            } else {
                stmt.setNull(5, Types.DATE);
            }

            stmt.setInt(6, eintrag.getSeiteVon());
            FachlicheSeitenreferenz.bindeZahl(stmt, 7, eintrag.getSeiteBis());
            stmt.setString(8, eintrag.getForschungsnotiz());

            stmt.setInt(9, band);
            referenz.binde(stmt, 10);
            stmt.setInt(12, eintrag.getHeftEintragID());
            stmt.setInt(13, band);

            Schreibvorgang.erwarte(stmt.executeUpdate(), 1,
                    "HeftEintrag aendern (HeftEintragID " + eintrag.getHeftEintragID() + ")");
            }
            return null;
        });
    }

    private static int bandDesHefts(Schreibvorgang v, HeftEintrag eintrag) throws SQLException {
        int band = FachlicheSeitenreferenz.bandDesElternobjekts(v, "dbo.Heft", "HeftID", eintrag.getHeftID());
        if (eintrag.getBandID() > 0 && eintrag.getBandID() != band) {
            throw new Schreibvorgang.FachlicheAblehnung("Der HeftEintrag gehoert zu einem anderen Band.");
        }
        new Seitenbereich(eintrag.getSeiteVon(), eintrag.getSeiteBis())
                .pruefeEltern(v, Seitenbereich.Eltern.HEFT, eintrag.getHeftID());
        return band;
    }

    public boolean hatEintraegeZuHeft(int heftId) {
        String sql = LeseAbfrage.HEFTEINTRAG_ANZAHL_ZU_HEFT.sql();

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setInt(1, heftId);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1) > 0;
                }
            }
        } catch (SQLException e) {
            // ORD-SEC-02b (ORD-006/022): fail closed
            throw new IllegalStateException("HeftEintraege zum Heft konnten nicht geprueft werden.", e);
        }

        throw new IllegalStateException("HeftEintraege zum Heft konnten nicht geprueft werden (keine Ergebniszeile).");
    }

    public List<HeftEintrag> findByTitelContains(String suchtext) throws SQLException {
        List<HeftEintrag> liste = new ArrayList<>();

        String sql = LeseAbfrage.HEFTEINTRAG_TITELSUCHE.sql();

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, LikeMuster.enthaeltLiteral(suchtext));   // ORD-REST-04a: %, _ und [ als Text (Nutzerentscheidung 10.12.2026)
            stmt.setString(2, LikeMuster.enthaeltLiteral(suchtext));   // ORD-REST-04a: %, _ und [ als Text (Nutzerentscheidung 10.12.2026)
            stmt.setString(3, suchtext);
            stmt.setString(4, LikeMuster.enthaeltLiteral(suchtext));   // ORD-REST-04a: %, _ und [ als Text (Nutzerentscheidung 10.12.2026)

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    HeftEintrag eintrag = new HeftEintrag();

                    eintrag.setHeftEintragID(rs.getInt("HeftEintragID"));
                    eintrag.setHeftID(rs.getInt("HeftID"));
                    eintrag.setBandID(rs.getInt("BandID"));
                    eintrag.setHeftEintragTypID(rs.getInt("HeftEintragTypID"));
                    eintrag.setNro(rs.getString("Nro"));
                    eintrag.setTitel(rs.getString("Titel"));

                    if (rs.getDate("Datum") != null) {
                        eintrag.setDatum(rs.getDate("Datum").toLocalDate());
                    }

                    eintrag.setSeiteVon(rs.getInt("SeiteVon"));
                    eintrag.setSeiteBis(rs.getInt("SeiteBis"));
                    eintrag.setSortierung(rs.getInt("Sortierung"));
                    eintrag.setBemerkung(rs.getString("Bemerkung"));
                    eintrag.setIstAktiv(rs.getBoolean("IstAktiv"));

                    int bandJahr = rs.getInt("BandJahr");
                    if (!rs.wasNull()) {
                        eintrag.setBandJahrAnzeige(String.valueOf(bandJahr));
                    }

                    eintrag.setGebietAnzeige(rs.getString("GebietAnzeige"));
                    eintrag.setHeftNummerAnzeige(rs.getString("HeftNummer"));

                    liste.add(eintrag);
                }
            }
        }

        return liste;
    }

    public List<HeftEintrag> findByTitelContainsAndBandId(String suchtext, int bandId) throws SQLException {
        List<HeftEintrag> liste = new ArrayList<>();

        String sql = LeseAbfrage.HEFTEINTRAG_TITELSUCHE_IM_BAND.sql();

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, LikeMuster.enthaeltLiteral(suchtext));   // ORD-REST-04a: %, _ und [ als Text (Nutzerentscheidung 10.12.2026)
            stmt.setString(2, LikeMuster.enthaeltLiteral(suchtext));   // ORD-REST-04a: %, _ und [ als Text (Nutzerentscheidung 10.12.2026)
            stmt.setInt(3, bandId);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    HeftEintrag eintrag = new HeftEintrag();

                    eintrag.setHeftEintragID(rs.getInt("HeftEintragID"));
                    eintrag.setHeftID(rs.getInt("HeftID"));
                    eintrag.setBandID(rs.getInt("BandID"));
                    eintrag.setHeftEintragTypID(rs.getInt("HeftEintragTypID"));
                    eintrag.setNro(rs.getString("Nro"));
                    eintrag.setTitel(rs.getString("Titel"));

                    if (rs.getDate("Datum") != null) {
                        eintrag.setDatum(rs.getDate("Datum").toLocalDate());
                    }

                    eintrag.setSeiteVon(rs.getInt("SeiteVon"));
                    eintrag.setSeiteBis(rs.getInt("SeiteBis"));
                    eintrag.setSortierung(rs.getInt("Sortierung"));
                    eintrag.setBemerkung(rs.getString("Bemerkung"));
                    eintrag.setIstAktiv(rs.getBoolean("IstAktiv"));

                    int bandJahr = rs.getInt("BandJahr");
                    if (!rs.wasNull()) {
                        eintrag.setBandJahrAnzeige(String.valueOf(bandJahr));
                    }

                    eintrag.setGebietAnzeige(rs.getString("GebietAnzeige"));
                    eintrag.setHeftNummerAnzeige(rs.getString("HeftNummer"));

                    liste.add(eintrag);
                }
            }
        }

        return liste;
    }

    public List<HeftEintrag> findByTitelContainsAndGebiet(String suchtext, String gebiet) throws SQLException {
        List<HeftEintrag> liste = new ArrayList<>();

        String sql = LeseAbfrage.HEFTEINTRAG_TITELSUCHE_IM_GEBIET.sql();

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, LikeMuster.enthaeltLiteral(suchtext));   // ORD-REST-04a: %, _ und [ als Text (Nutzerentscheidung 10.12.2026)
            stmt.setString(2, LikeMuster.enthaeltLiteral(suchtext));   // ORD-REST-04a: %, _ und [ als Text (Nutzerentscheidung 10.12.2026)
            stmt.setString(3, gebiet);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    HeftEintrag eintrag = new HeftEintrag();

                    eintrag.setHeftEintragID(rs.getInt("HeftEintragID"));
                    eintrag.setHeftID(rs.getInt("HeftID"));
                    eintrag.setBandID(rs.getInt("BandID"));
                    eintrag.setHeftEintragTypID(rs.getInt("HeftEintragTypID"));
                    eintrag.setNro(rs.getString("Nro"));
                    eintrag.setTitel(rs.getString("Titel"));

                    if (rs.getDate("Datum") != null) {
                        eintrag.setDatum(rs.getDate("Datum").toLocalDate());
                    }

                    eintrag.setSeiteVon(rs.getInt("SeiteVon"));

                    int seiteBis = rs.getInt("SeiteBis");
                    if (!rs.wasNull()) {
                        eintrag.setSeiteBis(seiteBis);
                    }

                    eintrag.setSortierung(rs.getInt("Sortierung"));
                    eintrag.setBemerkung(rs.getString("Bemerkung"));
                    eintrag.setIstAktiv(rs.getBoolean("IstAktiv"));

                    int bandJahr = rs.getInt("BandJahr");
                    if (!rs.wasNull()) {
                        eintrag.setBandJahrAnzeige(String.valueOf(bandJahr));
                    }

                    eintrag.setGebietAnzeige(rs.getString("GebietAnzeige"));

                    eintrag.setHeftNummerAnzeige(rs.getString("HeftNummer"));

                    liste.add(eintrag);
                }
            }
        }

        return liste;
    }

    public List<HeftEintragTyp> findAllTypen(){

        List<HeftEintragTyp> liste = new ArrayList<>();

        String sql = LeseAbfrage.HEFTEINTRAGTYP_AKTIVE.sql();

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement stmt = connection.prepareStatement(sql);
            ResultSet rs = stmt.executeQuery()){

            while(rs.next()){

                HeftEintragTyp typ = new HeftEintragTyp();

                typ.setHeftEintragTypID(
                        rs.getInt("HeftEintragTypID")
                );

                typ.setBezeichnung(
                        rs.getString("Bezeichnung")
                );

                liste.add(typ);
            }

        }catch(SQLException ex){
            de.kluecki.db.Lesefehler.melde(ex);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return liste;
    }
}