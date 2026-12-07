/*
 * ORD-SEC-01a.4 - Objekt- und Rechteerhebung fuer E2/E3 (Ergaenzung zu ORD-SEC-01a1_Rechtereferenz_Admin.sql)
 * =========================================================================================================
 * Art:      AUSSCHLIESSLICH LESEND. Keine Daten-, Schema-, Rechte- oder Konfigurationsaenderung, keine
 *           temporaeren Tabellen, keine Tabellenvariablen. Sitzungszustand wird nur veraendert durch:
 *           USE, SET NOCOUNT, SET LOCK_TIMEOUT, EXECUTE AS ... WITH COOKIE, REVERT WITH COOKIE.
 * Voraussetzung: ORD-SEC-01a1_Rechtereferenz_Admin.sql ist in derselben Erhebung bereits gelaufen
 *           (Rollen, explizite Zeilen, Besitz, effektive Server-/Datenbankrechte, Laufzeit der
 *           Rechteabfrage). Diese Teile werden hier NICHT wiederholt.
 * Zweck:    O = tatsaechliche Objekte und Namensaufloesung der 13 Ordinata-Tabellen (Admin-Kontext)
 *           R = effektive Objektrechte des Logins je Soll-Tabelle und lesbare Objekte ausserhalb (E3)
 *           T = serverseitige Laufzeit der Identitaetsabfrage (E2), 10 Wiederholungen
 * Ausgabe:  Interne Pruefdaten (Objekt-, Schema-, Rollen-, Rechtenamen, Zeiten). Keine Fachdaten, keine
 *           Passwoerter, GUID wird nur verglichen. Ausgabe nicht weitergeben, nur intern ablegen.
 * Ablauf:   wie ORD-SEC-01a1 (neue dedizierte Sitzung, Ausfuehrungstimeout 120 s, Platzhalter aus der
 *           externen Konfiguration eintragen, gesamtes Skript als EIN Batch mit F5, Zeile "Z ABSCHLUSS"
 *           pruefen; fehlt sie oder lautet sie anders: Fenster sofort schliessen).
 *
 * AUSWERTUNG - zulaessige Schluesse
 *   O1/O2: Standardschema und alle gleichnamigen Objekte je Soll-Name. "OK" = genau eine Tabelle dbo.<Name>.
 *          "VORRANG_GEFAHR" = ein gleichnamiges Objekt im Standardschema (<> dbo) wuerde einen
 *          praefixlosen Verweis umlenken. Gilt nur fuer den Katalog zum Erhebungszeitpunkt.
 *   O3:    Merkmale, die Ergebnis oder Rechtebedarf von SELECT beeinflussen (RLS, Maskierung,
 *          Verschluesselung, berechnete Spalten). Trigger sind fuer SELECT ohne Wirkung (nur Information).
 *   O4/O5: Objektinventar und Schemabesitz; Abgleich mit dem Schema-Export vom 05.12.2026.
 *   O6:    Herkunft des Datenbank-Leserechts (Rolle db_datareader / explizites GRANT SELECT ON DATABASE).
 *          Einzelheiten stehen in ORD-SEC-01a1 A3/A4.
 *   R1:    Effektives SELECT des Logins je Soll-Tabelle und Spalten ohne SELECT. Grundlage des E3-Profils.
 *   R2:    Objekte AUSSERHALB der 13 Soll-Tabellen, die der Login effektiv lesen kann = das, was E3
 *          entzieht. Nur fuer den Login sichtbare Objekte (Sichtbarkeitsgrenze wie 01a1 B3).
 *   T1:    Serverseitige Zeit der Identitaetsabfrage (gleiche Quellen und Spalten wie
 *          DatenbankIdentitaet.ABFRAGE, Ausgabe in Variablen). Ohne Netzwerk, Anmeldung, Client.
 */

USE QuellenDB;

SET NOCOUNT ON;
SET LOCK_TIMEOUT 10000;

