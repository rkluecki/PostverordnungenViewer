package de.kluecki.ordinata.security;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Attrappe einer Schreibverbindung (ORD-SEC-02b). Beantwortet Identitaets- und Schreibrechteabfrage,
 * liefert fuer andere Abfragen konfigurierbare Zeilen und protokolliert executeUpdate/commit/rollback.
 */
final class SchreibFake {

    final List<String> ereignisse = new ArrayList<>();
    final List<String> sqlTexte = new ArrayList<>();
    /** Antwortzeilen je SQL-Praefix (erste passende Regel gewinnt). */
    final Map<String, List<Map<String, Object>>> zeilen = new LinkedHashMap<>();
    /** Ergebnis von executeUpdate je SQL (Standard 1). */
    Function<String, Integer> aenderungen = sql -> 1;
    /** Rueckgabewert von {@link #aenderungen}, der einen SQL-Fehler (z. B. Constraint) ausloest. */
    static final int SQL_FEHLER = Integer.MIN_VALUE;
    /** Optionale dynamische Antwort (hat Vorrang, wenn nicht null). */
    Function<String, List<Map<String, Object>>> antwortFunktion;
    SQLException updateFehler;
    SQLException commitFehler;
    SQLException rollbackFehler;
    SQLException closeFehler;
    Runnable beimCommit;
    boolean geschlossen;
    Boolean autoCommit;

    static SchreibFake gueltig(String login, int darfSchreiben, int verstoesse) {
        SchreibFake f = new SchreibFake();
        Map<String, Object> id = new HashMap<>();
        id.put("Servername", TestKonfiguration.SERVER);
        id.put("Datenbank", TestKonfiguration.DB);
        id.put("Anmeldung", login);
        id.put("UrsprungsAnmeldung", login);
        id.put("DatenbankId", 13);
        id.put("DatenbankGuid", TestKonfiguration.GUID);
        id.put("ErstelltAm", Timestamp.valueOf(TestKonfiguration.ERSTELLT));
        f.zeilen.put(DatenbankIdentitaet.ABFRAGE, List.of(id));
        Map<String, Object> r = FakeJdbc.rechte(0, 1, 30, 80, verstoesse, 0, verstoesse == 0 ? null : "VERSTOSS OBJECT dbo.X ALTER");
        r.put("DarfSchreiben", darfSchreiben);
        f.zeilen.put(EffektiveRechte.ABFRAGE_SCHREIBEN, List.of(r));
        return f;
    }

    Connection verbindung() {
        return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, m, args) -> switch (m.getName()) {
                    case "prepareStatement" -> {
                        sqlTexte.add((String) args[0]);
                        yield anweisung((String) args[0]);
                    }
                    case "setAutoCommit" -> {
                        autoCommit = (Boolean) args[0];
                        yield null;
                    }
                    case "commit" -> {
                        ereignisse.add("commit");
                        if (beimCommit != null) {
                            beimCommit.run();
                        }
                        if (commitFehler != null) {
                            throw commitFehler;
                        }
                        yield null;
                    }
                    case "rollback" -> {
                        ereignisse.add("rollback");
                        if (rollbackFehler != null) {
                            throw rollbackFehler;
                        }
                        yield null;
                    }
                    case "close" -> {
                        geschlossen = true;
                        ereignisse.add("close");
                        if (closeFehler != null) {
                            throw closeFehler;
                        }
                        yield null;
                    }
                    case "isClosed" -> geschlossen;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "SchreibFake";
                    default -> null;
                });
    }

    private List<Map<String, Object>> antwort(String sql) {
        if (antwortFunktion != null) {
            List<Map<String, Object>> a = antwortFunktion.apply(sql);
            if (a != null) {
                return a;
            }
        }
        for (Map.Entry<String, List<Map<String, Object>>> e : zeilen.entrySet()) {
            if (sql.equals(e.getKey()) || sql.startsWith(e.getKey())) {
                return e.getValue();
            }
        }
        return List.of();
    }

    /** ORD-SEC-02b.2c: ausgefuehrte Aenderungen als "erste SQL-Zeile [Parameter]". */
    final List<String> ausfuehrungen = new ArrayList<>();

    private Object anweisung(String sql) {
        java.util.TreeMap<Integer, Object> param = new java.util.TreeMap<>();
        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PreparedStatement.class},
                (proxy, m, args) -> switch (m.getName()) {
                    case "executeQuery" -> ergebnis(antwort(sql));
                    case "setInt", "setString", "setObject" -> {
                        param.put((Integer) args[0], args[1]);
                        yield null;
                    }
                    case "executeUpdate" -> {
                        ereignisse.add("update");
                        ausfuehrungen.add(sql.strip().lines().findFirst().orElse("") + " " + param.values());
                        if (updateFehler != null) {
                            throw updateFehler;
                        }
                        int n = aenderungen.apply(sql);
                        if (n == SQL_FEHLER) {
                            throw new SQLException("Verletzung eines eindeutigen Index (Attrappe)");
                        }
                        yield n;
                    }
                    case "executeBatch" -> {
                        ereignisse.add("batch");
                        yield new int[0];
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }

    private static ResultSet ergebnis(List<Map<String, Object>> daten) {
        int[] pos = {-1};
        List<String> spalten = daten.isEmpty() ? List.of() : new ArrayList<>(daten.get(0).keySet());
        ResultSetMetaData md = (ResultSetMetaData) Proxy.newProxyInstance(SchreibFake.class.getClassLoader(),
                new Class<?>[]{ResultSetMetaData.class}, (p, m, a) -> switch (m.getName()) {
                    case "getColumnCount" -> spalten.size();
                    case "getColumnLabel", "getColumnName" -> spalten.get((Integer) a[0] - 1);
                    default -> null;
                });
        return (ResultSet) Proxy.newProxyInstance(SchreibFake.class.getClassLoader(), new Class<?>[]{ResultSet.class},
                (p, m, a) -> {
                    switch (m.getName()) {
                        case "next":
                            return ++pos[0] < daten.size();
                        case "getMetaData":
                            return md;
                        case "close":
                            return null;
                        case "hashCode":
                            return System.identityHashCode(p);
                        case "equals":
                            return p == a[0];
                        default:
                            break;
                    }
                    if (m.getName().startsWith("get") && a != null && a.length == 1) {
                        Map<String, Object> zeile = daten.get(pos[0]);
                        Object wert = a[0] instanceof Integer i ? zeile.get(spalten.get(i - 1)) : zeile.get((String) a[0]);
                        return switch (m.getName()) {
                            case "getString" -> wert == null ? null : String.valueOf(wert);
                            case "getInt" -> wert == null ? 0 : ((Number) wert).intValue();
                            case "getTimestamp" -> wert instanceof LocalDateTime l ? Timestamp.valueOf(l) : wert;
                            default -> wert;
                        };
                    }
                    return null;
                });
    }
}
