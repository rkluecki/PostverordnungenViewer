/*
 * ORD-SEC-01a.1 - Administrative Referenzpruefung der Rechte der Ordinata-Leseanmeldung
 * ===================================================================================
 * Art:      AUSSCHLIESSLICH LESEND. Keine Daten-, Schema-, Rechte- oder Konfigurationsaenderung.
 *           Sitzungszustand wird veraendert durch: USE, SET LOCK_TIMEOUT, SET NOCOUNT,
 *           EXECUTE AS ... WITH COOKIE und REVERT WITH COOKIE (nur diese Sitzung).
 * Ausgabe:  Interne Pruefdaten (Login-, Rollen-, Objekt- und Rechtenamen). Keine Fachdaten, keine
 *           Passwoerter, keine Passwort-Hashes, keine Schluesselwerte. Die Datenbank-GUID wird nur
 *           verglichen und nicht ausgegeben. Ausgabe nicht weitergeben, nur intern ablegen.
 * Wer/Wo:   Administrator (sysadmin oder IMPERSONATE auf dem Login) in SSMS. Ob auf der produktiven
 *           Instanz ausgefuehrt wird, entscheidet der Auftraggeber (E2). Nicht automatisiert ausfuehren.
 *
 * VERBINDLICHER ABLAUF (Sitzungskontext, A01)
 *   1. In SSMS eine NEUE, DEDIZIERTE Abfragesitzung oeffnen ("Neue Abfrage"). Keine offene Transaktion,
 *      kein vorheriges EXECUTE AS in dieser Sitzung. Das Skript prueft dies und bricht sonst ab.
 *   2. Empfohlen: Abfrage > Abfrageoptionen > Ausfuehrung > Ausfuehrungstimeout auf z. B. 120 s setzen.
 *      Das ist ein CLIENTSEITIGER Abbruch (siehe Laufzeit unten).
 *   3. Die Platzhalter im Abschnitt "Festlegungen" aus der externen Ordinata-Konfiguration eintragen
 *      (db.guid, Erstellungsdatum, erwarteter Servername). Ohne Eintrag bricht das Skript ab.
 *   4. Das GESAMTE Skript als EINEN Batch ausfuehren (F5, nichts markieren). Es enthaelt bewusst kein GO.
 *   5. Letzte Ergebniszeile "Z ABSCHLUSS" pruefen:
 *        KONTEXT_WIEDERHERGESTELLT  -> Ergebnisse auswerten (gibt es eine Zeile "F Fehler", sind
 *                                      sie unvollstaendig); danach Fenster schliessen.
 *        jede andere Ausgabe ODER die Zeile fehlt (Abbruch, Timeout, Verbindungsfehler, Fehler der
 *        Schwere >= 20, Kompilierfehler) -> die Wiederherstellung ist NICHT bestaetigt:
 *        Abfragefenster SOFORT schliessen (Sitzung trennen), in dieser Sitzung nichts weiter ausfuehren.
 *   Hinweis: TRY/CATCH stellt den Kontext nur bei abfangbaren Fehlern wieder her. Ein Abbruch durch den
 *   Client (Abbrechen, Ausfuehrungstimeout, Verbindungsverlust) beendet den Batch ohne CATCH; dann
 *   bleibt der Kontext bis zum Schliessen der Sitzung gewechselt. Deshalb Schritt 5.
 *
 * LAUFZEIT (A03)
 *   - SET LOCK_TIMEOUT 10000 begrenzt nur Wartezeiten auf Sperren (10 s je Anweisung), NICHT die
 *     Ausfuehrungszeit. Ein serverseitiges Zeitlimit fuer eine Abfrage bietet T-SQL nicht zuverlaessig.
 *   - Das JDBC-Zeitlimit von Ordinata (30 s) gilt in SSMS NICHT; Ersatz ist nur der clientseitige
 *     Ausfuehrungstimeout (Schritt 2), der einen Abbruch mit Folge Schritt 5 ausloest.
 *   - Gemessen wird die SERVERSEITIGE Laufzeit (SYSDATETIME vor/nach) der Ordinata-Rechteabfrage (C).
 *     Nicht gemessen: Verbindungsaufbau, TLS, Anmeldung, Identitaetspruefung, Netzwerk und
 *     Client-Verarbeitung. Die Gesamtlaufzeit je Ordinata-Verbindung ist daher groesser und nur in der
 *     Anwendung messbar.
 *   - Ausgaben sind begrenzt (TOP); Gesamtzahlen werden jeweils mit ausgegeben.
 *
 * AUSWERTUNG (A02) - je Quelle nur die genannten Schluesse
 *   A (Katalog): zeigt EXPLIZITE Zeilen (GRANT, GRANT_WITH_GRANT_OPTION, DENY) und Mitgliedschaften,
 *     getrennt nach Weg (direkt / ueber Rolle / public). Keine effektiven Rechte: Implizite Rechte fester
 *     Rollen, Besitz und Hierarchie (z. B. CONTROL schliesst Unterrechte ein) stehen NICHT als Zeilen
 *     im Katalog; DENY-Zeilen sind Verweigerungen, keine Rechte. Zulaessig: "es existiert eine explizite
 *     Vergabe/Mitgliedschaft/Besitz X". Nicht zulaessig: "X ist effektiv wirksam" oder "fehlt die
 *     Zeile, fehlt das Recht".
 *   B (fn_my_permissions im Kontext des Logins): EFFEKTIVE Rechte auf SERVER- und DATABASE-Ebene
 *     (einschliesslich Rollen, fester Rollen, Besitz, DENY). Zulaessig: Jedes Recht aus B1/B2
 *     ausserhalb des Minimalprofils muss in C als "VERSTOSS SERVER ..." bzw. "VERSTOSS DATABASE ..."
 *     erscheinen; sonst ist die Ordinata-Pruefung fuer diesen Fall fehlerhaft. B3 zeigt, wie viele
 *     Objekte der Login sieht (Sichtbarkeitsgrenze von C).
 *   C (Ordinata-Rechteabfrage, textgleich mit EffektiveRechte.ABFRAGE): Zulaessig: Verstoesse = 0 und
 *     Unbestimmt = 0 bedeuten "innerhalb der von Ordinata geprueften Klassen und der fuer den Login
 *     sichtbaren Objekte kein Recht ausserhalb des Profils". NICHT zulaessig: Schluss auf vollstaendige
 *     Rechteabdeckung oder auf einen erfolgreichen Anwendungsstart (der zusaetzlich Zugangsdaten,
 *     Zielidentitaet und Pfade prueft). UNBESTIMMT-Zeilen nennen Klasse/Objekt/Recht mit NULL-Ergebnis.
 *   A gegen C: Eine explizite GRANT-Zeile ausserhalb des Profils, die nicht durch einen DENY-Eintrag auf
 *     gleicher oder hoeherer Ebene aufgehoben ist, sollte in C erscheinen. Fehlt sie dort: klaeren
 *     (Sichtbarkeit, nicht gepruefte Klasse, Hierarchie) - nicht automatisch als Fehler werten.
 *   A6 (Abhaengigkeiten): nur katalogisierte Abhaengigkeiten. CLR-Code, dynamisches SQL, spaet
 *     gebundene Ziele und Synonymketten werden nicht vollstaendig aufgeloest.
 */

