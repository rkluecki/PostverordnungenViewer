package de.kluecki.ordinata.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SEC-01a.2 K01: Jede Ausfuehrung einer parametrisierten Abfrage erfordert vollstaendig neu
 * gebundene Parameter. Nachweis ausschliesslich an der Treiberattrappe: gemessen wird, ob
 * executeQuery() den Treiber erreicht.
 */
class ParameterbindungszustandTest {

    private static final String ZWEI = "SELECT HeftID FROM dbo.Heft WHERE BandID = ? AND HeftNummer = ?";
    private static final String OHNE = "SELECT HeftID FROM dbo.Heft";
    private static final SqlAbfrageKatalog KATALOG = new SqlAbfrageKatalog(List.of(
            new RegistrierteAbfrage("TEST.ZWEI_PARAMETER", ZWEI,
                    List.of(RegistrierteAbfrage.ParameterTyp.GANZZAHL, RegistrierteAbfrage.ParameterTyp.TEXT),
                    RegistrierteAbfrage.Zugriffsart.LESEN, RegistrierteAbfrage.Bereich.ANWENDUNG),
            new RegistrierteAbfrage("TEST.OHNE_PARAMETER", OHNE, List.of(),
                    RegistrierteAbfrage.Zugriffsart.LESEN, RegistrierteAbfrage.Bereich.ANWENDUNG)), List.of());

    private FakeJdbc treiber;
    private List<String> abgewiesen;
    private PreparedStatement ps;

    @BeforeEach
    void vorbereiten() throws SQLException {
        treiber = new FakeJdbc();
        abgewiesen = new ArrayList<>();
        Connection c = SchreibgeschuetzteVerbindung.umhuelle(treiber.verbindung(), abgewiesen::add, KATALOG);
        ps = c.prepareStatement(ZWEI);
    }

    private long ausfuehrungenAmTreiber() {
        return treiber.signaturen.stream().filter("PreparedStatement.executeQuery()"::equals).count();
    }

    private void bindeVollstaendig() throws SQLException {
        ps.setInt(1, 5);
        ps.setString(2, "7");
    }

    @Test
    void vollstaendigeErstbindungWirdAusgefuehrt() throws SQLException {
        bindeVollstaendig();
        assertNotNull(ps.executeQuery());
        assertEquals(1, ausfuehrungenAmTreiber());
        assertTrue(abgewiesen.isEmpty());
    }

    @Test
    void unvollstaendigeErstbindungErreichtDenTreiberNicht() throws SQLException {
        assertThrows(SQLException.class, ps::executeQuery); // nichts gebunden
        ps.setInt(1, 5);
        SQLException e = assertThrows(SQLException.class, ps::executeQuery); // Parameter 2 fehlt
        assertEquals(SicherheitsAusnahme.Art.SCHREIBSPERRE, SicherheitsAusnahme.findeIn(e).art());
        ps.setString(2, "7");
        assertThrows(SQLException.class, ps::executeQuery); // Parameter 1 fiel mit der Abweisung zurueck
        assertEquals(0, ausfuehrungenAmTreiber());
        assertEquals(3, abgewiesen.size());
        assertTrue(abgewiesen.get(1).contains("Parameter 2"), abgewiesen.get(1));
    }

    @Test
    void mehrfachbindungImZyklusIstZulaessig() throws SQLException {
        ps.setInt(1, 1);
        ps.setInt(1, 2);
        ps.setString(2, "a");
        ps.setString(2, "b");
        ps.executeQuery();
        assertEquals(1, ausfuehrungenAmTreiber());
        assertEquals(List.of("setInt(1)=1", "setInt(1)=2", "setString(2)=a", "setString(2)=b"), treiber.bindungen);
    }

    @Test
    void clearParametersSetztDenZustandZurueck() throws SQLException {
        bindeVollstaendig();
        ps.clearParameters();
        assertTrue(treiber.signaturen.contains("PreparedStatement.clearParameters()"));
        assertThrows(SQLException.class, ps::executeQuery);
        assertEquals(0, ausfuehrungenAmTreiber());
        bindeVollstaendig();
        ps.executeQuery();
        assertEquals(1, ausfuehrungenAmTreiber());
    }

    @Test
    void erneuteAusfuehrungErfordertVollstaendigeNeubindung() throws SQLException {
        bindeVollstaendig();
        ps.executeQuery();
        assertThrows(SQLException.class, ps::executeQuery); // ohne Neubindung
        ps.setString(2, "8");
        assertThrows(SQLException.class, ps::executeQuery); // nur teilweise neu gebunden
        assertEquals(1, ausfuehrungenAmTreiber());
        bindeVollstaendig();
        ps.executeQuery();
        assertEquals(2, ausfuehrungenAmTreiber());
    }

