package de.kluecki.db.repository;

import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.model.SeitenMapping;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SeitenMappingRepository {

    public List<SeitenMapping> findByBandId(int bandId) {
        List<SeitenMapping> liste = new ArrayList<>();

        String sql = LeseAbfrage.SEITENMAPPING_NACH_BAND.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, bandId);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    SeitenMapping mapping = new SeitenMapping();
                    mapping.setMappingID(rs.getInt("MappingID"));
                    mapping.setBandID(rs.getInt("BandID"));
                    mapping.setBildIndex(rs.getInt("BildIndex"));
                    mapping.setDateiname(rs.getString("Dateiname"));
                    mapping.setLogischeSeite(rs.getString("LogischeSeite"));

                    liste.add(mapping);
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return liste;
    }

    public String findLogischeSeiteByBandIdAndBildIndex(int bandId, int bildIndex) {

        String sql = LeseAbfrage.SEITENMAPPING_LOGISCHE_SEITE_NACH_BILDINDEX.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, bandId);
            stmt.setInt(2, bildIndex);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("LogischeSeite");
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return null;
    }

    public int countByBandId(int bandId) {

        String sql = LeseAbfrage.SEITENMAPPING_ANZAHL_ZU_BAND.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, bandId);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return 0;
    }

    public boolean hatMappingZuBand(int bandId) {
        return countByBandId(bandId) > 0;
    }

    public void insert(SeitenMapping mapping) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.MAPPING_EINTRAG_ANLEGEN);

        String sql = """
                INSERT INTO SeitenMapping (BandID, BildIndex, Dateiname, LogischeSeite)
                VALUES (?, ?, ?, ?)
            """;

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, mapping.getBandID());
            stmt.setInt(2, mapping.getBildIndex());
            stmt.setString(3, mapping.getDateiname());
            stmt.setString(4, mapping.getLogischeSeite());

            stmt.executeUpdate();

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void initialisiereGrundmappingFuerBand(int bandId, List<String> dateinamen) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.GRUNDMAPPING);

        if (bandId <= 0) {
            return;
        }

        if (dateinamen == null || dateinamen.isEmpty()) {
            return;
        }

        String sql = """
            INSERT INTO dbo.SeitenMapping (BandID, BildIndex, Dateiname, LogischeSeite)
            SELECT ?, ?, ?, ?
            WHERE NOT EXISTS (
                SELECT 1
                FROM dbo.SeitenMapping WITH (UPDLOCK, HOLDLOCK)
                WHERE BandID = ?
                  AND BildIndex = ?
            )
            """;

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            for (int i = 0; i < dateinamen.size(); i++) {

                String dateiname = dateinamen.get(i);

                if (dateiname == null || dateiname.isBlank()) {
                    continue;
                }

                int bildIndex = i + 1;

                stmt.setInt(1, bandId);
                stmt.setInt(2, bildIndex);
                stmt.setString(3, dateiname);
                stmt.setString(4, String.valueOf(bildIndex));

                stmt.setInt(5, bandId);
                stmt.setInt(6, bildIndex);

                stmt.addBatch();
            }

            stmt.executeBatch();

        } catch (Exception e) {
            throw new RuntimeException("Grundmapping konnte nicht initialisiert werden.", e);
        }
    }

    public void updateLogischeSeite(int bandId, int bildIndex, String logischeSeite) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.LOGISCHE_SEITE_AENDERN);

        String sql = """
        UPDATE SeitenMapping
        SET LogischeSeite = ?
        WHERE BandID = ? AND BildIndex = ?
    """;

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, logischeSeite);
            stmt.setInt(2, bandId);
            stmt.setInt(3, bildIndex);

            int rows = stmt.executeUpdate();

            if (rows == 0) {
                System.out.println("WARNUNG: Kein Mapping-Eintrag gefunden für Update!");
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public String findLogischeSeiteByBandIdAndDateiname(int bandId, String dateiname) {

        String sql = LeseAbfrage.SEITENMAPPING_LOGISCHE_SEITE_NACH_DATEINAME.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, bandId);
            stmt.setString(2, dateiname);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("LogischeSeite");
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return null;
    }

    public String findDateinameByBandIdAndLogischeSeite(int bandId, String logischeSeite) {

        String sql = LeseAbfrage.SEITENMAPPING_DATEINAME_NACH_LOGISCHER_SEITE.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, bandId);
            stmt.setString(2, logischeSeite);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("Dateiname");
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return null;
    }

    public int erweitereMappingFuerBandFallsNoetig(int bandId, List<String> dateinamen) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.MAPPING_ERWEITERN);

        if (dateinamen == null || dateinamen.isEmpty()) {
            return 0;
        }

        String sqlVorhanden = LeseAbfrage.SEITENMAPPING_DATEINAMEN_ZU_BAND.sql();

        String sqlInsert = """
            INSERT INTO dbo.SeitenMapping (BandID, BildIndex, Dateiname, LogischeSeite)
            VALUES (?, ?, ?, ?)
            """;

        Set<String> vorhandeneDateinamen = new HashSet<>();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement psVorhanden = conn.prepareStatement(sqlVorhanden)) {

            psVorhanden.setInt(1, bandId);

            try (ResultSet rs = psVorhanden.executeQuery()) {
                while (rs.next()) {
                    String dateiname = rs.getString("Dateiname");

                    if (dateiname != null && !dateiname.isBlank()) {
                        vorhandeneDateinamen.add(dateiname.trim().toLowerCase());
                    }
                }
            }

            try (PreparedStatement psInsert = conn.prepareStatement(sqlInsert)) {

                int anzahlErgaenzt = 0;
                int bildIndex = 1;

                for (String dateiname : dateinamen) {

                    if (dateiname == null || dateiname.isBlank()) {
                        bildIndex++;
                        continue;
                    }

                    String key = dateiname.trim().toLowerCase();

                    if (!vorhandeneDateinamen.contains(key)) {
                        psInsert.setInt(1, bandId);
                        psInsert.setInt(2, bildIndex);
                        psInsert.setString(3, dateiname);
                        psInsert.setString(4, String.valueOf(bildIndex));
                        psInsert.addBatch();
                        anzahlErgaenzt++;
                    }

                    bildIndex++;
                }

                psInsert.executeBatch();
                return anzahlErgaenzt;
            }

        } catch (Exception e) {
            throw new RuntimeException("Mapping konnte nicht erweitert werden.", e);
        }
    }

    public List<String> findeVerwaisteDateinamenZuBand(int bandId, List<String> dateinamenImOrdner) {

        List<String> verwaisteDateinamen = new ArrayList<>();

        if (dateinamenImOrdner == null) {
            return verwaisteDateinamen;
        }

        Set<String> dateinamenImOrdnerSet = new HashSet<>();

        for (String dateiname : dateinamenImOrdner) {
            if (dateiname != null && !dateiname.isBlank()) {
                dateinamenImOrdnerSet.add(dateiname.trim().toLowerCase());
            }
        }

        String sql = LeseAbfrage.SEITENMAPPING_DATEINAMEN_ZU_BAND.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, bandId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String dateinameDb = rs.getString("Dateiname");

                    if (dateinameDb == null || dateinameDb.isBlank()) {
                        continue;
                    }

                    String key = dateinameDb.trim().toLowerCase();

                    if (!dateinamenImOrdnerSet.contains(key)) {
                        verwaisteDateinamen.add(dateinameDb);
                    }
                }
            }

        } catch (Exception e) {
            throw new RuntimeException("Verwaiste Mapping-Dateinamen konnten nicht ermittelt werden.", e);
        }

        return verwaisteDateinamen;
    }

    public List<String> findeNichtGemappteDateinamenZuBand(
            int bandId,
            List<String> dateinamenImOrdner) {

        List<String> nichtGemappteDateinamen = new ArrayList<>();

        if (bandId <= 0
                || dateinamenImOrdner == null
                || dateinamenImOrdner.isEmpty()) {
            return nichtGemappteDateinamen;
        }

        Set<String> gemappteDateinamen = new HashSet<>();

        String sql = LeseAbfrage.SEITENMAPPING_DATEINAMEN_ZU_BAND.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, bandId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {

                    String dateiname = rs.getString("Dateiname");

                    if (dateiname != null && !dateiname.isBlank()) {
                        gemappteDateinamen.add(
                                dateiname.trim().toLowerCase()
                        );
                    }
                }
            }

        } catch (Exception e) {
            throw new RuntimeException(
                    "Gemappte Dateinamen konnten nicht ermittelt werden.",
                    e
            );
        }

        for (String dateiname : dateinamenImOrdner) {

            if (dateiname == null || dateiname.isBlank()) {
                continue;
            }

            String key = dateiname.trim().toLowerCase();

            if (!gemappteDateinamen.contains(key)) {
                nichtGemappteDateinamen.add(dateiname);
            }
        }

        return nichtGemappteDateinamen;
    }

    public void deleteByBandIdAndDateiname(int bandId, String dateiname) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.MAPPING_EINTRAG_LOESCHEN);

        if (bandId <= 0) {
            return;
        }

        if (dateiname == null || dateiname.isBlank()) {
            return;
        }

        String sql = """
        DELETE FROM dbo.SeitenMapping
        WHERE BandID = ?
          AND Dateiname = ?
        """;

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, bandId);
            ps.setString(2, dateiname);

            ps.executeUpdate();

        } catch (Exception e) {
            throw new RuntimeException("Mapping-Eintrag konnte nicht gelöscht werden.", e);
        }
    }

    public int synchronisiereBildIndexNachDateinamen(int bandId, List<String> dateinamen) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.BILDINDEX_NEUAUFBAU);

        if (bandId <= 0 || dateinamen == null || dateinamen.isEmpty()) {
            return 0;
        }

        String sqlUpdate = """
        UPDATE dbo.SeitenMapping
        SET BildIndex = ?
        WHERE BandID = ?
          AND Dateiname = ?
        """;

        int anzahlUpdates = 0;

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement psUpdate = conn.prepareStatement(sqlUpdate)) {

            int neuerIndex = 1;

            for (String dateiname : dateinamen) {

                if (dateiname == null || dateiname.isBlank()) {
                    neuerIndex++;
                    continue;
                }

                psUpdate.setInt(1, neuerIndex);
                psUpdate.setInt(2, bandId);
                psUpdate.setString(3, dateiname);
                psUpdate.addBatch();

                anzahlUpdates++;
                neuerIndex++;
            }

            psUpdate.executeBatch();

        } catch (Exception e) {
            throw new RuntimeException("BildIndex konnte nicht synchronisiert werden.", e);
        }

        return anzahlUpdates;
    }

    public int synchronisiereMappingMitDateiliste(
            int bandId,
            List<String> dateinamen) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.MAPPING_SYNCHRONISIEREN);

        if (bandId <= 0
                || dateinamen == null
                || dateinamen.isEmpty()) {
            return 0;
        }

        String sqlVorhanden = LeseAbfrage.SEITENMAPPING_DATEINAMEN_ZU_BAND.sql();

        String sqlMaxBildIndex = LeseAbfrage.SEITENMAPPING_MAX_BILDINDEX.sql();

        String sqlIndizesVerschieben = """
        UPDATE dbo.SeitenMapping
        SET BildIndex = BildIndex + ?
        WHERE BandID = ?
        """;

        String sqlInsert = """
        INSERT INTO dbo.SeitenMapping
            (BandID, BildIndex, Dateiname, LogischeSeite)
        VALUES (?, ?, ?, ?)
        """;

        String sqlIndexNachDateiname = """
        UPDATE dbo.SeitenMapping
        SET BildIndex = ?
        WHERE BandID = ?
          AND LOWER(LTRIM(RTRIM(Dateiname))) = ?
        """;

        Set<String> vorhandeneDateinamen = new HashSet<>();

        try (Connection conn = DatabaseConnection.getConnection()) {

            boolean alterAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            try {
                try (PreparedStatement psVorhanden =
                             conn.prepareStatement(sqlVorhanden)) {

                    psVorhanden.setInt(1, bandId);

                    try (ResultSet rs = psVorhanden.executeQuery()) {
                        while (rs.next()) {

                            String dateiname =
                                    rs.getString("Dateiname");

                            if (dateiname != null
                                    && !dateiname.isBlank()) {

                                vorhandeneDateinamen.add(
                                        dateiname
                                                .trim()
                                                .toLowerCase()
                                );
                            }
                        }
                    }
                }

                int maximalerBildIndex = 0;

                try (PreparedStatement psMax =
                             conn.prepareStatement(sqlMaxBildIndex)) {

                    psMax.setInt(1, bandId);

                    try (ResultSet rs = psMax.executeQuery()) {
                        if (rs.next()) {
                            maximalerBildIndex = rs.getInt(1);
                        }
                    }
                }

                /*
                 * Alle vorhandenen Indizes zunächst in einen freien,
                 * hohen Bereich verschieben. Dadurch entstehen beim
                 * späteren Neusortieren keine Indexkollisionen.
                 */
                int verschiebung =
                        maximalerBildIndex
                                + dateinamen.size()
                                + 1000;

                try (PreparedStatement psVerschieben =
                             conn.prepareStatement(
                                     sqlIndizesVerschieben)) {

                    psVerschieben.setInt(1, verschiebung);
                    psVerschieben.setInt(2, bandId);
                    psVerschieben.executeUpdate();
                }

                int anzahlErgaenzt = 0;

                /*
                 * Noch nicht gemappte Dateien einfügen.
                 */
                try (PreparedStatement psInsert =
                             conn.prepareStatement(sqlInsert)) {

                    for (int i = 0; i < dateinamen.size(); i++) {

                        String dateiname = dateinamen.get(i);

                        if (dateiname == null
                                || dateiname.isBlank()) {
                            continue;
                        }

                        String key =
                                dateiname.trim().toLowerCase();

                        if (vorhandeneDateinamen.contains(key)) {
                            continue;
                        }

                        int bildIndex = i + 1;

                        psInsert.setInt(1, bandId);
                        psInsert.setInt(2, bildIndex);
                        psInsert.setString(3, dateiname);
                        psInsert.setString(
                                4,
                                String.valueOf(bildIndex)
                        );

                        psInsert.addBatch();
                        anzahlErgaenzt++;
                    }

                    psInsert.executeBatch();
                }

                /*
                 * Alle vorhandenen und neuen Mapping-Einträge nach
                 * der tatsächlichen Dateireihenfolge positionieren.
                 */
                try (PreparedStatement psIndex =
                             conn.prepareStatement(
                                     sqlIndexNachDateiname)) {

                    for (int i = 0; i < dateinamen.size(); i++) {

                        String dateiname = dateinamen.get(i);

                        if (dateiname == null
                                || dateiname.isBlank()) {
                            continue;
                        }

                        psIndex.setInt(1, i + 1);
                        psIndex.setInt(2, bandId);
                        psIndex.setString(
                                3,
                                dateiname.trim().toLowerCase()
                        );

                        psIndex.addBatch();
                    }

                    psIndex.executeBatch();
                }

                conn.commit();
                conn.setAutoCommit(alterAutoCommit);

                return anzahlErgaenzt;

            } catch (Exception ex) {

                conn.rollback();
                conn.setAutoCommit(alterAutoCommit);

                throw ex;
            }

        } catch (Exception e) {
            throw new RuntimeException(
                    "Seitenmapping konnte nicht mit der Dateiliste synchronisiert werden.",
                    e
            );
        }
    }

}