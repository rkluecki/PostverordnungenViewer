package de.kluecki.ordinata.security;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimale JDBC-Attrappe ohne Datenbank. Liefert fuer bekannte SQL-Texte
 * einzeilige Ergebnisse und protokolliert alle Aufrufe an die "echte" Verbindung.
 */
final class FakeJdbc {

    final List<String> aufrufe = new ArrayList<>();
    /** ORD-SEC-01a.4: zuletzt gesetztes Abfragezeitlimit je SQL-Text. */
    final Map<String, Integer> zeitlimits = new java.util.HashMap<>();
    /** Alle beim Treiber angekommenen Aufrufe als "Schnittstelle.signatur". */
    final List<String> signaturen = new ArrayList<>();
    /** Vollstaendige SQL-Texte, die prepareStatement am Treiber erreicht haben. */
    final List<String> sqlTexte = new ArrayList<>();
    /** ORD-SEC-01a.2: Am Treiber angekommene Parameterbindungen als "setX(index)=wert". */
    final List<String> bindungen = new ArrayList<>();
    /** ORD-SEC-01a.2 K01: optionale Treiberfehler beim Binden bzw. bei executeQuery. */
    Exception bindungsFehler;
    /** Wirken nur auf Anwendungsabfragen, nicht auf die Identitaets- und Rechtepruefung der Fabrik. */
    SQLException ausfuehrungsFehler;
    /** ORD-SEC-01a.3: optionaler Treiberfehler bei prepareStatement (nur Anwendungsabfragen). */
    SQLException vorbereitungsFehler;

    static boolean istPruefabfrage(String sql) {
        return DatenbankIdentitaet.ABFRAGE.equals(sql) || EffektiveRechte.ABFRAGE.equals(sql);
    }
    /** Optional: Werte, die getObject unabhaengig von der Spalte liefert (Test unerwarteter Typen). */
    Object getObjectErsatz;
    boolean getObjectErsetzen;
    /** Optional: Fehler beim Schliessen der Verbindung. */
    SQLException schliessFehler;
    /** Optional: Warnungskette, die getWarnings() an Verbindung, Anweisung und Ergebnis liefert. */
    java.sql.SQLWarning warnung;
    final Map<String, Map<String, Object>> antworten = new HashMap<>();
    /** ORD-DATA-01b.1: optionale mehrzeilige Antworten je SQL-Text (haben Vorrang vor {@link #antworten}). */
    final Map<String, List<Map<String, Object>>> mehrzeilig = new HashMap<>();
    boolean geschlossen;
    Boolean nurLesen;
    /** Nebenlaeufigkeit der gelieferten ResultSets (Standard: nur lesend). */
    int ergebnisNebenlaeufigkeit = ResultSet.CONCUR_READ_ONLY;

    FakeJdbc antwort(String sql, Map<String, Object> zeile) {
        antworten.put(sql, zeile);
        return this;
    }

    /** Standardantworten eines korrekten Ziels mit reiner Leseanmeldung. */
    static FakeJdbc gueltigesZiel(String server, String db, String login, String guid, LocalDateTime erstellt) {
        FakeJdbc f = new FakeJdbc();
        Map<String, Object> id = new HashMap<>();
        id.put("Servername", server);
        id.put("Datenbank", db);
        id.put("Anmeldung", login);
        id.put("UrsprungsAnmeldung", login);
        id.put("DatenbankId", 13);
        id.put("DatenbankGuid", guid);
        id.put("ErstelltAm", Timestamp.valueOf(erstellt));
        f.antwort(DatenbankIdentitaet.ABFRAGE, id);
        f.antwort(LeseAbfrage.STABILE_SEITENIDENTITAET_SCHEMA.sql(), Map.of("SchemaVorhanden", 1));
        f.antwort(LeseAbfrage.ABSCHNITT_SCHEMA.sql(), Map.of("SchemaVorhanden", 1));
        f.antwort(EffektiveRechte.ABFRAGE, rechte(0, 1, 30, 80, 0, 0, null));
        return f;
    }

    /** Antwortzeile der Rechteabfrage; null-Werte bleiben erhalten (unbestimmt). */
    static Map<String, Object> rechte(Integer sysadmin, Integer darfLesen, Integer server, Integer datenbank,
                                      Integer verstoesse, Integer unbestimmt, String befunde) {
        Map<String, Object> r = new HashMap<>();
        r.put("IstSysadmin", sysadmin);
        r.put("DarfLesen", darfLesen);
        r.put("GeprueftServer", server);
        r.put("GeprueftDatenbank", datenbank);
        r.put("GeprueftObjekte", 25);
        r.put("Verstoesse", verstoesse);
        r.put("Unbestimmt", unbestimmt);
        r.put("Befunde", befunde);
        return r;
    }