/* ---------- Festlegungen (identisch mit ORD-SEC-01a1 eintragen) ---------- */
DECLARE @login               sysname       = N'Ordinata_Pruefung';
DECLARE @erwarteteDatenbank  sysname       = N'QuellenDB';
DECLARE @erwarteterServer    sysname       = N'<SERVERNAME_AUS_KONFIGURATION>';
DECLARE @erwarteteGuid       varchar(36)   = '<DB_GUID_AUS_KONFIGURATION>';
DECLARE @erwartetErstellt    varchar(30)   = '<ERSTELLT_AM_AUS_KONFIGURATION yyyy-mm-ddThh:mi:ss.mmm>';

DECLARE @ausgangsLogin       sysname       = SUSER_SNAME();
/* Identitaet ueber SIDs, nicht ueber Namensgleichheit: ORIGINAL_LOGIN() und SUSER_SNAME() koennen bei
   regulaerer Windows-Anmeldung abweichen (z. B. Microsoft-Konto gegenueber lokalem Kontonamen). */
DECLARE @ausgangsSid         varbinary(85) = SUSER_SID();      -- SID des aktuellen Kontexts zu Beginn
DECLARE @ursprungsLogin      sysname       = ORIGINAL_LOGIN(); -- nur mit sich selbst verglichen
DECLARE @sitzungOrigSid      varbinary(85);                    -- sys.dm_exec_sessions.original_security_id
DECLARE @sitzungAktSid       varbinary(85);                    -- sys.dm_exec_sessions.security_id
SELECT @sitzungOrigSid = s.original_security_id, @sitzungAktSid = s.security_id
FROM sys.dm_exec_sessions AS s WHERE s.session_id = @@SPID;
DECLARE @cookie              varbinary(8000);
DECLARE @kontextGewechselt   bit           = 0;
DECLARE @loginSid            varbinary(85);
DECLARE @loginId             int;
DECLARE @benutzerId          int;
DECLARE @standardSchema      sysname;
DECLARE @meldung             nvarchar(2048);
DECLARE @nummer              int;
-- T1
DECLARE @i int = 0, @t0 datetime2(7), @dauer int, @min int, @max int, @summe bigint = 0;
DECLARE @vServer sysname, @vDb sysname, @vAnm sysname, @vUrsp sysname, @vId int, @vGuid varchar(36), @vErst datetime;

