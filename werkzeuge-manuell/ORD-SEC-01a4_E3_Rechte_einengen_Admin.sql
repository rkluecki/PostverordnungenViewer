/*
 * ORD-SEC-01a.4 - E3: Objektbezogenes Leserechteprofil fuer Ordinata_Pruefung
 * ===========================================================================
 * Art:      RECHTEAENDERUNG (nur Rechte und Rollenmitgliedschaften des Benutzers Ordinata_Pruefung in
 *           QuellenDB). Keine Daten-, Schema- oder Serveraenderung, keine Aenderung an public.
 *           Ausfuehrung nur nach ausdruecklicher Freigabe (F4). Rueckgaengig mit
 *           ORD-SEC-01a4_E3_Ruecknahme_Admin.sql.
 * Grundlage: Erhebung 07.12.2026 (Erhebung_20261207_071020.md):
 *   - Leserecht stammt allein aus db_datareader (O6, A3); 13 Soll-Tabellen sind dbo-Tabellen (O2, R1).
 *   - 23 weitere Tabellen sind lesbar (R2) -> entfallen mit db_datareader.
 *   - 25 Verstoesse (C):
 *       18 = Rechte auf den Schemata db_datareader/db_denydatawriter (je 9, u. a. CONTROL, ALTER,
 *            CREATE SEQUENCE). Ursache: Mitglieder einer Rolle, die ein Schema besitzt, erhalten dessen
 *            Besitzerrechte (A5). Nicht per DENY behebbar -> Austritt aus beiden Rollen.
 *            Der Schreibschutz von db_denydatawriter wird inhaltsgleich durch
 *            DENY INSERT, UPDATE, DELETE ON DATABASE ersetzt.
 *        7 = EXECUTE auf die 6 Diagramm-Prozeduren und dbo.fn_diagramobjects ueber public (A4).
 *            public bleibt unveraendert; gezieltes DENY EXECUTE nur fuer Ordinata_Pruefung.
 * Ablauf:   Ein Batch, eine Transaktion. Vorabpruefung wie ORD-SEC-01a1 (V), Ausgangszustand (S),
 *           Aenderung (E), Pruefung im Kontext des Logins (P, mit Cookie). Jede Abweichung -> ROLLBACK.
 *           COMMIT nur, wenn alle Pruefungen OK und der Kontext wiederhergestellt ist.
 *           Bedienung ueber ORD-SEC-01a4_Erhebung_ausfuehren.ps1 -Modus E3 (fuehrt danach 01a1 und
 *           01a4 zur Kontrolle aus).
 */

USE QuellenDB;

SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 10000;

/* ---------- Festlegungen ---------- */
DECLARE @login               sysname       = N'Ordinata_Pruefung';
DECLARE @erwarteteDatenbank  sysname       = N'QuellenDB';
DECLARE @erwarteterServer    sysname       = N'<SERVERNAME_AUS_KONFIGURATION>';
DECLARE @erwarteteGuid       varchar(36)   = '<DB_GUID_AUS_KONFIGURATION>';
DECLARE @erwartetErstellt    varchar(30)   = '<ERSTELLT_AM_AUS_KONFIGURATION yyyy-mm-ddThh:mi:ss.mmm>';

DECLARE @ausgangsLogin       sysname       = SUSER_SNAME();
DECLARE @ausgangsSid         varbinary(85) = SUSER_SID();
DECLARE @ursprungsLogin      sysname       = ORIGINAL_LOGIN();
DECLARE @sitzungOrigSid      varbinary(85);
DECLARE @sitzungAktSid       varbinary(85);
SELECT @sitzungOrigSid = s.original_security_id, @sitzungAktSid = s.security_id
FROM sys.dm_exec_sessions AS s WHERE s.session_id = @@SPID;
DECLARE @cookie              varbinary(8000);
DECLARE @kontextGewechselt   bit           = 0;
DECLARE @loginSid            varbinary(85);
DECLARE @benutzerId          int;
DECLARE @meldung             nvarchar(2048);
DECLARE @nummer              int;
DECLARE @festgeschrieben     bit           = 0;

DECLARE @soll TABLE (Name sysname PRIMARY KEY);
INSERT INTO @soll (Name) VALUES
    (N'Heft'), (N'HeftEintrag'), (N'HeftEintragTyp'), (N'HilfeHinweis'), (N'HilfeSchritt'), (N'HilfeThema'),
    (N'Inhaltseinheit'), (N'Inhaltstyp'), (N'OcrPruefentscheidung'), (N'OrdinataOcrKontrolle'), (N'Quelle'),
    (N'SeitenMapping'), (N'SeitenOCR');