    Connection verbindung() {
        return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, m, args) -> {
                    signaturen.add("Connection." + SchreibgeschuetzteVerbindung.signatur(m));
                    if (m.getName().equals("prepareStatement")) {
                        sqlTexte.add((String) args[0]);
                    }
                    aufrufe.add(m.getName() + (args != null && args.length > 0 && args[0] instanceof String s
                            ? ":" + s.strip().split("\\s+")[0] : ""));
                    switch (m.getName()) {
                        case "prepareStatement":
                            if (vorbereitungsFehler != null && !istPruefabfrage((String) args[0])) {
                                throw vorbereitungsFehler;
                            }
                            return anweisung((String) args[0]);
                        case "createStatement":
                            return anweisung(null);
                        case "close":
                            geschlossen = true;
                            if (schliessFehler != null) {
                                throw schliessFehler;
                            }
                            return null;
                        case "isClosed":
                            return geschlossen;
                        case "setReadOnly":
                            nurLesen = (Boolean) args[0];
                            return null;
                        case "toString":
                            return "FakeConnection";
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == args[0];
                        case "getWarnings":
                            return warnung;
                        default:
                            return null;
                    }
                });
    }

    private Object anweisung(String sql) {
        Class<?> typ = sql == null ? Statement.class : PreparedStatement.class;
        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{typ},
                (proxy, m, args) -> {
                    aufrufe.add("anweisung." + m.getName());
                    if (m.getName().equals("setQueryTimeout")) {
                        zeitlimits.put(sql, (Integer) args[0]);
                    }
                    signaturen.add((sql == null ? "Statement." : "PreparedStatement.") + SchreibgeschuetzteVerbindung.signatur(m));
                    if (bindungsFehler != null && m.getName().equals("clearParameters")) {
                        throw bindungsFehler;
                    }
                    if (m.getName().startsWith("set") && args != null && args.length == 2
                            && args[0] instanceof Integer) {
                        if (bindungsFehler != null) {
                            throw bindungsFehler;
                        }
                        bindungen.add(m.getName() + "(" + args[0] + ")=" + args[1]);
                    }
                    switch (m.getName()) {
                        case "executeQuery":
                            if (ausfuehrungsFehler != null && !istPruefabfrage(sql)) {
                                throw ausfuehrungsFehler;
                            }
                            if (mehrzeilig.containsKey(sql)) {
                                return ergebnisListe(mehrzeilig.get(sql));
                            }
                            return ergebnis(antworten.get(sql));
                        case "executeUpdate":
                        case "executeBatch":
                        case "execute":
                            throw new AssertionError("Schreibmethode erreichte die echte Anweisung: " + m.getName());
                        case "close":
                            return null;
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == args[0];
                        case "getWarnings":
                            return warnung;
                        default:
                            return null;
                    }
                });
    }

    /** Mehrzeiliges Ergebnis: Zeilen nacheinander, je Zeile wie {@link #ergebnis(Map)}. */
    private ResultSet ergebnisListe(List<Map<String, Object>> zeilen) {
        int[] pos = {-1};
        Object[] letzter = {null};
        return (ResultSet) Proxy.newProxyInstance(FakeJdbc.class.getClassLoader(), new Class<?>[]{ResultSet.class},
                (proxy, m, args) -> {
                    switch (m.getName()) {
                        case "next":
                            return ++pos[0] < zeilen.size();
                        case "getString":
                            letzter[0] = zeilen.get(pos[0]).get((String) args[0]);
                            return letzter[0] == null ? null : letzter[0].toString();
                        case "getInt":
                            letzter[0] = zeilen.get(pos[0]).get((String) args[0]);
                            return letzter[0] == null ? 0 : ((Number) letzter[0]).intValue();
                        case "getObject":
                        case "getTimestamp":
                            letzter[0] = zeilen.get(pos[0]).get((String) args[0]);
                            return letzter[0];
                        case "getConcurrency":
                            return ergebnisNebenlaeufigkeit;
                        case "wasNull":
                            return letzter[0] == null;
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == args[0];
                        default:
                            return null;
                    }
                });
    }

    private ResultSet ergebnis(Map<String, Object> zeile) {
        boolean[] gelesen = {false};
        Object[] letzter = {null};
        return (ResultSet) Proxy.newProxyInstance(FakeJdbc.class.getClassLoader(), new Class<?>[]{ResultSet.class},
                (proxy, m, args) -> {
                    aufrufe.add("ergebnis." + m.getName());
                    signaturen.add("ResultSet." + SchreibgeschuetzteVerbindung.signatur(m));
                    switch (m.getName()) {
                        case "next":
                            if (zeile == null || gelesen[0]) {
                                return false;
                            }
                            gelesen[0] = true;
                            return true;
                        case "getString":
                            letzter[0] = zeile.get((String) args[0]);
                            return letzter[0] == null ? null : letzter[0].toString();
                        case "getInt":
                            letzter[0] = zeile.get((String) args[0]);
                            return letzter[0] == null ? 0 : ((Number) letzter[0]).intValue();
                        case "getTimestamp":
                            letzter[0] = zeile.get((String) args[0]);
                            return letzter[0];
                        case "getObject":
                            letzter[0] = getObjectErsetzen ? getObjectErsatz : zeile.get((String) args[0]);
                            return letzter[0];
                        case "getConcurrency":
                            return ergebnisNebenlaeufigkeit;
                        case "wasNull":
                            return letzter[0] == null;
                        case "close":
                            return null;
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == args[0];
                        case "getWarnings":
                            return warnung;
                        default:
                            return null;
                    }
                });
    }
}
