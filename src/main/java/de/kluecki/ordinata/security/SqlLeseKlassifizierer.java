package de.kluecki.ordinata.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Entscheidet restriktiv, ob eine SQL-Anweisung als rein lesende Abfrage an den
 * Treiber gehen darf (ORD-SEC-01a/01a.1, B04). Kein vollstaendiger T-SQL-Parser,
 * sondern ein enger Lexer mit Struktur- und Positivregeln fuer die tatsaechlich
 * benoetigten Abfrageformen. Im Zweifel gilt eine Anweisung als NICHT lesend.
 *
 * <p>Regeln:</p>
 * <ol>
 *   <li>Zeichenvorrat ausserhalb von Literalen/Bezeichnern: ASCII-Buchstaben,
 *       Ziffern, Leerraum (Leerzeichen, Tab, CR, LF) und
 *       {@code ( ) , . = < > ! + - * / % & | ^ ~ ? @ # _ $}. Alles andere fuehrt
 *       zur Ablehnung (u. a. JDBC-Escapes mit geschweiften Klammern, Doppelpunkt,
 *       Backslash, Nicht-ASCII, Steuerzeichen).</li>
 *   <li>Keine Kommentare.</li>
 *   <li>Literale und Klammer-/Anfuehrungszeichen-Bezeichner werden einschliesslich
 *       Maskierung durch verdoppeltes Schlusszeichen exakt abgegrenzt.</li>
 *   <li><b>Genau eine Abfrage (strukturell):</b> Klammern muessen ausgeglichen sein.
 *       Auf Klammerebene 0 darf genau ein SELECT stehen, das nicht durch
 *       UNION/EXCEPT/INTERSECT angeschlossen ist; WITH nur als erstes Wort
 *       (CTE) oder als Tabellenhinweis {@code WITH (}. Semikolon nur am Ende.</li>
 *   <li>Erstes Wort SELECT oder WITH; kein Wort aus {@link #VERBOTEN}; keine
 *       Woerter mit Praefix SP_ oder XP_; FETCH nur nach ROW/ROWS, NEXT nur nach FETCH.</li>
 *   <li><b>Funktionsaufrufe nur aus {@link #FUNKTIONEN}</b> (eingebaute Funktionen
 *       und Typangaben). Jeder Name vor einer oeffnenden Klammer, der weder dort
 *       noch in {@link #SCHLUESSELWOERTER_VOR_KLAMMER} steht, fuehrt zur
 *       Ablehnung; damit sind Aufrufe benutzerdefinierter Funktionen (auch
 *       mehrteilig oder in Klammerbezeichnern) ausgeschlossen.</li>
 *   <li>Ziffernfolgen enden vor Buchstaben ({@code 1DELETE} = {@code 1} + {@code DELETE}).</li>
 * </ol>
 *
 * <p>Grenze: Indirekte Abhaengigkeiten (Sichten, die ihrerseits Funktionen
 * aufrufen) sind lexikalisch nicht erkennbar.</p>
 */
public final class SqlLeseKlassifizierer {

    static final int MAX_LAENGE = 50_000;

    static final Set<String> VERBOTEN = Set.of(
            "INSERT", "UPDATE", "DELETE", "MERGE", "INTO", "OUTPUT", "WRITETEXT", "UPDATETEXT", "READTEXT", "BULK",
            "EXEC", "EXECUTE", "SP_EXECUTESQL", "XP_CMDSHELL",
            "CREATE", "ALTER", "DROP", "TRUNCATE", "GRANT", "REVOKE", "DENY", "BACKUP", "RESTORE", "DBCC",
            "SHUTDOWN", "KILL", "RECONFIGURE", "CHECKPOINT", "DUMP", "LOAD", "ENABLE", "DISABLE", "SETUSER",
            "REVERT", "USE", "SET", "DECLARE",
            "BEGIN", "COMMIT", "ROLLBACK", "SAVE", "TRAN", "TRANSACTION", "IF", "WHILE", "GOTO", "RETURN",
            "BREAK", "CONTINUE", "WAITFOR", "PRINT", "RAISERROR", "THROW",
            "OPEN", "CLOSE", "DEALLOCATE", "MOVE", "GET", "SEND", "RECEIVE",
            "OPENROWSET", "OPENQUERY", "OPENDATASOURCE", "OPENXML",
            "HOLDLOCK", "UPDLOCK", "XLOCK", "TABLOCK", "TABLOCKX", "PAGLOCK", "SERIALIZABLE", "REPEATABLEREAD");

    /** Zulaessige Funktionsaufrufe (eingebaut) und Typangaben mit Klammer; Grossschreibung. */
    static final Set<String> FUNKTIONEN = Set.of(
            // Aggregat- und Fensterfunktionen
            "COUNT", "SUM", "MIN", "MAX", "AVG", "STRING_AGG", "ROW_NUMBER", "RANK", "DENSE_RANK",
            // Skalare Funktionen
            "ISNULL", "COALESCE", "NULLIF", "IIF", "CAST", "CONVERT", "TRY_CAST", "TRY_CONVERT",
            "LEN", "LOWER", "UPPER", "LTRIM", "RTRIM", "TRIM", "SUBSTRING", "LEFT", "RIGHT", "CHARINDEX",
            "REPLACE", "CONCAT", "YEAR", "MONTH", "DAY", "DATEADD", "DATEDIFF", "GETDATE", "ABS", "ROUND",
            // Sicherheits- und Metadatenfunktionen des Security Core
            "DB_NAME", "DB_ID", "SUSER_SNAME", "SUSER_ID", "ORIGINAL_LOGIN", "DATABASE_PRINCIPAL_ID",
            "HAS_PERMS_BY_NAME", "IS_SRVROLEMEMBER", "QUOTENAME", "SCHEMA_NAME", "SYS.FN_BUILTIN_PERMISSIONS",
            // Typangaben
            "NVARCHAR", "VARCHAR", "NCHAR", "CHAR", "DECIMAL", "NUMERIC", "VARBINARY", "DATETIME2", "TIME", "FLOAT");

    /** Schluesselwoerter, auf die eine Klammer folgen darf, ohne Funktionsaufruf zu sein. */
    static final Set<String> SCHLUESSELWOERTER_VOR_KLAMMER = Set.of(
            "IN", "EXISTS", "AS", "VALUES", "OVER", "WITH", "TOP", "ON", "AND", "OR", "NOT", "WHERE", "SELECT",
            "FROM", "JOIN", "THEN", "ELSE", "WHEN", "BY", "LIKE", "ALL", "ANY", "SOME", "OPTION", "UNION",
            "EXCEPT", "INTERSECT", "DISTINCT", "HAVING", "BETWEEN", "CASE", "APPLY", "IS");

    private static final Set<String> MENGENOPERATOREN = Set.of("UNION", "ALL", "EXCEPT", "INTERSECT");

    private static final String ZEICHEN_ERLAUBT = "=<>!+-*/%&|^~?";

    private enum Art { WORT, BEZEICHNER, WERT, AUF, ZU, PUNKT, KOMMA }

    private record Token(Art art, String text) {
    }

    private SqlLeseKlassifizierer() {
    }

    public static boolean istLesend(String sql) {
        return ablehnungsgrund(sql) == null;
    }

    /** @return null, wenn die Anweisung zulaessig ist, sonst der Ablehnungsgrund (ohne SQL-Text). */
    public static String ablehnungsgrund(String sql) {
        List<Token> t = new ArrayList<>();
        String lexfehler = zerlege(sql, t);
        if (lexfehler != null) {
            return lexfehler;
        }
        if (t.isEmpty() || t.get(0).art() != Art.WORT) {
            return "leer oder ohne Schluesselwort";
        }
        String erstes = t.get(0).text();
        if (!erstes.equals("SELECT") && !erstes.equals("WITH")) {
            return "beginnt nicht mit SELECT/WITH";
        }
        int tiefe = 0;
        int selectAufEbene0 = 0;
        String vorherWort = "";
        for (int i = 0; i < t.size(); i++) {
            Token tok = t.get(i);
            Token vor = i > 0 ? t.get(i - 1) : null;
            Token nach = i + 1 < t.size() ? t.get(i + 1) : null;
            switch (tok.art()) {
                case AUF -> {
                    if (vor != null && (vor.art() == Art.WORT || vor.art() == Art.BEZEICHNER)) {
                        String grund = pruefeAufruf(t, i - 1);
                        if (grund != null) {
                            return grund;
                        }
                    }
                    tiefe++;
                }
                case ZU -> {
                    tiefe--;
                    if (tiefe < 0) {
                        return "Klammern nicht ausgeglichen";
                    }
                }
                case WORT -> {
                    String w = tok.text();
                    if (VERBOTEN.contains(w) || w.startsWith("SP_") || w.startsWith("XP_")) {
                        return "unzulaessiges Schluesselwort " + w;
                    }
                    if (w.equals("FETCH") && !(vorherWort.equals("ROWS") || vorherWort.equals("ROW"))) {
                        return "FETCH ausserhalb von OFFSET ... FETCH";
                    }
                    if (w.equals("NEXT") && !vorherWort.equals("FETCH")) {
                        return "NEXT ausserhalb von FETCH NEXT";
                    }
                    if (tiefe == 0 && w.equals("SELECT")
                            && !(vor != null && vor.art() == Art.WORT && MENGENOPERATOREN.contains(vor.text()))) {
                        selectAufEbene0++;
                        if (selectAufEbene0 > 1) {
                            return "mehr als eine Abfrage";
                        }
                    }
                    if (tiefe == 0 && w.equals("WITH") && i > 0 && (nach == null || nach.art() != Art.AUF)) {
                        return "WITH ausserhalb von CTE-Anfang oder Tabellenhinweis";
                    }
                    vorherWort = w;
                }
                default -> {
                    // Werte, Bezeichner, Punkt, Komma
                }
            }
        }
        if (tiefe != 0) {
            return "Klammern nicht ausgeglichen";
        }
        if (selectAufEbene0 != 1) {
            return "keine eindeutige Hauptabfrage";
        }
        return null;
    }

    /** Prueft den Namen vor einer oeffnenden Klammer (ggf. mehrteilig). */
    private static String pruefeAufruf(List<Token> t, int ende) {
        StringBuilder name = new StringBuilder();
        int i = ende;
        boolean mehrteilig = false;
        boolean bezeichner = false;
        while (i >= 0) {
            Token tok = t.get(i);
            if (tok.art() != Art.WORT && tok.art() != Art.BEZEICHNER) {
                break;
            }
            bezeichner |= tok.art() == Art.BEZEICHNER;
            name.insert(0, tok.text());
            if (i - 1 >= 0 && t.get(i - 1).art() == Art.PUNKT) {
                name.insert(0, '.');
                mehrteilig = true;
                i -= 2;
            } else {
                break;
            }
        }
        String n = name.toString();
        if (!mehrteilig && !bezeichner && SCHLUESSELWOERTER_VOR_KLAMMER.contains(n)) {
            return null;
        }
        if (!bezeichner && FUNKTIONEN.contains(n)) {
            return null;
        }
        return "nicht freigegebener Funktionsaufruf " + n;
    }

    /** Zerlegt den Text; liefert einen Fehlergrund oder null. */
    private static String zerlege(String sql, List<Token> tokens) {
        if (sql == null) {
            return "null";
        }
        if (sql.length() > MAX_LAENGE) {
            return "zu lang";
        }
        int n = sql.length();
        int i = 0;
        boolean semikolon = false;
        while (i < n) {
            char c = sql.charAt(i);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                i++;
                continue;
            }
            if (semikolon) {
                return "Text nach Semikolon";
            }
            if (c == ';') {
                semikolon = true;
                i++;
            } else if (c == '\'' || c == '[' || c == '"') {
                char schluss = c == '[' ? ']' : c;
                int e = ende(sql, i, schluss);
                if (e < 0) {
                    return "nicht geschlossenes Literal oder Bezeichner";
                }
                if (c == '\'') {
                    tokens.add(new Token(Art.WERT, ""));
                } else {
                    tokens.add(new Token(Art.BEZEICHNER,
                            sql.substring(i + 1, e - 1).replace("" + schluss + schluss, "" + schluss)
                                    .toUpperCase(Locale.ROOT)));
                }
                i = e;
            } else if ((c == '-' && i + 1 < n && sql.charAt(i + 1) == '-')
                    || (c == '/' && i + 1 < n && sql.charAt(i + 1) == '*')
                    || (c == '*' && i + 1 < n && sql.charAt(i + 1) == '/')) {
                return "Kommentar";
            } else if (istWortanfang(c)) {
                int start = i;
                while (i < n && istWortzeichen(sql.charAt(i))) {
                    i++;
                }
                tokens.add(new Token(Art.WORT, sql.substring(start, i).toUpperCase(Locale.ROOT)));
            } else if (c >= '0' && c <= '9') {
                while (i < n && ((sql.charAt(i) >= '0' && sql.charAt(i) <= '9') || sql.charAt(i) == '.')) {
                    i++;
                }
                tokens.add(new Token(Art.WERT, ""));
            } else if (c == '(') {
                tokens.add(new Token(Art.AUF, "("));
                i++;
            } else if (c == ')') {
                tokens.add(new Token(Art.ZU, ")"));
                i++;
            } else if (c == '.') {
                tokens.add(new Token(Art.PUNKT, "."));
                i++;
            } else if (c == ',') {
                tokens.add(new Token(Art.KOMMA, ","));
                i++;
            } else if (ZEICHEN_ERLAUBT.indexOf(c) >= 0) {
                tokens.add(new Token(Art.WERT, ""));
                i++;
            } else {
                return "unzulaessiges Zeichen U+" + String.format("%04X", (int) c);
            }
        }
        return null;
    }

    /** Position nach dem schliessenden Zeichen; verdoppeltes Schlusszeichen ist Maskierung. -1 = offen. */
    private static int ende(String sql, int start, char schluss) {
        int i = start + 1;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            if (c == '\0') {
                return -1;
            }
            if (c == schluss) {
                if (i + 1 < n && sql.charAt(i + 1) == schluss) {
                    i += 2;
                    continue;
                }
                return i + 1;
            }
            i++;
        }
        return -1;
    }

    private static boolean istWortanfang(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || c == '_' || c == '@' || c == '#';
    }

    private static boolean istWortzeichen(char c) {
        return istWortanfang(c) || (c >= '0' && c <= '9') || c == '$';
    }
}