BEGIN TRY
    /* ---------- V: Vorabpruefung (wie ORD-SEC-01a1) ---------- */
    IF @erwarteterServer LIKE N'<%' OR @erwarteteGuid LIKE '<%' OR @erwartetErstellt LIKE '<%'
        THROW 50001, N'Platzhalter im Abschnitt Festlegungen nicht ersetzt.', 1;
    IF @ausgangsSid IS NULL OR @ausgangsLogin IS NULL OR @ursprungsLogin IS NULL
       OR @sitzungOrigSid IS NULL OR @sitzungAktSid IS NULL
        THROW 50002, N'Identitaet der Sitzung nicht bestimmbar (SID oder Name fehlt). Neue Sitzung verwenden.', 1;
    IF NOT (@sitzungAktSid = @sitzungOrigSid AND @ausgangsSid = @sitzungOrigSid)
        THROW 50002, N'Sitzung ist bereits in einem fremden Sicherheitskontext (SID weicht ab). Neue Sitzung verwenden.', 1;
    IF @@TRANCOUNT <> 0
        THROW 50003, N'Offene Transaktion in dieser Sitzung. Neue Sitzung verwenden.', 1;
    IF UPPER(@@SERVERNAME) <> UPPER(@erwarteterServer)
        THROW 50004, N'Falscher Server (@@SERVERNAME weicht ab).', 1;
    IF DB_NAME() <> @erwarteteDatenbank
        THROW 50005, N'Falsche Datenbank (DB_NAME weicht ab).', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.database_recovery_status AS rs
                   WHERE rs.database_id = DB_ID()
                     AND UPPER(CONVERT(varchar(36), rs.database_guid)) = UPPER(@erwarteteGuid))
        THROW 50006, N'database_guid weicht von der Konfiguration ab.', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.databases AS d
                   WHERE d.database_id = DB_ID()
                     AND d.create_date = CONVERT(datetime, @erwartetErstellt, 126))
        THROW 50007, N'create_date weicht von der Konfiguration ab.', 1;

    SELECT @loginSid = sp.sid, @loginId = sp.principal_id
    FROM sys.server_principals AS sp
    WHERE sp.name = @login AND sp.type = 'S' AND sp.is_disabled = 0;
    IF @loginSid IS NULL
        THROW 50008, N'Login nicht gefunden, kein SQL-Login oder deaktiviert.', 1;
    SELECT @benutzerId = dp.principal_id, @standardSchema = dp.default_schema_name
    FROM sys.database_principals AS dp WHERE dp.sid = @loginSid;
    IF @benutzerId IS NULL
        THROW 50009, N'Login ist in der Zieldatenbank keinem Benutzer zugeordnet.', 1;
    IF IS_SRVROLEMEMBER(N'sysadmin') <> 1 AND HAS_PERMS_BY_NAME(@login, N'LOGIN', N'IMPERSONATE') <> 1
        THROW 50010, N'Ausfuehrender Administrator darf den Login nicht annehmen (IMPERSONATE fehlt).', 1;

    SELECT N'V Vorabpruefung' AS Teil, N'OK' AS Status, @@SERVERNAME AS Server, DB_NAME() AS Datenbank,
           @ausgangsLogin AS Ausgangskontext, @login AS GeprueftesLogin;

    /* ---------- Teil O: Objekte und Namensaufloesung (Admin-Kontext) ---------- */

    -- O1: Standardschema (NULL bedeutet Aufloesung ueber dbo)
    SELECT N'O1 Standardschema' AS Teil, COALESCE(@standardSchema, N'(NULL)') AS Standardschema,
           CASE WHEN COALESCE(@standardSchema, N'dbo') = N'dbo' THEN N'OK' ELSE N'ABWEICHUNG' END AS Befund;

    -- O2: alle gleichnamigen Objekte je Soll-Name, alle Schemata und Typen (auch Sichten, Synonyme)
    WITH Soll (Name, OhnePraefix) AS (
        SELECT v.Name, v.OhnePraefix FROM (VALUES
            (N'Heft', 1), (N'HeftEintrag', 1), (N'HeftEintragTyp', 1), (N'HilfeHinweis', 0),
            (N'HilfeSchritt', 1), (N'HilfeThema', 1), (N'Inhaltseinheit', 1), (N'Inhaltstyp', 1),
            (N'OcrPruefentscheidung', 0), (N'OrdinataOcrKontrolle', 0), (N'Quelle', 1),
            (N'SeitenMapping', 1), (N'SeitenOCR', 0)) AS v (Name, OhnePraefix)
    )
    SELECT N'O2 Namensaufloesung' AS Teil, s.Name, s.OhnePraefix, SCHEMA_NAME(o.schema_id) AS SchemaName,
           o.type_desc,
           CASE WHEN o.object_id IS NULL THEN N'FEHLT'
                WHEN SCHEMA_NAME(o.schema_id) = N'dbo' AND o.type = 'U' THEN N'OK'
                WHEN s.OhnePraefix = 1 AND SCHEMA_NAME(o.schema_id) = COALESCE(@standardSchema, N'dbo')
                     THEN N'VORRANG_GEFAHR'
                ELSE N'PRUEFEN' END AS Befund
    FROM Soll AS s
    LEFT JOIN sys.objects AS o ON o.name = s.Name AND o.parent_object_id = 0
    ORDER BY s.Name, SchemaName;

    -- O3: SELECT-relevante Merkmale der Soll-Tabellen dbo.<Name>
    WITH Soll (Name) AS (
        SELECT v.Name FROM (VALUES
            (N'Heft'), (N'HeftEintrag'), (N'HeftEintragTyp'), (N'HilfeHinweis'), (N'HilfeSchritt'),
            (N'HilfeThema'), (N'Inhaltseinheit'), (N'Inhaltstyp'), (N'OcrPruefentscheidung'),
            (N'OrdinataOcrKontrolle'), (N'Quelle'), (N'SeitenMapping'), (N'SeitenOCR')) AS v (Name)
    )
    SELECT N'O3 Tabellenmerkmale' AS Teil, s.Name,
           CASE WHEN t.object_id IS NULL THEN N'FEHLT' ELSE N'vorhanden' END AS TabelleDbo,
           (SELECT COUNT(*) FROM sys.columns AS c WHERE c.object_id = t.object_id) AS Spalten,
           (SELECT COUNT(*) FROM sys.security_predicates AS p WHERE p.target_object_id = t.object_id) AS RlsPraedikate,
           (SELECT COUNT(*) FROM sys.masked_columns AS m WHERE m.object_id = t.object_id AND m.is_masked = 1) AS MaskierteSpalten,
           (SELECT COUNT(*) FROM sys.columns AS c WHERE c.object_id = t.object_id AND c.encryption_type IS NOT NULL) AS VerschluesselteSpalten,
           (SELECT COUNT(*) FROM sys.computed_columns AS cc WHERE cc.object_id = t.object_id) AS BerechneteSpalten,
           (SELECT COUNT(*) FROM sys.triggers AS tr WHERE tr.parent_id = t.object_id) AS AnzahlTrigger,
           t.temporal_type_desc
    FROM Soll AS s
    LEFT JOIN sys.tables AS t ON t.name = s.Name AND t.schema_id = SCHEMA_ID(N'dbo')
    ORDER BY s.Name;

    -- O4: Objektinventar (ohne Unterobjekte wie Schluessel/Constraints/Trigger)
    SELECT N'O4 Objektinventar' AS Teil, SCHEMA_NAME(o.schema_id) AS SchemaName, o.type_desc, COUNT(*) AS Anzahl
    FROM sys.objects AS o
    WHERE o.is_ms_shipped = 0 AND o.parent_object_id = 0
    GROUP BY o.schema_id, o.type_desc
    ORDER BY SchemaName, o.type_desc;

    -- O5: Schemata (ohne Schemata fester Rollen) mit Besitzer und Objektzahl
    SELECT N'O5 Schema' AS Teil, s.name AS SchemaName, USER_NAME(s.principal_id) AS Besitzer,
           (SELECT COUNT(*) FROM sys.objects AS o WHERE o.schema_id = s.schema_id AND o.is_ms_shipped = 0) AS Objekte
    FROM sys.schemas AS s
    WHERE s.schema_id < 16384
    ORDER BY s.name;

    -- O6: Herkunft des Datenbank-Leserechts (Zusammenfassung; Einzelheiten 01a1 A3/A4)
    SELECT N'O6 Herkunft Leserecht' AS Teil,
           IS_ROLEMEMBER(N'db_datareader', USER_NAME(@benutzerId)) AS MitgliedDbDatareader,
           (SELECT COUNT(*) FROM sys.database_permissions AS p
            WHERE p.class = 0 AND p.permission_name = N'SELECT' AND p.state IN ('G', 'W')
              AND (p.grantee_principal_id = @benutzerId OR p.grantee_principal_id = DATABASE_PRINCIPAL_ID(N'public')
                   OR IS_ROLEMEMBER(USER_NAME(p.grantee_principal_id), USER_NAME(@benutzerId)) = 1)) AS GrantSelectAufDatenbank,
           (SELECT COUNT(*) FROM sys.database_permissions AS p
            WHERE p.class IN (1, 3) AND p.permission_name = N'SELECT' AND p.state IN ('G', 'W')
              AND (p.grantee_principal_id = @benutzerId OR p.grantee_principal_id = DATABASE_PRINCIPAL_ID(N'public')
                   OR IS_ROLEMEMBER(USER_NAME(p.grantee_principal_id), USER_NAME(@benutzerId)) = 1)) AS GrantSelectObjektOderSchema;

    /* ---------- Kontextwechsel (bestaetigt, mit Cookie) ---------- */
    EXECUTE AS LOGIN = @login WITH COOKIE INTO @cookie;
    SET @kontextGewechselt = 1;
    IF NOT (SUSER_SNAME() = @login AND SUSER_SID() = @loginSid AND ORIGINAL_LOGIN() = @ursprungsLogin)
        THROW 50011, N'Kontextwechsel nicht bestaetigt.', 1;
    SELECT N'K Kontextwechsel' AS Teil, N'BESTAETIGT' AS Status, SUSER_SNAME() AS Kontext,
           ORIGINAL_LOGIN() AS Ursprung;

    /* ---------- Teil R: effektive Objektrechte aus Sicht des Logins (E3) ---------- */

    -- R1: je Soll-Tabelle effektives SELECT, Spalten ohne SELECT, alle effektiven Objektrechte
    WITH Soll (Name) AS (
        SELECT v.Name FROM (VALUES
            (N'Heft'), (N'HeftEintrag'), (N'HeftEintragTyp'), (N'HilfeHinweis'), (N'HilfeSchritt'),
            (N'HilfeThema'), (N'Inhaltseinheit'), (N'Inhaltstyp'), (N'OcrPruefentscheidung'),
            (N'OrdinataOcrKontrolle'), (N'Quelle'), (N'SeitenMapping'), (N'SeitenOCR')) AS v (Name)
    )
    SELECT N'R1 Soll-Tabelle effektiv' AS Teil, s.Name,
           HAS_PERMS_BY_NAME(N'dbo.' + QUOTENAME(s.Name), N'OBJECT', N'SELECT') AS SelectEffektiv,
           (SELECT COUNT(*) FROM sys.columns AS c
            WHERE c.object_id = OBJECT_ID(N'dbo.' + QUOTENAME(s.Name))) AS SichtbareSpalten,
           (SELECT COUNT(*) FROM sys.columns AS c
            WHERE c.object_id = OBJECT_ID(N'dbo.' + QUOTENAME(s.Name))
              AND COALESCE(HAS_PERMS_BY_NAME(N'dbo.' + QUOTENAME(s.Name), N'OBJECT', N'SELECT',
                                             c.name, N'COLUMN'), 0) <> 1) AS SpaltenOhneSelect,
           r.EffektiveObjektrechte
    FROM Soll AS s
    OUTER APPLY (SELECT STRING_AGG(CAST(p.permission_name AS nvarchar(max)), N', ') AS EffektiveObjektrechte
                 FROM sys.fn_my_permissions(N'dbo.' + QUOTENAME(s.Name), N'OBJECT') AS p
                 WHERE p.subentity_name = N'') AS r
    ORDER BY s.Name;

    -- R2: effektiv lesbare Objekte AUSSERHALB der Soll-Tabellen (= Gegenstand der Einengung E3)
    WITH Soll (Name) AS (
        SELECT v.Name FROM (VALUES
            (N'Heft'), (N'HeftEintrag'), (N'HeftEintragTyp'), (N'HilfeHinweis'), (N'HilfeSchritt'),
            (N'HilfeThema'), (N'Inhaltseinheit'), (N'Inhaltstyp'), (N'OcrPruefentscheidung'),
            (N'OrdinataOcrKontrolle'), (N'Quelle'), (N'SeitenMapping'), (N'SeitenOCR')) AS v (Name)
    )
    SELECT TOP (200) N'R2 Lesbar ausserhalb Soll' AS Teil,
           SCHEMA_NAME(o.schema_id) + N'.' + o.name AS Objekt, o.type_desc, COUNT(*) OVER () AS GesamtZeilen
    FROM sys.objects AS o
    WHERE o.is_ms_shipped = 0
      AND o.type IN ('U', 'V', 'IF', 'TF', 'FT', 'SN')
      AND NOT (o.schema_id = SCHEMA_ID(N'dbo') AND o.type = 'U'
               AND EXISTS (SELECT 1 FROM Soll AS s WHERE s.Name = o.name))
      AND HAS_PERMS_BY_NAME(QUOTENAME(SCHEMA_NAME(o.schema_id)) + N'.' + QUOTENAME(o.name),
                            N'OBJECT', N'SELECT') = 1
    ORDER BY Objekt;

    /* ---------- Teil T: Laufzeit der Identitaetsabfrage (E2), 10 Wiederholungen ---------- */
    WHILE @i < 10
    BEGIN
        SET @t0 = SYSDATETIME();
        SELECT @vServer = @@SERVERNAME, @vDb = DB_NAME(), @vAnm = SUSER_SNAME(), @vUrsp = ORIGINAL_LOGIN(),
               @vId = d.database_id, @vGuid = CONVERT(varchar(36), rs.database_guid), @vErst = d.create_date
        FROM sys.databases AS d
        LEFT JOIN sys.database_recovery_status AS rs ON rs.database_id = d.database_id
        WHERE d.database_id = DB_ID();
        SET @dauer = DATEDIFF(microsecond, @t0, SYSDATETIME());
        SET @min = CASE WHEN @min IS NULL OR @dauer < @min THEN @dauer ELSE @min END;
        SET @max = CASE WHEN @max IS NULL OR @dauer > @max THEN @dauer ELSE @max END;
        SET @summe = @summe + @dauer;
        SET @i = @i + 1;
    END;
    SELECT N'T1 Identitaetsabfrage' AS Teil, @i AS Wiederholungen, @min AS MinMikrosekunden,
           @summe / NULLIF(@i, 0) AS MittelMikrosekunden, @max AS MaxMikrosekunden,
           CASE WHEN @vGuid IS NULL THEN N'GUID im Login-Kontext NICHT sichtbar' ELSE N'GUID sichtbar' END AS GuidSichtbarkeit,
           N'serverseitig; ohne Verbindungsaufbau, Netzwerk, Client' AS Hinweis;

    /* ---------- Rueckkehr in den Ausgangskontext ---------- */
    REVERT WITH COOKIE = @cookie;
    SET @kontextGewechselt = 0;
