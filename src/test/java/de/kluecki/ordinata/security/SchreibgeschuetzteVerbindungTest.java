package de.kluecki.ordinata.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** S05 auf JDBC-Ebene: Schreibanweisungen erreichen die echte Verbindung nie. */
class SchreibgeschuetzteVerbindungTest {

    private FakeJdbc echt;
    private List<String> abgewiesen;
    private Connection geschuetzt;

    @BeforeEach
    void vorbereiten() {
        echt = new FakeJdbc();
        abgewiesen = new ArrayList<>();
        geschuetzt = SchreibgeschuetzteVerbindung.umhuelle(echt.verbindung(), abgewiesen::add);
    }

    /** Registrierte Leseabfrage des Standardkatalogs (ORD-SEC-01a.2). */
    private static final String LESEN = LeseAbfrage.INHALTSTYP_ALLE.sql();

    @Test
    void lesendeAnweisungWirdWeitergereicht() throws SQLException {
        PreparedStatement ps = geschuetzt.prepareStatement(LESEN);
        assertNotNull(ps);
        assertTrue(echt.aufrufe.contains("prepareStatement:SELECT"));
        assertTrue(abgewiesen.isEmpty());
    }

    @Test
    void schreibendeAnweisungErreichtDieVerbindungNicht() {
        SQLException e = assertThrows(SQLException.class,
                () -> geschuetzt.prepareStatement("UPDATE dbo.Heft SET Ort = ? WHERE HeftID = ?"));
        assertEquals(SicherheitsAusnahme.Art.SCHREIBSPERRE, SicherheitsAusnahme.findeIn(e).art());
        assertFalse(echt.aufrufe.stream().anyMatch(a -> a.startsWith("prepareStatement")),
                "Die Anweisung darf nicht an die echte Verbindung gehen");
        assertEquals(1, abgewiesen.size());
    }

    @Test
    void insertMitOutputUeberExecuteQueryWirdAbgewiesen() {
        assertThrows(SQLException.class, () -> geschuetzt.prepareStatement(
                "INSERT INTO Quelle (Titel) OUTPUT INSERTED.QuelleID VALUES (?)"));
    }

    @Test
    void schreibmethodenAnVorbereitetenAnweisungenSindGesperrt() throws SQLException {
        PreparedStatement ps = geschuetzt.prepareStatement(LESEN);
        assertThrows(SQLException.class, ps::executeUpdate);
        assertThrows(SQLException.class, ps::executeBatch);
        assertThrows(SQLException.class, ps::addBatch);
        assertThrows(SQLException.class, ps::executeLargeUpdate);
        assertFalse(echt.aufrufe.contains("anweisung.executeUpdate"));
    }

    @Test
    void einfacheAnweisungenSindGesperrt() {
        // ORD-SEC-01a.2: einfache Statements sind vollstaendig gesperrt (kein Weg am Abfragekatalog vorbei)
        assertThrows(SQLException.class, geschuetzt::createStatement);
        assertThrows(SQLException.class, () -> geschuetzt.createStatement(
                java.sql.ResultSet.TYPE_FORWARD_ONLY, java.sql.ResultSet.CONCUR_READ_ONLY));
        assertFalse(echt.aufrufe.stream().anyMatch(a -> a.startsWith("createStatement")));
        assertEquals(2, abgewiesen.size());
    }

    @Test
    void prozeduraufrufeSindGesperrt() {
        assertThrows(SQLException.class, () -> geschuetzt.prepareCall("{call sp_irgendwas}"));
    }

    @Test
    void nurLeseZustandKannNichtAufgehobenWerden() throws SQLException {
        assertThrows(SQLException.class, () -> geschuetzt.setReadOnly(false));
        geschuetzt.setReadOnly(true);
        assertEquals(Boolean.TRUE, echt.nurLesen);
    }

    @Test
    void zugriffAufDieUngeschuetzteVerbindungIstGesperrt() throws SQLException {
        assertThrows(SQLException.class,
                () -> geschuetzt.unwrap(com.microsoft.sqlserver.jdbc.ISQLServerConnection.class));
        assertSame(geschuetzt, geschuetzt.unwrap(Connection.class));
        PreparedStatement ps = geschuetzt.prepareStatement(LESEN);
        // ORD-SEC-01a: Rueckverweis liefert nur die geschuetzte Huelle
        assertSame(geschuetzt, ps.getConnection());
    }
}
