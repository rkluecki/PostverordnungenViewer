/* Synthetische Daten für T3–T9. Aufruf nur im identitätsgebundenen R06-Testziel. */
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME() <> N'QuellenDB_TMP_R06' OR NOT EXISTS (
    SELECT 1 FROM sys.database_recovery_status WHERE database_id = DB_ID() AND database_guid = @Guid)
    THROW 50637, N'Kein gebundenes R06-Testziel.', 1;
IF EXISTS (SELECT 1 FROM dbo.Quelle) OR OBJECT_ID(N'dbo.OcrSeitenHistorie', N'U') IS NULL
    THROW 50638, N'Leeres Grundschema mit R06-Erweiterung erforderlich.', 1;

BEGIN TRY
    BEGIN TRANSACTION;
    INSERT dbo.QuelleTyp (Bezeichnung) VALUES (N'Test');
    DECLARE @typ int = SCOPE_IDENTITY();
    INSERT dbo.Status (Bezeichnung) VALUES (N'Test');
    DECLARE @status int = SCOPE_IDENTITY();
    INSERT dbo.Quelle (EbeneTyp, Titel, QuelleTypID, StatusID, Land, Jahr)
    VALUES (N'BAND', N'R06 Synthetisch', @typ, @status, N'R06-Testgebiet', 1842);
    DECLARE @band int = SCOPE_IDENTITY();
    INSERT dbo.Quelle (EbeneTyp, Titel, QuelleTypID, StatusID, Land, Jahr)
    VALUES (N'BAND', N'R06 Messband', @typ, @status, N'R06-Testgebiet', 1843);
    DECLARE @messband int = SCOPE_IDENTITY();

    SET IDENTITY_INSERT dbo.SeitenMapping ON;
    INSERT dbo.SeitenMapping (MappingID, BandID, BildIndex, LogischeSeite, Dateiname)
    SELECT 1000 - n, @band, n, CONVERT(nvarchar(20), n), CONCAT(N'r06-', n, N'.jpg')
    FROM (SELECT TOP (30) ROW_NUMBER() OVER (ORDER BY (SELECT NULL)) n FROM sys.all_objects) zahlen;
    SET IDENTITY_INSERT dbo.SeitenMapping OFF;
    INSERT dbo.Heft (BandID, HeftNummer, SeiteVon, SeiteBis, MappingIDVon, MappingIDBis)
    VALUES (@band, N'Testheft', 2, 20, 998, 980);

    INSERT dbo.SeitenOCR (BandID, MappingID, BildIndex, LogischeSeite, Dateiname,
                         OCRText, OCRTextKorrigiert, OCRKorrekturStatus, GeprueftAm, OCRQuelle, OCRFormat)
    SELECT BandID, MappingID, BildIndex, LogischeSeite, Dateiname,
           CASE BildIndex WHEN 14 THEN N'' ELSE N'Synthetische Originalfassung' END,
           CASE WHEN BildIndex BETWEEN 3 AND 8 OR BildIndex = 10 THEN N'Synthetische Korrektur'
                WHEN BildIndex = 12 THEN N'' END,
           CASE WHEN BildIndex BETWEEN 3 AND 8 OR BildIndex = 10 THEN N'korrigiert'
                WHEN BildIndex = 9 THEN N'pruefen' WHEN BildIndex = 11 THEN N'geprueft'
                WHEN BildIndex = 12 THEN N'leer' END,
           CASE WHEN BildIndex BETWEEN 10 AND 12 THEN SYSUTCDATETIME() END, N'Synthetisch', N'TXT'
    FROM dbo.SeitenMapping WHERE BandID = @band AND BildIndex BETWEEN 2 AND 19 AND BildIndex <> 13;
    INSERT dbo.OcrPruefentscheidung (BandID, BildIndex, MappingID, Entscheidungsart)
    VALUES (@band, 13, 987, N'LEERE_SEITE');

    INSERT dbo.SeitenMapping (BandID, BildIndex, LogischeSeite, Dateiname)
    SELECT @messband, n, CONVERT(nvarchar(20), n), CONCAT(N'mess-', n, N'.jpg')
    FROM (SELECT TOP (800) ROW_NUMBER() OVER (ORDER BY (SELECT NULL)) n FROM sys.all_objects) zahlen;
    INSERT dbo.SeitenOCR (BandID, MappingID, BildIndex, LogischeSeite, Dateiname, OCRText, OCRQuelle, OCRFormat)
    SELECT BandID, MappingID, BildIndex, LogischeSeite, Dateiname,
           REPLICATE(CONVERT(nvarchar(max), N'Synthetische OCR-Zeile. '), 96), N'Synthetisch', N'TXT'
    FROM dbo.SeitenMapping WHERE BandID = @messband;

    EXEC sys.sp_executesql N'CREATE TRIGGER dbo.R06_TestHistorienfehler ON dbo.OcrSeitenHistorie AFTER INSERT AS
        IF EXISTS (SELECT 1 FROM inserted WHERE Aktion = N''BEMERKUNG_GEAENDERT'' AND WertNachher = N''R06_TEST_ROLLBACK'')
            THROW 50639, N''Synthetischer Fehler nach Text-, Status- und Bewertungsänderung.'', 1;';
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