DECLARE @diagramm TABLE (Name sysname PRIMARY KEY);
INSERT INTO @diagramm (Name) VALUES
    (N'sp_helpdiagrams'), (N'sp_helpdiagramdefinition'), (N'sp_creatediagram'), (N'sp_renamediagram'),
    (N'sp_alterdiagram'), (N'sp_dropdiagram'), (N'fn_diagramobjects');
DECLARE @pruefung TABLE (Nr int, Pruefung nvarchar(200), Ergebnis nvarchar(20));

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
    SELECT @loginSid = sp.sid FROM sys.server_principals AS sp
    WHERE sp.name = @login AND sp.type = 'S' AND sp.is_disabled = 0;
    IF @loginSid IS NULL
        THROW 50008, N'Login nicht gefunden, kein SQL-Login oder deaktiviert.', 1;
    SELECT @benutzerId = dp.principal_id FROM sys.database_principals AS dp WHERE dp.sid = @loginSid;
    IF @benutzerId IS NULL OR USER_NAME(@benutzerId) <> N'Ordinata_Pruefung'
        THROW 50009, N'Datenbankbenutzer Ordinata_Pruefung zum Login nicht gefunden.', 1;
    IF IS_SRVROLEMEMBER(N'sysadmin') <> 1 AND IS_MEMBER(N'db_owner') <> 1
        THROW 50010, N'Ausfuehrender Administrator benoetigt sysadmin oder db_owner.', 1;

    /* ---------- S: Ausgangszustand muss dem Erhebungsstand entsprechen ---------- */
    IF IS_ROLEMEMBER(N'db_datareader', N'Ordinata_Pruefung') <> 1
       OR IS_ROLEMEMBER(N'db_denydatawriter', N'Ordinata_Pruefung') <> 1
        THROW 50020, N'Ausgangszustand weicht ab (db_datareader/db_denydatawriter). E3 bereits angewendet?', 1;
    IF EXISTS (SELECT 1 FROM sys.database_role_members AS m
               JOIN sys.database_principals AS r ON r.principal_id = m.role_principal_id
               WHERE m.member_principal_id = @benutzerId AND r.name NOT IN (N'db_datareader', N'db_denydatawriter'))
        THROW 50021, N'Ausgangszustand weicht ab: weitere Rollenmitgliedschaft.', 1;
    IF EXISTS (SELECT 1 FROM sys.database_permissions AS p
               WHERE p.grantee_principal_id = @benutzerId
                 AND NOT (p.class = 0 AND p.permission_name = N'CONNECT' AND p.state = 'G'))
        THROW 50022, N'Ausgangszustand weicht ab: weitere explizite Rechte des Benutzers.', 1;
    IF (SELECT COUNT(*) FROM @soll AS s WHERE OBJECT_ID(N'dbo.' + QUOTENAME(s.Name), N'U') IS NOT NULL) <> 13
        THROW 50023, N'Nicht alle 13 Soll-Tabellen existieren als dbo-Tabellen.', 1;
    IF (SELECT COUNT(*) FROM @diagramm AS g WHERE OBJECT_ID(N'dbo.' + QUOTENAME(g.Name)) IS NOT NULL) <> 7
        THROW 50024, N'Diagramm-Objekte weichen vom Erhebungsstand ab.', 1;

    SELECT N'V Vorabpruefung' AS Teil, N'OK' AS Status, DB_NAME() AS Datenbank, @login AS GeprueftesLogin;

    /* ---------- E: Aenderung in einer Transaktion ---------- */
    BEGIN TRANSACTION;

    GRANT SELECT ON OBJECT::dbo.Heft                 TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.HeftEintrag          TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.HeftEintragTyp       TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.HilfeHinweis         TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.HilfeSchritt         TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.HilfeThema           TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.Inhaltseinheit       TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.Inhaltstyp           TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.OcrPruefentscheidung TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.OrdinataOcrKontrolle TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.Quelle               TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.SeitenMapping        TO Ordinata_Pruefung;
    GRANT SELECT ON OBJECT::dbo.SeitenOCR            TO Ordinata_Pruefung;

    -- inhaltsgleicher Ersatz fuer db_denydatawriter (vor dem Rollenaustritt, keine Luecke)
    DENY INSERT, UPDATE, DELETE ON DATABASE::QuellenDB TO Ordinata_Pruefung;

    -- Diagramm-Objekte: public bleibt unveraendert, Verweigerung nur fuer Ordinata_Pruefung
    DENY EXECUTE ON OBJECT::dbo.sp_helpdiagrams          TO Ordinata_Pruefung;
    DENY EXECUTE ON OBJECT::dbo.sp_helpdiagramdefinition TO Ordinata_Pruefung;
    DENY EXECUTE ON OBJECT::dbo.sp_creatediagram         TO Ordinata_Pruefung;
    DENY EXECUTE ON OBJECT::dbo.sp_renamediagram         TO Ordinata_Pruefung;
    DENY EXECUTE ON OBJECT::dbo.sp_alterdiagram          TO Ordinata_Pruefung;
    DENY EXECUTE ON OBJECT::dbo.sp_dropdiagram           TO Ordinata_Pruefung;
    DENY EXECUTE ON OBJECT::dbo.fn_diagramobjects        TO Ordinata_Pruefung;

    ALTER ROLE db_datareader     DROP MEMBER Ordinata_Pruefung;
    ALTER ROLE db_denydatawriter DROP MEMBER Ordinata_Pruefung;

    SELECT N'E Aenderung' AS Teil, N'13 x GRANT SELECT; DENY INSERT/UPDATE/DELETE ON DATABASE; 7 x DENY EXECUTE; '
           + N'Austritt db_datareader und db_denydatawriter (Transaktion offen)' AS Status;

    /* ---------- P: Pruefung im Kontext des Logins (Cookie) ---------- */
    EXECUTE AS LOGIN = @login WITH COOKIE INTO @cookie;
    SET @kontextGewechselt = 1;
    IF NOT (SUSER_SNAME() = @login AND SUSER_SID() = @loginSid AND ORIGINAL_LOGIN() = @ursprungsLogin)
        THROW 50011, N'Kontextwechsel nicht bestaetigt.', 1;

    INSERT INTO @pruefung (Nr, Pruefung, Ergebnis)
    SELECT 1, N'SELECT auf alle 13 Soll-Tabellen',
           CASE WHEN (SELECT COUNT(*) FROM @soll AS s
                      WHERE HAS_PERMS_BY_NAME(N'dbo.' + QUOTENAME(s.Name), N'OBJECT', N'SELECT') = 1) = 13
                THEN N'OK' ELSE N'FEHLER' END
    UNION ALL
    SELECT 2, N'kein SELECT auf Datenbankebene',
           CASE WHEN COALESCE(HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'SELECT'), 1) = 0 THEN N'OK' ELSE N'FEHLER' END
    UNION ALL
    SELECT 3, N'kein INSERT/UPDATE/DELETE auf Datenbank und Soll-Tabellen',
           CASE WHEN COALESCE(HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'INSERT'), 1) = 0
                 AND COALESCE(HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'UPDATE'), 1) = 0
                 AND COALESCE(HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'DELETE'), 1) = 0
                 AND NOT EXISTS (SELECT 1 FROM @soll AS s
                                 WHERE COALESCE(HAS_PERMS_BY_NAME(N'dbo.' + QUOTENAME(s.Name), N'OBJECT', N'INSERT'), 1) <> 0
                                    OR COALESCE(HAS_PERMS_BY_NAME(N'dbo.' + QUOTENAME(s.Name), N'OBJECT', N'UPDATE'), 1) <> 0
                                    OR COALESCE(HAS_PERMS_BY_NAME(N'dbo.' + QUOTENAME(s.Name), N'OBJECT', N'DELETE'), 1) <> 0)
                THEN N'OK' ELSE N'FEHLER' END
    UNION ALL
    SELECT 4, N'keine Mitgliedschaft db_datareader/db_denydatawriter',
           CASE WHEN COALESCE(IS_ROLEMEMBER(N'db_datareader'), 1) = 0 AND COALESCE(IS_ROLEMEMBER(N'db_denydatawriter'), 1) = 0
                THEN N'OK' ELSE N'FEHLER' END
    UNION ALL
    SELECT 5, N'keine Rechte auf Schemata db_datareader/db_denydatawriter',
           CASE WHEN COALESCE(HAS_PERMS_BY_NAME(N'db_datareader', N'SCHEMA', N'CONTROL'), 0) = 0
                 AND COALESCE(HAS_PERMS_BY_NAME(N'db_datareader', N'SCHEMA', N'CREATE SEQUENCE'), 0) = 0
                 AND COALESCE(HAS_PERMS_BY_NAME(N'db_denydatawriter', N'SCHEMA', N'CONTROL'), 0) = 0
                 AND COALESCE(HAS_PERMS_BY_NAME(N'db_denydatawriter', N'SCHEMA', N'CREATE SEQUENCE'), 0) = 0
                THEN N'OK' ELSE N'FEHLER' END
    UNION ALL
    SELECT 6, N'kein EXECUTE auf die 7 Diagramm-Objekte',
           CASE WHEN NOT EXISTS (SELECT 1 FROM @diagramm AS g
                                 WHERE COALESCE(HAS_PERMS_BY_NAME(N'dbo.' + QUOTENAME(g.Name), N'OBJECT', N'EXECUTE'), 1) <> 0)
                THEN N'OK' ELSE N'FEHLER' END
    UNION ALL
    SELECT 7, N'keine weiteren lesbaren Objekte (wie 01a4 R2)',
           CASE WHEN NOT EXISTS (SELECT 1 FROM sys.objects AS o
                                 WHERE o.is_ms_shipped = 0 AND o.type IN ('U', 'V', 'IF', 'TF', 'FT', 'SN')
                                   AND NOT (o.schema_id = SCHEMA_ID(N'dbo') AND o.type = 'U'
                                            AND o.name IN (SELECT s.Name FROM @soll AS s))
                                   AND HAS_PERMS_BY_NAME(QUOTENAME(SCHEMA_NAME(o.schema_id)) + N'.' + QUOTENAME(o.name),
                                                         N'OBJECT', N'SELECT') = 1)
                THEN N'OK' ELSE N'FEHLER' END;

    REVERT WITH COOKIE = @cookie;
    SET @kontextGewechselt = 0;
    IF NOT (SUSER_SNAME() = @ausgangsLogin AND SUSER_SID() = @ausgangsSid)
        THROW 50012, N'Ausgangskontext nach REVERT nicht bestaetigt.', 1;

    SELECT N'P Pruefung' AS Teil, Nr, Pruefung, Ergebnis FROM @pruefung ORDER BY Nr;
    IF EXISTS (SELECT 1 FROM @pruefung WHERE Ergebnis <> N'OK') OR (SELECT COUNT(*) FROM @pruefung) <> 7
        THROW 50030, N'Pruefung nach Aenderung fehlgeschlagen - ROLLBACK.', 1;

    COMMIT TRANSACTION;
    SET @festgeschrieben = 1;
    SELECT N'E Ergebnis' AS Teil, N'E3 FESTGESCHRIEBEN' AS Status;