    @Test
    void fehlerBeiDerAusfuehrungSetztDenZustandZurueck() throws SQLException {
        bindeVollstaendig();
        SQLException treiberfehler = new SQLException("Zeitueberschreitung");
        treiber.ausfuehrungsFehler = treiberfehler;
        assertSame(treiberfehler, assertThrows(SQLException.class, ps::executeQuery));
        treiber.ausfuehrungsFehler = null;
        assertEquals(1, ausfuehrungenAmTreiber());
        assertThrows(SQLException.class, ps::executeQuery); // alter Bindungszustand gilt nicht weiter
        assertEquals(1, ausfuehrungenAmTreiber());
        bindeVollstaendig();
        ps.executeQuery();
        assertEquals(2, ausfuehrungenAmTreiber());
    }

    /**
     * K01, einheitliche Regel: Jeder fehlgeschlagene Bindungsversuch verwirft den gesamten Bindungszustand.
     * Fehlerfallmatrix ueber alle Bindungspfade; je Fall die Schritte 1 bis 6 des Pruefverfahrens. Nach dem
     * Fehler wird nur die betroffene Position (bzw. Position 1) neu gebunden: Die Abweisung der Ausfuehrung
     * belegt, dass auch die nicht betroffene Position verworfen wurde.
     */
    @Test
    void jederFehlgeschlageneBindungsversuchVerwirftDenGesamtenZustand() throws Exception {
        List<Fehlerfall> matrix = fehlerfallmatrix();
        for (Fehlerfall f : matrix) {
            bindeVollstaendig();                                                   // 1. gueltig vollstaendig
            long ausfuehrungen = ausfuehrungenAmTreiber();
            int signaturen = treiber.signaturen.size();
            Exception e = assertThrows(Exception.class, f.versuch()::run, f.name()); // 2./3. Fehler, abgefangen
            treiber.bindungsFehler = null;
            if (f.treiberfehler()) {
                assertTrue(treiber.signaturen.size() > signaturen, f.name() + ": Treiber nicht erreicht");
            } else {
                assertEquals(signaturen, treiber.signaturen.size(),                // 5. Nichtdelegation (Setter)
                        f.name() + " erreichte den Treiber: " + e);
            }
            if (f.position() == 2) {
                ps.setString(2, "7");
            } else {
                ps.setInt(1, 5);
            }
            assertThrows(SQLException.class, ps::executeQuery, f.name());          // 4. ohne vollstaendige Neubindung
            assertEquals(ausfuehrungen, ausfuehrungenAmTreiber(), f.name());       // 5. Nichtdelegation (Ausfuehrung)
            bindeVollstaendig();                                                   // 6. Neubindung, Erfolg
            ps.executeQuery();
            assertEquals(ausfuehrungen + 1, ausfuehrungenAmTreiber(), f.name());
        }
        assertTrue(matrix.size() >= 80, "Fehlerfallmatrix unvollstaendig: " + matrix.size());
    }

    /** Ein Fall der Fehlerfallmatrix; position = betroffene Parameterposition (0 = keine sichere Zuordnung). */
    private record Fehlerfall(String name, int position, boolean treiberfehler, ThrowingRunnable versuch) {
    }

