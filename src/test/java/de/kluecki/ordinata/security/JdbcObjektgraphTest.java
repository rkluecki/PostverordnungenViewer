package de.kluecki.ordinata.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SEC-01a, B01: Der JDBC-Objektgraph ist geschlossen. Rueckverweise liefern nur
 * geschuetzte Huellen, verbotene Aufrufe erreichen den (attrappierten) Treiber nicht,
 * aktualisierbare ResultSets sind ausgeschlossen. Ausschliesslich mit Attrappen.
 */
class JdbcObjektgraphTest {

    private static final String SQL = "SELECT HeftID FROM dbo.Heft WHERE BandID = ?";
    /** Zweite Testabfrage mit Text- und Ganzzahlparameter (Delegationsmessung der Bindungsformen). */
    private static final String SQL2 = "SELECT HeftID FROM dbo.Heft WHERE BandID = ? AND HeftNummer = ?";

    /**
     * ORD-SEC-01a.2: Testkatalog. Die Huelle laesst nur registrierte Abfragen zu; die Tests dieses
     * Objektgraphen verwenden daher eigene, nur hier registrierte Abfragen.
     */
    static final SqlAbfrageKatalog KATALOG = new SqlAbfrageKatalog(List.of(
            new RegistrierteAbfrage("TEST.HEFT_NACH_BAND", SQL,
                    List.of(RegistrierteAbfrage.ParameterTyp.GANZZAHL_ODER_NULL),
                    RegistrierteAbfrage.Zugriffsart.LESEN, RegistrierteAbfrage.Bereich.ANWENDUNG),
            new RegistrierteAbfrage("TEST.HEFT_NACH_NUMMER", SQL2,
                    List.of(RegistrierteAbfrage.ParameterTyp.GANZZAHL_ODER_NULL, RegistrierteAbfrage.ParameterTyp.TEXT),
                    RegistrierteAbfrage.Zugriffsart.LESEN, RegistrierteAbfrage.Bereich.ANWENDUNG)), List.of());

    private FakeJdbc treiber;
    private List<String> abgewiesen;
    private Connection c;

    @BeforeEach
    void vorbereiten() {
        treiber = new FakeJdbc().antwort(SQL, Map.of("HeftID", 7));
        abgewiesen = new ArrayList<>();
        c = SchreibgeschuetzteVerbindung.umhuelle(treiber.verbindung(), abgewiesen::add, KATALOG);
    }

    /** ORD-SEC-01a.2 K01: bindet den einzigen Platzhalter von {@link #SQL} fuer eine Ausfuehrung. */
    private static PreparedStatement gebunden(PreparedStatement ps) throws SQLException {
        ps.setInt(1, 3);
        return ps;
    }

    /** Prueft, dass seit {@code vorher} kein Aufruf den Treiber erreicht hat. */
    private void keinTreiberaufrufSeit(int vorher, String fall) {
        assertEquals(vorher, treiber.aufrufe.size(),
                fall + " erreichte den Treiber: " + treiber.aufrufe.subList(vorher, treiber.aufrufe.size()));
    }

    @Test
    void rueckverweiseLiefernNurGeschuetzteHuellen() throws SQLException {
        PreparedStatement ps = c.prepareStatement(SQL);
        ps.setInt(1, 3);
        ResultSet rs = ps.executeQuery();
        assertTrue(rs.next());
        assertEquals(7, rs.getInt("HeftID"));
        assertSame(ps, rs.getStatement());
        assertSame(c, rs.getStatement().getConnection());
        assertSame(c, ps.getConnection());
        assertTrue(Proxy.isProxyClass(rs.getClass()));
        assertFalse(rs.toString().contains("Fake"));
    }

    @Test
    void unwrapZumTreiberIstUeberallGesperrt() throws SQLException {
        PreparedStatement ps = c.prepareStatement(SQL);
        ResultSet rs = gebunden(ps).executeQuery();
        int vorher = treiber.aufrufe.size();
        assertThrows(SQLException.class, () -> c.unwrap(com.microsoft.sqlserver.jdbc.ISQLServerConnection.class));
        assertThrows(SQLException.class, () -> ps.unwrap(com.microsoft.sqlserver.jdbc.ISQLServerPreparedStatement.class));
        assertThrows(SQLException.class, () -> rs.unwrap(com.microsoft.sqlserver.jdbc.ISQLServerResultSet.class));
        assertFalse(rs.isWrapperFor(com.microsoft.sqlserver.jdbc.ISQLServerResultSet.class));
        assertSame(rs, rs.unwrap(ResultSet.class));
        keinTreiberaufrufSeit(vorher, "unwrap");
    }

