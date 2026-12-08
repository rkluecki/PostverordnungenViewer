package de.kluecki.db.repository;

import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibvorgang;
import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.model.SeitenMapping;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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

        Schreibvorgang.ausfuehren(Schreibeinstieg.MAPPING_EINTRAG_ANLEGEN,
                "Mapping Band " + mapping.getBandID() + " Bild " + mapping.getBildIndex(), v -> {
            v.sichereBand(mapping.getBandID());
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

                stmt.setInt(1, mapping.getBandID());
                stmt.setInt(2, mapping.getBildIndex());
                stmt.setString(3, mapping.getDateiname());
                stmt.setString(4, mapping.getLogischeSeite());

                Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Mapping-Eintrag anlegen");
            }
            v.detail("neu: " + mapping.getDateiname() + " -> " + mapping.getLogischeSeite());
            return null;
        });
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

        // ORD-SEC-02b: ganzes Grundmapping in einer Transaktion (kein Teilergebnis bei Abbruch)
        Schreibvorgang.ausfuehren(Schreibeinstieg.GRUNDMAPPING,
                "Grundmapping Band " + bandId + " (" + dateinamen.size() + " Dateien)", v -> {
            v.sichereBand(bandId);
            int angelegt = 0;
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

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

                for (int n : stmt.executeBatch()) {
                    angelegt += Math.max(n, 0);
                }
            }
            v.detail("Grundmapping: " + angelegt + " Eintraege angelegt");
            return null;
        });
    }

    public void updateLogischeSeite(int bandId, int bildIndex, String logischeSeite) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.LOGISCHE_SEITE_AENDERN);

        String sql = """
        UPDATE SeitenMapping
        SET LogischeSeite = ?
        WHERE BandID = ? AND BildIndex = ?
    """;

        // ORD-SEC-02b (ORD-021/050): Fehler (z. B. doppelte logische Seite, Laenge > 20) und 0 Zeilen werden gemeldet.
        Schreibvorgang.ausfuehren(Schreibeinstieg.LOGISCHE_SEITE_AENDERN,
                "Logische Seite Band " + bandId + " Bild " + bildIndex + " -> " + logischeSeite, v -> {
            v.vorher("dbo.SeitenMapping", "BandID = ? AND BildIndex = ?", bandId, bildIndex);
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

                stmt.setString(1, logischeSeite);
                stmt.setInt(2, bandId);
                stmt.setInt(3, bildIndex);

                Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Logische Seite aendern (kein Mapping-Eintrag?)");
            }
            return null;
        });
    }

    /**
     * ORD-SEC-02c.6i: Logische Seite der identischen Mapping-Zeile ({@link #identischeZeilen}); ohne oder
     * bei mehrdeutiger Zuordnung null.
     */
    public String findLogischeSeiteByBandIdAndDateiname(int bandId, String dateiname) {

        if (dateiname == null || dateiname.isBlank()) {
            return null;
        }

        String sql = LeseAbfrage.SEITENMAPPING_LOGISCHE_SEITEN_ZU_BAND.sql();
        List<String[]> zeilen = new ArrayList<>();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, bandId);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    zeilen.add(new String[]{rs.getString("MappingID"), rs.getString("Dateiname"),
                            rs.getString("LogischeSeite")});
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }

        List<String[]> treffer = identischeZeilen(zeilen, dateiname);
        return treffer.size() == 1 ? treffer.get(0)[2] : null;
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

        // ORD-SEC-02b: Lesen und Ergaenzen in einer Transaktion; Band gegen Loeschen gesperrt.
        return Schreibvorgang.ausfuehren(Schreibeinstieg.MAPPING_ERWEITERN,
                "Mapping erweitern Band " + bandId + " (" + dateinamen.size() + " Dateien)", v -> {
            Connection conn = v.verbindung();
            v.sichereBand(bandId);
            try (PreparedStatement psVorhanden = conn.prepareStatement(sqlVorhanden)) {
            psVorhanden.setInt(1, bandId);

            try (ResultSet rs = psVorhanden.executeQuery()) {
                while (rs.next()) {
                    String dateiname = rs.getString("Dateiname");

                    if (dateiname != null && !dateiname.isBlank()) {
                        vorhandeneDateinamen.add(schluessel(dateiname));
                    }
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

                    String key = schluessel(dateiname);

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

                if (anzahlErgaenzt > 0) {
                    int summe = 0;
                    for (int n : psInsert.executeBatch()) {
                        summe += Math.max(n, 0);
                    }
                    Schreibvorgang.erwarte(summe, anzahlErgaenzt, "Mapping erweitern");
                }
                v.detail("Mapping erweitert: " + anzahlErgaenzt + " Eintraege");
                return anzahlErgaenzt;
            }
        });
    }

    public List<String> findeVerwaisteDateinamenZuBand(int bandId, List<String> dateinamenImOrdner) {

        List<String> verwaisteDateinamen = new ArrayList<>();

        if (dateinamenImOrdner == null) {
            return verwaisteDateinamen;
        }

        Set<String> dateinamenImOrdnerSet = new HashSet<>();

        for (String dateiname : dateinamenImOrdner) {
            if (dateiname != null && !dateiname.isBlank()) {
                dateinamenImOrdnerSet.add(schluessel(dateiname));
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

                    String key = schluessel(dateinameDb);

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
                                schluessel(dateiname)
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

            String key = schluessel(dateiname);

            if (!gemappteDateinamen.contains(key)) {
                nichtGemappteDateinamen.add(dateiname);
            }
        }

        return nichtGemappteDateinamen;
    }

    /** Ergebnis einer Mapping-Bereinigung: tatsaechlich betroffene Zeilen (ORD-SEC-02b.1, K3). */
    public record Bereinigung(int geloescht, int neuIndiziert) {
    }

    /** Eine Mapping-Zeile mit ihrem stabilen Datensatzschluessel (ORD-SEC-02b.2c). */
    private record Zeile(int mappingId, String dateiname) {
    }

    /**
     * Mapping-Bestand eines Bandes, gelesen mit Aktualisierungssperre innerhalb der Transaktion.
     * {@code gemappt}: Dateischluessel -> genau eine Zeile; {@code verwaist}: Zeilen ohne Bilddatei.
     */
    private record Bestand(int anzahl, int ohneName, int maxIndex, int minIndex,
                           Map<String, Zeile> gemappt, List<Zeile> verwaist) {
        int verwaistZeilen() {
            return verwaist.size();
        }
    }

    /**
     * ORD-SEC-02b.2c: einzige Dateinamen-Normalisierung (nur in Java, nie in SQL): Unicode-NFC, Rand-
     * Leerraum entfernt, Kleinschreibung nach {@link java.util.Locale#ROOT}. Akzente bleiben erhalten.
     * Schreibende Anweisungen adressieren Zeilen ausschliesslich ueber {@code MappingID}.
     */
    public static String schluessel(String dateiname) {
        return java.text.Normalizer.normalize(dateiname, java.text.Normalizer.Form.NFC).strip()
                .toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * ORD-SEC-02c.6i: einzige Identitaetspruefung fuer Dateinamen im TXT-OCR-Ablauf, gemeinsam fuer
     * Lese- und Schreibpfade (Anzeige, Import-/Ersetzungsentscheidung, logische Seite, TXT-Import,
     * Originalersetzung): die Zeilen, deren zweite Spalte nach {@link #schluessel} mit {@code dateiname}
     * uebereinstimmt, unabhaengig von der Spaltenkollation. Ein leerer Name stimmt nie ueberein.
     */
    public static List<String[]> identischeZeilen(List<String[]> zeilen, String dateiname) {
        List<String[]> treffer = new ArrayList<>();
        if (dateiname == null || dateiname.isBlank()) {
            return treffer;
        }
        String ziel = schluessel(dateiname);
        for (String[] z : zeilen) {
            if (z[1] != null && schluessel(z[1]).equals(ziel)) {
                treffer.add(z);
            }
        }
        return treffer;
    }

    /** Normalisierte, eindeutige Dateiliste; doppelte Namen fuehren zur Ablehnung. */
    private static Set<String> dateiSchluessel(List<String> dateinamen) throws Schreibvorgang.FachlicheAblehnung {
        Set<String> s = new HashSet<>();
        for (String d : dateinamen) {
            if (d != null && !d.isBlank() && !s.add(schluessel(d))) {
                throw new Schreibvorgang.FachlicheAblehnung("Die Dateiliste enthaelt den Namen '" + d
                        + "' mehrfach. Das Mapping wurde nicht geaendert.");
            }
        }
        return s;
    }

    private static Bestand leseBestand(Schreibvorgang v, int bandId, Set<String> dateien) throws java.sql.SQLException {
        List<String[]> zeilen = v.leseAlleGesperrt("dbo.SeitenMapping", List.of("MappingID", "Dateiname", "BildIndex"),
                "BandID = ?", bandId);
        Map<String, Zeile> gemappt = new HashMap<>();
        List<Zeile> verwaist = new ArrayList<>();
        int ohneName = 0;
        int max = 0;
        int min = Integer.MAX_VALUE;
        for (String[] z : zeilen) {
            int id = Integer.parseInt(z[0].trim());
            int index = z[2] == null ? -1 : Integer.parseInt(z[2].trim());
            max = Math.max(max, index);
            min = Math.min(min, index);
            if (z[1] == null || z[1].isBlank()) {
                ohneName++;
                continue;
            }
            String k = schluessel(z[1]);
            Zeile zeile = new Zeile(id, z[1]);
            Zeile frueher = gemappt.putIfAbsent(k, zeile);
            if (frueher != null) {
                // mehrdeutig (z. B. 'A.jpg' und ' a.jpg'): vor jeder Aenderung abweisen
                throw new Schreibvorgang.FachlicheAblehnung("Mehrdeutige Zuordnung: die Mapping-Eintraege '"
                        + frueher.dateiname() + "' (MappingID " + frueher.mappingId() + ") und '" + z[1]
                        + "' (MappingID " + id + ") bezeichnen dieselbe Datei. Das Mapping wurde nicht geaendert; "
                        + "bitte manuell klaeren.");
            }
            if (!dateien.contains(k)) {
                verwaist.add(zeile);
            }
        }
        return new Bestand(zeilen.size(), ohneName, max, zeilen.isEmpty() ? 0 : min, gemappt, verwaist);
    }

    /**
     * ORD-SEC-02b.1 (K3): Loescht die bestaetigten verwaisten Eintraege und baut auf Wunsch den BildIndex
     * neu auf - beides in <em>einer</em> Transaktion. Alle noetigen Freigaben werden vorab geprueft. Der
     * Bestand muss der bestaetigten Liste entsprechen; gemeldet werden die tatsaechlich betroffenen Zeilen.
     */
    public Bereinigung bereinigeMapping(int bandId, List<String> bestaetigteVerwaiste, List<String> dateinamen,
                                        boolean neuIndizieren) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(Schreibeinstieg.MAPPING_EINTRAG_LOESCHEN);
        if (neuIndizieren) {
            de.kluecki.ordinata.security.Schreibschutz.pruefe(Schreibeinstieg.BILDINDEX_NEUAUFBAU);
        }
        if (bandId <= 0 || dateinamen == null || bestaetigteVerwaiste == null) {
            throw new IllegalArgumentException("Band und Dateiliste sind erforderlich.");
        }
        List<String> verwaiste = List.copyOf(bestaetigteVerwaiste);

        return Schreibvorgang.ausfuehren(Schreibeinstieg.MAPPING_EINTRAG_LOESCHEN,
                "Mapping bereinigen Band " + bandId + " (" + verwaiste.size() + " verwaist bestaetigt, "
                        + (neuIndizieren ? "mit" : "ohne") + " Neuindizierung)", v -> {
            v.sichereBand(bandId);
            Set<String> dateien = dateiSchluessel(dateinamen);
            Bestand b = leseBestand(v, bandId, dateien);
            // ORD-SEC-02b.2c: bestaetigt sind die exakten Datenbankwerte (wie angezeigt), jeder genau einmal
            Set<String> bestaetigt = new HashSet<>();
            for (String d : verwaiste) {
                if (d == null || !bestaetigt.add(d)) {
                    throw new Schreibvorgang.FachlicheAblehnung("Die bestaetigte Liste enthaelt einen Eintrag mehrfach "
                            + "oder leer. Das Mapping wurde nicht geaendert.");
                }
            }
            Set<String> verwaistLautDb = new HashSet<>();
            for (Zeile z : b.verwaist()) {
                verwaistLautDb.add(z.dateiname());
            }
            if (b.ohneName() > 0 || !verwaistLautDb.equals(bestaetigt)) {
                throw new Schreibvorgang.FachlicheAblehnung("Der Mapping-Bestand entspricht nicht mehr der Anzeige "
                        + "(verwaist laut Datenbank: " + b.verwaistZeilen() + ", bestaetigt: " + bestaetigt.size()
                        + ", ohne Dateiname: " + b.ohneName() + "). Bitte den Dialog neu oeffnen.");
            }
            int geloescht = 0;
            try (PreparedStatement ps = v.verbindung().prepareStatement("""
                    DELETE FROM dbo.SeitenMapping
                    WHERE MappingID = ?
                      AND BandID = ?
                    """)) {
                for (Zeile z : b.verwaist()) {
                    v.vorher("dbo.SeitenMapping", "MappingID = ? AND BandID = ?", z.mappingId(), bandId);
                    ps.setInt(1, z.mappingId());
                    ps.setInt(2, bandId);
                    geloescht += Schreibvorgang.erwarte(ps.executeUpdate(), 1,
                            "Mapping-Eintrag " + z.dateiname() + " (MappingID " + z.mappingId() + ") loeschen");
                }
            }
            Schreibvorgang.erwarte(geloescht, b.verwaistZeilen(), "verwaiste Mapping-Eintraege loeschen");
            int neu = neuIndizieren ? positioniere(v, Schreibeinstieg.BILDINDEX_NEUAUFBAU, bandId, dateinamen, dateien, false) : 0;
            v.detail("Bereinigt: " + geloescht + " Zeilen geloescht, " + neu + " neu indiziert");
            return new Bereinigung(geloescht, neu);
        });
    }

    /**
     * Baut den BildIndex nach der Dateireihenfolge neu auf (eine Transaktion). ORD-SEC-02b.1 (W5):
     * nur ohne verwaiste Eintraege, mit Pruefung aller Zeilenzahlen und der resultierenden Indizes.
     */
    public int synchronisiereBildIndexNachDateinamen(int bandId, List<String> dateinamen) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.BILDINDEX_NEUAUFBAU);

        if (bandId <= 0 || dateinamen == null || dateinamen.isEmpty()) {
            return 0;
        }
        return Schreibvorgang.ausfuehren(Schreibeinstieg.BILDINDEX_NEUAUFBAU,
                "BildIndex Band " + bandId + " (" + dateinamen.size() + " Dateien)", v -> {
            v.sichereBand(bandId);
            int n = positioniere(v, Schreibeinstieg.BILDINDEX_NEUAUFBAU, bandId, dateinamen, dateiSchluessel(dateinamen), false);
            v.detail("BildIndex: " + n + " Zeilen neu indiziert");
            return n;
        });
    }

    /**
     * Ergaenzt fehlende Mapping-Eintraege und positioniert alle Eintraege nach der Dateireihenfolge
     * (eine Transaktion). ORD-SEC-02b.1 (W5): Verwaiste Eintraege (z. B. fehlende Bilddatei) werden nicht
     * verschoben, sondern fuehren zur Ablehnung; sie sind zuerst bewusst zu bereinigen.
     */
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
        return Schreibvorgang.ausfuehren(Schreibeinstieg.MAPPING_SYNCHRONISIEREN,
                "Mapping synchronisieren Band " + bandId + " (" + dateinamen.size() + " Dateien)", v -> {
            v.sichereBand(bandId);
            int ergaenzt = positioniere(v, Schreibeinstieg.MAPPING_SYNCHRONISIEREN, bandId, dateinamen, dateiSchluessel(dateinamen), true);
            v.detail("Synchronisiert: " + ergaenzt + " Eintraege ergaenzt");
            return ergaenzt;
        });
    }

    /**
     * Gemeinsamer, abgesicherter Neuaufbau: (1) Bestand lesen und pruefen, (2) alle Zeilen geschlossen in
     * einen freien Bereich oberhalb der Dateianzahl verschieben (Zeilenzahl = Bestand), (3) optional fehlende
     * Dateien einfuegen (je genau 1 Zeile), (4) jede gemappte Datei auf ihre Position setzen (je genau 1
     * Zeile), (5) Ergebnis pruefen: Zeilenzahl unveraendert bzw. um die Ergaenzungen erhoeht, kein Index
     * ausserhalb 1..Dateianzahl.
     *
     * @return Anzahl ergaenzter Eintraege (einfuegen) bzw. neu indizierter Zeilen
     */
    private static int positioniere(Schreibvorgang v, Schreibeinstieg einstieg, int bandId, List<String> dateinamen,
                                    Set<String> dateien, boolean einfuegen) throws java.sql.SQLException {
        // nur innerhalb eines laufenden, vorab freigegebenen Schreibvorgangs aufrufbar (Parameter v)
        Bestand b = leseBestand(v, bandId, dateien);
        if (b.ohneName() > 0 || !b.verwaist().isEmpty()) {
            throw new Schreibvorgang.FachlicheAblehnung("Das Mapping enthaelt " + (b.verwaistZeilen() + b.ohneName())
                    + " Eintrag/Eintraege ohne passende Bilddatei. Bitte zuerst die verwaisten Eintraege bewusst "
                    + "bereinigen; das Mapping wurde nicht geaendert.");
        }
        if (b.anzahl() > 0 && b.minIndex() < 0) {
            throw new Schreibvorgang.FachlicheAblehnung("Das Mapping enthaelt negative BildIndex-Werte; "
                    + "bitte manuell klaeren. Das Mapping wurde nicht geaendert.");
        }
        int groesse = dateinamen.size();
        if (b.maxIndex() > 100_000_000) {
            throw new Schreibvorgang.FachlicheAblehnung("BildIndex-Werte ausserhalb des zulaessigen Bereichs; "
                    + "bitte manuell klaeren.");
        }
        int verschiebung = Math.max(b.maxIndex(), groesse) + 1;
        try (PreparedStatement ps = v.verbindung().prepareStatement("""
                UPDATE dbo.SeitenMapping
                SET BildIndex = BildIndex + ?
                WHERE BandID = ?
                """)) {
            ps.setInt(1, verschiebung);
            ps.setInt(2, bandId);
            Schreibvorgang.erwarte(ps.executeUpdate(), b.anzahl(), "BildIndex-Werte verschieben");
        }

        int ergaenzt = 0;
        if (einfuegen) {
            try (PreparedStatement ps = v.verbindung().prepareStatement("""
                    INSERT INTO dbo.SeitenMapping
                        (BandID, BildIndex, Dateiname, LogischeSeite)
                    VALUES (?, ?, ?, ?)
                    """)) {
                for (int i = 0; i < groesse; i++) {
                    String d = dateinamen.get(i);
                    if (d == null || d.isBlank() || b.gemappt().containsKey(schluessel(d))) {
                        continue;
                    }
                    ps.setInt(1, bandId);
                    ps.setInt(2, i + 1);
                    ps.setString(3, d);
                    ps.setString(4, String.valueOf(i + 1));
                    Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Mapping-Eintrag " + d + " ergaenzen");
                    ergaenzt++;
                }
            }
        }

        int positioniert = 0;
        try (PreparedStatement ps = v.verbindung().prepareStatement("""
                UPDATE dbo.SeitenMapping
                SET BildIndex = ?
                WHERE MappingID = ?
                  AND BandID = ?
                """)) {
            for (int i = 0; i < groesse; i++) {
                String d = dateinamen.get(i);
                Zeile z = d == null || d.isBlank() ? null : b.gemappt().get(schluessel(d));
                if (z == null) {
                    continue;
                }
                ps.setInt(1, i + 1);
                ps.setInt(2, z.mappingId());
                ps.setInt(3, bandId);
                Schreibvorgang.erwarte(ps.executeUpdate(), 1,
                        "BildIndex fuer " + d + " (MappingID " + z.mappingId() + ") setzen");
                positioniert++;
            }
        }
        Schreibvorgang.erwarte(positioniert, b.anzahl(), "positionierte Mapping-Eintraege");

        Schreibvorgang.erwarte(v.sperreUndZaehle("dbo.SeitenMapping", "BandID = ?", bandId),
                b.anzahl() + ergaenzt, "Mapping-Eintraege nach dem Neuaufbau");
        Schreibvorgang.erwarte(v.sperreUndZaehle("dbo.SeitenMapping", "BandID = ? AND (BildIndex < 1 OR BildIndex > ?)",
                bandId, groesse), 0, "BildIndex ausserhalb 1.." + groesse);
        return einfuegen ? ergaenzt : positioniert;
    }

}
