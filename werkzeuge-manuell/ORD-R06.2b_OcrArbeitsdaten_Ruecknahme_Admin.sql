/* R06.2b: Rücknahme ausschließlich vor der ersten Nutzung. Nach Nutzung siehe Bereitstellungsplan. */
SET NOCOUNT ON;
SET XACT_ABORT ON;

IF @@TRANCOUNT <> 0 OR @Ziel IS NULL OR @Server IS NULL OR @Guid IS NULL
   OR DB_NAME() COLLATE Latin1_General_100_BIN2 <> @Ziel
   OR CONVERT(sysname, SERVERPROPERTY('ServerName')) COLLATE Latin1_General_100_BIN2 <> @Server
   OR NOT EXISTS (SELECT 1 FROM sys.database_recovery_status WHERE database_id = DB_ID() AND database_guid = @Guid)
   OR @Lesen IS NULL OR @Schreiben IS NULL
   OR NOT ((@Ziel COLLATE Latin1_General_100_BIN2 = N'QuellenDB'
                AND @Lesen COLLATE Latin1_General_100_BIN2 = N'Ordinata_Pruefung'
                AND @Schreiben COLLATE Latin1_General_100_BIN2 = N'Ordinata_Schreiben')
        OR (@Ziel COLLATE Latin1_General_100_BIN2 = N'QuellenDB_TMP_R06'
                AND @Lesen COLLATE Latin1_General_100_BIN2 = N'Ordinata_TMP_R06_Lesen'
                AND @Schreiben COLLATE Latin1_General_100_BIN2 = N'Ordinata_TMP_R06_Schreiben'))
    THROW 50620, N'Zielidentität oder Benutzerpaar unzulässig.', 1;

BEGIN TRY
    BEGIN TRANSACTION;
    DECLARE @sperre int;
    EXEC @sperre = sys.sp_getapplock @Resource = N'Ordinata.R06.Schema', @LockMode = N'Exclusive',
         @LockOwner = N'Transaction', @LockTimeout = 0;
    IF @sperre < 0 THROW 50624, N'Eine andere R06-Schemaoperation ist aktiv.', 1;
    IF OBJECT_ID(N'dbo.OcrSeitenbewertung', N'U') IS NULL OR OBJECT_ID(N'dbo.OcrSeitenHistorie', N'U') IS NULL
       OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class = 1 AND minor_id = 0
            AND major_id = OBJECT_ID(N'dbo.OcrSeitenHistorie') AND name = N'OrdinataSchema'
            AND CONVERT(nvarchar(16), value) = N'R06')
       OR USER_ID(@Lesen) IS NULL OR USER_ID(@Schreiben) IS NULL
       OR ISNULL(SUSER_SID(@Lesen), 0x) <> (SELECT sid FROM sys.database_principals WHERE name = @Lesen)
       OR ISNULL(SUSER_SID(@Schreiben), 0x) <> (SELECT sid FROM sys.database_principals WHERE name = @Schreiben)
        THROW 50625, N'Erwarteter R06-Objekt- oder Benutzerstand fehlt.', 1;
    EXEC sys.sp_executesql N'
        IF EXISTS (SELECT 1 FROM dbo.OcrSeitenbewertung WITH (TABLOCKX, HOLDLOCK))
           OR EXISTS (SELECT 1 FROM dbo.OcrSeitenHistorie WITH (TABLOCKX, HOLDLOCK))
            THROW 50626, N''OCR-Arbeitsdaten vorhanden. Rücknahme ohne Datenverlust gesondert abstimmen.'', 1;
        DROP TABLE dbo.OcrSeitenHistorie;
        DROP TABLE dbo.OcrSeitenbewertung;';
    IF OBJECT_ID(N'dbo.OcrSeitenHistorie') IS NOT NULL OR OBJECT_ID(N'dbo.OcrSeitenbewertung') IS NOT NULL
        THROW 50627, N'Rücknahmeprüfung fehlgeschlagen.', 1;
    COMMIT TRANSACTION;
    SELECT N'R06-Erweiterung vor Nutzung zurückgenommen. Objektbezogene Rechte sind entfallen.' AS Ergebnis;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
