package de.kluecki.db.repository;

import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibvorgang;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.Quelle;
import de.kluecki.db.model.BandNavigationEintrag;

public class QuelleRepository {

    public List<Quelle> findAll() {
        List<Quelle> quellen = new ArrayList<>();

        String sql = LeseAbfrage.QUELLE_ALLE.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                int quelleID = rs.getInt("QuelleID");
                Integer parentQuelleID = (Integer) rs.getObject("ParentQuelleID");
                int quelleTypID = rs.getInt("QuelleTypID");
                String ebeneTyp = rs.getString("EbeneTyp");
                String titel = rs.getString("Titel");
                Integer seiteVon = (Integer) rs.getObject("SeiteVon");
                Integer seiteBis = (Integer) rs.getObject("SeiteBis");

                Quelle quelle = new Quelle(
                        quelleID,
                        parentQuelleID,
                        quelleTypID,
                        ebeneTyp,
                        titel,
                        seiteVon,
                        seiteBis
                );
                quellen.add(quelle);
            }

        } catch (Exception ex) {
            de.kluecki.db.Lesefehler.melde(ex);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return quellen;
    }

    public int findBandId(String gebiet, String band) {

        String sql;
        boolean istZeitraum = band != null && band.matches("\\d{4}-\\d{4}");

        if (istZeitraum) {
            sql = LeseAbfrage.BAND_ID_NACH_ZEITRAUM.sql();
        } else {
            sql = LeseAbfrage.BAND_ID_NACH_JAHR.sql();
        }

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, gebiet);

            if (istZeitraum) {
                String[] teile = band.split("-");
                ps.setInt(2, Integer.parseInt(teile[0]));
                ps.setInt(3, Integer.parseInt(teile[1]));
            } else {
                ps.setInt(2, Integer.parseInt(band));
            }

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("QuelleID");
                }
            }

        } catch (Exception ex) {
            de.kluecki.db.Lesefehler.melde(ex);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return 0;
    }

    public int findHauptbandId(String gebiet, String band) {

        String sql;
        boolean istZeitraum =
                band != null && band.matches("\\d{4}-\\d{4}");

        if (istZeitraum) {
            sql = LeseAbfrage.HAUPTBAND_ID_NACH_ZEITRAUM.sql();
        } else {
            sql = LeseAbfrage.HAUPTBAND_ID_NACH_JAHR.sql();
        }

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, gebiet);

            if (istZeitraum) {
                String[] teile = band.split("-");

                ps.setInt(2, Integer.parseInt(teile[0]));
                ps.setInt(3, Integer.parseInt(teile[1]));
            } else {
                ps.setInt(2, Integer.parseInt(band));
            }

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("QuelleID");
                }
            }

        } catch (Exception ex) {
            de.kluecki.db.Lesefehler.melde(ex);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return 0;
    }

    public List<String> findBandTitelByGebiet(String gebiet) {
        List<String> liste = new ArrayList<>();

        String sql = LeseAbfrage.HAUPTBAND_JAHRE_IM_GEBIET.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, gebiet);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    int jahr = rs.getInt("Jahr");

                    Integer jahrVon = (Integer) rs.getObject("JahrVon");
                    Integer jahrBis = (Integer) rs.getObject("JahrBis");

                    String anzeige;

                    if (jahrVon != null && jahrBis != null && !jahrVon.equals(jahrBis)) {
                        anzeige = jahrVon + "-" + jahrBis;
                    } else {
                        anzeige = String.valueOf(jahr);
                    }

                    liste.add(anzeige);
                }
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return liste;
    }

    private static Integer jahrgrenze(ResultSet rs, String spalte) throws java.sql.SQLException {
        int wert = rs.getInt(spalte);
        return rs.wasNull() ? null : wert;
    }

    public List<BandNavigationEintrag> findBandNavigationByGebiet(String gebiet) {
        try {
            return ladeBandNavigation(gebiet);
        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
            return List.of();
        }
    }

    public List<BandNavigationEintrag> ladeBandNavigation(String gebiet) throws java.sql.SQLException {

        List<BandNavigationEintrag> liste = new ArrayList<>();

        String sql = LeseAbfrage.BAND_NAVIGATION_IM_GEBIET.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, gebiet);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {

                    int quelleId = rs.getInt("QuelleID");

                    Integer parentQuelleId =
                            (Integer) rs.getObject("ParentQuelleID");

                    int jahr = rs.getInt("Jahr");
                    String titel = rs.getString("Titel");
                    String bandOrdner = rs.getString("BandOrdner");

                    BandNavigationEintrag eintrag =
                            new BandNavigationEintrag(
                                    quelleId,
                                    parentQuelleId,
                                    jahr,
                                    titel,
                                    bandOrdner, jahrgrenze(rs, "JahrVon"), jahrgrenze(rs, "JahrBis")
                            );

                    liste.add(eintrag);
                }
            }

        }

        return liste;
    }

    public List<BandNavigationEintrag> findHauptbaendeByGebiet(String gebiet) {

        List<BandNavigationEintrag> liste = new ArrayList<>();

        String sql = LeseAbfrage.HAUPTBAENDE_IM_GEBIET.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, gebiet);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {

                    int quelleId = rs.getInt("QuelleID");
                    Integer parentQuelleId =
                            (Integer) rs.getObject("ParentQuelleID");
                    int jahr = rs.getInt("Jahr");
                    String titel = rs.getString("Titel");
                    String bandOrdner = rs.getString("BandOrdner");

                    BandNavigationEintrag eintrag =
                            new BandNavigationEintrag(
                                    quelleId,
                                    parentQuelleId,
                                    jahr,
                                    titel,
                                    bandOrdner, jahrgrenze(rs, "JahrVon"), jahrgrenze(rs, "JahrBis")
                            );

                    liste.add(eintrag);
                }
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return liste;
    }

    public List<BandNavigationEintrag> findUnterbaendeByParentId(int parentQuelleId) {

        List<BandNavigationEintrag> liste = new ArrayList<>();

        String sql = LeseAbfrage.UNTERBAENDE_ZU_BAND.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, parentQuelleId);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {

                    int quelleId = rs.getInt("QuelleID");
                    Integer parentQuelleIdWert =
                            (Integer) rs.getObject("ParentQuelleID");
                    int jahr = rs.getInt("Jahr");
                    String titel = rs.getString("Titel");
                    String bandOrdner = rs.getString("BandOrdner");

                    BandNavigationEintrag eintrag =
                            new BandNavigationEintrag(
                                    quelleId,
                                    parentQuelleIdWert,
                                    jahr,
                                    titel,
                                    bandOrdner, jahrgrenze(rs, "JahrVon"), jahrgrenze(rs, "JahrBis")
                            );

                    liste.add(eintrag);
                }
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return liste;
    }

    public List<String> findUnterbandTitelByParentId(int parentQuelleId) {

        List<String> liste = new ArrayList<>();

        String sql = LeseAbfrage.UNTERBAND_TITEL_ZU_BAND.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, parentQuelleId);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    liste.add(rs.getString("Titel"));
                }
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return liste;
    }

    public boolean hatUnterbaende(int parentQuelleId) {

        String sql = LeseAbfrage.UNTERBAND_ANZAHL_ZU_BAND.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, parentQuelleId);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1) > 0;
                }
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden

            throw new RuntimeException(
                    "Unterbände konnten nicht geprüft werden.",
                    e
            );
        }

        return false;
    }

    public boolean unterbandExistiert(
            int parentQuelleId,
            String titel) {

        String sql = LeseAbfrage.UNTERBAND_ANZAHL_NACH_TITEL.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, parentQuelleId);
            stmt.setString(2, titel);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1) > 0;
                }
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden

            throw new RuntimeException(
                    "Unterband konnte nicht auf Dubletten geprüft werden.",
                    e
            );
        }

        return false;
    }

    /**
     * Legt einen Band an und liefert seine QuelleID. ORD-SEC-02b: Dublettenschutz (Land, Jahr) in
     * derselben Anweisung mit Bereichssperre, da kein eindeutiger Index existiert.
     */
    public int insertBand(String gebiet, int jahr) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.BAND_ANLEGEN);
        String sql = """
            INSERT INTO Quelle (QuelleTypID, StatusID, EbeneTyp, Jahr, Titel, Land)
            OUTPUT INSERTED.QuelleID
            SELECT 1, 1, 'BAND', ?, ?, ?
            WHERE NOT EXISTS (SELECT 1 FROM Quelle WITH (UPDLOCK, HOLDLOCK)
                              WHERE EbeneTyp = 'BAND' AND Land = ? AND Jahr = ?)
            """;

        return Schreibvorgang.ausfuehren(Schreibeinstieg.BAND_ANLEGEN, "Band " + gebiet + " " + jahr, v -> {
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {
                stmt.setInt(1, jahr);
                stmt.setString(2, String.valueOf(jahr));
                stmt.setString(3, gebiet);
                stmt.setString(4, gebiet);
                stmt.setInt(5, jahr);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        throw new Schreibvorgang.FachlicheAblehnung(
                                "Band/Jahr " + jahr + " existiert im Gebiet " + gebiet + " bereits.");
                    }
                    int id = rs.getInt(1);
                    v.detail("neu: QuelleID " + id);
                    return id;
                }
            }
        });
    }

    public int insertUnterband(
            int parentQuelleId,
            String gebiet,
            int jahr,
            String titel,
            String bandOrdner) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.UNTERBAND_ANLEGEN);

        String sql = """
            INSERT INTO Quelle
            (
                ParentQuelleID,
                QuelleTypID,
                StatusID,
                EbeneTyp,
                Jahr,
                Titel,
                Land,
                BandOrdner
            )
            OUTPUT INSERTED.QuelleID
            SELECT ?, 1, 1, 'BAND', ?, ?, ?, ?
            WHERE EXISTS (SELECT 1 FROM Quelle WITH (UPDLOCK, HOLDLOCK) WHERE QuelleID = ?)
              AND NOT EXISTS (SELECT 1 FROM Quelle WITH (UPDLOCK, HOLDLOCK)
                              WHERE EbeneTyp = 'BAND' AND ParentQuelleID = ? AND LOWER(Titel) = LOWER(?))
            """;

        return Schreibvorgang.ausfuehren(Schreibeinstieg.UNTERBAND_ANLEGEN,
                "Unterband " + titel + " zu " + parentQuelleId, v -> {
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

                stmt.setInt(1, parentQuelleId);
                stmt.setInt(2, jahr);
                stmt.setString(3, titel);
                stmt.setString(4, gebiet);
                stmt.setString(5, bandOrdner);
                stmt.setInt(6, parentQuelleId);
                stmt.setInt(7, parentQuelleId);
                stmt.setString(8, titel);

                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        throw new Schreibvorgang.FachlicheAblehnung("Der Unterband existiert bereits "
                                + "oder der Hauptband ist nicht (mehr) vorhanden.");
                    }
                    int id = rs.getInt("QuelleID");
                    v.detail("neu: QuelleID " + id + ", Ordner " + bandOrdner);
                    return id;
                }
            }
        });
    }

    public boolean bandExistiert(String gebiet, int jahr) {

        String sql = LeseAbfrage.BAND_ANZAHL_NACH_JAHR.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, gebiet);
            stmt.setInt(2, jahr);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1) > 0;
                }
            }

        } catch (SQLException e) {
            // ORD-SEC-02b (ORD-006): fail closed
            throw new IllegalStateException("Band/Jahr konnte nicht auf Dubletten geprueft werden.", e);
        }

        throw new IllegalStateException("Band/Jahr konnte nicht auf Dubletten geprueft werden (keine Ergebniszeile).");
    }

    public boolean hatBaenderZuGebiet(String gebiet) {

        String sql = LeseAbfrage.BAND_ANZAHL_IM_GEBIET.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, gebiet);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1) > 0;
                }
            }

        } catch (SQLException e) {
            // ORD-SEC-02b (ORD-006): fail closed
            throw new IllegalStateException("Baende zum Gebiet konnten nicht geprueft werden.", e);
        }

        throw new IllegalStateException("Baende zum Gebiet konnten nicht geprueft werden (keine Ergebniszeile).");
    }

    /**
     * ORD-SEC-02b.1 (K1): Eng begrenzter Ausgleich einer Band- bzw. Unterbandanlage. Zulaessig nur
     * innerhalb des uebergeordneten Anlagevorgangs und nur fuer genau den Datensatz, den dieser Vorgang
     * nachweislich angelegt hat; ausgefuehrt unter der Anlagefreigabe (keine Loeschfreigabe noetig).
     * Es gelten dieselben Abhaengigkeitspruefungen wie beim Loeschen.
     */
    public void nimmBandAnlageZurueck(Schreibvorgang.Gesamtvorgang vorgang, int neueId) {
        if (vorgang == null || vorgang != Schreibvorgang.Gesamtvorgang.aktuell()
                || (vorgang.einstieg() != Schreibeinstieg.BAND_ANLEGEN
                && vorgang.einstieg() != Schreibeinstieg.UNTERBAND_ANLEGEN)
                || !vorgang.istAngelegt(neueId)) {
            throw new IllegalStateException("Ausgleich nur fuer den im laufenden Anlagevorgang angelegten Band zulaessig.");
        }
        loescheBand(neueId, vorgang.einstieg(), "Ausgleich der Anlage QuelleID " + neueId);
    }

    /**
     * Loescht einen Band nur ohne abhaengige Datensaetze. ORD-SEC-02b (ORD-006): Die Pruefung auf
     * Unterbaende, Hefte, Seitenmapping, Seiten-OCR und OCR-Pruefentscheidungen erfolgt in derselben
     * Anweisung mit Bereichssperren und haengt nicht von (teils fehlenden) Fremdschluesseln ab.
     * Weitere Abhaengigkeiten mit FK (z. B. Inhaltseinheit, OrdinataOcrKontrolle) verhindert die Datenbank.
     */
    public void deleteBand(int bandID) throws SQLException {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.BAND_LOESCHEN);
        loescheBand(bandID, Schreibeinstieg.BAND_LOESCHEN, "Band " + bandID);
    }

    private void loescheBand(int bandID, Schreibeinstieg einstieg, String beschreibung) {
        // gleiche Sperrpruefung fuer Loeschen (BAND_LOESCHEN) und eng begrenzten Ausgleich (Anlagefreigabe)
        de.kluecki.ordinata.security.Schreibschutz.pruefe(einstieg);
        String sql = """
        DELETE FROM dbo.Quelle
        WHERE QuelleID = ?
          AND EbeneTyp = 'BAND'
          AND NOT EXISTS (SELECT 1 FROM dbo.Quelle WITH (UPDLOCK, HOLDLOCK) WHERE ParentQuelleID = ?)
          AND NOT EXISTS (SELECT 1 FROM dbo.Heft WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ?)
          AND NOT EXISTS (SELECT 1 FROM dbo.SeitenMapping WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ?)
          AND NOT EXISTS (SELECT 1 FROM dbo.SeitenOCR WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ?)
          AND NOT EXISTS (SELECT 1 FROM dbo.OcrPruefentscheidung WITH (UPDLOCK, HOLDLOCK) WHERE BandID = ?)
    """;

        Schreibvorgang.ausfuehren(einstieg, beschreibung, v -> {
            if (v.vorher("dbo.Quelle", "QuelleID = ? AND EbeneTyp = 'BAND'", bandID) != 1) {
                throw new Schreibvorgang.FachlicheAblehnung("Der Band ist nicht (mehr) vorhanden.");
            }
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {
                for (int i = 1; i <= 6; i++) {
                    stmt.setInt(i, bandID);
                }
                if (stmt.executeUpdate() != 1) {
                    throw new Schreibvorgang.FachlicheAblehnung("Der Band hat noch abhaengige Datensaetze "
                            + "(Unterbaende, Hefte, Seitenmapping, Seiten-OCR oder OCR-Pruefentscheidungen) "
                            + "und wurde nicht geloescht.");
                }
            }
            return null;
        });
    }
}
