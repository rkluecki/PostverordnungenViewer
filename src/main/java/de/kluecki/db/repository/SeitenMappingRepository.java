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
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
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
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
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
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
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
            pruefeStabileBezuege(v, mapping.getBandID());
            v.detail("neu: " + mapping.getDateiname() + " -> " + logischeSeite(mapping.getBildIndex()));
            return null;
        });
    }

    public void initialisiereGrundmappingFuerBand(int bandId, List<String> uebergebeneDateinamen) {
        List<String> dateinamen = dateilistenAbbild(uebergebeneDateinamen);
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.GRUNDMAPPING);

        if (bandId <= 0) {
            return;
        }

        if (dateinamen != null && dateinamen.isEmpty()) {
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
                "Grundmapping Band " + bandId + " (" + (dateinamen == null ? 0 : dateinamen.size()) + " Dateien)", v -> {
            v.sichereBand(bandId);
            Seitenbereichsplan.pruefeDateiliste(dateinamen); // 01d.4c.1 F5: keine uebersprungenen Listenplaetze
            // ORD-DATA-01b.2: gemeinsame Integritaetspruefung in derselben Transaktion; Positionen, an denen
            // bereits dieselbe Datei steht, werden uebersprungen, jede andere Belegung fuehrt zur Ablehnung
            Map<Integer, String> geplant = new java.util.LinkedHashMap<>();
            for (int i = 0; i < dateinamen.size(); i++) {
                String dateiname = dateinamen.get(i);
                geplant.put(i + 1, dateiname);
            }
            boolean grundmapping = v.sperreUndZaehle("dbo.SeitenMapping", "BandID = ?", bandId) == 0;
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
            if (grundmapping && angelegt > 0) {
                bindeErsteBereiche(v, bandId);
            }
            pruefeStabileBezuege(v, bandId);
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
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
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
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return null;
    }

    public int erweitereMappingFuerBandFallsNoetig(int bandId, List<String> uebergebeneDateinamen) {
        List<String> dateinamen = dateilistenAbbild(uebergebeneDateinamen);
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.MAPPING_ERWEITERN);

        if (dateinamen != null && dateinamen.isEmpty()) {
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
                "Mapping erweitern Band " + bandId + " (" + (dateinamen == null ? 0 : dateinamen.size()) + " Dateien)", v -> {
            Connection conn = v.verbindung();
            v.sichereBand(bandId);
            Seitenbereichsplan.pruefeDateiliste(dateinamen);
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
                if (!vorhandeneDateinamen.contains(schluessel(dateiname))) {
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
                pruefeStabileBezuege(v, bandId);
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

    /** Dasselbe Listenabbild verwenden, bis die Transaktion abgeschlossen ist. */
    private static List<String> dateilistenAbbild(List<String> dateinamen) {
        return dateinamen == null ? null : new ArrayList<>(dateinamen);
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
        return bereinigeMapping(bandId, bestaetigteVerwaiste, dateinamen, neuIndizieren, null);
    }

    public Bereinigung bereinigeMapping(int bandId, List<String> bestaetigteVerwaiste, List<String> uebergebeneDateinamen,
                                        boolean neuIndizieren, String bestaetigterPlan) {
        List<String> dateinamen = dateilistenAbbild(uebergebeneDateinamen);
        de.kluecki.ordinata.security.Schreibschutz.pruefe(Schreibeinstieg.MAPPING_EINTRAG_LOESCHEN);
        if (neuIndizieren) {
            de.kluecki.ordinata.security.Schreibschutz.pruefe(Schreibeinstieg.BILDINDEX_NEUAUFBAU);
        }
        if (bandId <= 0 || bestaetigteVerwaiste == null) {
            throw new IllegalArgumentException("Band und Dateiliste sind erforderlich.");
        }
        List<String> verwaiste = List.copyOf(bestaetigteVerwaiste);

        return Schreibvorgang.ausfuehren(Schreibeinstieg.MAPPING_EINTRAG_LOESCHEN,
                "Mapping bereinigen Band " + bandId + " (" + verwaiste.size() + " verwaist bestaetigt, "
                        + (neuIndizieren ? "mit" : "ohne") + " Neuindizierung)", v -> {
            v.sichereBand(bandId);
            Set<String> dateien = Seitenbereichsplan.pruefeDateiliste(dateinamen);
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
            pruefeStabileBezuege(v, bandId);
            bestaetigePlan(v, bandId, dateinamen, verwaiste, neuIndizieren, false, bestaetigterPlan);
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
            int neu = neuIndizieren ? positioniere(v, bandId, dateinamen, dateien, false) : 0;
            pruefeStabileBezuege(v, bandId);
            v.detail("Bereinigt: " + geloescht + " Zeilen geloescht, " + neu + " neu indiziert");
            return new Bereinigung(geloescht, neu);
        });
    }

    /**
     * Baut den BildIndex nach der Dateireihenfolge neu auf (eine Transaktion). ORD-SEC-02b.1 (W5):
     * nur ohne verwaiste Eintraege, mit Pruefung aller Zeilenzahlen und der resultierenden Indizes.
     */
    public int synchronisiereBildIndexNachDateinamen(int bandId, List<String> dateinamen) {
        return synchronisiereBildIndexNachDateinamen(bandId, dateinamen, null);
    }

    public int synchronisiereBildIndexNachDateinamen(int bandId, List<String> uebergebeneDateinamen, String bestaetigterPlan) {
        List<String> dateinamen = dateilistenAbbild(uebergebeneDateinamen);
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.BILDINDEX_NEUAUFBAU);

        if (bandId <= 0 || (dateinamen != null && dateinamen.isEmpty())) {
            return 0;
        }
        return Schreibvorgang.ausfuehren(Schreibeinstieg.BILDINDEX_NEUAUFBAU,
                "BildIndex Band " + bandId + " (" + (dateinamen == null ? 0 : dateinamen.size()) + " Dateien)", v -> {
            v.sichereBand(bandId);
            pruefeStabileBezuege(v, bandId);
            bestaetigePlan(v, bandId, dateinamen, List.of(), true, false, bestaetigterPlan);
            int n = positioniere(v, bandId, dateinamen, Seitenbereichsplan.pruefeDateiliste(dateinamen), false);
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
        return synchronisiereMappingMitDateiliste(bandId, dateinamen, null);
    }

    public int synchronisiereMappingMitDateiliste(int bandId, List<String> uebergebeneDateinamen, String bestaetigterPlan) {
        List<String> dateinamen = dateilistenAbbild(uebergebeneDateinamen);
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.MAPPING_SYNCHRONISIEREN);

        if (bandId <= 0
                || (dateinamen != null && dateinamen.isEmpty())) {
            return 0;
        }
        return Schreibvorgang.ausfuehren(Schreibeinstieg.MAPPING_SYNCHRONISIEREN,
                "Mapping synchronisieren Band " + bandId + " (" + (dateinamen == null ? 0 : dateinamen.size()) + " Dateien)", v -> {
            v.sichereBand(bandId);
            pruefeStabileBezuege(v, bandId);
            bestaetigePlan(v, bandId, dateinamen, List.of(), true, true, bestaetigterPlan);
            int ergaenzt = positioniere(v, bandId, dateinamen, Seitenbereichsplan.pruefeDateiliste(dateinamen), true);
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
    private static int positioniere(Schreibvorgang v, int bandId, List<String> dateinamen,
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
        long abstand = (long) Math.max(b.maxIndex(), groesse) + 1;
        if (b.maxIndex() + abstand > Integer.MAX_VALUE) {
            throw new Schreibvorgang.FachlicheAblehnung("Kein freier Bereich fuer die temporaeren Seitenpositionen.");
        }
        int verschiebung = (int) abstand;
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
                    if (b.gemappt().containsKey(schluessel(d))) {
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
                Zeile z = b.gemappt().get(schluessel(d));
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
        if (b.anzahl() == 0) {
            bindeErsteBereiche(v, bandId);
        }
        fuehreStabileKopienMit(v, bandId);

        Schreibvorgang.erwarte(v.sperreUndZaehle("dbo.SeitenMapping", "BandID = ?", bandId),
                b.anzahl() + ergaenzt, "Mapping-Eintraege nach dem Neuaufbau");
        // ORD-DATA-01d.2: zusaetzlich Positionsgleichheit LogischeSeite = BildIndex fuer alle Zeilen des Bandes
        Schreibvorgang.erwarte(v.sperreUndZaehle("dbo.SeitenMapping", "BandID = ? AND (BildIndex < 1 OR BildIndex > ? "
                + "OR LogischeSeite IS NULL OR LogischeSeite <> CONVERT(nvarchar(20), BildIndex))",
                bandId, groesse), 0, "BildIndex ausserhalb 1.." + groesse + " oder LogischeSeite ungleich BildIndex");
        pruefeStabileBezuege(v, bandId);
        // ORD-040.1a (B1): einzige Stelle, an der sich gespeicherte Seitenbereiche durch das Mapping verschieben
        InhaltseinheitRepository.pruefeAbschnitteImBand(v, bandId);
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
                () -> positionNachId.isEmpty() && gleicheUeberspringen ? List.of() : seitenbezuege(v, bandId));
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

    public Seitenbereichsplan vorschau(int bandId, List<String> ordner, List<String> loeschungen,
                                        boolean neuIndizieren, boolean einfuegen) {
        List<String> dateinamen = dateilistenAbbild(ordner);
        List<Seitenbereichsplan.Seite> seiten = new ArrayList<>();
        List<Seitenbereichsplan.Bereich> bereiche = new ArrayList<>();
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement mapping = c.prepareStatement(LeseAbfrage.SEITENMAPPING_NACH_BAND.sql());
             PreparedStatement bezuege = c.prepareStatement(LeseAbfrage.FACHLICHE_SEITENBEREICHE.sql())) {
            mapping.setInt(1, bandId);
            try (ResultSet rs = mapping.executeQuery()) {
                while (rs.next()) {
                    seiten.add(new Seitenbereichsplan.Seite(rs.getInt("MappingID"), rs.getInt("BildIndex"), rs.getString("Dateiname")));
                }
            }
            for (int i = 1; i <= 3; i++) {
                bezuege.setInt(i, bandId);
            }
            try (ResultSet rs = bezuege.executeQuery()) {
                while (rs.next()) {
                    // ORD-DATA-01d.4a F3: nur im Leseschutz freigegebene Methoden (getInt/wasNull); NULL bleibt NULL
                    bereiche.add(new Seitenbereichsplan.Bereich(rs.getString("Typ"), rs.getInt("ID"),
                            ganzzahlOderNull(rs, "SeiteVon"), ganzzahlOderNull(rs, "SeiteBis"),
                            ganzzahlOderNull(rs, "MappingIDVon"), ganzzahlOderNull(rs, "MappingIDBis")));
                }
            }
            return Seitenbereichsplan.erstelle(bandId, seiten, bereiche, dateinamen, loeschungen, neuIndizieren, einfuegen);
        } catch (Schreibvorgang.FachlicheAblehnung e) {
            // ORD-DATA-01d.4c F5: fachliche Ablehnung der Vorschau mit ihrer eigenen Meldung anzeigen
            throw new IllegalStateException(e.getMessage(), e);
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("Die betroffenen Seitenbereiche konnten nicht ermittelt werden.", e);
        }
    }

    private static Integer ganzzahlOderNull(ResultSet rs, String spalte) throws java.sql.SQLException {
        int wert = rs.getInt(spalte);
        return rs.wasNull() ? null : wert;
    }

    private record Bereichstabelle(String name, String id) {
        String sqlName() { return "dbo." + name; }
    }

    private static final List<Bereichstabelle> BEREICHSTABELLEN = List.of(
            new Bereichstabelle("Heft", "HeftID"), new Bereichstabelle("HeftEintrag", "HeftEintragID"),
            new Bereichstabelle("Inhaltseinheit", "InhaltseinheitID"));

    private static Integer zahl(String wert) {
        return wert == null ? null : Integer.valueOf(wert.trim());
    }

    private static void bestaetigePlan(Schreibvorgang v, int band, List<String> ordner, List<String> loeschungen,
                                       boolean neuIndizieren, boolean einfuegen, String bestaetigt)
            throws java.sql.SQLException {
        var seiten = v.leseAlleGesperrt("dbo.SeitenMapping", List.of("MappingID", "Dateiname", "BildIndex"), "BandID = ?", band)
                .stream().map(z -> new Seitenbereichsplan.Seite(zahl(z[0]), zahl(z[2]), z[1])).toList();
        List<Seitenbereichsplan.Bereich> bereiche = new ArrayList<>();
        for (Bereichstabelle t : BEREICHSTABELLEN) {
            for (String[] z : v.leseAlleGesperrt(t.sqlName(),
                    List.of(t.id(), "SeiteVon", "SeiteBis", "MappingIDVon", "MappingIDBis"), "BandID = ?", band)) {
                bereiche.add(new Seitenbereichsplan.Bereich(t.name(), zahl(z[0]), zahl(z[1]), zahl(z[2]), zahl(z[3]), zahl(z[4])));
            }
        }
        var plan = Seitenbereichsplan.erstelle(band, seiten, bereiche, ordner, loeschungen, neuIndizieren, einfuegen);
        if ((bestaetigt != null || !plan.aenderungen().isEmpty()) && !plan.hash().equals(bestaetigt)) {
            throw new Schreibvorgang.FachlicheAblehnung("Die Seitenbereiche wurden nicht fuer diesen Plan bestaetigt. Bitte die Vorschau neu laden.");
        }
        if (!plan.aenderungen().isEmpty()) {
            v.detail("Bestaetigter Seitenbereichsplan " + plan.hash() + ", betroffene Bereiche: " + plan.aenderungen().size());
        }
    }

    private static void bindeErsteBereiche(Schreibvorgang v, int band) throws java.sql.SQLException {
        for (Bereichstabelle t : BEREICHSTABELLEN) {
            String bedingung = "BandID = ? AND (SeiteVon IS NOT NULL OR SeiteBis IS NOT NULL)";
            int erwartet = v.sperreUndZaehle(t.sqlName(), bedingung, band);
            String sql = """
                    UPDATE b SET MappingIDVon = mv.MappingID, MappingIDBis = mb.MappingID
                    FROM %s b
                    LEFT JOIN dbo.SeitenMapping mv ON mv.BandID = b.BandID AND mv.BildIndex = b.SeiteVon
                    LEFT JOIN dbo.SeitenMapping mb ON mb.BandID = b.BandID AND mb.BildIndex = b.SeiteBis
                    WHERE b.BandID = ? AND (b.SeiteVon IS NOT NULL OR b.SeiteBis IS NOT NULL)
                    """.formatted(t.sqlName());
            aktualisiereKopien(v, band, sql, erwartet, t.name() + " erstmals zuordnen");
        }
    }

    private static void fuehreStabileKopienMit(Schreibvorgang v, int band) throws java.sql.SQLException {
        String ocr = """
                UPDATE o SET BildIndex = m.BildIndex, LogischeSeite = m.LogischeSeite
                FROM dbo.SeitenOCR o JOIN dbo.SeitenMapping m ON m.MappingID = o.MappingID AND m.BandID = o.BandID
                WHERE o.BandID = ?
                """;
        aktualisiereKopien(v, band, ocr, v.sperreUndZaehle("dbo.SeitenOCR", "BandID = ?", band), "OCR-Positionskopien");
        String entscheidung = """
                UPDATE p SET BildIndex = m.BildIndex
                FROM dbo.OcrPruefentscheidung p JOIN dbo.SeitenMapping m ON m.MappingID = p.MappingID AND m.BandID = p.BandID
                WHERE p.BandID = ?
                """;
        aktualisiereKopien(v, band, entscheidung, v.sperreUndZaehle("dbo.OcrPruefentscheidung", "BandID = ?", band),
                "Positionskopien der Pruefentscheidungen");
        for (Bereichstabelle t : BEREICHSTABELLEN) {
            String sql = """
                    UPDATE b SET SeiteVon = mv.BildIndex, SeiteBis = mb.BildIndex
                    FROM %s b
                    LEFT JOIN dbo.SeitenMapping mv ON mv.BandID = b.BandID AND mv.MappingID = b.MappingIDVon
                    LEFT JOIN dbo.SeitenMapping mb ON mb.BandID = b.BandID AND mb.MappingID = b.MappingIDBis
                    WHERE b.BandID = ? AND (b.MappingIDVon IS NOT NULL OR b.MappingIDBis IS NOT NULL)
                    """.formatted(t.sqlName());
            int erwartet = v.sperreUndZaehle(t.sqlName(), "BandID = ? AND (MappingIDVon IS NOT NULL OR MappingIDBis IS NOT NULL)", band);
            aktualisiereKopien(v, band, sql, erwartet, t.name() + " Positionskopien");
        }
    }

    private static void aktualisiereKopien(Schreibvorgang v, int band, String sql, int erwartet, String bezeichnung)
            throws java.sql.SQLException {
        if (erwartet == 0) {
            return;
        }
        try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {
            ps.setInt(1, band);
            Schreibvorgang.erwarte(ps.executeUpdate(), erwartet, bezeichnung);
        }
        v.detail(bezeichnung + ": " + erwartet);
    }

    private static void pruefeStabileBezuege(Schreibvorgang v, int band) throws java.sql.SQLException {
        List<String[]> mapping = v.leseAlleGesperrt("dbo.SeitenMapping",
                List.of("MappingID", "Dateiname", "BildIndex", "LogischeSeite"), "BandID = ?", band);
        Map<Integer, String[]> nachId = new HashMap<>();
        Set<String> dateien = new HashSet<>();
        for (String[] m : mapping) {
            if (m[1] == null || m[1].isBlank() || !dateien.add(schluessel(m[1])) || zahl(m[2]) <= 0
                    || !m[2].equals(m[3])) {
                throw new Schreibvorgang.FachlicheAblehnung("Die Mapping-Positionsregel ist verletzt.");
            }
            nachId.put(zahl(m[0]), m);
        }
        Set<Integer> ocrReferenzen = new HashSet<>();
        for (String[] o : v.leseAlleGesperrt("dbo.SeitenOCR",
                List.of("MappingID", "Dateiname", "BildIndex", "LogischeSeite"), "BandID = ?", band)) {
            String[] m = nachId.get(zahl(o[0]));
            if (m == null || !ocrReferenzen.add(zahl(o[0])) || o[1] == null || !schluessel(m[1]).equals(schluessel(o[1]))
                    || !m[2].equals(o[2]) || !m[3].equals(o[3])) {
                throw new Schreibvorgang.FachlicheAblehnung("Eine OCR-Zeile widerspricht ihrer stabilen Seitenreferenz.");
            }
        }
        Set<Integer> entscheidungsReferenzen = new HashSet<>();
        for (String[] e : v.leseAlleGesperrt("dbo.OcrPruefentscheidung",
                List.of("MappingID", "BildIndex"), "BandID = ?", band)) {
            String[] m = nachId.get(zahl(e[0]));
            if (m == null || !entscheidungsReferenzen.add(zahl(e[0])) || !m[2].equals(e[1])) {
                throw new Schreibvorgang.FachlicheAblehnung("Eine Pruefentscheidung widerspricht ihrer stabilen Seitenreferenz.");
            }
        }
        for (Bereichstabelle t : BEREICHSTABELLEN) {
            for (String[] b : v.leseAlleGesperrt(t.sqlName(), List.of("SeiteVon", "SeiteBis", "MappingIDVon", "MappingIDBis"),
                    "BandID = ?", band)) {
                Integer von = zahl(b[0]);
                Integer bis = zahl(b[1]);
                if (von == null && bis != null || von != null && von < 1 || bis != null && (bis < 1 || bis < von)
                        || !gueltigeGrenze(b[0], zahl(b[2]), nachId) || !gueltigeGrenze(b[1], zahl(b[3]), nachId)) {
                    throw new Schreibvorgang.FachlicheAblehnung(t.name() + ": inkonsistente oder ungueltige Bereichsgrenzen.");
                }
            }
        }
    }

    private static boolean gueltigeGrenze(String position, Integer id, Map<Integer, String[]> mapping) {
        if (position == null) {
            return id == null;
        }
        if (mapping.isEmpty()) {
            return id == null;
        }
        String[] m = mapping.get(id);
        return m != null && position.equals(m[2]);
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
        Set<Integer> mappingIds = new HashSet<>();
        for (Zeile z : verwaist) {
            mappingIds.add(z.mappingId());
        }
        for (Bereichstabelle t : BEREICHSTABELLEN) {
            for (String[] z : v.leseAlleGesperrt(t.sqlName(), List.of(t.id(), "MappingIDVon", "MappingIDBis"), "BandID = ?", bandId)) {
                if (mappingIds.contains(zahl(z[1])) || mappingIds.contains(zahl(z[2]))) {
                    bezuege.add(t.name() + " " + z[0] + " (Bereichsgrenze)");
                }
            }
        }
        if (!bezuege.isEmpty()) {
            throw new Schreibvorgang.FachlicheAblehnung("Die verwaisten Mapping-Eintraege tragen noch " + bezuege.size()
                    + " Bezuege " + beispiele(bezuege) + "; beim Loeschen ginge ihre Seitenzuordnung verloren. "
                    + "Bitte zuerst fachlich klaeren; das Mapping wurde nicht geaendert.");
        }
    }
}
