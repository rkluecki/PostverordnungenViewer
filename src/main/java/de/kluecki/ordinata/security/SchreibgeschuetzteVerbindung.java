package de.kluecki.ordinata.security;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLClientInfoException;
import java.sql.SQLException;
import java.sql.SQLWarning;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Umhuellt eine JDBC-Verbindung im Modus NUR_LESEN als geschlossener Objektgraph
 * (ORD-SEC-01a/01a.1, B01).
 *
 * <p>Grundsatz: Freigaben sind an <b>konkrete Methodensignaturen</b> gebunden
 * (Name und Parametertypen). Alles andere wird VOR dem Treiber abgewiesen.
 * Rueckgabewerte freigegebener Methoden muessen einem <b>ausdruecklich
 * zulaessigen Werttyp</b> angehoeren ({@link #WERTTYPEN}, exakte Klasse);
 * jeder andere Typ, auch ein unbekannter, wird geschlossen (falls moeglich) und
 * verweigert. Statement und ResultSet sind selbst umhuellt; Rueckverweise
 * liefern nur die geschuetzten Huellen. Metadaten (DatabaseMetaData,
 * ResultSetMetaData, ParameterMetaData) sind nicht freigegeben, weil Ordinata
 * sie nicht nutzt. Aktualisierbare ResultSets sind ausgeschlossen.</p>
 *
 * <p>ORD-SEC-01a.2 (E1, zentraler SQL-Abfragekatalog): An den Treiber gelangen nur
 * vorbereitete Anweisungen, deren SQL-Text der {@link SqlAbfrageKatalog} zeichengenau als
 * registrierte Leseabfrage der Anwendung erkennt. Davor bleibt die lexikalische Pruefung
 * ({@link SqlLeseKlassifizierer}) als zusaetzliche Schicht bestehen. Einfache Statements
 * ({@code createStatement}) sind gesperrt, weil sie keine Parametertrennung kennen und von
 * keiner registrierten Abfrage benoetigt werden. Parameter duerfen nur an existierende
 * Platzhalter und nur in der fuer den Platzhalter registrierten Form gebunden werden.</p>
 *
 * <p>ORD-SEC-01a.2 K01 (Bindungszustand): Jede Ausfuehrung erfordert vollstaendig neu gebundene
 * Parameter. Die Huelle fuehrt je Anweisung den Bindungszustand aller Platzhalter. executeQuery
 * erreicht den Treiber nur, wenn seit der letzten Ausfuehrung jeder Platzhalter erfolgreich gebunden
 * wurde; erfolgreiche Mehrfachbindung derselben Position ist zulaessig. Einheitliche Regel: Jeder
 * fehlgeschlagene Bindungsversuch (jede set*-Methode ausser den freigegebenen Anweisungseinstellungen
 * sowie clearParameters) verwirft den <b>gesamten</b> Bindungszustand, gleich aus welchem Grund
 * (Position, Typ, nicht freigegebene Signatur, Werttyp, Treiberfehler, sonstiger Fehler). Ebenso nach
 * jeder Ausfuehrung (auch bei Fehler oder Abweisung) und nach clearParameters. Damit kann kein alter
 * Wert des Treibers unbeabsichtigt in eine neue Ausfuehrung uebernommen werden.</p>
 *
 * <p>Hinweis zum Treiber: Der Microsoft-JDBC-Treiber 12.8.1 ignoriert
 * {@code setReadOnly(true)} ("do nothing per spec") und liefert bei
 * {@code isReadOnly()} stets {@code false}. Der Nur-Lese-Schutz beruht daher
 * auf dieser Huelle und den serverseitigen Rechten; die Huelle beantwortet
 * {@code isReadOnly()} selbst mit {@code true}.</p>
 */
public final class SchreibgeschuetzteVerbindung {

    /** Connection: an den Treiber delegierte Signaturen. */
    static final Set<String> VERBINDUNG_FREIGEGEBEN = Set.of(
            "close()", "isClosed()", "getAutoCommit()", "setAutoCommit(boolean)", "commit()", "rollback()",
            "getWarnings()", "clearWarnings()");

    /** PreparedStatement: an den Treiber delegierte Signaturen (Statements sind seit ORD-SEC-01a.2 gesperrt). */
    static final Set<String> ANWEISUNG_FREIGEGEBEN = Set.of(
            "close()", "isClosed()", "cancel()", "getWarnings()", "clearWarnings()",
            "setFetchSize(int)", "setMaxRows(int)", "setQueryTimeout(int)", "getQueryTimeout()");

    /**
     * PreparedStatement: Parameterbindung. Seit ORD-SEC-01a.2 nur noch die Formen, die registrierte
     * Leseabfragen benoetigen (setLong, setBoolean, setDate, setTimestamp und setNull kommen nur in
     * schreibenden Methoden vor und sind daher entfallen). Zusaetzlich gilt je Platzhalter der
     * registrierte {@link RegistrierteAbfrage.ParameterTyp}.
     */
    static final Set<String> PARAMETER_FREIGEGEBEN = Set.of(
            "setString(int,String)", "setInt(int,int)", "setObject(int,Object)", "clearParameters()");

    /** ResultSet: Lesen in Vorwaertsrichtung; keine update*-, LOB-, Stream- oder Navigationsmethoden. */
    static final Set<String> ERGEBNIS_FREIGEGEBEN = Set.of(
            "next()", "close()", "isClosed()", "wasNull()", "getWarnings()", "clearWarnings()",
            "getConcurrency()", "findColumn(String)",
            "getString(int)", "getString(String)", "getInt(int)", "getInt(String)",
            "getLong(int)", "getLong(String)", "getBoolean(int)", "getBoolean(String)",
            "getDouble(int)", "getDouble(String)", "getBigDecimal(int)", "getBigDecimal(String)",
            "getDate(int)", "getDate(String)", "getTimestamp(int)", "getTimestamp(String)",
            "getObject(int)", "getObject(String)");

    /**
     * Zulaessige Werttypen fuer Rueckgaben und fuer setObject (exakte Klasse).
     * Warnungen aus getWarnings() werden nie durchgereicht, sondern bereinigt kopiert
     * ({@link #bereinigeWarnungen}).
     */
    static final Set<Class<?>> WERTTYPEN = Set.of(
            Boolean.class, Integer.class, Long.class, Short.class, Byte.class, Double.class, Float.class,
            BigDecimal.class, String.class, byte[].class,
            java.sql.Date.class, java.sql.Time.class, java.sql.Timestamp.class);

    private SchreibgeschuetzteVerbindung() {
    }

    /**
     * @param ablehnung wird bei jeder Abweisung mit einer Kurzbeschreibung aufgerufen (Protokoll)
     */
    public static Connection umhuelle(Connection echt, Consumer<String> ablehnung) {
        return umhuelle(echt, ablehnung, SqlAbfrageKatalog.STANDARD);
    }

    /** Fuer Tests im Paket mit eigenem Katalog; die Anwendung verwendet {@link SqlAbfrageKatalog#STANDARD}. */
    static Connection umhuelle(Connection echt, Consumer<String> ablehnung, SqlAbfrageKatalog katalog) {
        VerbindungsHandler h = new VerbindungsHandler(echt, ablehnung, katalog);
        Connection proxy = (Connection) Proxy.newProxyInstance(
                SchreibgeschuetzteVerbindung.class.getClassLoader(), new Class<?>[]{Connection.class}, h);
        h.proxy = proxy;
        return proxy;
    }

    /** Signatur in der Form {@code name(typ1,typ2)} mit einfachen Klassennamen. */
    static String signatur(Method m) {
        return m.getName() + Arrays.stream(m.getParameterTypes()).map(Class::getSimpleName)
                .collect(Collectors.joining(",", "(", ")"));
    }

    static SQLException sperre(Consumer<String> ablehnung, String grund) {
        ablehnung.accept(grund);
        return new SQLException("Schreibsperre (Betriebsmodus NUR LESEN): " + grund, "42000",
                new SicherheitsAusnahme(SicherheitsAusnahme.Art.SCHREIBSPERRE,
                        "Im Betriebsmodus NUR LESEN sind Aenderungen an der Datenbank gesperrt."));
    }

    /** Wirft die Sperre in einer von der Methode deklarierten Form (setClientInfo: SQLClientInfoException). */
    private static SQLException sperreFuer(Method m, Consumer<String> ablehnung, String grund) {
        SQLException e = sperre(ablehnung, grund);
        for (Class<?> deklariert : m.getExceptionTypes()) {
            if (deklariert.isAssignableFrom(SQLException.class)) {
                return e;
            }
        }
        if (Arrays.asList(m.getExceptionTypes()).contains(SQLClientInfoException.class)) {
            SQLClientInfoException ci = new SQLClientInfoException(e.getMessage(), Map.of());
            ci.initCause(e.getCause());
            return ci;
        }
        return e;
    }

    static boolean istZulaessigerWert(Object o) {
        return o == null || WERTTYPEN.contains(o.getClass());
    }

    /** Hoechstzahl kopierter Warnungen einer Kette (schuetzt auch vor zyklischen Ketten). */
    static final int MAX_WARNUNGEN = 50;

    /**
     * ORD-SEC-01a.1, B01: Liefert eine bereinigte Kopie einer Warnungskette. Jede Warnung wird
     * als neues {@code java.sql.SQLWarning} (exakte Klasse) nur mit Meldung, SQLState und
     * Fehlercode nachgebildet; Treiber-Unterklassen, Ursachen ({@code getCause}), unterdrueckte
     * Ausnahmen und die urspruenglichen Kettenobjekte werden nicht herausgegeben.
     */
    static SQLWarning bereinigeWarnungen(SQLWarning original) {
        SQLWarning kopfKopie = null;
        SQLWarning letzteKopie = null;
        java.util.Set<SQLWarning> gesehen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        int anzahl = 0;
        for (SQLWarning w = original; w != null && anzahl < MAX_WARNUNGEN && gesehen.add(w);
             w = w.getNextWarning()) {
            SQLWarning kopie = new SQLWarning(w.getMessage(), w.getSQLState(), w.getErrorCode());
            if (kopfKopie == null) {
                kopfKopie = kopie;
            } else {
                letzteKopie.setNextWarning(kopie);
            }
            letzteKopie = kopie;
            anzahl++;
        }
        return kopfKopie;
    }

    private static Object rufe(Object ziel, Method methode, Object[] args) throws Throwable {
        try {
            return methode.invoke(ziel, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static String kurz(String sql) {
        String s = sql == null ? "" : sql.replaceAll("\\s+", " ").trim();
        return s.length() > 60 ? s.substring(0, 60) + "..." : s;
    }

    /** Gemeinsame Behandlung von equals/hashCode/toString/unwrap/isWrapperFor; null = nicht zustaendig. */
    private static Object[] objektMethode(Object proxy, Method methode, Object[] args, String bezeichnung,
                                          Consumer<String> ablehnung) throws SQLException {
        switch (signatur(methode)) {
            case "equals(Object)":
                return new Object[]{proxy == args[0]};
            case "hashCode()":
                return new Object[]{System.identityHashCode(proxy)};
            case "toString()":
                return new Object[]{"Schreibgeschuetzt[" + bezeichnung + "]"};
            case "unwrap(Class)": {
                Class<?> ziel = (Class<?>) args[0];
                if (ziel != null && ziel.isInstance(proxy)) {
                    return new Object[]{proxy};
                }
                throw sperre(ablehnung, "Zugriff auf das ungeschuetzte Objekt (" + bezeichnung + ".unwrap)");
            }
            case "isWrapperFor(Class)": {
                Class<?> ziel = (Class<?>) args[0];
                return new Object[]{ziel != null && ziel.isInstance(proxy)};
            }
            default:
                return null;
        }
    }

    /** Delegiert eine freigegebene Signatur; nur zulaessige Werttypen kommen zurueck. */
    private static Object delegiere(Object echt, Method methode, Object[] args,
                                    String bezeichnung, Consumer<String> ablehnung) throws Throwable {
        Object ergebnis = rufe(echt, methode, args);
        if (ergebnis instanceof SQLWarning warnung && signatur(methode).equals("getWarnings()")) {
            return bereinigeWarnungen(warnung);
        }
        if (!istZulaessigerWert(ergebnis)) {
            if (ergebnis instanceof AutoCloseable c) {
                try {
                    c.close();
                } catch (Exception ignoriert) {
                    // Objekt wird verworfen; massgeblich ist die Verweigerung.
                }
            }
            throw sperre(ablehnung, "unzulaessiger Rueckgabetyp " + ergebnis.getClass().getName() + " aus "
                    + bezeichnung + "." + signatur(methode));
        }
        return ergebnis;
    }

    private static boolean nurLesendeNebenlaeufigkeit(Object[] args) {
        return args[2] instanceof Integer i && i == ResultSet.CONCUR_READ_ONLY;
    }

    private static final class VerbindungsHandler implements InvocationHandler {
        private final Connection echt;
        private final Consumer<String> ablehnung;
        private final SqlAbfrageKatalog katalog;
        private Connection proxy;

        VerbindungsHandler(Connection echt, Consumer<String> ablehnung, SqlAbfrageKatalog katalog) {
            this.echt = echt;
            this.ablehnung = ablehnung;
            this.katalog = katalog;
        }

        @Override
        public Object invoke(Object p, Method methode, Object[] args) throws Throwable {
            Object[] objekt = objektMethode(p, methode, args, "Connection", ablehnung);
            if (objekt != null) {
                return objekt[0];
            }
            String sig = signatur(methode);
            switch (sig) {
                case "prepareStatement(String)", "prepareStatement(String,int,int)" -> {
                    if (args.length == 3 && !nurLesendeNebenlaeufigkeit(args)) {
                        throw sperre(ablehnung, "aktualisierbares ResultSet angefordert");
                    }
                    String sql = (String) args[0];
                    // Schicht 1: lexikalische Lesepruefung (bisherige Klassifizierung)
                    String grund = SqlLeseKlassifizierer.ablehnungsgrund(sql);
                    if (grund != null) {
                        throw sperre(ablehnung, "nicht lesende Anweisung (" + grund + "): " + kurz(sql));
                    }
                    // Schicht 2: zentraler Abfragekatalog (zeichengenau registrierte Leseabfrage der Anwendung)
                    RegistrierteAbfrage abfrage = katalog.erkenne(sql);
                    if (abfrage == null) {
                        throw sperre(ablehnung, "nicht registrierte Abfrage: " + kurz(sql));
                    }
                    if (abfrage.bereich() != RegistrierteAbfrage.Bereich.ANWENDUNG
                            || abfrage.zugriffsart() != RegistrierteAbfrage.Zugriffsart.LESEN) {
                        throw sperre(ablehnung, "Abfrage " + abfrage.kennung() + " ist in der Anwendung nicht zulaessig");
                    }
                    PreparedStatement ps = (PreparedStatement) rufe(echt, methode, args);
                    try {
                        // ORD-SEC-01a.4: zentrales Abfragezeitlimit je Katalogeintrag
                        ps.setQueryTimeout(abfrage.zeitlimitSekunden());
                    } catch (SQLException | RuntimeException e) {
                        try {
                            ps.close();
                        } catch (SQLException | RuntimeException schliessfehler) {
                            e.addSuppressed(schliessfehler);
                        }
                        throw e;
                    }
                    return umhuelleAnweisung(ps, abfrage);
                }
                case "createStatement()", "createStatement(int,int)", "createStatement(int,int,int)" -> {
                    throw sperre(ablehnung, "einfaches Statement ohne registrierte Abfrage (Connection." + sig + ")");
                }
                case "setReadOnly(boolean)" -> {
                    if (Boolean.TRUE.equals(args[0])) {
                        return rufe(echt, methode, args);
                    }
                    throw sperre(ablehnung, "Aufhebung des Nur-Lese-Zustands");
                }
                case "isReadOnly()" -> {
                    // Die Huelle ist nur lesend; der Treiber meldet hier stets false (siehe Klassenkommentar).
                    return Boolean.TRUE;
                }
                default -> {
                    if (VERBINDUNG_FREIGEGEBEN.contains(sig)) {
                        return delegiere(echt, methode, args, "Connection", ablehnung);
                    }
                    throw sperreFuer(methode, ablehnung, "nicht freigegebene Methode Connection." + sig);
                }
            }
        }

        private PreparedStatement umhuelleAnweisung(PreparedStatement anweisung, RegistrierteAbfrage abfrage) {
            AnweisungsHandler h = new AnweisungsHandler(anweisung, ablehnung, abfrage, proxy);
            PreparedStatement st = (PreparedStatement) Proxy.newProxyInstance(
                    SchreibgeschuetzteVerbindung.class.getClassLoader(), new Class<?>[]{PreparedStatement.class}, h);
            h.proxy = st;
            return st;
        }
    }

    private static final class AnweisungsHandler implements InvocationHandler {
        private static final String BEZEICHNUNG = "PreparedStatement";
        private final PreparedStatement echt;
        private final Consumer<String> ablehnung;
        private final RegistrierteAbfrage abfrage;
        private final Connection verbindung;
        /** K01: Bindungszustand je Platzhalter im laufenden Ausfuehrungszyklus. */
        private final boolean[] gebunden;
        private Statement proxy;

        AnweisungsHandler(PreparedStatement echt, Consumer<String> ablehnung, RegistrierteAbfrage abfrage,
                          Connection verbindung) {
            this.echt = echt;
            this.ablehnung = ablehnung;
            this.abfrage = abfrage;
            this.verbindung = verbindung;
            this.gebunden = new boolean[abfrage.parameter().size()];
        }

        @Override
        public Object invoke(Object p, Method methode, Object[] args) throws Throwable {
            Object[] objekt = objektMethode(p, methode, args, BEZEICHNUNG, ablehnung);
            if (objekt != null) {
                return objekt[0];
            }
            String sig = signatur(methode);
            if (sig.equals("executeQuery()")) {
                try {
                    pruefeVollstaendigeBindung();
                    return umhuelleErgebnis((ResultSet) rufe(echt, methode, args), proxy, ablehnung);
                } finally {
                    Arrays.fill(gebunden, false); // neuer Zyklus: vollstaendige Neubindung erforderlich
                }
            }
            if (sig.equals("getConnection()")) {
                return verbindung;
            }
            if (ANWEISUNG_FREIGEGEBEN.contains(sig)) {
                return delegiere(echt, methode, args, BEZEICHNUNG, ablehnung);
            }
            if (sig.equals("clearParameters()") || methode.getName().startsWith("set")) {
                return binde(methode, sig, args);
            }
            throw sperre(ablehnung, "nicht freigegebene Methode " + BEZEICHNUNG + "." + sig);
        }

        /**
         * K01: Einziger Pfad fuer Bindungsversuche (alle set*-Methoden ausser den freigegebenen
         * Anweisungseinstellungen sowie clearParameters). Jeder Fehler, gleich welcher Ursache,
         * verwirft den gesamten Bindungszustand.
         */
        private Object binde(Method methode, String sig, Object[] args) throws Throwable {
            try {
                if (!PARAMETER_FREIGEGEBEN.contains(sig)) {
                    throw sperre(ablehnung, "nicht freigegebene Methode " + BEZEICHNUNG + "." + sig);
                }
                if (sig.equals("clearParameters()")) {
                    Object ergebnis = delegiere(echt, methode, args, BEZEICHNUNG, ablehnung);
                    Arrays.fill(gebunden, false);
                    return ergebnis;
                }
                int index = pruefeBindung(sig, args);
                Object ergebnis = delegiere(echt, methode, args, BEZEICHNUNG, ablehnung);
                gebunden[index - 1] = true;
                return ergebnis;
            } catch (Throwable fehler) {
                Arrays.fill(gebunden, false);
                throw fehler;
            }
        }

        /** K01: Vor executeQuery muss jede Position im laufenden Zyklus gueltig gebunden sein. */
        private void pruefeVollstaendigeBindung() throws SQLException {
            for (int i = 0; i < gebunden.length; i++) {
                if (!gebunden[i]) {
                    throw sperre(ablehnung, "Parameter " + (i + 1) + " von " + abfrage.kennung()
                            + " ist fuer diese Ausfuehrung nicht gebunden");
                }
            }
        }

        /**
         * ORD-SEC-01a.2: Bindung nur an existierende Platzhalter und nur in der registrierten Form.
         *
         * @return die gepruefte Position (1-basiert)
         */
        private int pruefeBindung(String sig, Object[] args) throws SQLException {
            int index = (Integer) args[0];
            List<RegistrierteAbfrage.ParameterTyp> typen = abfrage.parameter();
            if (index < 1 || index > typen.size()) {
                throw sperre(ablehnung, "Parameter " + index + " existiert nicht in " + abfrage.kennung()
                        + " (" + typen.size() + " Platzhalter)");
            }
            RegistrierteAbfrage.ParameterTyp typ = typen.get(index - 1);
            Object wert = args[1];
            boolean passt = switch (sig) {
                case "setInt(int,int)" -> typ == RegistrierteAbfrage.ParameterTyp.GANZZAHL
                        || typ == RegistrierteAbfrage.ParameterTyp.GANZZAHL_ODER_NULL;
                case "setString(int,String)" -> typ == RegistrierteAbfrage.ParameterTyp.TEXT;
                case "setObject(int,Object)" -> typ == RegistrierteAbfrage.ParameterTyp.GANZZAHL_ODER_NULL
                        && (wert == null || wert.getClass() == Integer.class);
                default -> false;
            };
            if (!passt) {
                throw sperre(ablehnung, "Bindung " + sig + (wert == null ? "" : " mit " + wert.getClass().getSimpleName())
                        + " passt nicht zu Parameter " + index + " (" + typ + ") von " + abfrage.kennung());
            }
            return index;
        }
    }

    static ResultSet umhuelleErgebnis(ResultSet echt, Statement anweisung, Consumer<String> ablehnung)
            throws SQLException {
        if (echt == null) {
            return null;
        }
        int nebenlaeufigkeit;
        try {
            nebenlaeufigkeit = echt.getConcurrency();
        } catch (SQLException | RuntimeException e) {
            nebenlaeufigkeit = -1;
        }
        if (nebenlaeufigkeit != ResultSet.CONCUR_READ_ONLY) {
            try {
                echt.close();
            } catch (SQLException ignoriert) {
                // verworfen; massgeblich ist die Verweigerung
            }
            throw sperre(ablehnung, "aktualisierbares oder unbestimmtes ResultSet (Nebenlaeufigkeit "
                    + nebenlaeufigkeit + ")");
        }
        InvocationHandler h = (p, methode, args) -> {
            Object[] objekt = objektMethode(p, methode, args, "ResultSet", ablehnung);
            if (objekt != null) {
                return objekt[0];
            }
            String sig = signatur(methode);
            if (sig.equals("getStatement()")) {
                return anweisung;
            }
            if (ERGEBNIS_FREIGEGEBEN.contains(sig)) {
                return delegiere(echt, methode, args, "ResultSet", ablehnung);
            }
            throw sperre(ablehnung, "nicht freigegebene Methode ResultSet." + sig);
        };
        return (ResultSet) Proxy.newProxyInstance(SchreibgeschuetzteVerbindung.class.getClassLoader(),
                new Class<?>[]{ResultSet.class}, h);
    }
}
