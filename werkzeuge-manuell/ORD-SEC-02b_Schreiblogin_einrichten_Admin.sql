/*
  ORD-SEC-02b - Schreibanmeldung Ordinata_Schreiben einrichten (Entscheidung E1)
  ============================================================================
  NUR durch den Auftraggeber und NUR nach eigener Vollsicherung ausfuehren (E9).
  Betriebsregel (ORD-SEC-02b.1, W8): nur bei beendetem Ordinata ausfuehren; Ordinata prueft die
  effektiven Rechte einmal je Programmlauf beim Start.
  Aufruf ausschliesslich ueber ORD-SEC-02b_Schreiblogin_ausfuehren.ps1 -Modus Einrichten:
  Das Skript ersetzt die drei Platzhalter aus der Konfiguration und uebergibt das verdeckt
  eingegebene Passwort als Parameter @passwort (es steht nie in dieser Datei oder einer Ausgabe).

  Wirkung (eine Transaktion, ROLLBACK bei jeder Abweichung):
  - SQL-Login Ordinata_Schreiben (CHECK_POLICY ON, Standarddatenbank QuellenDB), Benutzer gleichen Namens
  - keine Server- und keine Datenbankrollen
  - SELECT auf die 13 Ordinata-Tabellen, INSERT/UPDATE/DELETE nur nach tatsaechlichem Bedarf
    (identisch mit EffektiveRechte.SOLL_SCHREIBEN)
  - DENY EXECUTE auf die 7 Diagramm-Objekte (public-Recht, wie ORD-SEC-01a4/E3 fuer Ordinata_Pruefung)
  Die massgebliche Pruefung der effektiven Rechte erfolgt beim Programmstart der Anwendung
  (RECHTE_BESTAETIGT_SCHREIBEN); jede Abweichung sperrt dort alle Schreibeinstiege.
  Ordinata_Pruefung bleibt unveraendert.
*/
SET NOCOUNT ON;
SET XACT_ABORT ON;

DECLARE @erwarteterServer nvarchar(256) = N'<SERVERNAME_AUS_KONFIGURATION>';
DECLARE @erwarteteGuid varchar(36) = '<DB_GUID_AUS_KONFIGURATION>';
DECLARE @erwartetErstellt varchar(30) = '<ERSTELLT_AM_AUS_KONFIGURATION yyyy-mm-ddThh:mi:ss.mmm>';
DECLARE @erwarteteDatenbank sysname = N'QuellenDB';
DECLARE @login sysname = N'Ordinata_Schreiben';
-- @passwort wird vom aufrufenden Skript als Parameter uebergeben

DECLARE @recht TABLE (Tabelle sysname, Recht nvarchar(20));
INSERT INTO @recht (Tabelle, Recht) VALUES
    (N'Heft', N'SELECT'), (N'Heft', N'INSERT'), (N'Heft', N'UPDATE'), (N'Heft', N'DELETE'),
    (N'HeftEintrag', N'SELECT'), (N'HeftEintrag', N'INSERT'), (N'HeftEintrag', N'UPDATE'),
    (N'HeftEintragTyp', N'SELECT'),
    (N'HilfeHinweis', N'SELECT'), (N'HilfeHinweis', N'INSERT'), (N'HilfeHinweis', N'UPDATE'), (N'HilfeHinweis', N'DELETE'),
    (N'HilfeSchritt', N'SELECT'), (N'HilfeSchritt', N'INSERT'), (N'HilfeSchritt', N'UPDATE'), (N'HilfeSchritt', N'DELETE'),
    (N'HilfeThema', N'SELECT'), (N'HilfeThema', N'INSERT'), (N'HilfeThema', N'DELETE'),
    (N'Inhaltseinheit', N'SELECT'), (N'Inhaltseinheit', N'INSERT'), (N'Inhaltseinheit', N'UPDATE'), (N'Inhaltseinheit', N'DELETE'),
    (N'Inhaltstyp', N'SELECT'),
    (N'OcrPruefentscheidung', N'SELECT'), (N'OcrPruefentscheidung', N'INSERT'), (N'OcrPruefentscheidung', N'UPDATE'),
    (N'OrdinataOcrKontrolle', N'SELECT'), (N'OrdinataOcrKontrolle', N'INSERT'), (N'OrdinataOcrKontrolle', N'UPDATE'), (N'OrdinataOcrKontrolle', N'DELETE'),
    (N'Quelle', N'SELECT'), (N'Quelle', N'INSERT'), (N'Quelle', N'DELETE'),
    (N'SeitenMapping', N'SELECT'), (N'SeitenMapping', N'INSERT'), (N'SeitenMapping', N'UPDATE'), (N'SeitenMapping', N'DELETE'),
    (N'SeitenOCR', N'SELECT'), (N'SeitenOCR', N'INSERT'), (N'SeitenOCR', N'UPDATE');
