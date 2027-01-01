package de.kluecki.db.repository;

import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibvorgang;
import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.Lesefehler;
import de.kluecki.db.model.HilfeHinweis;
import de.kluecki.db.model.HilfeSchritt;
import de.kluecki.db.model.HilfeThema;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class HilfeRepository {


    public record HilfeInhalt(HilfeSchritt schritt, List<HilfeHinweis> hinweise) {}
    public record HilfeStart(List<HilfeThema> themen, List<HilfeInhalt> ersterInhalt) {}

    /**
     * ORD-R10.4.5c: Fachliche Löschsperre. Wird innerhalb des Schreibvorgangs vor dem DELETE geworfen;
     * der Vorgang endet ohne Änderung. Verdeckte (inaktive) Texte werden nicht offengelegt.
     */
    public static final class Loeschsperre extends RuntimeException {
        public static final String THEMA_ARCHIVIERT =
                "Dieses Thema enthält archivierte Schritte und kann deshalb nicht gelöscht werden.";
        public static final String THEMA_SCHRITTE =
                "Thema kann nicht gelöscht werden, da noch Schritte vorhanden sind.";
        public static final String SCHRITT_GESCHUETZT =
                "Dieser Schritt enthält geschützte Hinweise und kann deshalb nicht gelöscht werden.";
        public static final String SCHRITT_HINWEISE =
                "Dieser Schritt enthält noch Hinweise. Bitte zuerst die Hinweise löschen.";

        public Loeschsperre(String meldung) {
            super(meldung);
        }

        /** Sucht die Sperre in der Ursachenkette (Schreibvorgang umhüllt sie). */
        public static java.util.Optional<Loeschsperre> in(Throwable fehler) {
            for (Throwable t = fehler; t != null; t = t.getCause() == t ? null : t.getCause()) {
                if (t instanceof Loeschsperre sperre) return java.util.Optional.of(sperre);
            }
            return java.util.Optional.empty();
        }
    }

    /** Lädt die Themen und die erste Auswahl über dieselbe geprüfte Leseverbindung. */
    public HilfeStart ladeKurzhilfe(Runnable pruefeAktualitaet) {
        try (Connection conn = DatabaseConnection.getConnection()) {
            pruefeAktualitaet.run();
            var themen = new ArrayList<>(leseThemen(conn));
            var inhalt = themen.isEmpty() ? Programmhilfe.inhalt(Programmhilfe.themen().getFirst().getHilfeThemaID())
                    : leseThema(conn, themen.getFirst().getHilfeThemaID(), pruefeAktualitaet);
            themen.addAll(Programmhilfe.themen());   // ORD-180, ORD-189
            return new HilfeStart(themen, inhalt);
        } catch (Exception e) {
            throw Lesefehler.alsAusnahme("Kurzhilfe", e);
        }
    }

    /** Lädt nur das ausgewählte Thema und seine Hinweise. */
    public List<HilfeInhalt> ladeKurzhilfeThema(int themaId, Runnable pruefeAktualitaet) {
        if (themaId < 0) return Programmhilfe.inhalt(themaId);
        try (Connection conn = DatabaseConnection.getConnection()) {
            return leseThema(conn, themaId, pruefeAktualitaet);
        } catch (Exception e) {
            throw Lesefehler.alsAusnahme("Hilfethema", e);
        }
    }

    private static List<HilfeInhalt> leseThema(Connection conn, int themaId, Runnable pruefeAktualitaet)
            throws SQLException {
        pruefeAktualitaet.run();
        var schritte = leseSchritte(conn, themaId);
        if (schritte.isEmpty()) return List.of();

        var inhalt = new ArrayList<HilfeInhalt>(schritte.size());
        try (PreparedStatement ps = conn.prepareStatement(LeseAbfrage.HILFE_HINWEISE_ZU_SCHRITT.sql())) {
            for (var schritt : schritte) {
                pruefeAktualitaet.run();
                inhalt.add(new HilfeInhalt(schritt, leseHinweise(ps, schritt.getHilfeSchrittID())));
            }
        }
        return inhalt;
    }

    public List<HilfeThema> findAllThemen() {
        try (Connection conn = DatabaseConnection.getConnection()) {
            return leseThemen(conn);
        } catch (Exception e) {
            Lesefehler.melde(e);
            return new ArrayList<>();
        }
    }

    public List<HilfeSchritt> findSchritteByThemaId(int themaId) {
        try (Connection conn = DatabaseConnection.getConnection()) {
            return leseSchritte(conn, themaId);
        } catch (Exception e) {
            Lesefehler.melde(e);
            return new ArrayList<>();
        }
    }

    private static List<HilfeThema> leseThemen(Connection conn) throws SQLException {
        var liste = new ArrayList<HilfeThema>();
        try (PreparedStatement ps = conn.prepareStatement(LeseAbfrage.HILFE_THEMEN_AKTIV.sql());
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                var thema = new HilfeThema();
                thema.setHilfeThemaID(rs.getInt("HilfeThemaID"));
                thema.setTitel(rs.getString("Titel"));
                thema.setSortierung(rs.getInt("Sortierung"));
                thema.setIstAktiv(rs.getBoolean("IstAktiv"));
                liste.add(thema);
            }
        }
        return liste;
    }

    private static List<HilfeSchritt> leseSchritte(Connection conn, int themaId) throws SQLException {
        var liste = new ArrayList<HilfeSchritt>();
        try (PreparedStatement ps = conn.prepareStatement(LeseAbfrage.HILFE_SCHRITTE_ZU_THEMA.sql())) {
            ps.setInt(1, themaId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    var schritt = new HilfeSchritt();
                    schritt.setHilfeSchrittID(rs.getInt("HilfeSchrittID"));
                    schritt.setHilfeThemaID(rs.getInt("HilfeThemaID"));
                    schritt.setReihenfolge(rs.getInt("Reihenfolge"));
                    schritt.setText(rs.getString("Text"));
                    schritt.setIstAktiv(rs.getBoolean("IstAktiv"));
                    liste.add(schritt);
                }
            }
        }
        return liste;
    }

    public List<HilfeHinweis> findHinweiseBySchrittId(int schrittId) {
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(LeseAbfrage.HILFE_HINWEISE_ZU_SCHRITT.sql())) {
            return leseHinweise(ps, schrittId);
        } catch (Exception e) {
            Lesefehler.melde(e);
            return new ArrayList<>();
        }
    }

    private static List<HilfeHinweis> leseHinweise(PreparedStatement ps, int schrittId) throws SQLException {
        var liste = new ArrayList<HilfeHinweis>();
        ps.setInt(1, schrittId);
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                var hinweis = new HilfeHinweis();
                hinweis.setHilfeHinweisID(rs.getInt("HilfeHinweisID"));
                hinweis.setHilfeSchrittID(rs.getInt("HilfeSchrittID"));
                hinweis.setTyp(rs.getString("Typ"));
                hinweis.setText(rs.getString("Text"));
                hinweis.setIstAktiv(rs.getBoolean("IstAktiv"));
                liste.add(hinweis);
            }
        }
        return liste;
    }

    public List<HilfeThema> findAlleThemen() {
        List<HilfeThema> liste = new ArrayList<>();

        String sql = LeseAbfrage.HILFE_THEMEN_AKTIV_EDITOR.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                HilfeThema thema = new HilfeThema();
                thema.setHilfeThemaID(rs.getInt("HilfeThemaID"));
                thema.setTitel(rs.getString("Titel"));
                thema.setSortierung(rs.getInt("Sortierung"));
                thema.setIstAktiv(rs.getBoolean("IstAktiv"));
                liste.add(thema);
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return liste;
    }

    public List<HilfeSchritt> findSchritteZuThema(int hilfeThemaId) {
        List<HilfeSchritt> liste = new ArrayList<>();

        String sql = LeseAbfrage.HILFE_SCHRITTE_ZU_THEMA_EDITOR.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, hilfeThemaId);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    HilfeSchritt schritt = new HilfeSchritt();
                    schritt.setHilfeSchrittID(rs.getInt("HilfeSchrittID"));
                    schritt.setHilfeThemaID(rs.getInt("HilfeThemaID"));
                    schritt.setReihenfolge(rs.getInt("Reihenfolge"));
                    schritt.setText(rs.getString("Text"));
                    schritt.setIstAktiv(rs.getBoolean("IstAktiv"));
                    liste.add(schritt);
                }
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return liste;
    }

    public void insertThema(HilfeThema thema) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HILFE_BEARBEITEN);

        String sql = """
            INSERT INTO HilfeThema (Titel, Sortierung, IstAktiv)
            VALUES (?, ?, ?)
            """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.HILFE_BEARBEITEN, "Hilfe HILFE_BEARBEITEN", v -> {
             try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

            stmt.setString(1, thema.getTitel());
            stmt.setInt(2, thema.getSortierung());
            stmt.setBoolean(3, thema.isIstAktiv());

            Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Hilfe HILFE_BEARBEITEN");

        }
        return null;
        });
    }

    public void insertSchritt(HilfeSchritt schritt) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HILFE_BEARBEITEN);

        String sql = """
            INSERT INTO HilfeSchritt (HilfeThemaID, Reihenfolge, Text, IstAktiv)
            VALUES (?, ?, ?, ?)
            """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.HILFE_BEARBEITEN, "Hilfe HILFE_BEARBEITEN", v -> {
             try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

            stmt.setInt(1, schritt.getHilfeThemaID());
            stmt.setInt(2, schritt.getReihenfolge());
            stmt.setString(3, schritt.getText());
            stmt.setBoolean(4, schritt.isIstAktiv());

            Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Hilfe HILFE_BEARBEITEN");

        }
        return null;
        });
    }

    public void deleteSchrittById(int hilfeSchrittId) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HILFE_LOESCHEN);

        String sql = "DELETE FROM HilfeSchritt WHERE HilfeSchrittID = ?";

        Schreibvorgang.ausfuehren(Schreibeinstieg.HILFE_LOESCHEN, "Hilfe HILFE_LOESCHEN", v -> {
             try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

            // ORD-R10.4.5c: vor dem DELETE prüfen, keine Kaskade
            if (v.sperreUndZaehle("dbo.HilfeHinweis", "HilfeSchrittID = ? AND IstAktiv = 0", hilfeSchrittId) > 0) {
                throw new Loeschsperre(Loeschsperre.SCHRITT_GESCHUETZT);
            }
            if (v.sperreUndZaehle("dbo.HilfeHinweis", "HilfeSchrittID = ?", hilfeSchrittId) > 0) {
                throw new Loeschsperre(Loeschsperre.SCHRITT_HINWEISE);
            }
            stmt.setInt(1, hilfeSchrittId);
            Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Hilfe HILFE_LOESCHEN");

        }
        return null;
        });
    }

    public void deleteThemaById(int themaId) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HILFE_LOESCHEN);

        String sql = "DELETE FROM HilfeThema WHERE HilfeThemaID = ?";

        Schreibvorgang.ausfuehren(Schreibeinstieg.HILFE_LOESCHEN, "Hilfe HILFE_LOESCHEN", v -> {
             try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {

            // ORD-R10.4.5c: vor dem DELETE prüfen, keine Kaskade
            if (v.sperreUndZaehle("dbo.HilfeSchritt", "HilfeThemaID = ? AND IstAktiv = 0", themaId) > 0) {
                throw new Loeschsperre(Loeschsperre.THEMA_ARCHIVIERT);
            }
            if (v.sperreUndZaehle("dbo.HilfeSchritt", "HilfeThemaID = ?", themaId) > 0) {
                throw new Loeschsperre(Loeschsperre.THEMA_SCHRITTE);
            }
            ps.setInt(1, themaId);
            Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Hilfe HILFE_LOESCHEN");

        }
        return null;
        });
    }

    public void updateSchritt(HilfeSchritt schritt) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HILFE_BEARBEITEN);

        String sql = """
    UPDATE HilfeSchritt
    SET Reihenfolge = ?, Text = ?
    WHERE HilfeSchrittID = ?
    """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.HILFE_BEARBEITEN, "Hilfe HILFE_BEARBEITEN", v -> {
             try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {

            ps.setInt(1, schritt.getReihenfolge());
            ps.setString(2, schritt.getText());
            ps.setInt(3, schritt.getHilfeSchrittID());

            Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Hilfe HILFE_BEARBEITEN");

        }
        return null;
        });
    }

    /** ORD-SEC-02b: vertauscht die Reihenfolge zweier Schritte in EINER Transaktion. */
    public void tauscheReihenfolge(HilfeSchritt a, HilfeSchritt b) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HILFE_BEARBEITEN);

        String sql = "UPDATE HilfeSchritt SET Reihenfolge = ? WHERE HilfeSchrittID = ?";

        Schreibvorgang.ausfuehren(Schreibeinstieg.HILFE_BEARBEITEN,
                "Hilfe Reihenfolge " + a.getHilfeSchrittID() + "/" + b.getHilfeSchrittID(), v -> {
            try (PreparedStatement ps = v.verbindung().prepareStatement(sql)) {
                for (HilfeSchritt s : new HilfeSchritt[]{a, b}) {
                    ps.setInt(1, s.getReihenfolge());
                    ps.setInt(2, s.getHilfeSchrittID());
                    Schreibvorgang.erwarte(ps.executeUpdate(), 1, "Hilfe-Reihenfolge");
                }
            }
            return null;
        });
    }

    public void insertHinweis(HilfeHinweis hinweis) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HILFE_BEARBEITEN);

        String sql = """
        INSERT INTO HilfeHinweis (HilfeSchrittID, Typ, Text, IstAktiv)
        VALUES (?, ?, ?, ?)
        """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.HILFE_BEARBEITEN, "Hilfe HILFE_BEARBEITEN", v -> {
             try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

            stmt.setInt(1, hinweis.getHilfeSchrittID());
            stmt.setString(2, hinweis.getTyp());
            stmt.setString(3, hinweis.getText());
            stmt.setBoolean(4, hinweis.isIstAktiv());

            Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Hilfe HILFE_BEARBEITEN");

        }
        return null;
        });
    }

    public void updateHinweis(HilfeHinweis hinweis) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HILFE_BEARBEITEN);

        String sql = """
        UPDATE HilfeHinweis
        SET Text = ?
        WHERE HilfeHinweisID = ?
        """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.HILFE_BEARBEITEN, "Hilfe HILFE_BEARBEITEN", v -> {
             try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

            stmt.setString(1, hinweis.getText());
            stmt.setInt(2, hinweis.getHilfeHinweisID());

            Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Hilfe HILFE_BEARBEITEN");

        }
        return null;
        });
    }

    public void deleteHinweisById(int hinweisId) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.HILFE_LOESCHEN);

        String sql = "DELETE FROM HilfeHinweis WHERE HilfeHinweisID = ?";

        Schreibvorgang.ausfuehren(Schreibeinstieg.HILFE_LOESCHEN, "Hilfe HILFE_LOESCHEN", v -> {
             try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

            stmt.setInt(1, hinweisId);
            Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "Hilfe HILFE_LOESCHEN");

        }
        return null;
        });
    }
}
