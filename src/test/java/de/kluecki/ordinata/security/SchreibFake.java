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
    /** ORD-NAV-04.2: optionaler Haken beim Zuruecksetzen (z. B. Freigabe einer nachgebildeten Sperre). */
    Runnable beimRollback;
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
                        if (beimRollback != null) {
                            beimRollback.run();
                        }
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
        if (sql.startsWith("SELECT COUNT(*) FROM dbo.Heft ")
                || sql.startsWith("SELECT COUNT(*) FROM dbo.HeftEintrag ")
                || sql.startsWith("SELECT COUNT(*) FROM dbo.Inhaltseinheit ")
                || sql.startsWith("SELECT COUNT(*) FROM dbo.SeitenOCR ")
                || sql.startsWith("SELECT COUNT(*) FROM dbo.OcrPruefentscheidung ")) {
            return List.of(Map.of("Anzahl", 0));
        }
        return List.of();
    }

    /** ORD-SEC-02b.2c: ausgefuehrte Aenderungen als "erste SQL-Zeile [Parameter]". */
    final List<String> ausfuehrungen = new ArrayList<>();

    /**
     * ORD-DATA-01d.4c (P1): Bei jeder Ausfuehrung muessen genau die Parameter 1..n gebunden sein, wobei n die Zahl
     * der tatsaechlichen Platzhalter ist (ausserhalb von Zeichenketten, [Bezeichnern] und Kommentaren). Ein
     * fehlender, zusaetzlicher oder verschobener Index loest wie beim echten Treiber einen SQL-Fehler aus.
     */
    boolean bindungStreng = true;

    static int platzhalter(String sql) {
        int n = 0;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (c == '\'' || c == '[') {
                char ende = c == '[' ? ']' : '\'';
                for (i++; i < sql.length(); i++) {
                    if (sql.charAt(i) == ende) {
                        if (i + 1 < sql.length() && sql.charAt(i + 1) == ende) {
                            i++;
                        } else {
                            break;
                        }
                    }
                }
            } else if (c == '-' && i + 1 < sql.length() && sql.charAt(i + 1) == '-') {
                while (i < sql.length() && sql.charAt(i) != (char) 10) {
                    i++;
                }
            } else if (c == '/' && i + 1 < sql.length() && sql.charAt(i + 1) == '*') {
                int e = sql.indexOf("*/", i + 2);
                i = e < 0 ? sql.length() : e + 1;
            } else if (c == '?') {
                n++;
            }
        }
        return n;
    }

    static void pruefeBindung(String sql, java.util.Set<Integer> gebunden) throws SQLException {
        int n = platzhalter(sql);
        java.util.Set<Integer> soll = new java.util.TreeSet<>();
        for (int i = 1; i <= n; i++) {
            soll.add(i);
        }
        if (!soll.equals(new java.util.TreeSet<>(gebunden))) {
            throw new SQLException("Parameterbindung passt nicht zu " + n + " Platzhaltern: gebunden "
                    + new java.util.TreeSet<>(gebunden) + " (Attrappe)");
        }
    }

    private Object anweisung(String sql) {
        java.util.TreeMap<Integer, Object> param = new java.util.TreeMap<>();
        java.util.Set<Integer> gebunden = new java.util.HashSet<>();
        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PreparedStatement.class},
                (proxy, m, args) -> {
                    if (m.getName().startsWith("set") && args != null && args.length >= 2 && args[0] instanceof Integer idx) {
                        gebunden.add(idx);
                    }
                    if (m.getName().equals("clearParameters")) {
                        gebunden.clear();
                        param.clear();
                    }
                    return switch (m.getName()) {
                    case "executeQuery" -> {
                        if (bindungStreng) {
                            pruefeBindung(sql, gebunden);
                        }
                        yield ergebnis(antwort(sql));
                    }
                    case "setInt", "setString", "setNString", "setObject", "setBoolean", "setLong", "setNull" -> {
                        param.put((Integer) args[0], m.getName().equals("setNull") ? null : args[1]);
                        yield null;
                    }
                    case "executeUpdate" -> {
                        if (bindungStreng) {
                            pruefeBindung(sql, gebunden);
                        }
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
                    };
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
                            case "getLong" -> wert == null ? 0L : ((Number) wert).longValue();
                            case "getTimestamp" -> wert instanceof LocalDateTime l ? Timestamp.valueOf(l) : wert;
                            default -> wert;
                        };
                    }
                    return null;
                });
    }
}