END TRY
BEGIN CATCH
    SET @meldung = ERROR_MESSAGE();
    SET @nummer = ERROR_NUMBER();
    IF @kontextGewechselt = 1
    BEGIN
        BEGIN TRY
            REVERT WITH COOKIE = @cookie;
            SET @kontextGewechselt = 0;
        END TRY
        BEGIN CATCH
            SET @meldung = @meldung + N' | REVERT fehlgeschlagen: ' + ERROR_MESSAGE();
        END CATCH
    END
    SELECT N'F Fehler' AS Teil, @nummer AS Nummer, @meldung AS Meldung;
END CATCH;

/* ---------- Z: Pruefung des Ausgangskontexts nach REVERT ---------- */
SELECT N'Z ABSCHLUSS' AS Teil,
       CASE WHEN @kontextGewechselt = 0
                 AND SUSER_SNAME() = @ausgangsLogin AND SUSER_SID() = @ausgangsSid
                 AND ORIGINAL_LOGIN() = @ursprungsLogin
                 AND s.original_security_id = @sitzungOrigSid AND s.security_id = s.original_security_id
            THEN N'KONTEXT_WIEDERHERGESTELLT'
            ELSE N'KONTEXT_NICHT_BESTAETIGT - Abfragefenster sofort schliessen' END AS Status,
       CASE WHEN @kontextGewechselt = 0 THEN N'nein' ELSE N'JA - REVERT nicht bestaetigt' END AS KontextNochGewechselt,
       SUSER_SNAME() AS AktuellerKontext, @ausgangsLogin AS Ausgangskontext, ORIGINAL_LOGIN() AS Ursprungsanmeldung,
       CASE WHEN SUSER_SID() = @ausgangsSid THEN N'gleich' ELSE N'ABWEICHEND/UNBEKANNT' END AS KontextSidZuBeginn,
       CASE WHEN s.security_id = s.original_security_id THEN N'gleich' ELSE N'ABWEICHEND/UNBEKANNT' END AS SitzungsSid
FROM (SELECT 1 AS Zeile) AS z
LEFT JOIN sys.dm_exec_sessions AS s ON s.session_id = @@SPID;
