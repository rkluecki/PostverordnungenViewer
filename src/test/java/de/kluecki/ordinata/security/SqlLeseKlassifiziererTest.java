package de.kluecki.ordinata.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlLeseKlassifiziererTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT 1",
            "  select HeftID from dbo.Heft where BandID = ?  ",
            "WITH Baum AS (SELECT 1 AS x) SELECT x FROM Baum",
            "SELECT 'INSERT INTO x' AS Text",
            "SELECT [Update], [Delete] FROM t",
            "SELECT create_date, db_denydatawriter FROM sys.databases;",
            "SELECT * FROM t ORDER BY a OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
            "SELECT [a]]b], \"c\"\"d\" FROM t WHERE x = N'O''Brien; DELETE'",
            "SELECT CASE WHEN a > 1 THEN 'x' ELSE 'y' END AS z FROM dbo.t WITH (NOLOCK)",
            "SELECT 1.5e3, 0x1F, @@SERVERNAME, SUSER_SNAME()"
    })
    void lesendeAnweisungenWerdenZugelassen(String sql) {
        assertTrue(SqlLeseKlassifizierer.istLesend(sql), sql);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "INSERT INTO t VALUES (1)",
            "UPDATE t SET a = 1",
            "DELETE FROM t",
            "MERGE dbo.t AS ziel USING x ON 1=1 WHEN MATCHED THEN UPDATE SET a=1;",
            "IF EXISTS (SELECT 1 FROM t) BEGIN UPDATE t SET a = 1 END",
            "SELECT 1; DELETE FROM t",
            "SELECT * INTO neu FROM t",
            "EXEC sp_who",
            "BACKUP DATABASE x TO DISK = 'c:/x.bak'",
            "WITH x AS (SELECT 1 AS a) DELETE FROM t",
            "SELECT 'offen",
            "SELECT [offen",
            "SELECT 1 /* offen",
            "",
            "   ",
            "TRUNCATE TABLE t",
            "SELECT 1 FROM OPENROWSET('x','y','z')",
            "DECLARE @a int; SELECT @a",
            "SET NOCOUNT ON"
    })
    void schreibendeOderUnklareAnweisungenWerdenAbgewiesen(String sql) {
        assertFalse(SqlLeseKlassifizierer.istLesend(sql), sql);
    }

    /** ORD-SEC-01a, B04: Umgehungen der frueheren Schluesselwortpruefung und weitere Nebenwirkungen. */
    @ParameterizedTest
    @ValueSource(strings = {
            // Mehrfachanweisungen ohne Semikolon (T-SQL verlangt keines)
            "SELECT 1 WAITFOR DELAY '00:00:10'",
            "SELECT 1 PRINT 'x'",
            "SELECT 1 RAISERROR('x', 16, 1)",
            "SELECT 1 THROW 50000, 'x', 1",
            "SELECT 1 CHECKPOINT",
            "SELECT 1 COMMIT",
            "SELECT 1 REVERT",
            "SELECT 1 OPEN c",
            "SELECT 1DELETE FROM t",
            // Kommentare (verschachtelt, abweichende Zeilenenden) - jetzt generell unzulaessig
            "SELECT 1 /* /* */ ' */ DELETE FROM t --'",
            "SELECT 1 -- x\rDELETE FROM t",
            "SELECT a /* DELETE FROM t */ FROM t",
            "SELECT a FROM t -- Kommentar",
            "SELECT 1 */",
            // Maskierte Bezeichner: frueher endete [a]] zu frueh und verbarg den Rest in einem Literal
            "SELECT 1 AS [a]]'] DELETE FROM t --']",
            "SELECT 1 AS \"a\"\"'\" DELETE FROM t",
            // JDBC-/ODBC-Escapes werden vom Treiber in EXEC uebersetzt
            "SELECT 1 {call sp_x}",
            "{call dbo.prozedur(?)}",
            "SELECT {fn user()}",
            // Sprungmarken, Bereichsoperator
            "SELECT 1 marke: SELECT 2",
            // Nebenwirkungen innerhalb von SELECT
            "SELECT NEXT VALUE FOR dbo.Sequenz",
            "SELECT * FROM t WITH (UPDLOCK)",
            "SELECT * FROM t WITH (TABLOCKX, HOLDLOCK)",
            "SELECT * FROM t WITH (XLOCK)",
            "SELECT * FROM OPENQUERY(srv, 'SELECT 1')",
            "SELECT * FROM t FETCH NEXT 1 ROWS ONLY",
            "SELECT dbo.sp_irgendwas()",
            "SELECT * FROM master.dbo.xp_dirtree",
            // Zeichenvorrat
            "SELECT 1 DELETE FROM t",
            "SELECT 1 DELETE FROM t",
            "SELECT 1\u0000",
            "SELECT 'a\u0000'",
            "SELECT 1 \\ 2",
            "SELECT Ärger FROM t",
            // Mehrere Semikolons / Text nach Semikolon
            "SELECT 1; SELECT 2",
            "SELECT 1;;",
            "WITH x AS (SELECT 1 AS a) SELECT * INTO neu FROM x",
            "SELECT 1 UNION SELECT 2 BEGIN TRAN"
    })
    void umgehungenUndNebenwirkungenWerdenAbgewiesen(String sql) {
        assertFalse(SqlLeseKlassifizierer.istLesend(sql), sql.replace("\u0000", "\\0"));
    }

    /** ORD-SEC-01a.1, B04: genau eine Abfrage (strukturell) und keine benutzerdefinierten Funktionen. */
    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT 1 SELECT 2",
            "SELECT a FROM t SELECT b FROM u",
            "SELECT * FROM t WHERE a = 1 SELECT name FROM sys.sql_logins",
            "WITH x AS (SELECT 1 AS a) SELECT * FROM x SELECT 2",
            "SELECT 1 WITH x AS (SELECT 1 AS a) SELECT a FROM x",
            "WITH x (a) AS (SELECT 1) SELECT a FROM x",
            "SELECT (1",
            "SELECT 1)",
            "SELECT (SELECT 1",
            "SELECT dbo.fnProtokolliere(1)",
            "SELECT * FROM dbo.tvfIrgendwas(1)",
            "SELECT [dbo].[fn](1)",
            "SELECT [COUNT](1)",
            "SELECT fnUnbekannt(1)",
            "SELECT a FROM t WHERE dbo.fnPruefe(a) = 1",
            "SELECT master.sys.fn_builtin_permissions(N'SERVER')",
            "SELECT * FROM t (NOLOCK)"
    })
    void mehrereAbfragenUndUnbekannteFunktionenWerdenAbgewiesen(String sql) {
        assertFalse(SqlLeseKlassifizierer.istLesend(sql), sql);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT 1 UNION ALL SELECT 2",
            "SELECT a FROM t UNION SELECT a FROM u",
            "SELECT a FROM t EXCEPT SELECT a FROM u",
            "SELECT a FROM t INTERSECT SELECT a FROM u",
            "SELECT COUNT(*) FROM (SELECT 1 AS x) AS s",
            "WITH a AS (SELECT 1 AS x), b AS (SELECT 2 AS y) SELECT * FROM a CROSS JOIN b",
            "SELECT a FROM t WHERE EXISTS (SELECT 1 FROM u WHERE u.a = t.a) AND b IN (1, 2)",
            "SELECT CAST(a AS nvarchar(20)), COALESCE(b, c, 0) FROM t",
            "SELECT * FROM sys.fn_builtin_permissions(N'SERVER') AS p"
    })
    void zulaessigeAbfrageformenBleibenErlaubt(String sql) {
        assertTrue(SqlLeseKlassifizierer.istLesend(sql), SqlLeseKlassifizierer.ablehnungsgrund(sql));
    }

    @Test
    void ueberlangeAnweisungWirdAbgewiesen() {
        String sql = "SELECT 1" + " ".repeat(SqlLeseKlassifizierer.MAX_LAENGE);
        assertFalse(SqlLeseKlassifizierer.istLesend(sql));
    }

    @Test
    void nullWirdAbgewiesen() {
        assertFalse(SqlLeseKlassifizierer.istLesend(null));
    }

    @Test
    void eigeneAbfragenDesSecurityCoreSindLesend() {
        assertTrue(SqlLeseKlassifizierer.istLesend(DatenbankIdentitaet.ABFRAGE));
        assertTrue(SqlLeseKlassifizierer.istLesend(EffektiveRechte.ABFRAGE));
    }

    /**
     * Regressionsschutz: Alle SQL-Texte der Anwendung, die mit SELECT/WITH beginnen, muessen
     * zugelassen werden (sonst waere NUR_LESEN unbenutzbar). Alle mit INSERT/UPDATE/DELETE/MERGE/IF
     * beginnenden Texte muessen abgewiesen werden.
     */
    @Test
    void alleSqlTexteDerAnwendungWerdenKorrektKlassifiziert() throws IOException {
        Pattern textblock = Pattern.compile("\"\"\"(.*?)\"\"\"", Pattern.DOTALL);
        Pattern literal = Pattern.compile("\"((?:SELECT|WITH|INSERT|UPDATE|DELETE|MERGE)\\b[^\"]*)\"",
                Pattern.CASE_INSENSITIVE);
        List<String> fehler = new ArrayList<>();
        int lesend = 0;
        int schreibend = 0;
        try (Stream<Path> dateien = Files.walk(Path.of("src/main/java"))) {
            // Der Klassifizierer selbst enthaelt nur Schluesselwoerter und Meldungstexte, keine Abfragen.
            for (Path datei : dateien.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.getFileName().toString().equals("SqlLeseKlassifizierer.java")).toList()) {
                String inhalt = Files.readString(datei, StandardCharsets.UTF_8);
                List<String> texte = new ArrayList<>();
                Matcher m = textblock.matcher(inhalt);
                while (m.find()) {
                    texte.add(m.group(1));
                }
                Matcher l = literal.matcher(inhalt);
                while (l.find()) {
                    texte.add(l.group(1));
                }
                for (String sql : texte) {
                    String erstes = sql.strip().split("\\s+")[0].toUpperCase(Locale.ROOT);
                    if (sql.contains("%s") || sql.contains("\" +")) {
                        continue;
                    }
                    if (erstes.equals("SELECT") || erstes.equals("WITH")) {
                        lesend++;
                        if (!SqlLeseKlassifizierer.istLesend(sql)) {
                            fehler.add("Lesende Abfrage abgewiesen in " + datei.getFileName() + ": " + kurz(sql));
                        }
                    } else if (List.of("INSERT", "UPDATE", "DELETE", "MERGE", "IF").contains(erstes)) {
                        schreibend++;
                        if (SqlLeseKlassifizierer.istLesend(sql)) {
                            fehler.add("Schreibende Anweisung zugelassen in " + datei.getFileName() + ": " + kurz(sql));
                        }
                    }
                }
            }
        }
        assertTrue(lesend > 30, "Zu wenige lesende Abfragen gefunden: " + lesend);
        assertTrue(schreibend > 20, "Zu wenige schreibende Anweisungen gefunden: " + schreibend);
        assertTrue(fehler.isEmpty(), String.join("\n", fehler));
    }

    private static String kurz(String s) {
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 90 ? t.substring(0, 90) + "..." : t;
    }
}
