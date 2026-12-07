/*
 * ORD-SEC-01a.4 - Ruecknahme von E3 (Wiederherstellung des Erhebungsstands vom 07.12.2026)
 * ======================================================================================
 * Art:      RECHTEAENDERUNG nur fuer den Benutzer Ordinata_Pruefung in QuellenDB. Stellt her:
 *           Mitglied in db_datareader und db_denydatawriter, als einziges explizites Recht CONNECT.
 *           Entfernt (REVOKE) die 13 GRANT SELECT, das DENY INSERT/UPDATE/DELETE ON DATABASE und die
 *           7 DENY EXECUTE aus ORD-SEC-01a4_E3_Rechte_einengen_Admin.sql. public bleibt unveraendert.
 * Ablauf:   wie E3: ein Batch, eine Transaktion, Vorabpruefung (V), Ausgangszustand = E3-Stand (S),
 *           Aenderung (R), Pruefung (P). Jede Abweichung -> ROLLBACK.
 *           Bedienung: ORD-SEC-01a4_Erhebung_ausfuehren.ps1 -Modus E3Ruecknahme.
 * Hinweis:  Ordinata in der Fassung ab ORD-SEC-01a.4 verweigert im Erhebungsstand den Start (Verstoesse).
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
DECLARE @loginSid            varbinary(85);
DECLARE @benutzerId          int;
DECLARE @meldung             nvarchar(2048);
DECLARE @nummer              int;
DECLARE @festgeschrieben     bit           = 0;

BEGIN TRY
    /* ---------- V: Vorabpruefung ---------- */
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
    WHERE sp.name = @login AND sp.type = 'S';
    IF @loginSid IS NULL
        THROW 50008, N'Login nicht gefunden oder kein SQL-Login.', 1;
    SELECT @benutzerId = dp.principal_id FROM sys.database_principals AS dp WHERE dp.sid = @loginSid;
    IF @benutzerId IS NULL OR USER_NAME(@benutzerId) <> N'Ordinata_Pruefung'
        THROW 50009, N'Datenbankbenutzer Ordinata_Pruefung zum Login nicht gefunden.', 1;
    IF IS_SRVROLEMEMBER(N'sysadmin') <> 1 AND IS_MEMBER(N'db_owner') <> 1
        THROW 50010, N'Ausfuehrender Administrator benoetigt sysadmin oder db_owner.', 1;

    /* ---------- S: Ausgangszustand muss dem E3-Stand entsprechen ---------- */
    IF EXISTS (SELECT 1 FROM sys.database_role_members AS m WHERE m.member_principal_id = @benutzerId)
        THROW 50020, N'Ausgangszustand ist nicht der E3-Stand (Rollenmitgliedschaft vorhanden).', 1;
    IF (SELECT COUNT(*) FROM sys.database_permissions AS p
        WHERE p.grantee_principal_id = @benutzerId AND p.class = 1 AND p.minor_id = 0
          AND p.permission_name = N'SELECT' AND p.state = 'G') <> 13
       OR (SELECT COUNT(*) FROM sys.database_permissions AS p
           WHERE p.grantee_principal_id = @benutzerId AND p.class = 0 AND p.state = 'D'
             AND p.permission_name IN (N'INSERT', N'UPDATE', N'DELETE')) <> 3
       OR (SELECT COUNT(*) FROM sys.database_permissions AS p
           WHERE p.grantee_principal_id = @benutzerId AND p.class = 1
             AND p.permission_name = N'EXECUTE' AND p.state = 'D') <> 7
       OR (SELECT COUNT(*) FROM sys.database_permissions AS p WHERE p.grantee_principal_id = @benutzerId) <> 1 + 13 + 3 + 7
        THROW 50021, N'Ausgangszustand ist nicht der E3-Stand (explizite Rechte weichen ab).', 1;

    SELECT N'V Vorabpruefung' AS Teil, N'OK' AS Status, DB_NAME() AS Datenbank, @login AS GeprueftesLogin;

    /* ---------- R: Ruecknahme in einer Transaktion ---------- */
    BEGIN TRANSACTION;

    -- zuerst Schutz und Leserecht wie im Erhebungsstand herstellen, dann E3-Zeilen entfernen
    ALTER ROLE db_denydatawriter ADD MEMBER Ordinata_Pruefung;
    ALTER ROLE db_datareader     ADD MEMBER Ordinata_Pruefung;

    REVOKE SELECT ON OBJECT::dbo.Heft                 FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.HeftEintrag          FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.HeftEintragTyp       FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.HilfeHinweis         FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.HilfeSchritt         FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.HilfeThema           FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.Inhaltseinheit       FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.Inhaltstyp           FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.OcrPruefentscheidung FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.OrdinataOcrKontrolle FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.Quelle               FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.SeitenMapping        FROM Ordinata_Pruefung;
    REVOKE SELECT ON OBJECT::dbo.SeitenOCR            FROM Ordinata_Pruefung;

    REVOKE INSERT, UPDATE, DELETE ON DATABASE::QuellenDB FROM Ordinata_Pruefung;

    REVOKE EXECUTE ON OBJECT::dbo.sp_helpdiagrams          FROM Ordinata_Pruefung;
    REVOKE EXECUTE ON OBJECT::dbo.sp_helpdiagramdefinition FROM Ordinata_Pruefung;
    REVOKE EXECUTE ON OBJECT::dbo.sp_creatediagram         FROM Ordinata_Pruefung;
    REVOKE EXECUTE ON OBJECT::dbo.sp_renamediagram         FROM Ordinata_Pruefung;
    REVOKE EXECUTE ON OBJECT::dbo.sp_alterdiagram          FROM Ordinata_Pruefung;
    REVOKE EXECUTE ON OBJECT::dbo.sp_dropdiagram           FROM Ordinata_Pruefung;
    REVOKE EXECUTE ON OBJECT::dbo.fn_diagramobjects        FROM Ordinata_Pruefung;

    /* ---------- P: Pruefung = Erhebungsstand ---------- */
    IF IS_ROLEMEMBER(N'db_datareader', N'Ordinata_Pruefung') <> 1
       OR IS_ROLEMEMBER(N'db_denydatawriter', N'Ordinata_Pruefung') <> 1
       OR (SELECT COUNT(*) FROM sys.database_role_members AS m WHERE m.member_principal_id = @benutzerId) <> 2
       OR (SELECT COUNT(*) FROM sys.database_permissions AS p WHERE p.grantee_principal_id = @benutzerId) <> 1
       OR NOT EXISTS (SELECT 1 FROM sys.database_permissions AS p
                      WHERE p.grantee_principal_id = @benutzerId AND p.class = 0
                        AND p.permission_name = N'CONNECT' AND p.state = 'G')
        THROW 50030, N'Pruefung nach Ruecknahme fehlgeschlagen - ROLLBACK.', 1;

    COMMIT TRANSACTION;
    SET @festgeschrieben = 1;
    SELECT N'P Pruefung' AS Teil, N'Erhebungsstand wiederhergestellt: db_datareader, db_denydatawriter, nur CONNECT explizit' AS Ergebnis;