    /** Verbindungsmethoden ohne Freigabe: DatabaseMetaData, Katalogwechsel, Prozeduren, LOBs, Savepoints u. a. */
    @Test
    void nichtFreigegebeneVerbindungsmethodenErreichenDenTreiberNicht() throws Exception {
        List<ThrowingRunnable> faelle = List.of(
                c::getMetaData,
                () -> c.setCatalog("master"),
                () -> c.setSchema("andere"),
                () -> c.setTransactionIsolation(Connection.TRANSACTION_READ_UNCOMMITTED),
                () -> c.prepareCall("{call x}"),
                () -> c.nativeSQL("{call x}"),
                c::createBlob,
                c::createClob,
                c::setSavepoint,
                () -> c.rollback(null),
                () -> c.setClientInfo("ApplicationName", "x"),
                () -> c.setReadOnly(false),
                () -> c.prepareStatement(SQL, Statement.RETURN_GENERATED_KEYS),
                () -> c.prepareStatement(SQL, new int[]{1}),
                () -> c.prepareStatement(SQL, new String[]{"HeftID"}),
                () -> c.abort(Runnable::run),
                () -> c.setHoldability(ResultSet.HOLD_CURSORS_OVER_COMMIT));
        int vorher = treiber.aufrufe.size();
        for (int i = 0; i < faelle.size(); i++) {
            int fall = i;
            SQLException e = assertThrows(SQLException.class, () -> faelle.get(fall).run(), "Fall " + i);
            assertNotNull(SicherheitsAusnahme.findeIn(e), "Fall " + i);
        }
        keinTreiberaufrufSeit(vorher, "Verbindungsmethode");
        assertEquals(faelle.size(), abgewiesen.size());
    }

