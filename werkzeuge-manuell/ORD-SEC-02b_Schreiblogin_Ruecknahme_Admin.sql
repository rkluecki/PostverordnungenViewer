/*
  ORD-SEC-02b - Ruecknahme der Schreibanmeldung Ordinata_Schreiben
  ================================================================
  NUR durch den Auftraggeber. Aufruf ueber ORD-SEC-02b_Schreiblogin_ausfuehren.ps1 -Modus Ruecknahme.
  Entfernt Benutzer und Login Ordinata_Schreiben (einschliesslich aller ihrer Rechte und DENY-Eintraege).
  Abbruch, wenn eine Sitzung des Logins aktiv ist. Ordinata_Pruefung und Daten bleiben unveraendert.
  Danach den Eintrag Ordinata/QuellenDB/Ordinata_Schreiben in der Windows-Anmeldeinformations-
  verwaltung entfernen und ordinata.modus=NUR_LESEN setzen.
*/
SET NOCOUNT ON;
SET XACT_ABORT ON;

DECLARE @erwarteterServer nvarchar(256) = N'<SERVERNAME_AUS_KONFIGURATION>';
DECLARE @erwarteteGuid varchar(36) = '<DB_GUID_AUS_KONFIGURATION>';
DECLARE @erwartetErstellt varchar(30) = '<ERSTELLT_AM_AUS_KONFIGURATION yyyy-mm-ddThh:mi:ss.mmm>';
DECLARE @erwarteteDatenbank sysname = N'QuellenDB';

BEGIN TRY
    IF @erwarteterServer LIKE N'<%' OR @erwarteteGuid LIKE '<%' OR @erwartetErstellt LIKE '<%'
        THROW 50201, N'Platzhalter nicht ersetzt.', 1;
    IF UPPER(@@SERVERNAME) <> UPPER(@erwarteterServer)
        THROW 50202, N'Falscher Server.', 1;
    IF DB_NAME() <> @erwarteteDatenbank
        THROW 50203, N'Falsche Datenbank.', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.database_recovery_status AS rs
                   WHERE rs.database_id = DB_ID()
                     AND UPPER(CONVERT(varchar(36), rs.database_guid)) = UPPER(@erwarteteGuid))
        THROW 50204, N'database_guid weicht ab.', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.databases AS d
                   WHERE d.database_id = DB_ID() AND d.create_date = CONVERT(datetime, @erwartetErstellt, 126))
        THROW 50205, N'create_date weicht ab.', 1;
    IF EXISTS (SELECT 1 FROM sys.dm_exec_sessions WHERE login_name = N'Ordinata_Schreiben')
        THROW 50206, N'Es besteht noch eine Sitzung von Ordinata_Schreiben (Ordinata beenden).', 1;

    IF DATABASE_PRINCIPAL_ID(N'Ordinata_Schreiben') IS NOT NULL
        DROP USER Ordinata_Schreiben;
    IF EXISTS (SELECT 1 FROM sys.server_principals WHERE name = N'Ordinata_Schreiben')
        DROP LOGIN Ordinata_Schreiben;

    SELECT N'Ruecknahme' AS Teil,
           CASE WHEN DATABASE_PRINCIPAL_ID(N'Ordinata_Schreiben') IS NULL
                 AND NOT EXISTS (SELECT 1 FROM sys.server_principals WHERE name = N'Ordinata_Schreiben')
                THEN N'OK - Benutzer und Login entfernt' ELSE N'FEHLER' END AS Status;
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0 ROLLBACK TRANSACTION;
    SELECT N'ABBRUCH' AS Teil, ERROR_NUMBER() AS Fehler, ERROR_MESSAGE() AS Meldung, N'Keine Aenderung.' AS Status;
END CATCH;
