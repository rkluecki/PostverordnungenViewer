package de.kluecki.ordinata.security;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/**
 * Effektive Berechtigungen der aktuellen Anmeldung, gemessen an einem aus dem
 * tatsaechlichen Ordinata-Bedarf abgeleiteten Minimalprofil (ORD-SEC-01a.1, B03).
 *
 * <p><b>Bedarf von Ordinata im Modus NUR_LESEN</b> (ermittelt aus allen
 * SQL-Texten der Anwendung und des Security Core):</p>
 * <ul>
 *   <li>Anmelden: Server {@code CONNECT SQL}, Datenbank {@code CONNECT}.</li>
 *   <li>Lesen der Fachtabellen (dbo.Quelle, dbo.Heft, dbo.SeitenOCR ...): {@code SELECT}.</li>
 *   <li>Identitaetspruefung ({@code sys.databases}, {@code sys.database_recovery_status}):
 *       Server {@code VIEW ANY DATABASE} (Standardrecht der Serverrolle public).</li>
 *   <li>Keine weiteren Rechte. Insbesondere werden UNMASK (Aufhebung der
 *       Datenmaskierung), SHOWPLAN (Ausfuehrungsplaene), REFERENCES
 *       (Schemaabhaengigkeiten) und pauschale VIEW-Rechte NICHT benoetigt und
 *       gelten als Verstoss.</li>
 *   <li>Geduldet, weil von SQL Server jeder Datenbank-Rolle public standardmaessig
 *       erteilt und nur Schluesseldefinitionen (keine Daten) betreffend:
 *       {@code VIEW ANY COLUMN ENCRYPTION KEY DEFINITION},
 *       {@code VIEW ANY COLUMN MASTER KEY DEFINITION}.</li>
 * </ul>
 *
 * <p><b>Pruefumfang:</b> je Klasse alle Rechte aus {@code sys.fn_builtin_permissions}
 * mit {@code HAS_PERMS_BY_NAME} fuer SERVER, DATABASE, SCHEMA, OBJECT (Tabellen,
 * Sichten, Prozeduren, Funktionen, Synonyme, Sequenzen, Warteschlangen),
 * Spalten von Tabellen und Sichten (SELECT/UPDATE/REFERENCES/UNMASK; UNMASK ist seit
 * SQL Server 2022 auch je Spalte vergebbar), TYPE, USER,
 * ROLE, APPLICATION ROLE, LOGIN.</p>
 *
 * <p><b>Grenzen (nicht vollstaendig):</b> Gepruefte Zeilen stammen aus
 * Katalogsichten und unterliegen der Metadatensichtbarkeit; ein Objekt ohne
 * jegliches Recht ist unsichtbar (und damit ohne direkt erteiltes Recht).
 * Nicht erfasst werden: Berechtigungsketten (Ownership Chaining) und
 * Rechte, die nur ueber Sichten/Synonyme/Funktionen auf andere Objekte wirken;
 * Rechte in anderen Datenbanken; ASSEMBLY, CERTIFICATE, Schluessel,
 * Service-Broker-Klassen, FULLTEXT CATALOG, XML SCHEMA COLLECTION, ENDPOINT,
 * Serverrollen. Die Pruefung gilt fuer den Zeitpunkt der Verbindungsfreigabe.
 * Die Referenzpruefung durch einen Administrator beschreibt
 * {@code werkzeuge-manuell/ORD-SEC-01a1_Rechtereferenz_Admin.sql}.</p>
 *
 * <p><b>Unbestimmt</b> und damit abgewiesen: NULL einer Einzelpruefung, fehlende
 * Kennzahl, keine Ergebniszeile, leerer Katalog fuer SERVER/DATABASE, keine
 * sichtbaren Objekte, Ueberschreitung des Zeitlimits.</p>
 */