END TRY
BEGIN CATCH
    SET @meldung = ERROR_MESSAGE();
    SET @nummer = ERROR_NUMBER();
    IF @@TRANCOUNT > 0
        ROLLBACK TRANSACTION;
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
    SELECT N'F Fehler' AS Teil, @nummer AS Nummer, @meldung AS Meldung,
           N'Keine Aenderung festgeschrieben (ROLLBACK)' AS Folge;
END CATCH;

/* ---------- Z: Abschluss ---------- */
SELECT N'Z ABSCHLUSS' AS Teil,
       CASE WHEN @kontextGewechselt = 0
                 AND SUSER_SNAME() = @ausgangsLogin AND SUSER_SID() = @ausgangsSid
                 AND ORIGINAL_LOGIN() = @ursprungsLogin
                 AND s.original_security_id = @sitzungOrigSid AND s.security_id = s.original_security_id
            THEN N'KONTEXT_WIEDERHERGESTELLT'
            ELSE N'KONTEXT_NICHT_BESTAETIGT - Sitzung sofort schliessen' END AS Status,
       CASE WHEN @festgeschrieben = 1 THEN N'E3 festgeschrieben' ELSE N'nicht festgeschrieben' END AS Aenderung,
       @@TRANCOUNT AS OffeneTransaktionen,
       SUSER_SNAME() AS AktuellerKontext, @ausgangsLogin AS Ausgangskontext, ORIGINAL_LOGIN() AS Ursprungsanmeldung
FROM (SELECT 1 AS Zeile) AS z
LEFT JOIN sys.dm_exec_sessions AS s ON s.session_id = @@SPID;