USE QuellenDB;

SET NOCOUNT ON;
SET LOCK_TIMEOUT 10000;

/* ---------- Festlegungen (einzige Stelle fuer Login und Ziel) ---------- */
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
DECLARE @start               datetime2(7);
DECLARE @ende                datetime2(7);
DECLARE @meldung             nvarchar(2048);
DECLARE @nummer              int;

BEGIN TRY
    /* ---------- V: Vorabpruefung von Ausgangskontext, Ziel und Login ---------- */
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
    SELECT @benutzerId = dp.principal_id FROM sys.database_principals AS dp WHERE dp.sid = @loginSid;
    IF @benutzerId IS NULL
        THROW 50009, N'Login ist in der Zieldatenbank keinem Benutzer zugeordnet.', 1;
    IF IS_SRVROLEMEMBER(N'sysadmin') <> 1 AND HAS_PERMS_BY_NAME(@login, N'LOGIN', N'IMPERSONATE') <> 1
        THROW 50010, N'Ausfuehrender Administrator darf den Login nicht annehmen (IMPERSONATE fehlt).', 1;

    SELECT N'V Vorabpruefung' AS Teil, N'OK' AS Status, @@SERVERNAME AS Server, DB_NAME() AS Datenbank,
           @ausgangsLogin AS Ausgangskontext, @login AS GeprueftesLogin;

    /* ---------- Teil A: Katalog (explizite Zeilen, Mitgliedschaften, Besitz) ---------- */

    -- A0: Ist der Login Besitzer der Datenbank (dbo)? Dann hat er alle Datenbankrechte.
    SELECT N'A0 Datenbankbesitz' AS Teil,
           CASE WHEN d.owner_sid = @loginSid THEN N'JA - Login ist dbo (alle Datenbankrechte)' ELSE N'nein' END AS Befund
    FROM sys.databases AS d WHERE d.database_id = DB_ID();

    -- A1: Serverrollen, rekursiv, mit Weg; feste Rollen haben implizite Rechte (nicht in A2 sichtbar)
    WITH SRollen AS (
        SELECT m.role_principal_id AS RolleId, CAST(N'direkt' AS nvarchar(1000)) AS Weg, 1 AS Ebene
        FROM sys.server_role_members AS m
        WHERE m.member_principal_id = @loginId
        UNION ALL
        SELECT m.role_principal_id, CAST(r.Weg + N' > ' + rp.name COLLATE DATABASE_DEFAULT AS nvarchar(1000)), r.Ebene + 1
        FROM sys.server_role_members AS m
        JOIN SRollen AS r ON m.member_principal_id = r.RolleId
        JOIN sys.server_principals AS rp ON rp.principal_id = r.RolleId
    )
    SELECT N'A1 Serverrolle' AS Teil, sp.name AS Rolle, sp.is_fixed_role AS FesteRolle, r.Weg, r.Ebene
    FROM SRollen AS r JOIN sys.server_principals AS sp ON sp.principal_id = r.RolleId
    ORDER BY r.Ebene, sp.name;

    -- A2: explizite Serverzeilen (GRANT/DENY) fuer Login, seine Serverrollen (rekursiv) und public
    WITH SRollen AS (
        SELECT m.role_principal_id AS RolleId
        FROM sys.server_role_members AS m WHERE m.member_principal_id = @loginId
        UNION ALL
        SELECT m.role_principal_id
        FROM sys.server_role_members AS m JOIN SRollen AS r ON m.member_principal_id = r.RolleId
    )
    SELECT TOP (500) N'A2 Serverzeile' AS Teil, pr.name AS Empfaenger,
           CASE WHEN pr.principal_id = @loginId THEN N'direkt'
                WHEN pr.name = N'public' THEN N'public'
                ELSE N'ueber Serverrolle' END AS Weg,
           p.class_desc, p.permission_name, p.state_desc
    FROM sys.server_permissions AS p
    JOIN sys.server_principals AS pr ON pr.principal_id = p.grantee_principal_id
    WHERE pr.principal_id = @loginId OR pr.name = N'public'
       OR pr.principal_id IN (SELECT RolleId FROM SRollen)
    ORDER BY Weg, pr.name, p.class_desc, p.permission_name;

    -- A3: Datenbankrollen, rekursiv, mit Weg und Kennzeichen fester Rollen
    WITH DRollen AS (
        SELECT m.role_principal_id AS RolleId, CAST(N'direkt' AS nvarchar(1000)) AS Weg, 1 AS Ebene
        FROM sys.database_role_members AS m WHERE m.member_principal_id = @benutzerId
        UNION ALL
        SELECT m.role_principal_id, CAST(r.Weg + N' > ' + rp.name AS nvarchar(1000)), r.Ebene + 1
        FROM sys.database_role_members AS m
        JOIN DRollen AS r ON m.member_principal_id = r.RolleId
        JOIN sys.database_principals AS rp ON rp.principal_id = r.RolleId
    )
    SELECT N'A3 Datenbankrolle' AS Teil, dp.name AS Rolle, dp.is_fixed_role AS FesteRolle, r.Weg, r.Ebene
    FROM DRollen AS r JOIN sys.database_principals AS dp ON dp.principal_id = r.RolleId
    ORDER BY r.Ebene, dp.name;

    -- A4: explizite Datenbankzeilen aller Klassen einschliesslich Spalten (GRANT-/DENY-Zeilen getrennt)
    WITH DRollen AS (
        SELECT m.role_principal_id AS RolleId
        FROM sys.database_role_members AS m WHERE m.member_principal_id = @benutzerId
        UNION ALL
        SELECT m.role_principal_id
        FROM sys.database_role_members AS m JOIN DRollen AS r ON m.member_principal_id = r.RolleId
    ),
    Zeilen AS (
        SELECT g.name AS Empfaenger,
               CASE WHEN g.principal_id = @benutzerId THEN N'direkt'
                    WHEN g.name = N'public' THEN N'public'
                    ELSE N'ueber Datenbankrolle' END AS Weg,
               p.class_desc, p.permission_name, p.state_desc,
               CASE p.class WHEN 1 THEN OBJECT_SCHEMA_NAME(p.major_id) + N'.' + OBJECT_NAME(p.major_id)
                            WHEN 3 THEN SCHEMA_NAME(p.major_id)
                            WHEN 4 THEN USER_NAME(p.major_id)
                            ELSE CAST(p.major_id AS nvarchar(20)) END AS Objekt,
               CASE WHEN p.class = 1 AND p.minor_id > 0 THEN COL_NAME(p.major_id, p.minor_id) END AS Spalte
        FROM sys.database_permissions AS p
        JOIN sys.database_principals AS g ON g.principal_id = p.grantee_principal_id
        WHERE g.principal_id = @benutzerId OR g.name = N'public'
           OR g.principal_id IN (SELECT RolleId FROM DRollen)
    )
    SELECT TOP (500) N'A4 Datenbankzeile' AS Teil, z.*, COUNT(*) OVER () AS GesamtZeilen
    FROM Zeilen AS z
    ORDER BY z.state_desc, z.Weg, z.class_desc, z.Objekt, z.permission_name;

    -- A5: Besitz durch Benutzer ODER eine seiner Rollen (rekursiv): Schemata, Objekte (auch ueber
    --     Schemabesitz, wenn das Objekt keinen eigenen Besitzer hat), Rollen
    WITH DRollen AS (
        SELECT m.role_principal_id AS RolleId
        FROM sys.database_role_members AS m WHERE m.member_principal_id = @benutzerId
        UNION ALL
        SELECT m.role_principal_id
        FROM sys.database_role_members AS m JOIN DRollen AS r ON m.member_principal_id = r.RolleId
    ),
    Besitzer AS (
        SELECT @benutzerId AS Id UNION SELECT RolleId FROM DRollen
    )
    SELECT TOP (500) Teil, Art, Objekt, Besitzer, COUNT(*) OVER () AS GesamtZeilen
    FROM (
        SELECT N'A5 Besitz' AS Teil, N'Schema' AS Art, s.name AS Objekt, USER_NAME(s.principal_id) AS Besitzer
        FROM sys.schemas AS s WHERE s.principal_id IN (SELECT Id FROM Besitzer)
        UNION ALL
        SELECT N'A5 Besitz', N'Objekt', OBJECT_SCHEMA_NAME(o.object_id) + N'.' + o.name,
               USER_NAME(COALESCE(o.principal_id, s.principal_id))
        FROM sys.objects AS o JOIN sys.schemas AS s ON s.schema_id = o.schema_id
        WHERE o.is_ms_shipped = 0 AND COALESCE(o.principal_id, s.principal_id) IN (SELECT Id FROM Besitzer)
        UNION ALL
        SELECT N'A5 Besitz', N'Rolle', r.name, USER_NAME(r.owning_principal_id)
        FROM sys.database_principals AS r
        WHERE r.type IN ('R', 'A') AND r.owning_principal_id IN (SELECT Id FROM Besitzer)
    ) AS b
    ORDER BY Art, Objekt;

    -- A6: Indirekte Pfade mit erhoehtem Risiko: Module mit Verweisen in andere Datenbanken/Server,
    --     unaufgeloesten Verweisen sowie CLR-/erweiterte Module (begrenzte Ausgabe)
    SELECT TOP (200) N'A6 Abhaengigkeit' AS Teil, OBJECT_SCHEMA_NAME(o.object_id) + N'.' + o.name AS Modul,
           o.type_desc, d.referenced_server_name, d.referenced_database_name, d.referenced_schema_name,
           d.referenced_entity_name, d.is_ambiguous, COUNT(*) OVER () AS GesamtZeilen
    FROM sys.objects AS o
    LEFT JOIN sys.sql_expression_dependencies AS d ON d.referencing_id = o.object_id
    WHERE o.is_ms_shipped = 0
      AND (o.type IN ('PC', 'X', 'FS', 'FT', 'AF')
           OR d.referenced_server_name IS NOT NULL
           OR d.referenced_database_name IS NOT NULL
           OR (d.referencing_id IS NOT NULL AND d.referenced_id IS NULL))
    ORDER BY Modul;

    /* ---------- Kontextwechsel (bestaetigt, mit Cookie) ---------- */
    EXECUTE AS LOGIN = @login WITH COOKIE INTO @cookie;
    SET @kontextGewechselt = 1;
    IF NOT (SUSER_SNAME() = @login AND SUSER_SID() = @loginSid AND ORIGINAL_LOGIN() = @ursprungsLogin)
        THROW 50011, N'Kontextwechsel nicht bestaetigt.', 1;
    SELECT N'K Kontextwechsel' AS Teil, N'BESTAETIGT' AS Status, SUSER_SNAME() AS Kontext,
           ORIGINAL_LOGIN() AS Ursprung;

    /* ---------- Teil B: effektive Rechte aus Sicht des Logins ---------- */
    SELECT N'B1 Server effektiv' AS Teil, p.permission_name
    FROM sys.fn_my_permissions(NULL, N'SERVER') AS p ORDER BY p.permission_name;
    SELECT N'B2 Datenbank effektiv' AS Teil, p.permission_name
    FROM sys.fn_my_permissions(NULL, N'DATABASE') AS p ORDER BY p.permission_name;
    SELECT N'B3 Sichtbarkeit' AS Teil,
           (SELECT COUNT(*) FROM sys.objects WHERE is_ms_shipped = 0) AS SichtbareObjekte,
           (SELECT COUNT(*) FROM sys.database_recovery_status WHERE database_id = DB_ID()) AS GuidZeileSichtbar;

    /* ---------- Teil C: Ordinata-Rechteabfrage, textgleich, mit serverseitiger Laufzeit ---------- */
    SET @start = SYSDATETIME();

-- BEGINN EffektiveRechte.ABFRAGE (unveraendert; Gleichheit wird durch einen automatisierten Test geprueft)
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
;
-- ENDE EffektiveRechte.ABFRAGE

    SET @ende = SYSDATETIME();
    SELECT N'C Laufzeit' AS Teil, DATEDIFF(millisecond, @start, @ende) AS ServerseitigeMillisekunden,
           N'ohne Verbindungsaufbau, Anmeldung, Identitaetspruefung, Netzwerk, Client' AS Hinweis;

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