    private List<Fehlerfall> fehlerfallmatrix() {
        List<Fehlerfall> m = new ArrayList<>();
        // A. Erlaubte Setter, ungueltige Position
        for (int pos : new int[]{0, -1, 3, 99}) {
            m.add(new Fehlerfall("setInt(" + pos + ")", 0, false, () -> ps.setInt(pos, 1)));
            m.add(new Fehlerfall("setString(" + pos + ")", 0, false, () -> ps.setString(pos, "x")));
            m.add(new Fehlerfall("setObject(" + pos + ")", 0, false, () -> ps.setObject(pos, 1)));
        }
        // B. Erlaubte Setter, unzulaessiger Typ bzw. Werttyp (Position 1 GANZZAHL, Position 2 TEXT)
        m.add(new Fehlerfall("setString(1) an GANZZAHL", 1, false, () -> ps.setString(1, "1")));
        m.add(new Fehlerfall("setInt(2) an TEXT", 2, false, () -> ps.setInt(2, 1)));
        m.add(new Fehlerfall("setObject(1,Integer) an GANZZAHL", 1, false, () -> ps.setObject(1, 1)));
        m.add(new Fehlerfall("setObject(1,null) an GANZZAHL", 1, false, () -> ps.setObject(1, null)));
        m.add(new Fehlerfall("setObject(2,String) an TEXT", 2, false, () -> ps.setObject(2, "x")));
        m.add(new Fehlerfall("setObject(1,Long)", 1, false, () -> ps.setObject(1, 1L)));
        m.add(new Fehlerfall("setObject(1,Object)", 1, false, () -> ps.setObject(1, new Object())));
        m.add(new Fehlerfall("setObject(1,LocalDate)", 1, false, () -> ps.setObject(1, java.time.LocalDate.now())));
        // C. Nicht freigegebene Setter-Signaturen (alle set*(int, ...) von PreparedStatement), Position 1 und 2
        for (java.lang.reflect.Method meth : PreparedStatement.class.getMethods()) {
            Class<?>[] typen = meth.getParameterTypes();
            String sig = SchreibgeschuetzteVerbindung.signatur(meth);
            if (!meth.getName().startsWith("set") || typen.length < 2 || typen[0] != int.class
                    || SchreibgeschuetzteVerbindung.PARAMETER_FREIGEGEBEN.contains(sig)) {
                continue;
            }
            for (int pos : new int[]{1, 2}) {
                m.add(new Fehlerfall(sig + "@" + pos, pos, false, () -> {
                    try {
                        meth.invoke(ps, beispielArgumente(typen, pos));
                    } catch (java.lang.reflect.InvocationTargetException ite) {
                        throw (Exception) ite.getCause();
                    }
                }));
            }
        }
        // D. Nicht freigegebene Setter ohne Parameterposition
        m.add(new Fehlerfall("setCursorName", 0, false, () -> ps.setCursorName("c")));
        m.add(new Fehlerfall("setEscapeProcessing", 0, false, () -> ps.setEscapeProcessing(true)));
        m.add(new Fehlerfall("setPoolable", 0, false, () -> ps.setPoolable(false)));
        m.add(new Fehlerfall("setMaxFieldSize", 0, false, () -> ps.setMaxFieldSize(1)));
        m.add(new Fehlerfall("setLargeMaxRows", 0, false, () -> ps.setLargeMaxRows(1L)));
        // E. Treiberfehler bei erlaubten Bindungen und bei clearParameters (SQLException und Laufzeitfehler)
        for (Exception fehler : List.of(new SQLException("Treiberfehler"), new IllegalStateException("Laufzeitfehler"))) {
            String art = fehler.getClass().getSimpleName();
            m.add(new Fehlerfall("Treiber setInt(1) " + art, 1, true, () -> {
                treiber.bindungsFehler = fehler;
                ps.setInt(1, 6);
            }));
            m.add(new Fehlerfall("Treiber setString(2) " + art, 2, true, () -> {
                treiber.bindungsFehler = fehler;
                ps.setString(2, "8");
            }));
            m.add(new Fehlerfall("Treiber clearParameters " + art, 0, true, () -> {
                treiber.bindungsFehler = fehler;
                ps.clearParameters();
            }));
        }
        return m;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static final java.util.Map<Class<?>, Object> PRIMITIVE_WERTE = java.util.Map.of(
            int.class, 1, long.class, 1L, boolean.class, true, double.class, 1d, float.class, 1f,
            short.class, (short) 1, byte.class, (byte) 1);

    private static Object[] beispielArgumente(Class<?>[] typen, int position) {
        Object[] args = new Object[typen.length];
        args[0] = position;
        for (int i = 1; i < typen.length; i++) {
            args[i] = PRIMITIVE_WERTE.get(typen[i]); // Referenztypen: null
        }
        return args;
    }

    @Test
    void parameterloseAbfragenBleibenWiederholtAusfuehrbar() throws SQLException {
        Connection c = SchreibgeschuetzteVerbindung.umhuelle(treiber.verbindung(), abgewiesen::add, KATALOG);
        PreparedStatement ohne = c.prepareStatement(OHNE);
        ohne.executeQuery();
        ohne.executeQuery();
        ohne.clearParameters();
        ohne.executeQuery();
        assertThrows(SQLException.class, () -> ohne.setInt(1, 1));
        ohne.executeQuery();
        assertEquals(4, ausfuehrungenAmTreiber());
        assertEquals(1, abgewiesen.size());
    }
}