DECLARE @diagramm TABLE (Name sysname);
INSERT INTO @diagramm (Name) VALUES
    (N'sp_helpdiagrams'), (N'sp_helpdiagramdefinition'), (N'sp_creatediagram'), (N'sp_renamediagram'),
    (N'sp_alterdiagram'), (N'sp_dropdiagram'), (N'fn_diagramobjects');
DECLARE @sql nvarchar(max);
DECLARE @loginAngelegt bit = 0;

BEGIN TRY
    /* ---------- V: Vorabpruefung ---------- */
    IF @erwarteterServer LIKE N'<%' OR @erwarteteGuid LIKE '<%' OR @erwartetErstellt LIKE '<%'
        THROW 50101, N'Platzhalter nicht ersetzt.', 1;
    IF @passwort IS NULL OR LEN(@passwort) < 12
        THROW 50102, N'Passwort fehlt oder ist kuerzer als 12 Zeichen.', 1;
    IF @@TRANCOUNT <> 0
        THROW 50103, N'Offene Transaktion in dieser Sitzung.', 1;
    IF UPPER(@@SERVERNAME) <> UPPER(@erwarteterServer)
        THROW 50104, N'Falscher Server (@@SERVERNAME weicht ab).', 1;
    IF DB_NAME() <> @erwarteteDatenbank
        THROW 50105, N'Falsche Datenbank (DB_NAME weicht ab).', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.database_recovery_status AS rs
                   WHERE rs.database_id = DB_ID()
                     AND UPPER(CONVERT(varchar(36), rs.database_guid)) = UPPER(@erwarteteGuid))
        THROW 50106, N'database_guid weicht von der Konfiguration ab.', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.databases AS d
                   WHERE d.database_id = DB_ID() AND d.create_date = CONVERT(datetime, @erwartetErstellt, 126))
        THROW 50107, N'create_date weicht von der Konfiguration ab.', 1;
    IF IS_SRVROLEMEMBER(N'sysadmin') <> 1
        THROW 50108, N'Ausfuehrender Administrator benoetigt sysadmin (Login anlegen).', 1;
    IF EXISTS (SELECT 1 FROM sys.server_principals WHERE name = @login)
        THROW 50109, N'Login Ordinata_Schreiben existiert bereits. Erst Ruecknahme ausfuehren oder Zustand pruefen.', 1;
    IF EXISTS (SELECT 1 FROM sys.database_principals WHERE name = @login)
        THROW 50110, N'Datenbankbenutzer Ordinata_Schreiben existiert bereits.', 1;
    IF (SELECT COUNT(DISTINCT Tabelle) FROM @recht AS r WHERE OBJECT_ID(N'dbo.' + QUOTENAME(r.Tabelle), N'U') IS NOT NULL) <> 13
        THROW 50111, N'Nicht alle 13 Ordinata-Tabellen existieren.', 1;

    SELECT N'V Vorabpruefung' AS Teil, N'OK' AS Status, DB_NAME() AS Datenbank;

    /* ---------- E: Einrichtung ---------- */
    -- Login ausserhalb der Transaktion (DDL auf Serverebene); bei Abbruch Ausgleich im CATCH
    SET @sql = N'CREATE LOGIN ' + QUOTENAME(@login) + N' WITH PASSWORD = ' + QUOTENAME(@passwort, '''')
             + N', DEFAULT_DATABASE = ' + QUOTENAME(@erwarteteDatenbank) + N', CHECK_POLICY = ON, CHECK_EXPIRATION = OFF;';
    EXEC (@sql);
    SET @sql = NULL;
    SET @loginAngelegt = 1;

    BEGIN TRANSACTION;
    CREATE USER Ordinata_Schreiben FOR LOGIN Ordinata_Schreiben WITH DEFAULT_SCHEMA = dbo;

    DECLARE @t sysname, @r nvarchar(20);
    DECLARE rc CURSOR LOCAL FAST_FORWARD FOR SELECT Tabelle, Recht FROM @recht;
    OPEN rc;
    FETCH NEXT FROM rc INTO @t, @r;
    WHILE @@FETCH_STATUS = 0
    BEGIN
        SET @sql = N'GRANT ' + @r + N' ON OBJECT::dbo.' + QUOTENAME(@t) + N' TO Ordinata_Schreiben;';
        EXEC (@sql);
        FETCH NEXT FROM rc INTO @t, @r;
    END
    CLOSE rc; DEALLOCATE rc;

    DECLARE @d sysname;
    DECLARE dc CURSOR LOCAL FAST_FORWARD FOR
        SELECT Name FROM @diagramm WHERE OBJECT_ID(N'dbo.' + QUOTENAME(Name)) IS NOT NULL;
    OPEN dc;
    FETCH NEXT FROM dc INTO @d;
    WHILE @@FETCH_STATUS = 0
    BEGIN
        SET @sql = N'DENY EXECUTE ON OBJECT::dbo.' + QUOTENAME(@d) + N' TO Ordinata_Schreiben;';
        EXEC (@sql);
        FETCH NEXT FROM dc INTO @d;
    END
    CLOSE dc; DEALLOCATE dc;

    /* ---------- K: Kontrolle vor dem Commit ---------- */
    DECLARE @uid int = DATABASE_PRINCIPAL_ID(N'Ordinata_Schreiben');
    IF EXISTS (SELECT 1 FROM sys.database_role_members WHERE member_principal_id = @uid)
        THROW 50120, N'Unerwartete Rollenmitgliedschaft.', 1;
    IF (SELECT COUNT(*) FROM sys.database_permissions AS p
        WHERE p.grantee_principal_id = @uid AND p.class = 1 AND p.state = 'G') <> (SELECT COUNT(*) FROM @recht)
        THROW 50121, N'Anzahl der Objektrechte weicht vom Soll ab.', 1;
    IF EXISTS (SELECT 1 FROM sys.database_permissions AS p
               WHERE p.grantee_principal_id = @uid AND p.class = 0 AND NOT (p.permission_name = N'CONNECT' AND p.state = 'G'))
        THROW 50122, N'Unerwartete Datenbankrechte.', 1;
    IF EXISTS (SELECT 1 FROM sys.server_role_members AS m JOIN sys.server_principals AS s ON s.principal_id = m.member_principal_id
               WHERE s.name = @login)
        THROW 50123, N'Unerwartete Serverrolle.', 1;

    COMMIT TRANSACTION;
    SELECT N'E Einrichtung' AS Teil, N'OK - Login, Benutzer, '
           + CAST((SELECT COUNT(*) FROM @recht) AS nvarchar(10)) + N' Objektrechte, DENY EXECUTE Diagramm-Objekte' AS Status;
    SELECT N'Hinweis' AS Teil,
           N'Zugangsdaten mit Zugangsdaten-Ordinata.ps1 -Aktion Speichern -Ziel Ordinata/QuellenDB/Ordinata_Schreiben '
           + N'-Benutzer Ordinata_Schreiben hinterlegen. Effektive Rechte prueft Ordinata beim Start.' AS Status;
END TRY
BEGIN CATCH
    DECLARE @fehler int = ERROR_NUMBER(), @meldung nvarchar(4000) = ERROR_MESSAGE();
    IF @@TRANCOUNT > 0 ROLLBACK TRANSACTION;
    DECLARE @ausgleich nvarchar(200) = N'Keine Aenderung (ROLLBACK).';
    IF @loginAngelegt = 1
    BEGIN
        BEGIN TRY
            IF DATABASE_PRINCIPAL_ID(N'Ordinata_Schreiben') IS NOT NULL DROP USER Ordinata_Schreiben;
            DROP LOGIN Ordinata_Schreiben;
            SET @ausgleich = N'ROLLBACK; angelegter Login wieder entfernt.';
        END TRY
        BEGIN CATCH
            SET @ausgleich = N'ACHTUNG: Login Ordinata_Schreiben angelegt, Entfernen fehlgeschlagen: ' + ERROR_MESSAGE()
                + N' - Ruecknahmeskript ausfuehren.';
        END CATCH
    END
    SELECT N'ABBRUCH' AS Teil, @fehler AS Fehler, @meldung AS Meldung, @ausgleich AS Status;
END CATCH;