public record EffektiveRechte(
        Integer istSysadmin,
        Integer darfLesen,
        Integer geprueftServer,
        Integer geprueftDatenbank,
        Integer geprueftObjekte,
        Integer verstoesse,
        Integer unbestimmt,
        String befunde
) {

    /** Zeitlimit der Rechteabfrage je Verbindung in Sekunden. */
    static final int ZEITLIMIT_SEKUNDEN = 30;

    /** Minimalprofil: zulaessige Rechte je Klasse (Klasse + " " + Recht). */
    static final List<String> PROFIL = List.of(
            "SERVER CONNECT SQL",
            "SERVER VIEW ANY DATABASE",
            "DATABASE CONNECT",
            "DATABASE SELECT",
            "DATABASE VIEW ANY COLUMN ENCRYPTION KEY DEFINITION",
            "DATABASE VIEW ANY COLUMN MASTER KEY DEFINITION",
            "SCHEMA SELECT",
            "OBJECT SELECT",
            "COLUMN SELECT");

    static final String ABFRAGE = """
            WITH Pruefung AS (
                SELECT N'SERVER' AS Klasse, CAST(N'' AS nvarchar(512)) AS Objekt, p.permission_name AS Recht,
                       HAS_PERMS_BY_NAME(NULL, NULL, p.permission_name) AS Hat
                FROM sys.fn_builtin_permissions(N'SERVER') AS p
                UNION ALL
                SELECT N'DATABASE', CAST(DB_NAME() AS nvarchar(512)), p.permission_name,
                       HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', p.permission_name)
                FROM sys.fn_builtin_permissions(N'DATABASE') AS p
                UNION ALL
                SELECT N'SCHEMA', CAST(s.name AS nvarchar(512)), p.permission_name,
                       HAS_PERMS_BY_NAME(s.name, N'SCHEMA', p.permission_name)
                FROM sys.schemas AS s
                CROSS JOIN sys.fn_builtin_permissions(N'SCHEMA') AS p
                UNION ALL
                SELECT N'OBJECT', CAST(SCHEMA_NAME(o.schema_id) + N'.' + o.name AS nvarchar(512)), p.permission_name,
                       HAS_PERMS_BY_NAME(QUOTENAME(SCHEMA_NAME(o.schema_id)) + N'.' + QUOTENAME(o.name),
                                         N'OBJECT', p.permission_name)
                FROM sys.objects AS o
                CROSS JOIN sys.fn_builtin_permissions(N'OBJECT') AS p
                WHERE o.is_ms_shipped = 0
                  AND o.type IN ('U', 'V', 'P', 'PC', 'X', 'FN', 'IF', 'TF', 'FS', 'FT', 'AF', 'SN', 'SO', 'SQ')
                UNION ALL
                SELECT N'COLUMN', CAST(SCHEMA_NAME(o.schema_id) + N'.' + o.name + N'.' + c.name AS nvarchar(512)),
                       p.Recht,
                       HAS_PERMS_BY_NAME(QUOTENAME(SCHEMA_NAME(o.schema_id)) + N'.' + QUOTENAME(o.name),
                                         N'OBJECT', p.Recht, c.name, N'COLUMN')
                FROM sys.objects AS o
                INNER JOIN sys.columns AS c ON c.object_id = o.object_id
                CROSS JOIN (SELECT N'SELECT' AS Recht UNION ALL SELECT N'UPDATE' UNION ALL SELECT N'REFERENCES'
                            UNION ALL SELECT N'UNMASK') AS p
                WHERE o.is_ms_shipped = 0
                  AND o.type IN ('U', 'V')
                UNION ALL
                SELECT N'TYPE', CAST(SCHEMA_NAME(t.schema_id) + N'.' + t.name AS nvarchar(512)), p.permission_name,
                       HAS_PERMS_BY_NAME(QUOTENAME(SCHEMA_NAME(t.schema_id)) + N'.' + QUOTENAME(t.name),
                                         N'TYPE', p.permission_name)
                FROM sys.types AS t
                CROSS JOIN sys.fn_builtin_permissions(N'TYPE') AS p
                WHERE t.is_user_defined = 1
                UNION ALL
                SELECT N'USER', CAST(dp.name AS nvarchar(512)), p.permission_name,
                       HAS_PERMS_BY_NAME(dp.name, N'USER', p.permission_name)
                FROM sys.database_principals AS dp
                CROSS JOIN sys.fn_builtin_permissions(N'USER') AS p
                WHERE dp.type IN ('S', 'U', 'G', 'E', 'X', 'C', 'K')
                  AND dp.principal_id > 4
                  AND dp.principal_id <> DATABASE_PRINCIPAL_ID()
                UNION ALL
                SELECT N'ROLE', CAST(dp.name AS nvarchar(512)), p.permission_name,
                       HAS_PERMS_BY_NAME(dp.name, N'ROLE', p.permission_name)
                FROM sys.database_principals AS dp
                CROSS JOIN sys.fn_builtin_permissions(N'ROLE') AS p
                WHERE dp.type = 'R' AND dp.principal_id > 0
                UNION ALL
                SELECT N'APPLICATION ROLE', CAST(dp.name AS nvarchar(512)), p.permission_name,
                       HAS_PERMS_BY_NAME(dp.name, N'APPLICATION ROLE', p.permission_name)
                FROM sys.database_principals AS dp
                CROSS JOIN sys.fn_builtin_permissions(N'APPLICATION ROLE') AS p
                WHERE dp.type = 'A'
                UNION ALL
                SELECT N'LOGIN', CAST(sp.name AS nvarchar(512)), p.permission_name,
                       HAS_PERMS_BY_NAME(sp.name, N'LOGIN', p.permission_name)
                FROM sys.server_principals AS sp
                CROSS JOIN sys.fn_builtin_permissions(N'LOGIN') AS p
                WHERE sp.type IN ('S', 'U', 'G', 'E', 'X', 'C', 'K')
                  AND sp.principal_id <> SUSER_ID()
                  AND sp.name NOT LIKE N'##%##'
            ),
            Bewertet AS (
                SELECT Klasse, Objekt, Recht, Hat,
                       CASE
                           WHEN Hat IS NULL THEN N'UNBESTIMMT'
                           WHEN Hat = 1 AND NOT (
                                  (Klasse = N'SERVER' AND Recht IN (N'CONNECT SQL', N'VIEW ANY DATABASE'))
                               OR (Klasse = N'DATABASE' AND Recht IN (N'CONNECT', N'SELECT',
                                      N'VIEW ANY COLUMN ENCRYPTION KEY DEFINITION',
                                      N'VIEW ANY COLUMN MASTER KEY DEFINITION'))
                               OR (Klasse IN (N'SCHEMA', N'OBJECT', N'COLUMN') AND Recht = N'SELECT'))
                               THEN N'VERSTOSS'
                       END AS Befund
                FROM Pruefung
            )
            SELECT
                IS_SRVROLEMEMBER(N'sysadmin') AS IstSysadmin,
                HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'SELECT') AS DarfLesen,
                SUM(CASE WHEN b.Klasse = N'SERVER' THEN 1 ELSE 0 END) AS GeprueftServer,
                SUM(CASE WHEN b.Klasse = N'DATABASE' THEN 1 ELSE 0 END) AS GeprueftDatenbank,
                SUM(CASE WHEN b.Klasse = N'OBJECT' THEN 1 ELSE 0 END) AS GeprueftObjekte,
                SUM(CASE WHEN b.Befund = N'VERSTOSS' THEN 1 ELSE 0 END) AS Verstoesse,
                SUM(CASE WHEN b.Befund = N'UNBESTIMMT' THEN 1 ELSE 0 END) AS Unbestimmt,
                STRING_AGG(CAST(CASE WHEN b.Befund IS NOT NULL
                                     THEN b.Befund + N' ' + b.Klasse + N' ' + b.Objekt + N' ' + b.Recht END
                                AS nvarchar(max)), N', ') AS Befunde
            FROM Bewertet AS b
            """;

    public static EffektiveRechte lese(Connection verbindung) throws SQLException {
        try (PreparedStatement ps = verbindung.prepareStatement(ABFRAGE)) {
            ps.setQueryTimeout(ZEITLIMIT_SEKUNDEN);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new EffektiveRechte(null, null, null, null, null, null, null, null);
                }
                return new EffektiveRechte(
                        ganzzahl(rs, "IstSysadmin"),
                        ganzzahl(rs, "DarfLesen"),
                        ganzzahl(rs, "GeprueftServer"),
                        ganzzahl(rs, "GeprueftDatenbank"),
                        ganzzahl(rs, "GeprueftObjekte"),
                        ganzzahl(rs, "Verstoesse"),
                        ganzzahl(rs, "Unbestimmt"),
                        rs.getString("Befunde"));
            }
        }
    }

    /** NULL bleibt NULL (unbestimmt) und wird nicht zu 0. */
    private static Integer ganzzahl(ResultSet rs, String spalte) throws SQLException {
        Object wert = rs.getObject(spalte);
        return wert instanceof Number zahl ? zahl.intValue() : null;
    }

    /** Prueft, ob die Rechte zum Betriebsmodus passen. Unbestimmte Ergebnisse gelten als nicht bestanden. */
    public void pruefeFuer(Betriebsmodus modus) {
        if (modus != Betriebsmodus.NUR_LESEN) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.RECHTE,
                    "Rechtepruefung fuer Modus " + modus + " ist in ORD-SEC-01 nicht freigeschaltet.");
        }
        if (istSysadmin == null || darfLesen == null || geprueftServer == null || geprueftDatenbank == null
                || geprueftObjekte == null || verstoesse == null || unbestimmt == null) {
            throw rechte("Die Rechtepruefung lieferte kein bestimmtes Ergebnis (fehlende Kennzahl). "
                    + "Ein unbestimmtes Ergebnis gilt nicht als unbedenklich.");
        }
        if (geprueftServer <= 0 || geprueftDatenbank <= 0) {
            throw rechte("Der Rechtekatalog fuer SERVER oder DATABASE war nicht lesbar "
                    + "(geprueft: Server " + geprueftServer + ", Datenbank " + geprueftDatenbank + ").");
        }
        if (geprueftObjekte <= 0) {
            throw rechte("Keine Datenbankobjekte sichtbar; die Objektrechte sind nicht bestimmbar.");
        }
        if (unbestimmt > 0) {
            throw rechte(unbestimmt + " Rechtepruefung(en) lieferten NULL (unbestimmt): " + kurz(befunde));
        }
        if (darfLesen != 1) {
            throw rechte("Die Anmeldung hat kein Leserecht auf die Datenbank.");
        }
        if (istSysadmin != 0) {
            throw rechte("Die Anmeldung ist Mitglied der Serverrolle sysadmin. "
                    + "Fuer NUR_LESEN ist eine reine Leseanmeldung erforderlich.");
        }
        if (verstoesse != 0) {
            throw rechte("Die Anmeldung besitzt " + verstoesse + " effektive(s) Recht(e) ausserhalb des "
                    + "Minimalprofils: " + kurz(befunde) + ". Fuer NUR_LESEN ist eine reine "
                    + "Leseanmeldung erforderlich.");
        }
    }

    private static String kurz(String s) {
        if (s == null) {
            return "(keine Einzelangaben)";
        }
        return s.length() > 600 ? s.substring(0, 600) + " ..." : s;
    }

    private static SicherheitsAusnahme rechte(String meldung) {
        return new SicherheitsAusnahme(SicherheitsAusnahme.Art.RECHTE, "Rechtepruefung fehlgeschlagen: " + meldung);
    }
}