END TRY
BEGIN CATCH
    SET @meldung = ERROR_MESSAGE();
    SET @nummer = ERROR_NUMBER();
    IF @@TRANCOUNT > 0
        ROLLBACK TRANSACTION;
    SELECT N'F Fehler' AS Teil, @nummer AS Nummer, @meldung AS Meldung,
           N'Keine Aenderung festgeschrieben (ROLLBACK)' AS Folge;
END CATCH;

/* ---------- Z: Abschluss (kein Kontextwechsel in diesem Skript) ---------- */
SELECT N'Z ABSCHLUSS' AS Teil,
       CASE WHEN SUSER_SNAME() = @ausgangsLogin AND SUSER_SID() = @ausgangsSid
                 AND ORIGINAL_LOGIN() = @ursprungsLogin
                 AND s.original_security_id = @sitzungOrigSid AND s.security_id = s.original_security_id
            THEN N'KONTEXT_WIEDERHERGESTELLT'
            ELSE N'KONTEXT_NICHT_BESTAETIGT - Sitzung sofort schliessen' END AS Status,
       CASE WHEN @festgeschrieben = 1 THEN N'Ruecknahme festgeschrieben' ELSE N'nicht festgeschrieben' END AS Aenderung,
       @@TRANCOUNT AS OffeneTransaktionen,
       SUSER_SNAME() AS AktuellerKontext, @ausgangsLogin AS Ausgangskontext, ORIGINAL_LOGIN() AS Ursprungsanmeldung
FROM (SELECT 1 AS Zeile) AS z
LEFT JOIN sys.dm_exec_sessions AS s ON s.session_id = @@SPID;