    @Test
    void aktualisierbareResultSetsWerdenNichtAngefordert() {
        int vorher = treiber.aufrufe.size();
        assertThrows(SQLException.class,
                () -> c.prepareStatement(SQL, ResultSet.TYPE_SCROLL_SENSITIVE, ResultSet.CONCUR_UPDATABLE));
        assertThrows(SQLException.class, () -> c.prepareStatement(SQL, ResultSet.TYPE_FORWARD_ONLY,
                ResultSet.CONCUR_UPDATABLE, ResultSet.CLOSE_CURSORS_AT_COMMIT));
        assertThrows(SQLException.class,
                () -> c.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_UPDATABLE));
        keinTreiberaufrufSeit(vorher, "CONCUR_UPDATABLE");
    }

    @Test
    void nurLesendeNebenlaeufigkeitIstZulaessig() throws SQLException {
        PreparedStatement ps = c.prepareStatement(SQL, ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
        assertTrue(gebunden(ps).executeQuery().next());
    }

    /** Auch wenn der Treiber trotzdem ein aktualisierbares ResultSet liefert, wird es nicht herausgegeben. */
    @Test
    void vomTreiberGeliefertesAktualisierbaresResultSetWirdGeschlossenUndVerweigert() throws SQLException {
        treiber.ergebnisNebenlaeufigkeit = ResultSet.CONCUR_UPDATABLE;
        PreparedStatement ps = c.prepareStatement(SQL);
        SQLException e = assertThrows(SQLException.class, () -> gebunden(ps).executeQuery());
        assertEquals(SicherheitsAusnahme.Art.SCHREIBSPERRE, SicherheitsAusnahme.findeIn(e).art());
        assertTrue(treiber.aufrufe.contains("ergebnis.close"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"updateString", "updateInt", "updateNull", "updateObject", "updateRow", "insertRow",
            "deleteRow", "moveToInsertRow", "refreshRow", "cancelRowUpdates", "getCursorName", "getBlob", "getClob",
            "getArray", "getRef", "getSQLXML", "getRowId", "getNClob", "getCharacterStream", "getBinaryStream"})
    void schreibendeUndNichtFreigegebeneResultSetMethodenSindGesperrt(String name) throws Exception {
        ResultSet rs = gebunden(c.prepareStatement(SQL)).executeQuery();
        rs.next();
        Method m = Arrays.stream(ResultSet.class.getMethods()).filter(x -> x.getName().equals(name))
                .findFirst().orElseThrow();
        int vorher = treiber.aufrufe.size();
        Throwable t = assertThrows(Throwable.class, () -> m.invoke(rs, beispielArgumente(m)));
        Throwable ursache = t instanceof java.lang.reflect.InvocationTargetException ite ? ite.getCause() : t;
        assertTrue(ursache instanceof SQLException, name + ": " + ursache);
        keinTreiberaufrufSeit(vorher, "ResultSet." + name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"executeUpdate", "executeLargeUpdate", "execute", "addBatch", "executeBatch",
            "executeLargeBatch", "clearBatch", "getGeneratedKeys", "getResultSet", "getMoreResults", "getUpdateCount",
            "setCursorName", "setEscapeProcessing"})
    void nichtFreigegebeneAnweisungsmethodenSindGesperrt(String name) throws Exception {
        PreparedStatement ps = c.prepareStatement(SQL);
        for (Object ziel : new Object[]{ps}) {
            Class<?> typ = PreparedStatement.class;
            for (Method m : typ.getMethods()) {
                if (!m.getName().equals(name)) {
                    continue;
                }
                int vorher = treiber.aufrufe.size();
                Throwable t = assertThrows(Throwable.class, () -> m.invoke(ziel, beispielArgumente(m)));
                Throwable ursache = t instanceof java.lang.reflect.InvocationTargetException ite ? ite.getCause() : t;
                assertTrue(ursache instanceof SQLException, typ.getSimpleName() + "." + m + ": " + ursache);
                keinTreiberaufrufSeit(vorher, typ.getSimpleName() + "." + name);
            }
        }
    }

    @Test
    void executeQueryMitTextAnVorbereiteterAnweisungIstGesperrt() throws SQLException {
        PreparedStatement ps = c.prepareStatement(SQL);
        int vorher = treiber.aufrufe.size();
        assertThrows(SQLException.class, () -> ps.executeQuery("SELECT 1"));
        keinTreiberaufrufSeit(vorher, "PreparedStatement.executeQuery(String)");
    }

    /** ORD-SEC-01a.2: Einfache Statements sind gesperrt; selbst registrierte Texte laufen nur vorbereitet. */
    @Test
    void einfacheAnweisungenSindGesperrt() {
        int vorher = treiber.aufrufe.size();
        assertThrows(SQLException.class, c::createStatement);
        assertThrows(SQLException.class, () -> c.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY));
        assertThrows(SQLException.class, () -> c.createStatement(ResultSet.TYPE_FORWARD_ONLY,
                ResultSet.CONCUR_READ_ONLY, ResultSet.CLOSE_CURSORS_AT_COMMIT));
        keinTreiberaufrufSeit(vorher, "createStatement");
    }

    // ---------------------------------------------------------------------------------------------
    // ORD-SEC-01a.1: Unabhaengige Erwartung. Die folgenden Mengen sind im Test von Hand festgelegt
    // (aus dem tatsaechlichen JDBC-Bedarf von Ordinata) und NICHT aus der produktiven Freigabeliste
    // abgeleitet. Gemessen wird, welche Signaturen tatsaechlich den Treiber erreichen.
    // ---------------------------------------------------------------------------------------------

    private static final Set<String> ERWARTET_CONNECTION = Set.of(
            "prepareStatement(String)", "prepareStatement(String,int,int)",
            "setReadOnly(boolean)", "close()", "isClosed()", "getAutoCommit()",
            "setAutoCommit(boolean)", "commit()", "rollback()", "getWarnings()", "clearWarnings()");

    private static final Set<String> ERWARTET_PREPARED = Set.of(
            "executeQuery()", "close()", "isClosed()", "cancel()", "getWarnings()", "clearWarnings()",
            "setFetchSize(int)", "setMaxRows(int)", "setQueryTimeout(int)", "getQueryTimeout()",
            // ORD-SEC-01a.2: nur noch die Bindungsformen registrierter Leseabfragen
            "setString(int,String)", "setInt(int,int)", "setObject(int,Object)", "clearParameters()");

    private static final Set<String> ERWARTET_RESULTSET = Set.of(
            "next()", "close()", "isClosed()", "wasNull()", "getWarnings()", "clearWarnings()", "getConcurrency()",
            "findColumn(String)", "getString(int)", "getString(String)", "getInt(int)", "getInt(String)",
            "getLong(int)", "getLong(String)", "getBoolean(int)", "getBoolean(String)", "getDouble(int)",
            "getDouble(String)", "getBigDecimal(int)", "getBigDecimal(String)", "getDate(int)", "getDate(String)",
            "getTimestamp(int)", "getTimestamp(String)", "getObject(int)", "getObject(String)");

    @Test
    void connectionDelegiertGenauDieErwartetenSignaturen() throws Exception {
        assertEquals(new java.util.TreeSet<>(ERWARTET_CONNECTION), delegierteSignaturen(Connection.class));
    }

    @Test
    void statementWirdNichtMehrErzeugt() {
        // ORD-SEC-01a.2: Ohne Statement-Objekt erreicht keine Statement-Methode den Treiber.
        assertThrows(SQLException.class, () -> frischesObjekt(Statement.class));
        assertFalse(treiber.signaturen.stream().anyMatch(s -> s.startsWith("Statement.")
                || s.startsWith("Connection.createStatement")));
    }

    @Test
    void preparedStatementDelegiertGenauDieErwartetenSignaturen() throws Exception {
        assertEquals(new java.util.TreeSet<>(ERWARTET_PREPARED), delegierteSignaturen(PreparedStatement.class));
    }

    @Test
    void resultSetDelegiertGenauDieErwartetenSignaturen() throws Exception {
        assertEquals(new java.util.TreeSet<>(ERWARTET_RESULTSET), delegierteSignaturen(ResultSet.class));
    }

    /** Ruft jede Methode der Schnittstelle an einer frischen Huelle auf und misst, was den Treiber erreicht. */
    private Set<String> delegierteSignaturen(Class<?> typ) throws Exception {
        Set<String> delegiert = new java.util.TreeSet<>();
        for (Method m : typ.getMethods()) {
            String sig = SchreibgeschuetzteVerbindung.signatur(m);
            if (sig.equals("unwrap(Class)") || sig.equals("isWrapperFor(Class)")) {
                continue; // in der Huelle beantwortet, eigener Test
            }
            Object ziel = frischesObjekt(typ);
            int vorher = treiber.signaturen.size();
            try {
                m.invoke(ziel, beispielArgumente(m));
            } catch (java.lang.reflect.InvocationTargetException ignoriert) {
                // Abweisung oder Fehler der Attrappe; massgeblich ist, ob der Treiber erreicht wurde
            }
            if (treiber.signaturen.subList(vorher, treiber.signaturen.size())
                    .contains(typ.getSimpleName() + "." + sig)) {
                delegiert.add(sig);
            }
        }
        return delegiert;
    }

    private Object frischesObjekt(Class<?> typ) throws SQLException {
        Connection v = SchreibgeschuetzteVerbindung.umhuelle(treiber.verbindung(), abgewiesen::add, KATALOG);
        if (typ == Connection.class) {
            return v;
        }
        if (typ == Statement.class) {
            return v.createStatement();
        }
        PreparedStatement ps = v.prepareStatement(typ == PreparedStatement.class ? SQL2 : SQL);
        if (typ == PreparedStatement.class) {
            ps.setInt(1, 1); // K01: vollstaendig gebunden, damit executeQuery() messbar delegiert
            ps.setString(2, "x");
            return ps;
        }
        return gebunden(ps).executeQuery();
    }

    /** B01: Unerwartete Rueckgabeobjekte des Treibers werden nicht herausgegeben. */
    @Test
    void unerwarteteRueckgabetypenWerdenVerweigert() throws Exception {
        Object[] unerwartet = {
                new Object(),
                treiber.verbindung(),
                Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{java.sql.Blob.class}, (p, m, a) -> null),
                Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{java.sql.Array.class}, (p, m, a) -> null),
                new java.util.Date(),
                java.time.OffsetDateTime.now(),
                new java.sql.Timestamp(0) { },
                new StringBuilder("x"),
                new java.io.ByteArrayInputStream(new byte[0])
        };
        for (Object wert : unerwartet) {
            treiber.getObjectErsetzen = true;
            treiber.getObjectErsatz = wert;
            ResultSet rs = gebunden(c.prepareStatement(SQL)).executeQuery();
            assertTrue(rs.next());
            SQLException e = assertThrows(SQLException.class, () -> rs.getObject("HeftID"), wert.getClass().getName());
            assertEquals(SicherheitsAusnahme.Art.SCHREIBSPERRE, SicherheitsAusnahme.findeIn(e).art());
        }
        for (Object wert : new Object[]{null, 7, "Text", new java.math.BigDecimal("1.5"),
                java.sql.Timestamp.valueOf("2026-12-06 10:00:00"), Boolean.TRUE}) {
            treiber.getObjectErsatz = wert;
            ResultSet rs = gebunden(c.prepareStatement(SQL)).executeQuery();
            rs.next();
            assertEquals(wert, rs.getObject("HeftID"));
        }
    }

    /** B01: setObject nimmt nur zulaessige Werttypen an; andere erreichen den Treiber nicht. */
    @Test
    void setObjectMitUnzulaessigemTypWirdVerweigert() throws SQLException {
        PreparedStatement ps = c.prepareStatement(SQL);
        int vorher = treiber.aufrufe.size();
        for (Object wert : new Object[]{new Object(), treiber.verbindung(), new java.io.StringReader("x"),
                java.time.LocalDate.now()}) {
            assertThrows(SQLException.class, () -> ps.setObject(1, wert), wert.getClass().getName());
        }
        keinTreiberaufrufSeit(vorher, "setObject(unzulaessig)");
        ps.setObject(1, 2026);
        ps.setObject(1, null);
        assertEquals(vorher + 2, treiber.aufrufe.size());
    }

    /** B01: Metadaten sind nicht freigegeben (keine praefixbasierte Freigabe mehr). */
    @Test
    void metadatenSindNichtFreigegeben() throws SQLException {
        PreparedStatement ps = c.prepareStatement(SQL);
        ResultSet rs = gebunden(ps).executeQuery();
        int vorher = treiber.aufrufe.size();
        assertThrows(SQLException.class, ps::getMetaData);
        assertThrows(SQLException.class, ps::getParameterMetaData);
        assertThrows(SQLException.class, rs::getMetaData);
        assertThrows(SQLException.class, c::getMetaData);
        keinTreiberaufrufSeit(vorher, "Metadaten");
    }

    /** Treiberwarnung als Unterklasse mit Ursache und Rueckverweis auf ein Treiberobjekt (Attrappe). */
    private static final class TreiberWarnung extends java.sql.SQLWarning {
        final transient Connection rohverbindung;

        TreiberWarnung(String meldung, Connection rohverbindung) {
            super(meldung, "01000", 4711, new IllegalStateException("interne Ursache"));
            this.rohverbindung = rohverbindung;
            addSuppressed(new RuntimeException("unterdrueckt"));
        }
    }

    /** B01: Warnungsketten werden als bereinigte Kopie geliefert, nie als Treiberobjekte. */
    @Test
    void warnungenWerdenBereinigtKopiert() throws SQLException {
        TreiberWarnung erste = new TreiberWarnung("erste", treiber.verbindung());
        java.sql.SQLWarning zweite = new TreiberWarnung("zweite", treiber.verbindung());
        erste.setNextWarning(zweite);
        treiber.warnung = erste;
        PreparedStatement ps = c.prepareStatement(SQL);
        ResultSet rs = gebunden(ps).executeQuery();
        for (java.sql.SQLWarning w : new java.sql.SQLWarning[]{c.getWarnings(), ps.getWarnings(), rs.getWarnings()}) {
            assertNotNull(w);
            assertEquals(java.sql.SQLWarning.class, w.getClass(), "keine Treiber-Unterklasse");
            assertFalse(w == erste);
            assertEquals("erste", w.getMessage());
            assertEquals("01000", w.getSQLState());
            assertEquals(4711, w.getErrorCode());
            assertEquals(null, w.getCause(), "keine Ursache aus dem Treiber");
            assertEquals(0, w.getSuppressed().length);
            java.sql.SQLWarning n = w.getNextWarning();
            assertNotNull(n);
            assertEquals(java.sql.SQLWarning.class, n.getClass());
            assertFalse(n == zweite);
            assertEquals("zweite", n.getMessage());
            assertEquals(null, n.getCause());
            assertEquals(null, n.getNextWarning());
            // Die Kette ist von der des Treibers entkoppelt
            for (Throwable t : w) {
                assertFalse(t instanceof TreiberWarnung || t instanceof IllegalStateException, t.toString());
            }
        }
    }

    /** B01: Ueberlange und zyklische Warnungsketten werden begrenzt. */
    @Test
    void warnungsketteWirdBegrenzt() throws SQLException {
        java.sql.SQLWarning kopf = new java.sql.SQLWarning("w0");
        java.sql.SQLWarning letzte = kopf;
        for (int i = 1; i < 200; i++) {
            java.sql.SQLWarning w = new java.sql.SQLWarning("w" + i);
            letzte.setNextWarning(w);
            letzte = w;
        }
        treiber.warnung = kopf;
        int anzahl = 0;
        for (java.sql.SQLWarning w = c.getWarnings(); w != null; w = w.getNextWarning()) {
            anzahl++;
        }
        assertEquals(SchreibgeschuetzteVerbindung.MAX_WARNUNGEN, anzahl);

        // Zyklus a -> b -> a (Treiber-Unterklasse mit ueberschriebener Verkettung)
        java.sql.SQLWarning[] ring = new java.sql.SQLWarning[2];
        ring[0] = new java.sql.SQLWarning("a") {
            @Override
            public java.sql.SQLWarning getNextWarning() {
                return ring[1];
            }
        };
        ring[1] = new java.sql.SQLWarning("b") {
            @Override
            public java.sql.SQLWarning getNextWarning() {
                return ring[0];
            }
        };
        treiber.warnung = ring[0];
        anzahl = 0;
        for (java.sql.SQLWarning w = c.getWarnings(); w != null; w = w.getNextWarning()) {
            anzahl++;
        }
        assertEquals(2, anzahl, "Zyklus wird nach erstem Wiederauftreten beendet");
    }

    /** B01: SQLWarning ist kein zulaessiger Werttyp mehr (weder Rueckgabe noch setObject). */
    @Test
    void warnungAlsWertWirdVerweigert() throws SQLException {
        treiber.getObjectErsetzen = true;
        treiber.getObjectErsatz = new TreiberWarnung("x", treiber.verbindung());
        ResultSet rs = gebunden(c.prepareStatement(SQL)).executeQuery();
        rs.next();
        assertThrows(SQLException.class, () -> rs.getObject("HeftID"));
        PreparedStatement ps = c.prepareStatement(SQL);
        assertThrows(SQLException.class, () -> ps.setObject(1, new java.sql.SQLWarning("x")));
    }

    /** Die Huelle meldet sich als nur lesend, unabhaengig vom Treiber (mssql-jdbc meldet stets false). */
    @Test
    void huelleMeldetNurLesend() throws SQLException {
        int vorher = treiber.aufrufe.size();
        assertTrue(c.isReadOnly());
        keinTreiberaufrufSeit(vorher, "isReadOnly");
    }

    private static Object[] beispielArgumente(Method m) {
        Class<?>[] typen = m.getParameterTypes();
        Object[] args = new Object[typen.length];
        for (int i = 0; i < typen.length; i++) {
            Class<?> t = typen[i];
            if (t == int.class && i == 0 && m.getName().startsWith("set")
                    && m.getDeclaringClass() == PreparedStatement.class) {
                // ORD-SEC-01a.2: Platzhalterindex der Testabfrage SQL2 (1 = Ganzzahl, 2 = Text)
                args[i] = m.getName().equals("setString") ? 2 : 1;
            } else if (t == int.class) {
                // CONCUR_READ_ONLY: damit die zulaessigen Formen prepareStatement(String,int,int) und
                // createStatement(int,int) tatsaechlich bis zum Treiber gelangen koennen
                args[i] = ResultSet.CONCUR_READ_ONLY;
            } else if (t == long.class) {
                args[i] = 1L;
            } else if (t == boolean.class) {
                args[i] = true;
            } else if (t == double.class) {
                args[i] = 1d;
            } else if (t == float.class) {
                args[i] = 1f;
            } else if (t == short.class) {
                args[i] = (short) 1;
            } else if (t == byte.class) {
                args[i] = (byte) 1;
            } else if (t == String.class) {
                args[i] = i == 0 && (m.getName().equals("prepareStatement") || m.getName().equals("executeQuery")
                        || m.getName().equals("prepareCall") || m.getName().equals("nativeSQL")) ? SQL : "HeftID";
            } else {
                args[i] = null;
            }
        }
        return args;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
