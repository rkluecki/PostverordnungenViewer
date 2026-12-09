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
            // ORD-DATA-01b.2: gemeinsame Integritaetspruefung in derselben Transaktion
            pruefeEinfuegung(v, mapping.getBandID(), Map.of(mapping.getBildIndex(),
                    mapping.getDateiname() == null ? "" : mapping.getDateiname()), false);
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

                stmt.setInt(1, mapping.getBandID());
                stmt.setInt(2, mapping.getBildIndex());
                stmt.setString(3, mapping.getDateiname());
                // ORD-DATA-01d.2: positionsgleich; ein uebergebener Wert wird ignoriert
                stmt.setString(4, logischeSeite(mapping.getBildIndex()));

                Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Mapping-Eintrag anlegen");
            }
            v.detail("neu: " + mapping.getDateiname() + " -> " + logischeSeite(mapping.getBildIndex()));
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
            // ORD-DATA-01b.2: gemeinsame Integritaetspruefung in derselben Transaktion; Positionen, an denen
            // bereits dieselbe Datei steht, werden uebersprungen, jede andere Belegung fuehrt zur Ablehnung
            Map<Integer, String> geplant = new java.util.LinkedHashMap<>();
            for (int i = 0; i < dateinamen.size(); i++) {
                String dateiname = dateinamen.get(i);
                if (dateiname != null && !dateiname.isBlank()) {
                    geplant.put(i + 1, dateiname);
                }
            }
            Map<Integer, String> neu = pruefeEinfuegung(v, bandId, geplant, true);
            int angelegt = 0;
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {
                for (Map.Entry<Integer, String> e : neu.entrySet()) {
                    int bildIndex = e.getKey();
                    stmt.setInt(1, bandId);
                    stmt.setInt(2, bildIndex);
                    stmt.setString(3, e.getValue());
                    stmt.setString(4, logischeSeite(bildIndex));
                    stmt.setInt(5, bandId);
                    stmt.setInt(6, bildIndex);
                    angelegt += Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Grundmapping Position " + bildIndex);
                }
            }
            v.detail("Grundmapping: " + angelegt + " Eintraege angelegt");
            return null;
        });
    }

    // ORD-DATA-01d.2 (E-D1): updateLogischeSeite entfernt. LogischeSeite wird ausschliesslich als Positionskopie
    // gemeinsam mit BildIndex geschrieben (positionsgleich, siehe logischeSeite(int)).

    /** ORD-DATA-01d.2: einzige Bildungsregel der Positionskopie {@code LogischeSeite = BildIndex}. */
    static String logischeSeite(int bildIndex) {
        return String.valueOf(bildIndex);
    }

    /**
     * ORD-SEC-02c.6i: Logische Seite der identischen Mapping-Zeile ({@link #identischeZeilen}); ohne oder
     * bei mehrdeutiger Zuordnung null.
     */
    public String findLogischeSeiteByBandIdAndDateiname(int bandId, String dateiname) {
        try {
            return ladeMappingAnzeige(bandId, dateiname).logischeSeite();
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    public record MappingAnzeige(int anzahl, String logischeSeite) {
    }

    /** Anzahl und identische Dateizuordnung aus denselben Mapping-Zeilen. */
    public MappingAnzeige ladeMappingAnzeige(int bandId, String dateiname) throws java.sql.SQLException {

        if (dateiname == null || dateiname.isBlank()) {
            return new MappingAnzeige(0, null);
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

        }

        List<String[]> treffer = identischeZeilen(zeilen, dateiname);
        return new MappingAnzeige(zeilen.size(), treffer.size() == 1 ? treffer.get(0)[2] : null);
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

            Map<Integer, String> geplant = new java.util.LinkedHashMap<>();
            int bildIndex = 1;
            for (String dateiname : dateinamen) {
                if (dateiname != null && !dateiname.isBlank() && !vorhandeneDateinamen.contains(schluessel(dateiname))) {
                    geplant.put(bildIndex, dateiname);
                }
                bildIndex++;
            }
            // ORD-DATA-01b.2: gemeinsame Integritaetspruefung in derselben Transaktion
            pruefeEinfuegung(v, bandId, geplant, false);
            try (PreparedStatement psInsert = conn.prepareStatement(sqlInsert)) {
                int anzahlErgaenzt = 0;
                for (Map.Entry<Integer, String> e : geplant.entrySet()) {
                    psInsert.setInt(1, bandId);
                    psInsert.setInt(2, e.getKey());
                    psInsert.setString(3, e.getValue());
                    psInsert.setString(4, logischeSeite(e.getKey()));
                    anzahlErgaenzt += Schreibvorgang.erwarte(psInsert.executeUpdate(), 1,
                            "Mapping erweitern Position " + e.getKey());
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
    private record Zeile(int mappingId, String dateiname, int bildIndex) {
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
            Zeile zeile = new Zeile(id, z[1], index);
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
            pruefeVerwaisteOhneBezuege(v, bandId, b.verwaist());
            pruefeAbweichendeOcrAnGeloeschtenIndizes(b.verwaist(), () -> v.leseAlleGesperrt("dbo.SeitenOCR",
                    List.of("SeitenOCRID", "Dateiname", "BildIndex"), "BandID = ?", bandId));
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
        // ORD-DATA-01b: abhaengige Seitenbezuege lesen (gesperrt) und Mitfuehrung planen, bevor etwas geaendert wird
        Map<Integer, Integer> altNachId = new HashMap<>();
        Map<Integer, Integer> neuNachId = new HashMap<>();
        Map<String, Integer> idNachSchluessel = new HashMap<>();
        for (Map.Entry<String, Zeile> e : b.gemappt().entrySet()) {
            altNachId.put(e.getValue().mappingId(), e.getValue().bildIndex());
            idNachSchluessel.put(e.getKey(), e.getValue().mappingId());
        }
        // ORD-DATA-01b.1: vollstaendiger Endzustand einschliesslich der einzufuegenden Dateien
        Map<String, Integer> eingefuegt = new HashMap<>();
        for (int i = 0; i < groesse; i++) {
            String d = dateinamen.get(i);
            Zeile z = d == null || d.isBlank() ? null : b.gemappt().get(schluessel(d));
            if (z != null) {
                neuNachId.put(z.mappingId(), i + 1);
            } else if (einfuegen && d != null && !d.isBlank()) {
                eingefuegt.put(schluessel(d), i + 1);
            }
        }
        Mitfuehrung plan = planeMitfuehrung(altNachId, neuNachId, idNachSchluessel, eingefuegt,
                () -> v.leseAlleGesperrt("dbo.SeitenOCR", List.of("SeitenOCRID", "Dateiname", "BildIndex"),
                        "BandID = ?", bandId),
                () -> v.leseAlleGesperrt("dbo.OcrPruefentscheidung", List.of("OcrPruefentscheidungID", "BildIndex"),
                        "BandID = ?", bandId),
                () -> seitenbezuege(v, bandId));

        int verschiebung = Math.max(Math.max(b.maxIndex(), groesse), plan.maxEntscheidungsIndex()) + 1;
        // ORD-DATA-01d.2 (ORD-105): BildIndex und LogischeSeite in beiden Stufen gemeinsam. Nach Stufe 1 traegt keine
        // Zeile des Bandes mehr eine logische Seite aus 1..Dateianzahl; Einfuegen und Positionieren verletzen
        // UX (BandID, LogischeSeite) daher nicht mehr. Rechte Seite = Werte vor dem UPDATE (SQL-Server-Semantik).
        try (PreparedStatement ps = v.verbindung().prepareStatement("""
                UPDATE dbo.SeitenMapping
                SET BildIndex = BildIndex + ?,
                    LogischeSeite = CONVERT(nvarchar(20), BildIndex + ?)
                WHERE BandID = ?
                """)) {
            ps.setInt(1, verschiebung);
            ps.setInt(2, verschiebung);
            ps.setInt(3, bandId);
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
                    ps.setString(4, logischeSeite(i + 1));
                    Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Mapping-Eintrag " + d + " ergaenzen");
                    ergaenzt++;
                }
            }
        }

        int positioniert = 0;
        try (PreparedStatement ps = v.verbindung().prepareStatement("""
                UPDATE dbo.SeitenMapping
                SET BildIndex = ?,
                    LogischeSeite = ?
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
                ps.setString(2, logischeSeite(i + 1));
                ps.setInt(3, z.mappingId());
                ps.setInt(4, bandId);
                Schreibvorgang.erwarte(ps.executeUpdate(), 1,
                        "BildIndex fuer " + d + " (MappingID " + z.mappingId() + ") setzen");
                positioniert++;
            }
        }
        Schreibvorgang.erwarte(positioniert, b.anzahl(), "positionierte Mapping-Eintraege");
        fuehreMit(v, bandId, plan, verschiebung);

        Schreibvorgang.erwarte(v.sperreUndZaehle("dbo.SeitenMapping", "BandID = ?", bandId),
                b.anzahl() + ergaenzt, "Mapping-Eintraege nach dem Neuaufbau");
        // ORD-DATA-01d.2: zusaetzlich Positionsgleichheit LogischeSeite = BildIndex fuer alle Zeilen des Bandes
        Schreibvorgang.erwarte(v.sperreUndZaehle("dbo.SeitenMapping", "BandID = ? AND (BildIndex < 1 OR BildIndex > ? "
                + "OR LogischeSeite IS NULL OR LogischeSeite <> CONVERT(nvarchar(20), BildIndex))",
                bandId, groesse), 0, "BildIndex ausserhalb 1.." + groesse + " oder LogischeSeite ungleich BildIndex");
        return einfuegen ? ergaenzt : positioniert;
    }


    // ======================================================================== ORD-DATA-01b

    /** Gesperrtes Lesen abhaengiger Zeilen (nur innerhalb eines laufenden Schreibvorgangs). */
    @FunctionalInterface
    interface Leser {
        List<String[]> lese() throws java.sql.SQLException;
    }

    /**
     * Mitfuehrung beim BildIndex-Neuaufbau: OCR-Zeilen und Pruefentscheidungen, jeweils
     * Datensatzschluessel -> {alter Index, neuer Index}; nur tatsaechlich verschobene Zeilen.
     */
    record Mitfuehrung(Map<Integer, int[]> ocr, Map<Integer, int[]> entscheidungen, int maxEntscheidungsIndex) {
        static final Mitfuehrung LEER = new Mitfuehrung(Map.of(), Map.of(), 0);
    }

    private static final int MAX_BEISPIELE = 5;

    /**
     * ORD-DATA-01b/01b.1: Plant die Mitfuehrung abhaengiger Seitenbezuege anhand des vollstaendigen Endzustands
     * (verschobene, unveraenderte und neu eingefuegte Mapping-Zeilen; geloeschte Zeilen sind beim Aufruf bereits
     * entfernt und werden zuvor durch {@link #pruefeVerwaisteOhneBezuege} abgesichert). Betroffen ist jede
     * Position, deren Belegung sich zwischen Bestand und Endzustand unterscheidet.
     * <ul>
     *   <li>OCR-Zeilen: Mehrdeutige Zuordnungen (mehrere OCR-Zeilen derselben Datei) werden abgewiesen. Passt eine
     *       OCR-Zeile zu ihrer Mapping-Zeile, wird sie ueber den Dateinamen mitgefuehrt. Eine bereits abweichende
     *       Zeile bleibt unberuehrt, solange ihre Mapping-Zeile unveraendert bleibt; sonst Abweisung. Eine OCR-Zeile
     *       ohne Mapping, deren Datei neu eingefuegt wird, muss bereits den Zielindex tragen; sonst Abweisung.
     *       Fuer jede bereits abweichende Zeile (ohne Mapping oder mit anderem Index) gilt zusaetzlich: Die Seite am
     *       gespeicherten OCR-Index darf zwischen Bestand und Endzustand nicht wechseln (auch nicht von unbelegt
     *       zu belegt oder umgekehrt); sonst Abweisung. Loeschungen prueft
     *       {@link #pruefeAbweichendeOcrAnGeloeschtenIndizes} vor dem DELETE.</li>
     *   <li>Pruefentscheidungen: Mitfuehrung ueber die MappingID der bisherigen Indexzeile. Eine verwaiste
     *       Entscheidung (keine Mapping-Zeile) darf durch den Endzustand keine Seite erhalten; sonst Abweisung.</li>
     *   <li>Fachliche Seitenbezuege (Heft, HeftEintrag, Inhaltseinheit), die eine betroffene Position erreichen,
     *       sind ohne stabile Referenz nicht eindeutig umzurechnen: Abweisung.</li>
     * </ul>
     * Unterscheidet sich der Endzustand an keiner Position vom Bestand, aendert sich keine Bedeutung; dann wird
     * nichts gelesen und nichts mitgefuehrt.
     */
    static Mitfuehrung planeMitfuehrung(Map<Integer, Integer> altNachId, Map<Integer, Integer> neuNachId,
                                        Map<String, Integer> idNachSchluessel, Map<String, Integer> eingefuegt,
                                        Leser ocrLeser, Leser entscheidungsLeser, Leser bezugsLeser)
            throws java.sql.SQLException {
        Map<Integer, String> bestand = new HashMap<>();
        Map<Integer, String> endzustand = new HashMap<>();
        Map<Integer, Integer> idNachAltIndex = new HashMap<>();
        for (Map.Entry<Integer, Integer> e : altNachId.entrySet()) {
            bestand.put(e.getValue(), "M" + e.getKey());
            idNachAltIndex.put(e.getValue(), e.getKey());
        }
        for (Map.Entry<Integer, Integer> e : neuNachId.entrySet()) {
            endzustand.put(e.getValue(), "M" + e.getKey());
        }
        for (Map.Entry<String, Integer> e : eingefuegt.entrySet()) {
            endzustand.put(e.getValue(), "N" + e.getKey());
        }
        int erste = Integer.MAX_VALUE;
        java.util.Set<Integer> positionen = new HashSet<>(bestand.keySet());
        positionen.addAll(endzustand.keySet());
        for (int pos : positionen) {
            if (!java.util.Objects.equals(bestand.get(pos), endzustand.get(pos))) {
                erste = Math.min(erste, pos);
            }
        }
        if (erste == Integer.MAX_VALUE) {
            return Mitfuehrung.LEER;
        }

        List<String> mehrdeutig = new ArrayList<>();
        List<String> ohneMapping = new ArrayList<>();
        List<String> abweichend = new ArrayList<>();
        Map<Integer, int[]> ocr = new java.util.LinkedHashMap<>();
        Map<String, Integer> ocrJeDatei = new HashMap<>();
        List<String[]> ocrZeilen = ocrLeser.lese();
        for (String[] z : ocrZeilen) {
            if (z[1] != null && !z[1].isBlank()) {
                ocrJeDatei.merge(schluessel(z[1]), 1, Integer::sum);
            }
        }
        for (String[] z : ocrZeilen) {
            int id = Integer.parseInt(z[0].trim());
            String k = z[1] == null || z[1].isBlank() ? null : schluessel(z[1]);
            Integer index = z[2] == null ? null : Integer.valueOf(z[2].trim());
            if (k != null && ocrJeDatei.get(k) > 1) {
                mehrdeutig.add(id + " (" + z[1] + ")");
                continue;
            }
            Integer mid = k == null ? null : idNachSchluessel.get(k);
            // ORD-DATA-01b.1: Seitenidentitaet am gespeicherten OCR-Index (Bestand vs. Endzustand, leer = null)
            boolean indexBelegungAendert = index != null
                    && !java.util.Objects.equals(bestand.get(index), endzustand.get(index));
            if (mid == null) {
                Integer ziel = k == null ? null : eingefuegt.get(k);
                if (ziel != null) {
                    if (!ziel.equals(index)) {
                        ohneMapping.add(id + " (" + z[1] + ": Index " + index + ", neu eingefuegt auf " + ziel + ")");
                    }
                } else if (indexBelegungAendert) {
                    ohneMapping.add(id + " (" + z[1] + ": Seite am Index " + index + " wechselt)");
                }
                continue;   // ohne Mapping, Belegung am gespeicherten Index unveraendert: Bedeutung unveraendert
            }
            int alt = altNachId.get(mid);
            int neu = neuNachId.get(mid);
            if (index == null || index != alt) {
                // bereits abweichend: weder die Position der zugeordneten Seite noch die Seite am OCR-Index darf wechseln
                if (neu != alt || indexBelegungAendert) {
                    abweichend.add(id + " (" + z[1] + ": " + index + " statt " + alt
                            + (neu != alt ? ", Seite wandert auf " + neu : ", Seite am Index " + index + " wechselt") + ")");
                }
                continue;   // abweichend, betroffene Positionen unveraendert: bleibt sichtbar und unberuehrt
            }
            if (neu != alt) {
                ocr.put(id, new int[]{alt, neu});
            }
        }
        if (!mehrdeutig.isEmpty() || !ohneMapping.isEmpty() || !abweichend.isEmpty()) {
            throw new Schreibvorgang.FachlicheAblehnung("Der BildIndex-Neuaufbau wuerde OCR-Zuordnungen verlieren oder "
                    + "verfaelschen: " + mehrdeutig.size() + " mehrdeutige OCR-Zeile(n) " + beispiele(mehrdeutig) + ", "
                    + ohneMapping.size() + " OCR-Zeile(n) ohne Mapping-Eintrag mit abweichendem Zielindex oder "
                    + "wechselnder Seite am gespeicherten Index "
                    + beispiele(ohneMapping) + ", " + abweichend.size()
                    + " OCR-Zeile(n) mit bereits abweichendem BildIndex " + beispiele(abweichend)
                    + ". Bitte zuerst fachlich klaeren (ORD-DATA-01c); das Mapping wurde nicht geaendert.");
        }

        List<String> verwaist = new ArrayList<>();
        Map<Integer, int[]> entscheidungen = new java.util.LinkedHashMap<>();
        int maxEntscheidung = 0;
        for (String[] z : entscheidungsLeser.lese()) {
            int id = Integer.parseInt(z[0].trim());
            int alt = Integer.parseInt(z[1].trim());
            maxEntscheidung = Math.max(maxEntscheidung, alt);
            Integer mid = idNachAltIndex.get(alt);
            if (mid == null) {
                if (endzustand.containsKey(alt)) {
                    verwaist.add(id + " (Index " + alt + " erhielte " + endzustand.get(alt).substring(1) + ")");
                }
                continue;   // verwaist und bleibt verwaist: Bedeutung unveraendert
            }
            int neu = neuNachId.get(mid);
            if (neu != alt) {
                entscheidungen.put(id, new int[]{alt, neu});
            }
        }
        if (!verwaist.isEmpty()) {
            throw new Schreibvorgang.FachlicheAblehnung("Der BildIndex-Neuaufbau wuerde verwaisten Pruefentscheidungen "
                    + "eine neue Seite zuordnen: " + verwaist.size() + " Entscheidung(en) " + beispiele(verwaist)
                    + ". Bitte zuerst fachlich klaeren; das Mapping wurde nicht geaendert.");
        }

        List<String> bezuege = new ArrayList<>();
        for (String[] z : bezugsLeser.lese()) {
            Integer von = z[1] == null ? null : Integer.valueOf(z[1].trim());
            Integer bis = z[2] == null ? null : Integer.valueOf(z[2].trim());
            int hoechste = Math.max(von == null ? 0 : von, bis == null ? 0 : bis);
            if (hoechste >= erste) {
                bezuege.add(z[0] + " S. " + von + "-" + bis);
            }
        }
        if (!bezuege.isEmpty()) {
            throw new Schreibvorgang.FachlicheAblehnung("Der BildIndex-Neuaufbau aendert die Seitenbelegung ab Position "
                    + erste + "; " + bezuege.size() + " fachliche Seitenbezuege (Heft, HeftEintrag, Inhaltseinheit) "
                    + "reichen in diesen Bereich " + beispiele(bezuege) + ". Sie beruhen auf Bildpositionen und koennen "
                    + "mit dem bestehenden Schema nicht eindeutig mitgefuehrt werden. Das Mapping wurde nicht geaendert.");
        }
        return new Mitfuehrung(ocr, entscheidungen, maxEntscheidung);
    }

    /**
     * ORD-DATA-01b.2: gemeinsame Integritaetspruefung der reinen Einfuegepfade (Einzeleintrag, Grundmapping,
     * Erweiterung) innerhalb der Schreibtransaktion. Liest den Mapping-Bestand gesperrt und verweigert unklare
     * Seitenidentitaet (Zeilen ohne Dateiname oder Index, mehrfach gemappte Datei, belegte Zielposition, bereits an
     * anderer Position gemappte oder mehrfach geplante Datei). Danach gilt dieselbe Regel wie fuer Neuaufbau und
     * Synchronisierung ({@link #planeMitfuehrung}, vorhandene Zeilen bleiben stehen): verwaiste Pruefentscheidungen,
     * abweichende OCR-Zeilen und fachliche Seitenbezuege an betroffenen Positionen fuehren zur Ablehnung.
     *
     * @param geplant Position -> Dateiname der einzufuegenden Zeilen
     * @param gleicheUeberspringen Position, an der bereits dieselbe Datei steht, auslassen (Grundmapping)
     * @return die tatsaechlich einzufuegenden Zeilen
     */
    static Map<Integer, String> pruefeEinfuegung(Schreibvorgang v, int bandId, Map<Integer, String> geplant,
                                                 boolean gleicheUeberspringen) throws java.sql.SQLException {
        if (geplant.isEmpty()) {
            return geplant;
        }
        Map<Integer, Integer> positionNachId = new HashMap<>();
        Map<String, Integer> idNachSchluessel = new HashMap<>();
        Map<Integer, String> schluesselNachPosition = new HashMap<>();
        List<String> unklar = new ArrayList<>();
        for (String[] z : v.leseAlleGesperrt("dbo.SeitenMapping", List.of("MappingID", "Dateiname", "BildIndex"),
                "BandID = ?", bandId)) {
            int id = Integer.parseInt(z[0].trim());
            if (z[1] == null || z[1].isBlank() || z[2] == null) {
                unklar.add("MappingID " + id + " ohne Dateiname oder Index");
                continue;
            }
            int index = Integer.parseInt(z[2].trim());
            positionNachId.put(id, index);
            schluesselNachPosition.put(index, schluessel(z[1]));
            if (idNachSchluessel.put(schluessel(z[1]), id) != null) {
                unklar.add(z[1] + " mehrfach gemappt");
            }
        }
        Map<Integer, String> neu = new java.util.LinkedHashMap<>();
        Map<String, Integer> eingefuegt = new HashMap<>();
        for (Map.Entry<Integer, String> e : geplant.entrySet()) {
            String d = e.getValue();
            if (d == null || d.isBlank() || e.getKey() == null || e.getKey() < 1) {
                unklar.add("Eintrag ohne Dateiname oder gueltige Position");
                continue;
            }
            String k = schluessel(d);
            String dort = schluesselNachPosition.get(e.getKey());
            if (gleicheUeberspringen && k.equals(dort)) {
                continue;
            }
            if (dort != null) {
                unklar.add("Position " + e.getKey() + " ist belegt (" + d + ")");
            } else if (idNachSchluessel.containsKey(k)) {
                unklar.add(d + " ist bereits an Position " + positionNachId.get(idNachSchluessel.get(k)) + " gemappt");
            } else if (eingefuegt.put(k, e.getKey()) != null) {
                unklar.add(d + " mehrfach geplant");
            } else {
                neu.put(e.getKey(), d);
            }
        }
        if (!unklar.isEmpty()) {
            throw new Schreibvorgang.FachlicheAblehnung("Die Seitenidentitaet ist nicht eindeutig: " + unklar.size()
                    + " Befund(e) " + beispiele(unklar) + ". Das Mapping wurde nicht geaendert.");
        }
        Mitfuehrung plan = planeMitfuehrung(positionNachId, positionNachId, idNachSchluessel, eingefuegt,
                () -> v.leseAlleGesperrt("dbo.SeitenOCR", List.of("SeitenOCRID", "Dateiname", "BildIndex"),
                        "BandID = ?", bandId),
                () -> v.leseAlleGesperrt("dbo.OcrPruefentscheidung", List.of("OcrPruefentscheidungID", "BildIndex"),
                        "BandID = ?", bandId),
                () -> seitenbezuege(v, bandId));
        if (!plan.ocr().isEmpty() || !plan.entscheidungen().isEmpty()) {
            throw new IllegalStateException("Einfuegung ohne Verschiebung darf nichts mitfuehren.");
        }
        return neu;
    }

    /**
     * ORD-DATA-01b.1: Eine Loeschung entfernt die Seite an ihrem Index. Eine OCR-Zeile einer anderen Datei, die
     * auf diesem Index gespeichert ist (also bereits abweichend zugeordnet), wuerde ihre Seitenidentitaet
     * verlieren: Abweisung vor jeder Aenderung. OCR-Zeilen der geloeschten Datei selbst prueft
     * {@link #pruefeVerwaisteOhneBezuege}.
     */
    static void pruefeAbweichendeOcrAnGeloeschtenIndizes(List<Zeile> geloescht, Leser ocrLeser)
            throws java.sql.SQLException {
        if (geloescht.isEmpty()) {
            return;
        }
        Map<Integer, String> dateiNachIndex = new HashMap<>();
        for (Zeile z : geloescht) {
            dateiNachIndex.put(z.bildIndex(), schluessel(z.dateiname()));
        }
        List<String> betroffen = new ArrayList<>();
        for (String[] z : ocrLeser.lese()) {
            Integer index = z[2] == null ? null : Integer.valueOf(z[2].trim());
            if (index == null || !dateiNachIndex.containsKey(index)) {
                continue;
            }
            String k = z[1] == null ? null : schluessel(z[1]);
            if (!dateiNachIndex.get(index).equals(k)) {
                betroffen.add(z[0].trim() + " (" + z[1] + " auf Index " + index + ")");
            }
        }
        if (!betroffen.isEmpty()) {
            throw new Schreibvorgang.FachlicheAblehnung("Die Bereinigung wuerde die Seite am gespeicherten Index "
                    + betroffen.size() + " bereits abweichend zugeordneter OCR-Zeile(n) entfernen " + beispiele(betroffen)
                    + ". Bitte zuerst fachlich klaeren; das Mapping wurde nicht geaendert.");
        }
    }

    private static String beispiele(List<String> liste) {
        if (liste.isEmpty()) {
            return "";
        }
        return liste.subList(0, Math.min(MAX_BEISPIELE, liste.size())) + (liste.size() > MAX_BEISPIELE ? " ..." : "");
    }

    /** Fachliche Seitenbezuege des Bandes: {Bezeichnung, SeiteVon, SeiteBis} (gesperrt gelesen). */
    private static List<String[]> seitenbezuege(Schreibvorgang v, int bandId) throws java.sql.SQLException {
        List<String[]> alle = new ArrayList<>();
        for (String[] z : v.leseAlleGesperrt("dbo.Heft", List.of("HeftID", "SeiteVon", "SeiteBis"), "BandID = ?", bandId)) {
            alle.add(new String[]{"Heft " + z[0], z[1], z[2]});
        }
        for (String[] z : v.leseAlleGesperrt("dbo.HeftEintrag", List.of("HeftEintragID", "SeiteVon", "SeiteBis"),
                "HeftID IN (SELECT HeftID FROM dbo.Heft WHERE BandID = ?)", bandId)) {
            alle.add(new String[]{"HeftEintrag " + z[0], z[1], z[2]});
        }
        for (String[] z : v.leseAlleGesperrt("dbo.Inhaltseinheit", List.of("InhaltseinheitID", "SeiteVon", "SeiteBis"),
                "QuelleID = ? OR HeftEintragID IN (SELECT e.HeftEintragID FROM dbo.HeftEintrag e "
                        + "JOIN dbo.Heft h ON h.HeftID = e.HeftID WHERE h.BandID = ?)", bandId, bandId)) {
            alle.add(new String[]{"Inhaltseinheit " + z[0], z[1], z[2]});
        }
        return alle;
    }

    /**
     * Fuehrt OCR-Zeilen und Pruefentscheidungen in derselben Transaktion mit. OCR: je Zeile genau 1 Treffer
     * (adressiert ueber SeitenOCRID und alten Index). Entscheidungen: zweistufig ueber einen freien Bereich
     * wegen UQ (BandID, BildIndex), vorher protokolliert.
     */
    private static void fuehreMit(Schreibvorgang v, int bandId, Mitfuehrung plan, int verschiebung)
            throws java.sql.SQLException {
        if (plan.ocr().isEmpty() && plan.entscheidungen().isEmpty()) {
            return;
        }
        try (PreparedStatement ps = v.verbindung().prepareStatement("""
                UPDATE dbo.SeitenOCR
                SET BildIndex = ?,
                    LogischeSeite = ?
                WHERE SeitenOCRID = ?
                  AND BandID = ?
                  AND BildIndex = ?
                """)) {
            // ORD-DATA-01d.2: beide Positionskopien der OCR-Zeile (BildIndex, LogischeSeite) gemeinsam mitfuehren
            for (Map.Entry<Integer, int[]> e : plan.ocr().entrySet()) {
                ps.setInt(1, e.getValue()[1]);
                ps.setString(2, logischeSeite(e.getValue()[1]));
                ps.setInt(3, e.getKey());
                ps.setInt(4, bandId);
                ps.setInt(5, e.getValue()[0]);
                Schreibvorgang.erwarte(ps.executeUpdate(), 1, "OCR-Zeile " + e.getKey() + " mitfuehren");
            }
        }
        String sqlEntscheidung = """
                UPDATE dbo.OcrPruefentscheidung
                SET BildIndex = ?
                WHERE OcrPruefentscheidungID = ?
                  AND BandID = ?
                  AND BildIndex = ?
                """;
        for (Integer id : plan.entscheidungen().keySet()) {
            v.vorher("dbo.OcrPruefentscheidung", "OcrPruefentscheidungID = ? AND BandID = ?", id, bandId);
        }
        for (int stufe = 1; stufe <= 2; stufe++) {
            try (PreparedStatement ps = v.verbindung().prepareStatement(sqlEntscheidung)) {
                for (Map.Entry<Integer, int[]> e : plan.entscheidungen().entrySet()) {
                    int alt = e.getValue()[0];
                    int neu = e.getValue()[1];
                    ps.setInt(1, stufe == 1 ? neu + verschiebung : neu);
                    ps.setInt(2, e.getKey());
                    ps.setInt(3, bandId);
                    ps.setInt(4, stufe == 1 ? alt : neu + verschiebung);
                    Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Pruefentscheidung " + e.getKey() + " mitfuehren");
                }
            }
        }
        v.detail("Mitgefuehrt: " + plan.ocr().size() + " OCR-Zeilen, " + plan.entscheidungen().size()
                + " Pruefentscheidungen " + plan.entscheidungen().entrySet().stream()
                .map(e -> e.getKey() + ":" + e.getValue()[0] + "->" + e.getValue()[1]).toList());
    }

    /**
     * ORD-DATA-01b: Verwaiste Mapping-Zeilen werden nur geloescht, wenn keine OCR-Zeile (gleiche Datei) und
     * keine Pruefentscheidung (gleicher Index) an ihnen haengt; sonst kontrollierte Ablehnung.
     */
    private static void pruefeVerwaisteOhneBezuege(Schreibvorgang v, int bandId, List<Zeile> verwaist)
            throws java.sql.SQLException {
        if (verwaist.isEmpty()) {
            return;
        }
        Set<String> dateien = new HashSet<>();
        Set<Integer> indizes = new HashSet<>();
        for (Zeile z : verwaist) {
            dateien.add(schluessel(z.dateiname()));
            indizes.add(z.bildIndex());
        }
        List<String> bezuege = new ArrayList<>();
        for (String[] z : v.leseAlleGesperrt("dbo.SeitenOCR", List.of("SeitenOCRID", "Dateiname"), "BandID = ?", bandId)) {
            if (z[1] != null && dateien.contains(schluessel(z[1]))) {
                bezuege.add("OCR " + z[0] + " (" + z[1] + ")");
            }
        }
        for (String[] z : v.leseAlleGesperrt("dbo.OcrPruefentscheidung", List.of("OcrPruefentscheidungID", "BildIndex"),
                "BandID = ?", bandId)) {
            if (z[1] != null && indizes.contains(Integer.valueOf(z[1].trim()))) {
                bezuege.add("Pruefentscheidung " + z[0] + " (Index " + z[1].trim() + ")");
            }
        }
        if (!bezuege.isEmpty()) {
            throw new Schreibvorgang.FachlicheAblehnung("Die verwaisten Mapping-Eintraege tragen noch " + bezuege.size()
                    + " Bezuege " + beispiele(bezuege) + "; beim Loeschen ginge ihre Seitenzuordnung verloren. "
                    + "Bitte zuerst fachlich klaeren; das Mapping wurde nicht geaendert.");
        }
    }
}
