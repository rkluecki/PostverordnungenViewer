package de.kluecki.ordinata.security;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Effektive Berechtigungen der aktuellen Anmeldung, gemessen an einem aus dem
 * tatsaechlichen Ordinata-Bedarf abgeleiteten Minimalprofil (ORD-SEC-01a.1, B03).
 *
 * <p><b>Bedarf von Ordinata im Modus NUR_LESEN</b> (ermittelt aus allen
 * SQL-Texten der Anwendung und des Security Core):</p>
 * <ul>
 *   <li>Anmelden: Server {@code CONNECT SQL}, Datenbank {@code CONNECT}.</li>
 *   <li>Lesen der Fachtabellen: {@code SELECT} je Objekt ausschliesslich auf den 13 Katalogtabellen
 *       dbo.* ({@link #SOLL_TABELLEN}, ORD-SEC-01a.4/E3). Alle muessen lesbar sein. {@code SELECT}
 *       auf Datenbank, Schema oder andere Objekte gilt als Verstoss.</li>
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
        String befunde,
        Integer darfSchreiben
) {

    /** Leseprofil ohne Kennzahl DarfSchreiben (ORD-SEC-01-Form). */
    public EffektiveRechte(Integer istSysadmin, Integer darfLesen, Integer geprueftServer, Integer geprueftDatenbank,
                           Integer geprueftObjekte, Integer verstoesse, Integer unbestimmt, String befunde) {
        this(istSysadmin, darfLesen, geprueftServer, geprueftDatenbank, geprueftObjekte, verstoesse, unbestimmt,
                befunde, null);
    }

    /** Zeitlimit der Rechteabfrage je Verbindung in Sekunden. */
    static final int ZEITLIMIT_SEKUNDEN = 30;

    /**
     * Minimalprofil: zulaessige Rechte je Klasse (Klasse + " " + Recht). Seit ORD-SEC-01a.4 (E3)
     * objektbezogen: OBJECT/COLUMN SELECT nur auf {@link #SOLL_TABELLEN} im Schema dbo;
     * DATABASE SELECT und SCHEMA SELECT gelten als Verstoss.
     */
    static final List<String> PROFIL = List.of(
            "SERVER CONNECT SQL",
            "SERVER VIEW ANY DATABASE",
            "DATABASE CONNECT",
            "DATABASE VIEW ANY COLUMN ENCRYPTION KEY DEFINITION",
            "DATABASE VIEW ANY COLUMN MASTER KEY DEFINITION",
            "OBJECT SELECT",
            "COLUMN SELECT");

    /**
     * ORD-SEC-01a.4: die von den Anwendungsabfragen referenzierten Tabellen (alle dbo, am Server
     * nachgewiesen in Erhebung 07.12.2026, O2/R1). Muss mit dem Abfragekatalog uebereinstimmen
     * (SqlAbfrageKatalogTest) und steht textgleich im Block {@code Soll} der Abfrage.
     */
    static final List<String> SOLL_TABELLEN = List.of(
            "Heft", "HeftEintrag", "HeftEintragTyp", "HilfeHinweis", "HilfeSchritt", "HilfeThema",
            "Inhaltseinheit", "Inhaltstyp", "OcrPruefentscheidung", "OrdinataOcrKontrolle", "Quelle",
            "SeitenMapping", "SeitenOCR", "OcrSeitenbewertung", "OcrSeitenHistorie");

    static final String ABFRAGE = """
            WITH Soll AS (
                SELECT CAST(N'Heft' AS nvarchar(128)) COLLATE DATABASE_DEFAULT AS Name
                UNION ALL SELECT N'HeftEintrag' UNION ALL SELECT N'HeftEintragTyp' UNION ALL SELECT N'HilfeHinweis'
                UNION ALL SELECT N'HilfeSchritt' UNION ALL SELECT N'HilfeThema' UNION ALL SELECT N'Inhaltseinheit'
                UNION ALL SELECT N'Inhaltstyp' UNION ALL SELECT N'OcrPruefentscheidung'
                UNION ALL SELECT N'OrdinataOcrKontrolle' UNION ALL SELECT N'Quelle'
                UNION ALL SELECT N'SeitenMapping' UNION ALL SELECT N'SeitenOCR'
                UNION ALL SELECT N'OcrSeitenbewertung' UNION ALL SELECT N'OcrSeitenHistorie'
            ),
            Lesen AS (
                SELECT CASE WHEN COUNT(*) = SUM(CASE WHEN HAS_PERMS_BY_NAME(N'dbo.' + QUOTENAME(s.Name),
                                                                           N'OBJECT', N'SELECT') = 1
                                                     THEN 1 ELSE 0 END)
                            THEN 1 ELSE 0 END AS DarfLesen
                FROM Soll AS s
            ),
            Pruefung AS (
                SELECT N'SERVER' AS Klasse, CAST(N'' AS nvarchar(512)) COLLATE DATABASE_DEFAULT AS Objekt, p.permission_name COLLATE DATABASE_DEFAULT AS Recht,
                       HAS_PERMS_BY_NAME(NULL, NULL, p.permission_name) AS Hat
                FROM sys.fn_builtin_permissions(N'SERVER') AS p
                UNION ALL
                SELECT N'DATABASE', CAST(DB_NAME() AS nvarchar(512)) COLLATE DATABASE_DEFAULT, p.permission_name COLLATE DATABASE_DEFAULT,
                       HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', p.permission_name)
                FROM sys.fn_builtin_permissions(N'DATABASE') AS p
                UNION ALL
                SELECT N'SCHEMA', CAST(s.name AS nvarchar(512)) COLLATE DATABASE_DEFAULT, p.permission_name COLLATE DATABASE_DEFAULT,
                       HAS_PERMS_BY_NAME(s.name, N'SCHEMA', p.permission_name)
                FROM sys.schemas AS s
                CROSS JOIN sys.fn_builtin_permissions(N'SCHEMA') AS p
                UNION ALL
                SELECT N'OBJECT', CAST(SCHEMA_NAME(o.schema_id) + N'.' + o.name AS nvarchar(512)) COLLATE DATABASE_DEFAULT, p.permission_name COLLATE DATABASE_DEFAULT,
                       HAS_PERMS_BY_NAME(QUOTENAME(SCHEMA_NAME(o.schema_id)) + N'.' + QUOTENAME(o.name),
                                         N'OBJECT', p.permission_name)
                FROM sys.objects AS o
                CROSS JOIN sys.fn_builtin_permissions(N'OBJECT') AS p
                WHERE o.is_ms_shipped = 0
                  AND o.type IN ('U', 'V', 'P', 'PC', 'X', 'FN', 'IF', 'TF', 'FS', 'FT', 'AF', 'SN', 'SO', 'SQ')
                UNION ALL
                SELECT N'COLUMN', CAST(SCHEMA_NAME(o.schema_id) + N'.' + o.name + N'.' + c.name AS nvarchar(512)) COLLATE DATABASE_DEFAULT,
                       p.Recht COLLATE DATABASE_DEFAULT,
                       HAS_PERMS_BY_NAME(QUOTENAME(SCHEMA_NAME(o.schema_id)) + N'.' + QUOTENAME(o.name),
                                         N'OBJECT', p.Recht, c.name, N'COLUMN')
                FROM sys.objects AS o
                INNER JOIN sys.columns AS c ON c.object_id = o.object_id
                CROSS JOIN (SELECT N'SELECT' AS Recht UNION ALL SELECT N'UPDATE' UNION ALL SELECT N'REFERENCES'
                            UNION ALL SELECT N'UNMASK') AS p
                WHERE o.is_ms_shipped = 0
                  AND o.type IN ('U', 'V')
                UNION ALL
                SELECT N'TYPE', CAST(SCHEMA_NAME(t.schema_id) + N'.' + t.name AS nvarchar(512)) COLLATE DATABASE_DEFAULT, p.permission_name COLLATE DATABASE_DEFAULT,
                       HAS_PERMS_BY_NAME(QUOTENAME(SCHEMA_NAME(t.schema_id)) + N'.' + QUOTENAME(t.name),
                                         N'TYPE', p.permission_name)
                FROM sys.types AS t
                CROSS JOIN sys.fn_builtin_permissions(N'TYPE') AS p
                WHERE t.is_user_defined = 1
                UNION ALL
                SELECT N'USER', CAST(dp.name AS nvarchar(512)) COLLATE DATABASE_DEFAULT, p.permission_name COLLATE DATABASE_DEFAULT,
                       HAS_PERMS_BY_NAME(dp.name, N'USER', p.permission_name)
                FROM sys.database_principals AS dp
                CROSS JOIN sys.fn_builtin_permissions(N'USER') AS p
                WHERE dp.type IN ('S', 'U', 'G', 'E', 'X', 'C', 'K')
                  AND dp.principal_id > 4
                  AND dp.principal_id <> DATABASE_PRINCIPAL_ID()
                UNION ALL
                SELECT N'ROLE', CAST(dp.name AS nvarchar(512)) COLLATE DATABASE_DEFAULT, p.permission_name COLLATE DATABASE_DEFAULT,
                       HAS_PERMS_BY_NAME(dp.name, N'ROLE', p.permission_name)
                FROM sys.database_principals AS dp
                CROSS JOIN sys.fn_builtin_permissions(N'ROLE') AS p
                WHERE dp.type = 'R' AND dp.principal_id > 0
                UNION ALL
                SELECT N'APPLICATION ROLE', CAST(dp.name AS nvarchar(512)) COLLATE DATABASE_DEFAULT, p.permission_name COLLATE DATABASE_DEFAULT,
                       HAS_PERMS_BY_NAME(dp.name, N'APPLICATION ROLE', p.permission_name)
                FROM sys.database_principals AS dp
                CROSS JOIN sys.fn_builtin_permissions(N'APPLICATION ROLE') AS p
                WHERE dp.type = 'A'
                UNION ALL
                SELECT N'LOGIN', CAST(sp.name AS nvarchar(512)) COLLATE DATABASE_DEFAULT, p.permission_name COLLATE DATABASE_DEFAULT,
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
                               OR (Klasse = N'DATABASE' AND Recht IN (N'CONNECT',
                                      N'VIEW ANY COLUMN ENCRYPTION KEY DEFINITION',
                                      N'VIEW ANY COLUMN MASTER KEY DEFINITION'))
                               OR (Klasse = N'OBJECT' AND Recht = N'SELECT'
                                   AND EXISTS (SELECT 1 FROM Soll AS s WHERE Objekt = N'dbo.' + s.Name))
                               OR (Klasse = N'COLUMN' AND Recht = N'SELECT'
                                   AND EXISTS (SELECT 1 FROM Soll AS s
                                               WHERE LEFT(Objekt, LEN(s.Name) + 5) = N'dbo.' + s.Name + N'.')))
                               THEN N'VERSTOSS'
                       END AS Befund
                FROM Pruefung
            )
            SELECT
                IS_SRVROLEMEMBER(N'sysadmin') AS IstSysadmin,
                MAX(l.DarfLesen) AS DarfLesen,
                SUM(CASE WHEN b.Klasse = N'SERVER' THEN 1 ELSE 0 END) AS GeprueftServer,
                SUM(CASE WHEN b.Klasse = N'DATABASE' THEN 1 ELSE 0 END) AS GeprueftDatenbank,
                SUM(CASE WHEN b.Klasse = N'OBJECT' THEN 1 ELSE 0 END) AS GeprueftObjekte,
                SUM(CASE WHEN b.Befund = N'VERSTOSS' THEN 1 ELSE 0 END) AS Verstoesse,
                SUM(CASE WHEN b.Befund = N'UNBESTIMMT' THEN 1 ELSE 0 END) AS Unbestimmt,
                STRING_AGG(CAST(CASE WHEN b.Befund IS NOT NULL
                                     THEN b.Befund + N' ' + b.Klasse + N' ' + b.Objekt + N' ' + b.Recht END
                                AS nvarchar(max)), N', ') AS Befunde
            FROM Bewertet AS b
            CROSS JOIN Lesen AS l
            """;

    public static EffektiveRechte lese(Connection verbindung) throws SQLException {
        try (PreparedStatement ps = verbindung.prepareStatement(ABFRAGE)) {
            ps.setQueryTimeout(ZEITLIMIT_SEKUNDEN);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new EffektiveRechte(null, null, null, null, null, null, null, null, null);
                }
                return new EffektiveRechte(
                        ganzzahl(rs, "IstSysadmin"),
                        ganzzahl(rs, "DarfLesen"),
                        ganzzahl(rs, "GeprueftServer"),
                        ganzzahl(rs, "GeprueftDatenbank"),
                        ganzzahl(rs, "GeprueftObjekte"),
                        ganzzahl(rs, "Verstoesse"),
                        ganzzahl(rs, "Unbestimmt"),
                        rs.getString("Befunde"),
                        null);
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
                    "Das Leseprofil gilt fuer die Leseanmeldung (NUR_LESEN); fuer Modus " + modus
                            + " wird die Schreibanmeldung mit pruefeSchreibprofil() geprueft.");
        }
        pruefeLeseprofil();
    }

    /** Leseprofil der Leseanmeldung (in allen Modi fuer Leseverbindungen). */
    public void pruefeLeseprofil() {
        pruefeGemeinsam(null);
    }

    /** Gemeinsame Pruefung; {@code schreibanmeldung} != null erlaubt zusaetzlich das Schreibprofil. */
    private void pruefeGemeinsam(String schreibanmeldung) {
        String erforderlich = schreibanmeldung == null
                ? "Fuer NUR_LESEN ist eine reine Leseanmeldung erforderlich."
                : "Die Schreibanmeldung darf nur Lese- und Schreibprofil besitzen.";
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
            throw rechte("Die Anmeldung hat nicht auf alle Ordinata-Tabellen (dbo) Leserecht.");
        }
        if (istSysadmin != 0) {
            throw rechte("Die Anmeldung ist Mitglied der Serverrolle sysadmin. " + erforderlich);
        }
        if (verstoesse != 0) {
            throw rechte("Die Anmeldung besitzt " + verstoesse + " effektive(s) Recht(e) ausserhalb des "
                    + "Minimalprofils: " + kurz(befunde) + ". " + erforderlich);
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

    // ---------------------------------------------------------------------------------------------
    // ORD-SEC-02b: Schreibprofil der Schreibanmeldung (Ordinata_Schreiben)
    // ---------------------------------------------------------------------------------------------

    /**
     * Schreibbedarf von Ordinata je Tabelle (ermittelt aus allen INSERT/UPDATE/DELETE/MERGE der
     * Repositories, ORD-SEC-02b). Zusaetzlich zum Leseprofil sind genau diese Objektrechte (und
     * COLUMN UPDATE auf Tabellen mit UPDATE) zulaessig; alle muessen vorhanden sein.
     */
    static final Map<String, List<String>> SOLL_SCHREIBEN = schreibbedarf();

    private static Map<String, List<String>> schreibbedarf() {
        Map<String, List<String>> m = new LinkedHashMap<>();
        m.put("Heft", List.of("INSERT", "UPDATE", "DELETE"));
        m.put("HeftEintrag", List.of("INSERT", "UPDATE"));
        m.put("Inhaltseinheit", List.of("INSERT", "UPDATE", "DELETE"));
        m.put("Quelle", List.of("INSERT", "DELETE"));
        m.put("SeitenMapping", List.of("INSERT", "UPDATE", "DELETE"));
        m.put("SeitenOCR", List.of("INSERT", "UPDATE"));
        m.put("OcrSeitenbewertung", List.of("INSERT", "UPDATE"));
        m.put("OcrSeitenHistorie", List.of("INSERT"));
        m.put("OcrPruefentscheidung", List.of("INSERT", "UPDATE"));
        m.put("OrdinataOcrKontrolle", List.of("INSERT", "UPDATE", "DELETE"));
        m.put("HilfeThema", List.of("INSERT", "DELETE"));
        m.put("HilfeSchritt", List.of("INSERT", "UPDATE", "DELETE"));
        m.put("HilfeHinweis", List.of("INSERT", "UPDATE", "DELETE"));
        return java.util.Collections.unmodifiableMap(m);
    }

    /** Abfrage fuer das Schreibprofil: Leseabfrage plus SollSchreiben, DarfSchreiben und erweiterte Bewertung. */
    static final String ABFRAGE_SCHREIBEN = baueSchreibabfrage();

    private static String baueSchreibabfrage() {
        List<String> soll = new java.util.ArrayList<>();
        soll.add("SollSchreiben AS (");
        boolean erste = true;
        for (Map.Entry<String, List<String>> e : SOLL_SCHREIBEN.entrySet()) {
            for (String recht : e.getValue()) {
                soll.add(erste
                        ? "    SELECT CAST(N'" + e.getKey() + "' AS nvarchar(128)) COLLATE DATABASE_DEFAULT AS Name, "
                        + "CAST(N'" + recht + "' AS nvarchar(128)) COLLATE DATABASE_DEFAULT AS Recht"
                        : "    UNION ALL SELECT N'" + e.getKey() + "', N'" + recht + "'");
                erste = false;
            }
        }
        soll.add("),");
        soll.add("Schreiben AS (");
        soll.add("    SELECT CASE WHEN COUNT(*) = SUM(CASE WHEN HAS_PERMS_BY_NAME(N'dbo.' + QUOTENAME(w.Name),");
        soll.add("                                                               N'OBJECT', w.Recht) = 1");
        soll.add("                                         THEN 1 ELSE 0 END)");
        soll.add("                THEN 1 ELSE 0 END AS DarfSchreiben");
        soll.add("    FROM SollSchreiben AS w");
        soll.add("),");
        List<String> bewertung = List.of(
                "   OR (Klasse = N'OBJECT'",
                "       AND EXISTS (SELECT 1 FROM SollSchreiben AS w WHERE Objekt = N'dbo.' + w.Name AND Recht = w.Recht))",
                "   OR (Klasse = N'COLUMN' AND Recht = N'UPDATE'",
                "       AND EXISTS (SELECT 1 FROM SollSchreiben AS w",
                "                   WHERE w.Recht = N'UPDATE'",
                "                     AND LEFT(Objekt, LEN(w.Name) + 5) = N'dbo.' + w.Name + N'.'))");
        List<String> zeilen = new java.util.ArrayList<>(List.of(ABFRAGE.split("\n", -1)));
        fuegeEin(zeilen, "Lesen AS (", soll, true);
        fuegeEin(zeilen, "OR (Klasse = N'COLUMN' AND Recht = N'SELECT'", bewertung, true);
        fuegeEin(zeilen, "MAX(l.DarfLesen) AS DarfLesen,", List.of("    MAX(sw.DarfSchreiben) AS DarfSchreiben,"), false);
        fuegeEin(zeilen, "CROSS JOIN Lesen AS l", List.of("CROSS JOIN Schreiben AS sw"), false);
        return String.join("\n", zeilen);
    }

    /** Fuegt Zeilen vor bzw. nach der einzigen Zeile ein, deren Inhalt (ohne Einrueckung) dem Anker entspricht. */
    private static void fuegeEin(List<String> zeilen, String anker, List<String> neu, boolean davor) {
        int treffer = -1;
        for (int i = 0; i < zeilen.size(); i++) {
            if (zeilen.get(i).strip().equals(anker)) {
                if (treffer >= 0) {
                    throw new IllegalStateException("Anker der Rechteabfrage nicht eindeutig: " + anker);
                }
                treffer = i;
            }
        }
        if (treffer < 0) {
            throw new IllegalStateException("Anker der Rechteabfrage nicht gefunden: " + anker);
        }
        zeilen.addAll(davor ? treffer : treffer + 1, neu);
    }

    /** Liest die effektiven Rechte gegen das Schreibprofil (Schreibanmeldung). */
    public static EffektiveRechte leseSchreibprofil(Connection verbindung) throws SQLException {
        try (PreparedStatement ps = verbindung.prepareStatement(ABFRAGE_SCHREIBEN)) {
            ps.setQueryTimeout(ZEITLIMIT_SEKUNDEN);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new EffektiveRechte(null, null, null, null, null, null, null, null, null);
                }
                return new EffektiveRechte(
                        ganzzahl(rs, "IstSysadmin"),
                        ganzzahl(rs, "DarfLesen"),
                        ganzzahl(rs, "GeprueftServer"),
                        ganzzahl(rs, "GeprueftDatenbank"),
                        ganzzahl(rs, "GeprueftObjekte"),
                        ganzzahl(rs, "Verstoesse"),
                        ganzzahl(rs, "Unbestimmt"),
                        rs.getString("Befunde"),
                        ganzzahl(rs, "DarfSchreiben"));
            }
        }
    }

    /**
     * Prueft das Schreibprofil: alle Leserechte und alle Rechte aus {@link #SOLL_SCHREIBEN},
     * nichts darueber hinaus (kein DDL, kein CONTROL/ALTER, kein db_owner, kein sysadmin).
     */
    public void pruefeSchreibprofil() {
        pruefeGemeinsam("Schreibanmeldung");
        if (darfSchreiben == null) {
            throw rechte("Die Rechtepruefung lieferte keine Kennzahl DarfSchreiben (unbestimmt).");
        }
        if (darfSchreiben != 1) {
            throw rechte("Der Schreibanmeldung fehlen Schreibrechte aus dem Schreibprofil " + SOLL_SCHREIBEN + ".");
        }
    }
}
