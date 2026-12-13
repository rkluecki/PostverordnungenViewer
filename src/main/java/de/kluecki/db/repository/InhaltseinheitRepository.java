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
            // ORD-REST-03: laufende Nummer im Hefteintrag eindeutig halten (kein UNIQUE im Schema)
            pruefeNummerFrei(v, heftEintragId, lfdNr, null);
            new Seitenbereich(seiteVon, seiteBis).pruefeEltern(v, false, heftEintragId);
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
            de.kluecki.db.Lesefehler.melde(ex);   // ORD-REST-04 (ORD-085): sichtbar melden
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
                // ORD-REST-03b: SQL NULL bleibt null (nicht 0)
                Object lfdNrWert = rs.getObject("LfdNr");
                String nr = lfdNrWert == null ? null : String.valueOf(((Number) lfdNrWert).intValue());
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

                InhaltTabellenEintrag eintrag = new InhaltTabellenEintrag(
                        nr,
                        titel,
                        seite,
                        typObj,
                        beschreibung,
                        gebiet,
                        bandJahr,
                        seiteVon,
                        seiteBis
                );
                // ORD-REST-03: stabile Identitaet fuer Aendern/Loeschen
                eintrag.setInhaltseinheitId(rs.getInt("InhaltseinheitID"));
                eintrag.setHeftEintragId(heftEintragId);
                liste.add(eintrag);
            }

        } catch (Exception ex) {
            // ORD-REST-04 (ORD-085): Lesefehler nicht als leere Liste ausgeben
            throw de.kluecki.db.Lesefehler.alsAusnahme("Inhaltseinträge", ex);
        }

        return liste;
    }

    /**
     * ORD-REST-03 (ORD-057): Loescht genau die Inhaltseinheit mit dieser ID. Die Zeile muss zum erwarteten
     * Hefteintrag gehoeren und noch die angezeigte laufende Nummer tragen (sonst Abweisung, kein anderer
     * Datensatz). Abhaengige Kindzeilen (Person/Ort/Begriff/Koerperschaft) verhindert der FK (NO ACTION);
     * der Fehler wird weitergegeben (ORD-053).
     */
    public void delete(int inhaltseinheitId, int heftEintragId, Integer erwarteteLfdNr) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.INHALT_LOESCHEN);
        pruefeIds(inhaltseinheitId, heftEintragId);

        // ORD-REST-03b: fehlende Nummer (NULL) wird als IS NULL geprueft, nie als 0
        String sql = """
        DELETE FROM Inhaltseinheit
        WHERE InhaltseinheitID = ? AND HeftEintragID = ? AND\s""" + nummerBedingung(erwarteteLfdNr);

        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_LOESCHEN,
                "Inhaltseinheit ID " + inhaltseinheitId + " (" + heftEintragId + "/" + nrText(erwarteteLfdNr) + ")", v -> {
            pruefeIdentitaet(v, inhaltseinheitId, heftEintragId, erwarteteLfdNr);
            v.vorher("dbo.Inhaltseinheit", "InhaltseinheitID = ?", inhaltseinheitId);
            try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {

                ps.setInt(1, inhaltseinheitId);
                ps.setInt(2, heftEintragId);
                if (erwarteteLfdNr != null) {
                    ps.setInt(3, erwarteteLfdNr);
                }

                Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Inhaltseinheit loeschen");
            }
            return null;
        });
    }

    /**
     * ORD-REST-03 (ORD-057): Aendert genau die Inhaltseinheit mit dieser ID. {@code bisherigeLfdNr} ist die
     * angezeigte Nummer (Pruefung auf veraltete Anzeige), {@code lfdNr} die neue Nummer; eine Umnummerierung
     * ist nur auf eine im Hefteintrag freie Nummer moeglich.
     */
    public void update(
            int inhaltseinheitId,
            int heftEintragId,
            Integer bisherigeLfdNr,
            int lfdNr,
            String ueberschrift,
            int inhaltstypId,
            int seiteVon,
            Integer seiteBis,
            String bemerkung
         ) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.INHALT_AENDERN);
        pruefeIds(inhaltseinheitId, heftEintragId);

        String sql = """
        UPDATE Inhaltseinheit
        SET LfdNr = ?,
            Ueberschrift = ?,
            InhaltstypID = ?,
            SeiteVon = ?,
            SeiteBis = ?,
            Bemerkung = ?, BandID = ?, MappingIDVon = ?, MappingIDBis = ?
        WHERE InhaltseinheitID = ? AND HeftEintragID = ? AND BandID = ? AND\s""" + nummerBedingung(bisherigeLfdNr);
        boolean nummerGeaendert = !Integer.valueOf(lfdNr).equals(bisherigeLfdNr);

        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_AENDERN,
                 "Inhaltseinheit ID " + inhaltseinheitId + " (" + heftEintragId + "/" + nrText(bisherigeLfdNr)
                         + (nummerGeaendert ? " -> " + lfdNr : "") + ")", v -> {
            // Sperrreihenfolge wie beim Anlegen: Band -> Hefteintrag -> Inhaltseinheit
            int band = FachlicheSeitenreferenz.bandDesElternobjekts(v, "dbo.HeftEintrag", "HeftEintragID", heftEintragId);
            pruefeIdentitaet(v, inhaltseinheitId, heftEintragId, bisherigeLfdNr);
            if (nummerGeaendert) {
                pruefeNummerFrei(v, heftEintragId, lfdNr, inhaltseinheitId);
            }
            new Seitenbereich(seiteVon, seiteBis).pruefeEltern(v, false, heftEintragId);
            var referenz = FachlicheSeitenreferenz.aufloesen(v, band, seiteVon, seiteBis);
            v.vorher("dbo.Inhaltseinheit", "InhaltseinheitID = ?", inhaltseinheitId);
            try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {

                ps.setInt(1, lfdNr);
                ps.setString(2, ueberschrift);
                ps.setInt(3, inhaltstypId);
                ps.setInt(4, seiteVon);

                if (seiteBis == null) {
                    ps.setNull(5, java.sql.Types.INTEGER);
                } else {
                    ps.setInt(5, seiteBis);
                }

                ps.setString(6, bemerkung);

                ps.setInt(7, band);
                referenz.binde(ps, 8);
                ps.setInt(10, inhaltseinheitId);
                ps.setInt(11, heftEintragId);
                ps.setInt(12, band);
                if (bisherigeLfdNr != null) {
                    ps.setInt(13, bisherigeLfdNr);
                }

                Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Inhaltseinheit aendern");
            }
            return null;
        });
    }

    // ------------------------------------------------------------------------------------------
    // ORD-REST-03: Identitaet der Inhaltseinheit
    // ------------------------------------------------------------------------------------------

    private static void pruefeIds(int inhaltseinheitId, int heftEintragId) {
        if (inhaltseinheitId <= 0 || heftEintragId <= 0) {
            throw new IllegalArgumentException("Der Inhaltseintrag ist nicht eindeutig bestimmt (fehlende ID). "
                    + "Bitte das Fenster neu oeffnen.");
        }
    }

    /**
     * Liest die Zeile zur ID gesperrt und weist ab, wenn sie fehlt, zu einem anderen Hefteintrag gehoert oder
     * nicht mehr die angezeigte laufende Nummer traegt.
     */
    /** ORD-REST-03b: Bedingung fuer die erwartete Nummer; NULL ist "keine Nummer", nicht 0. */
    static String nummerBedingung(Integer erwarteteLfdNr) {
        return erwarteteLfdNr == null ? "LfdNr IS NULL" : "LfdNr = ?";
    }

    static String nrText(Integer lfdNr) {
        return lfdNr == null ? "ohne Nr." : String.valueOf(lfdNr);
    }

    static void pruefeIdentitaet(Schreibvorgang v, int inhaltseinheitId, int heftEintragId, Integer erwarteteLfdNr)
            throws java.sql.SQLException {
        List<String[]> zeilen = v.leseAlleGesperrt("dbo.Inhaltseinheit", List.of("HeftEintragID", "LfdNr"),
                "InhaltseinheitID = ?", inhaltseinheitId);
        if (zeilen.isEmpty()) {
            throw new Schreibvorgang.FachlicheAblehnung("Der Inhaltseintrag ist nicht (mehr) vorhanden. "
                    + "Bitte das Fenster neu oeffnen.");
        }
        if (zeilen.size() > 1) {
            throw new Schreibvorgang.FachlicheAblehnung("Die ID des Inhaltseintrags ist nicht eindeutig.");
        }
        String[] z = zeilen.get(0);
        if (!String.valueOf(heftEintragId).equals(z[0] == null ? null : z[0].trim())) {
            throw new Schreibvorgang.FachlicheAblehnung("Der Inhaltseintrag gehoert zu einem anderen Hefteintrag "
                    + "und wurde nicht geaendert.");
        }
        // ORD-REST-03b: NULL und 0 werden unterschieden (NULL = keine Nummer)
        String ist = z[1] == null ? null : z[1].trim();
        String soll = erwarteteLfdNr == null ? null : String.valueOf(erwarteteLfdNr);
        if (!java.util.Objects.equals(soll, ist)) {
            throw new Schreibvorgang.FachlicheAblehnung("Der Inhaltseintrag traegt inzwischen "
                    + (ist == null ? "keine Nr." : "die Nr. " + ist) + " statt " + nrText(erwarteteLfdNr)
                    + ". Die Anzeige ist veraltet; bitte das Fenster neu oeffnen.");
        }
    }

    /** Weist eine laufende Nummer ab, die im Hefteintrag bereits von einer anderen Inhaltseinheit belegt ist. */
    static void pruefeNummerFrei(Schreibvorgang v, int heftEintragId, int lfdNr, Integer eigeneId)
            throws java.sql.SQLException {
        for (String[] z : v.leseAlleGesperrt("dbo.Inhaltseinheit", List.of("InhaltseinheitID"),
                "HeftEintragID = ? AND LfdNr = ?", heftEintragId, lfdNr)) {
            if (eigeneId == null || !String.valueOf(eigeneId).equals(z[0] == null ? null : z[0].trim())) {
                throw new Schreibvorgang.FachlicheAblehnung("Die Nr. " + lfdNr
                        + " ist in diesem Hefteintrag bereits vergeben.");
            }
        }
    }
}