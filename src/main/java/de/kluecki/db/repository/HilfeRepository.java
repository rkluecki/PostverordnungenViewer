package de.kluecki.db.repository;

import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibvorgang;
import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.model.HilfeHinweis;
import de.kluecki.db.model.HilfeSchritt;
import de.kluecki.db.model.HilfeThema;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

public class HilfeRepository {


    public List<HilfeThema> findAllThemen() {
        List<HilfeThema> liste = new ArrayList<>();

        String sql = LeseAbfrage.HILFE_THEMEN_AKTIV.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                HilfeThema t = new HilfeThema();
                t.setHilfeThemaID(rs.getInt("HilfeThemaID"));
                t.setTitel(rs.getString("Titel"));
                t.setSortierung(rs.getInt("Sortierung"));
                t.setIstAktiv(rs.getBoolean("IstAktiv"));
                liste.add(t);
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return liste;
    }

    public List<HilfeSchritt> findSchritteByThemaId(int themaId) {
        List<HilfeSchritt> liste = new ArrayList<>();

        String sql = LeseAbfrage.HILFE_SCHRITTE_ZU_THEMA.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, themaId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    HilfeSchritt s = new HilfeSchritt();
                    s.setHilfeSchrittID(rs.getInt("HilfeSchrittID"));
                    s.setHilfeThemaID(rs.getInt("HilfeThemaID"));
                    s.setReihenfolge(rs.getInt("Reihenfolge"));
                    s.setText(rs.getString("Text"));
                    s.setIstAktiv(rs.getBoolean("IstAktiv"));
                    liste.add(s);
                }
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return liste;
    }

    public List<HilfeHinweis> findHinweiseBySchrittId(int schrittId) {
        List<HilfeHinweis> liste = new ArrayList<>();

        String sql = LeseAbfrage.HILFE_HINWEISE_ZU_SCHRITT.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, schrittId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    HilfeHinweis h = new HilfeHinweis();
                    h.setHilfeHinweisID(rs.getInt("HilfeHinweisID"));
                    h.setHilfeSchrittID(rs.getInt("HilfeSchrittID"));
                    h.setTyp(rs.getString("Typ"));
                    h.setText(rs.getString("Text"));
                    h.setIstAktiv(rs.getBoolean("IstAktiv"));
                    liste.add(h);
                }
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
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
