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

        // ORD-SEC-02b: Fehler werden weitergegeben; HeftEintrag wird gesperrt.
        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_ANLEGEN,
                "Inhaltseinheit " + heftEintragId + "/" + lfdNr, v -> {
            int band = FachlicheSeitenreferenz.bandDesElternobjekts(v, "dbo.HeftEintrag", "HeftEintragID", heftEintragId);
            // ORD-REST-03: laufende Nummer eindeutig halten (seit ORD-040.1 zusaetzlich UNIQUE im Schema)
            pruefeNummerFrei(v, heftEintragId, lfdNr, null);
            var bereich = new Seitenbereich(seiteVon, seiteBis);
            bereich.pruefeEltern(v, Seitenbereich.Eltern.HEFTEINTRAG, heftEintragId);
            fuegeEin(v, band, heftEintragId, null, lfdNr, ueberschrift, inhaltstypId, bereich, bemerkung);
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

    /** Inhaltseinheiten der ersten Stufe eines Hefteintrags (ohne Abschnitte). */
    public List<InhaltTabellenEintrag> findByHeftEintragId(int heftEintragId) {
        return lies(LeseAbfrage.INHALTSEINHEIT_NACH_HEFTEINTRAG.sql(), heftEintragId, null);
    }

    /** ORD-040.1: Abschnitte (zweite Stufe) einer Inhaltseinheit in ihrer Reihenfolge. */
    public List<InhaltTabellenEintrag> findAbschnitte(int inhaltseinheitId) {
        return lies(LeseAbfrage.INHALTSEINHEIT_ABSCHNITTE.sql(), inhaltseinheitId, inhaltseinheitId);
    }

    private static List<InhaltTabellenEintrag> lies(String sql, int id, Integer elternId) {

        List<InhaltTabellenEintrag> liste = new ArrayList<>();

        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement ps = con.prepareStatement(sql)) {

            ps.setInt(1, id);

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
                eintrag.setHeftEintragId(elternId == null ? id : rs.getInt("HeftEintragID"));
                eintrag.setElternId(elternId);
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

        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_LOESCHEN,
                "Inhaltseinheit ID " + inhaltseinheitId + " (" + heftEintragId + "/" + nrText(erwarteteLfdNr) + ")", v -> {
            pruefeIdentitaet(v, inhaltseinheitId, heftEintragId, null, erwarteteLfdNr);
            // ORD-040.1 (E7): kein Mitloeschen; der Fremdschluessel verhindert es zusaetzlich
            int abschnitte = v.sperreUndZaehle("dbo.Inhaltseinheit", "ParentInhaltseinheitID = ?", inhaltseinheitId);
            if (abschnitte > 0) {
                throw new Schreibvorgang.FachlicheAblehnung("Die Inhaltseinheit enthält noch " + abschnitte
                        + (abschnitte == 1 ? " Abschnitt" : " Abschnitte") + " und kann nicht gelöscht werden.");
            }
            entferne(v, inhaltseinheitId, heftEintragId, null, erwarteteLfdNr);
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

        boolean nummerGeaendert = !Integer.valueOf(lfdNr).equals(bisherigeLfdNr);

        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_AENDERN,
                 "Inhaltseinheit ID " + inhaltseinheitId + " (" + heftEintragId + "/" + nrText(bisherigeLfdNr)
                         + (nummerGeaendert ? " -> " + lfdNr : "") + ")", v -> {
            // Sperrreihenfolge wie beim Anlegen: Band -> Hefteintrag -> Inhaltseinheit
            int band = FachlicheSeitenreferenz.bandDesElternobjekts(v, "dbo.HeftEintrag", "HeftEintragID", heftEintragId);
            pruefeIdentitaet(v, inhaltseinheitId, heftEintragId, null, bisherigeLfdNr);
            if (nummerGeaendert) {
                pruefeNummerFrei(v, heftEintragId, lfdNr, inhaltseinheitId);
            }
            var bereich = new Seitenbereich(seiteVon, seiteBis);
            bereich.pruefeEltern(v, Seitenbereich.Eltern.HEFTEINTRAG, heftEintragId);
            // ORD-040.1: vorhandene Abschnitte duerfen nicht aus dem Bereich fallen
            bereich.pruefeKinder(v, Seitenbereich.Eltern.INHALTSEINHEIT, inhaltseinheitId);
            aendere(v, band, inhaltseinheitId, heftEintragId, null, bisherigeLfdNr, lfdNr, ueberschrift,
                    inhaltstypId, bereich, bemerkung);
            return null;
        });
    }

    // ------------------------------------------------------------------------------------------
    // ORD-040.1: Abschnitte (zweite Stufe). Sperrreihenfolge: Band -> Hefteintrag -> Inhaltseinheit -> Abschnitte
    // ------------------------------------------------------------------------------------------

    /** Legt einen Abschnitt am Ende der Inhaltseinheit an und liefert die automatisch vergebene Nummer. */
    public int insertAbschnitt(int elternId, int heftEintragId, String ueberschrift, int inhaltstypId,
                               int seiteVon, Integer seiteBis, String bemerkung) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.INHALT_ANLEGEN);
        pruefeIds(elternId, heftEintragId);

        return Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_ANLEGEN,
                "Abschnitt zu Inhaltseinheit ID " + elternId + " (Hefteintrag " + heftEintragId + ")", v -> {
            pruefeTitel(ueberschrift);
            int band = sperreElternteil(v, elternId, heftEintragId);
            var geschwister = geschwister(v, elternId);
            var bereich = new Seitenbereich(seiteVon, seiteBis);
            pruefeAbschnittsbereich(v, bereich, elternId, geschwister, null);
            int nr = geschwister.stream().mapToInt(Geschwister::lfdNr).max().orElse(0) + 1;
            fuegeEin(v, band, heftEintragId, elternId, nr, ueberschrift, inhaltstypId, bereich, bemerkung);
            return nr;
        });
    }

    /** Aendert Inhalt und Seiten eines Abschnitts; Nummer und Elternteil bleiben unveraendert. */
    public void updateAbschnitt(int abschnittId, int elternId, int heftEintragId, int erwarteteLfdNr,
                                String ueberschrift, int inhaltstypId, int seiteVon, Integer seiteBis,
                                String bemerkung) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.INHALT_AENDERN);
        pruefeIds(abschnittId, heftEintragId);

        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_AENDERN, "Abschnitt ID " + abschnittId
                + " (Inhaltseinheit ID " + elternId + ", Nr. " + erwarteteLfdNr + ")", v -> {
            pruefeTitel(ueberschrift);
            int band = sperreElternteil(v, elternId, heftEintragId);
            pruefeIdentitaet(v, abschnittId, heftEintragId, elternId, erwarteteLfdNr);
            var bereich = new Seitenbereich(seiteVon, seiteBis);
            pruefeAbschnittsbereich(v, bereich, elternId, geschwister(v, elternId), abschnittId);
            aendere(v, band, abschnittId, heftEintragId, elternId, erwarteteLfdNr, erwarteteLfdNr, ueberschrift,
                    inhaltstypId, bereich, bemerkung);
            return null;
        });
    }

    /** Tauscht einen Abschnitt mit seinem Vorgaenger bzw. Nachfolger; beide Nummern wechseln in einer Anweisung. */
    public void verschiebeAbschnitt(int abschnittId, int elternId, int heftEintragId, int erwarteteLfdNr,
                                    boolean nachOben) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.INHALT_AENDERN);
        pruefeIds(abschnittId, heftEintragId);

        String sql = """
        UPDATE Inhaltseinheit
        SET LfdNr = CASE InhaltseinheitID WHEN ? THEN ? ELSE ? END, GeaendertAm = SYSDATETIME()
        WHERE InhaltseinheitID IN (?, ?) AND ParentInhaltseinheitID = ?""";

        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_AENDERN, "Abschnitt ID " + abschnittId
                + " (Inhaltseinheit ID " + elternId + ", Nr. " + erwarteteLfdNr + ") nach "
                + (nachOben ? "oben" : "unten"), v -> {
            sperreElternteil(v, elternId, heftEintragId);
            pruefeIdentitaet(v, abschnittId, heftEintragId, elternId, erwarteteLfdNr);
            var nummern = java.util.Comparator.comparingInt(Geschwister::lfdNr);
            Geschwister nachbar = geschwister(v, elternId).stream()
                    .filter(g -> nachOben ? g.lfdNr() < erwarteteLfdNr : g.lfdNr() > erwarteteLfdNr)
                    .min(nachOben ? nummern.reversed() : nummern)
                    .orElseThrow(() -> new Schreibvorgang.FachlicheAblehnung("Der Abschnitt steht bereits an "
                            + (nachOben ? "erster" : "letzter") + " Stelle."));
            v.vorher("dbo.Inhaltseinheit", "InhaltseinheitID IN (?, ?)", abschnittId, nachbar.id());
            try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {
                ps.setInt(1, abschnittId);
                ps.setInt(2, nachbar.lfdNr());
                ps.setInt(3, erwarteteLfdNr);
                ps.setInt(4, abschnittId);
                ps.setInt(5, nachbar.id());
                ps.setInt(6, elternId);
                Schreibvorgang.erwarte(ps.executeUpdate(), 2, "Abschnitte tauschen");
            }
            return null;
        });
    }

    /** Loescht genau einen Abschnitt (R3 wie bei Inhaltseinheiten). Die uebrigen Nummern bleiben unveraendert. */
    public void deleteAbschnitt(int abschnittId, int elternId, int heftEintragId, int erwarteteLfdNr) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.INHALT_LOESCHEN);
        pruefeIds(abschnittId, heftEintragId);

        Schreibvorgang.ausfuehren(Schreibeinstieg.INHALT_LOESCHEN, "Abschnitt ID " + abschnittId
                + " (Inhaltseinheit ID " + elternId + ", Nr. " + erwarteteLfdNr + ")", v -> {
            sperreElternteil(v, elternId, heftEintragId);
            pruefeIdentitaet(v, abschnittId, heftEintragId, elternId, erwarteteLfdNr);
            entferne(v, abschnittId, heftEintragId, elternId, erwarteteLfdNr);
            return null;
        });
    }

    private record Geschwister(int id, int lfdNr, Seitenbereich bereich) {
    }

    private static void pruefeTitel(String ueberschrift) throws java.sql.SQLException {
        if (ueberschrift == null || ueberschrift.isBlank()) {
            throw new Schreibvorgang.FachlicheAblehnung("Der Titel des Abschnitts fehlt.");
        }
    }

    /** Sperrt Band, Hefteintrag und Inhaltseinheit; diese muss zur ersten Stufe des Hefteintrags gehoeren. */
    private static int sperreElternteil(Schreibvorgang v, int elternId, int heftEintragId)
            throws java.sql.SQLException {
        int band = FachlicheSeitenreferenz.bandDesElternobjekts(v, "dbo.HeftEintrag", "HeftEintragID", heftEintragId);
        if (v.sperreUndZaehle("dbo.Inhaltseinheit",
                "InhaltseinheitID = ? AND HeftEintragID = ? AND ParentInhaltseinheitID IS NULL",
                elternId, heftEintragId) != 1) {
            throw new Schreibvorgang.FachlicheAblehnung("Die übergeordnete Inhaltseinheit ist nicht (mehr) vorhanden, "
                    + "gehört zu einem anderen Hefteintrag oder ist selbst ein Abschnitt.");
        }
        return band;
    }

    private static List<Geschwister> geschwister(Schreibvorgang v, int elternId) throws java.sql.SQLException {
        List<Geschwister> liste = new ArrayList<>();
        // LfdNr und SeiteVon sind bei Abschnitten durch CK_Inhaltseinheit_Abschnitt gesetzt
        for (String[] z : v.leseAlleGesperrt("dbo.Inhaltseinheit",
                List.of("InhaltseinheitID", "LfdNr", "SeiteVon", "SeiteBis"), "ParentInhaltseinheitID = ?", elternId)) {
            liste.add(new Geschwister(Integer.parseInt(z[0]), Integer.parseInt(z[1]),
                    new Seitenbereich(Integer.parseInt(z[2]), z[3] == null ? null : Integer.valueOf(z[3]))));
        }
        return liste;
    }

    /** Innerhalb der Inhaltseinheit; Geschwister duerfen hoechstens die Grenzseite teilen (Einzelseiten beliebig). */
    private static void pruefeAbschnittsbereich(Schreibvorgang v, Seitenbereich bereich, int elternId,
                                                List<Geschwister> geschwister, Integer eigeneId)
            throws java.sql.SQLException {
        bereich.pruefeEltern(v, Seitenbereich.Eltern.INHALTSEINHEIT, elternId);
        for (Geschwister g : geschwister) {
            if (!Integer.valueOf(g.id()).equals(eigeneId) && bereich.ueberschneidet(g.bereich())) {
                throw new Schreibvorgang.FachlicheAblehnung("Der Seitenbereich überschneidet sich mit Abschnitt Nr. "
                        + g.lfdNr() + " (Seiten " + g.bereich().von() + " bis " + g.bereich().ende() + ").");
            }
        }
    }

    /**
     * ORD-040.1a (B1): prueft alle Abschnitte eines Bandes mit denselben Regeln wie beim Erfassen. Aufruf nach einer
     * Umordnung des Seitenmappings in derselben Transaktion; die Ausnahme nimmt die gesamte Umordnung zurueck.
     */
    static void pruefeAbschnitteImBand(Schreibvorgang v, int band) throws java.sql.SQLException {
        var eltern = new java.util.TreeSet<Integer>();
        for (String[] z : v.leseAlleGesperrt("dbo.Inhaltseinheit", List.of("ParentInhaltseinheitID"),
                "BandID = ? AND ParentInhaltseinheitID IS NOT NULL", band)) {
            eltern.add(Integer.valueOf(z[0]));
        }
        for (int elternId : eltern) {
            var geschwister = geschwister(v, elternId);
            for (Geschwister g : geschwister) {
                try {
                    pruefeAbschnittsbereich(v, g.bereich(), elternId, geschwister, g.id());
                } catch (Schreibvorgang.FachlicheAblehnung e) {
                    throw new Schreibvorgang.FachlicheAblehnung("Die neue Seitenreihenfolge ist mit Abschnitt Nr. "
                            + g.lfdNr() + " der Inhaltseinheit " + elternId + " nicht vereinbar (neue Seiten "
                            + g.bereich().von() + " bis " + g.bereich().ende() + "). " + e.getMessage()
                            + " Das Mapping wurde nicht geaendert.");
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Gemeinsame Anweisungen beider Stufen (elternId null = erste Stufe)
    // ------------------------------------------------------------------------------------------

    private static void fuegeEin(Schreibvorgang v, int band, int heftEintragId, Integer elternId, int lfdNr,
                                 String ueberschrift, int inhaltstypId, Seitenbereich bereich, String bemerkung)
            throws java.sql.SQLException {
        String sql = """
            INSERT INTO Inhaltseinheit
            (HeftEintragID, LfdNr, Ueberschrift, InhaltstypID, SeiteVon, SeiteBis, Bemerkung, IstUnsicher, ErstelltAm, BandID, MappingIDVon, MappingIDBis, ParentInhaltseinheitID)
            VALUES (?, ?, ?, ?, ?, ?, ?, 0, SYSDATETIME(), ?, ?, ?, ?)
        """;
        var referenz = FachlicheSeitenreferenz.aufloesen(v, band, bereich.von(), bereich.bis());
        try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {
            ps.setInt(1, heftEintragId);
            ps.setInt(2, lfdNr);
            ps.setString(3, ueberschrift);
            ps.setInt(4, inhaltstypId);
            ps.setInt(5, bereich.von());
            FachlicheSeitenreferenz.bindeZahl(ps, 6, bereich.bis());
            ps.setString(7, bemerkung);
            ps.setInt(8, band);
            referenz.binde(ps, 9);
            FachlicheSeitenreferenz.bindeZahl(ps, 11, elternId);
            Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Inhaltseinheit anlegen");
        }
        v.detail("neu: " + ueberschrift + ", Seiten " + bereich.von() + "-" + bereich.bis());
    }

    private static void aendere(Schreibvorgang v, int band, int id, int heftEintragId, Integer elternId,
                                Integer bisherigeLfdNr, int lfdNr, String ueberschrift, int inhaltstypId,
                                Seitenbereich bereich, String bemerkung) throws java.sql.SQLException {
        String sql = """
        UPDATE Inhaltseinheit
        SET LfdNr = ?,
            Ueberschrift = ?,
            InhaltstypID = ?,
            SeiteVon = ?,
            SeiteBis = ?,
            Bemerkung = ?, BandID = ?, MappingIDVon = ?, MappingIDBis = ?, GeaendertAm = SYSDATETIME()
        WHERE InhaltseinheitID = ? AND HeftEintragID = ? AND BandID = ? AND\s""" + nummerBedingung(bisherigeLfdNr)
                + elternBedingung(elternId);
        var referenz = FachlicheSeitenreferenz.aufloesen(v, band, bereich.von(), bereich.bis());
        v.vorher("dbo.Inhaltseinheit", "InhaltseinheitID = ?", id);
        try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {
            ps.setInt(1, lfdNr);
            ps.setString(2, ueberschrift);
            ps.setInt(3, inhaltstypId);
            ps.setInt(4, bereich.von());
            FachlicheSeitenreferenz.bindeZahl(ps, 5, bereich.bis());
            ps.setString(6, bemerkung);
            ps.setInt(7, band);
            referenz.binde(ps, 8);
            ps.setInt(10, id);
            ps.setInt(11, heftEintragId);
            ps.setInt(12, band);
            bindeSchluessel(ps, 13, bisherigeLfdNr, elternId);
            Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Inhaltseinheit aendern");
        }
    }

    private static void entferne(Schreibvorgang v, int id, int heftEintragId, Integer elternId, Integer erwarteteLfdNr)
            throws java.sql.SQLException {
        // ORD-REST-03b: fehlende Nummer (NULL) wird als IS NULL geprueft, nie als 0
        String sql = """
        DELETE FROM Inhaltseinheit
        WHERE InhaltseinheitID = ? AND HeftEintragID = ? AND\s""" + nummerBedingung(erwarteteLfdNr)
                + elternBedingung(elternId);
        v.vorher("dbo.Inhaltseinheit", "InhaltseinheitID = ?", id);
        try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, heftEintragId);
            bindeSchluessel(ps, 3, erwarteteLfdNr, elternId);
            Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Inhaltseinheit loeschen");
        }
    }

    private static String elternBedingung(Integer elternId) {
        return elternId == null ? " AND ParentInhaltseinheitID IS NULL" : " AND ParentInhaltseinheitID = ?";
    }

    private static void bindeSchluessel(PreparedStatement ps, int parameter, Integer lfdNr, Integer elternId)
            throws java.sql.SQLException {
        if (lfdNr != null) {
            ps.setInt(parameter++, lfdNr);
        }
        if (elternId != null) {
            ps.setInt(parameter, elternId);
        }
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

    static void pruefeIdentitaet(Schreibvorgang v, int inhaltseinheitId, int heftEintragId, Integer elternId,
                                 Integer erwarteteLfdNr) throws java.sql.SQLException {
        List<String[]> zeilen = v.leseAlleGesperrt("dbo.Inhaltseinheit",
                List.of("HeftEintragID", "LfdNr", "ParentInhaltseinheitID"),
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
        // ORD-040.1: Stufe und Elternteil muessen der Anzeige entsprechen
        if (!java.util.Objects.equals(elternId == null ? null : String.valueOf(elternId),
                z[2] == null ? null : z[2].trim())) {
            throw new Schreibvorgang.FachlicheAblehnung(elternId == null
                    ? "Der Eintrag ist ein Abschnitt und wurde nicht geaendert."
                    : "Der Abschnitt gehoert zu einer anderen Inhaltseinheit und wurde nicht geaendert.");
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

    /** Weist eine Nummer ab, die in der ersten Stufe des Hefteintrags bereits belegt ist. */
    static void pruefeNummerFrei(Schreibvorgang v, int heftEintragId, int lfdNr, Integer eigeneId)
            throws java.sql.SQLException {
        for (String[] z : v.leseAlleGesperrt("dbo.Inhaltseinheit", List.of("InhaltseinheitID"),
                "HeftEintragID = ? AND LfdNr = ? AND ParentInhaltseinheitID IS NULL", heftEintragId, lfdNr)) {
            if (eigeneId == null || !String.valueOf(eigeneId).equals(z[0] == null ? null : z[0].trim())) {
                throw new Schreibvorgang.FachlicheAblehnung("Die Nr. " + lfdNr
                        + " ist in diesem Hefteintrag bereits vergeben.");
            }
        }
    }
}