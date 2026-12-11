/*
  ORD-R06.2: legt leere OCR-Arbeitstabellen und objektbezogene Rechte an.
  Aufruf über ORD-R06.2b_Schema_Admin.ps1 mit expliziter Instanz, Ziel-GUID, Datenbank
  und beiden Benutzern. Kein USE und keine automatische Zielauswahl.
  Produktiv erst nach gesonderter Freigabe, Datensicherung und isolierter Probe.
*/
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
    IF OBJECT_ID(N'dbo.OcrSeitenbewertung') IS NOT NULL OR OBJECT_ID(N'dbo.OcrSeitenHistorie') IS NOT NULL
       OR OBJECT_ID(N'dbo.SeitenOCR', N'U') IS NULL OR OBJECT_ID(N'dbo.SeitenMapping', N'U') IS NULL
       OR ISNULL(COL_LENGTH(N'dbo.SeitenOCR', N'MappingID'), 0) <> 4
       OR ISNULL(COL_LENGTH(N'dbo.SeitenOCR', N'SeitenOCRID'), 0) <> 4
       OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id = OBJECT_ID(N'dbo.SeitenOCR')
                      AND name = N'GeprueftAm' AND system_type_id = TYPE_ID(N'datetime2') AND is_nullable = 1)
       OR NOT EXISTS (SELECT 1 FROM sys.key_constraints WHERE parent_object_id = OBJECT_ID(N'dbo.SeitenOCR')
                      AND name = N'UQ_SeitenOCR_MappingID')
       OR NOT EXISTS (SELECT 1 FROM sys.foreign_keys WHERE parent_object_id = OBJECT_ID(N'dbo.SeitenOCR')
                      AND name = N'FK_SeitenOCR_Mapping' AND is_disabled = 0 AND is_not_trusted = 0)
       OR USER_ID(@Lesen) IS NULL OR USER_ID(@Schreiben) IS NULL
       OR ISNULL(SUSER_SID(@Lesen), 0x) <> (SELECT sid FROM sys.database_principals WHERE name = @Lesen)
       OR ISNULL(SUSER_SID(@Schreiben), 0x) <> (SELECT sid FROM sys.database_principals WHERE name = @Schreiben)
        THROW 50621, N'Unerwarteter Objekt-, Mapping- oder Benutzerstand. Nichts wurde bereitgestellt.', 1;

CREATE TABLE dbo.OcrSeitenbewertung (
    SeitenOCRID int NOT NULL CONSTRAINT PK_OcrSeitenbewertung PRIMARY KEY,
    Qualitaet nvarchar(20) COLLATE Latin1_General_100_BIN2 NOT NULL,
    Auffaelligkeit nvarchar(40) COLLATE Latin1_General_100_BIN2 NOT NULL,
    Bemerkung nvarchar(1000) NULL,
    GeaendertAm datetime2(7) NOT NULL CONSTRAINT DF_OcrSeitenbewertung_Zeit DEFAULT SYSUTCDATETIME(),
    GeaendertVon sysname NOT NULL CONSTRAINT DF_OcrSeitenbewertung_Login DEFAULT ORIGINAL_LOGIN(),
    CONSTRAINT FK_OcrSeitenbewertung_OCR FOREIGN KEY (SeitenOCRID) REFERENCES dbo.SeitenOCR (SeitenOCRID),
    CONSTRAINT CK_OcrSeitenbewertung_Qualitaet CHECK (
        Qualitaet IN (N'NICHT_BEWERTET', N'GUT', N'MITTEL', N'SCHLECHT', N'UNBRAUCHBAR')
        AND DATALENGTH(Qualitaet) = DATALENGTH(RTRIM(Qualitaet))),
    CONSTRAINT CK_OcrSeitenbewertung_Auffaelligkeit CHECK (
        Auffaelligkeit IN (N'NICHT_BEURTEILT', N'KEINE', N'TABELLE_SPALTEN', N'HANDSCHRIFT',
            N'SCHRIFTWECHSEL_FREMDSPRACHE', N'ABBILDUNG', N'BESCHAEDIGT_UNLESERLICH',
            N'SEITENZUORDNUNG_ZWEIFELHAFT', N'SONSTIGES')
        AND DATALENGTH(Auffaelligkeit) = DATALENGTH(RTRIM(Auffaelligkeit))),
    CONSTRAINT CK_OcrSeitenbewertung_Sonstiges CHECK (Auffaelligkeit <> N'SONSTIGES' OR
        (Bemerkung IS NOT NULL AND LEN(REPLACE(REPLACE(REPLACE(Bemerkung, NCHAR(9), N''), NCHAR(10), N''), NCHAR(13), N'')) > 0))
);

CREATE TABLE dbo.OcrSeitenHistorie (
    HistorieID bigint IDENTITY(1,1) NOT NULL CONSTRAINT PK_OcrSeitenHistorie PRIMARY KEY,
    SeitenOCRID int NOT NULL,
    Zeitpunkt datetime2(7) NOT NULL CONSTRAINT DF_OcrSeitenHistorie_Zeit DEFAULT SYSUTCDATETIME(),
    SqlAnmeldung sysname NOT NULL CONSTRAINT DF_OcrSeitenHistorie_Login DEFAULT ORIGINAL_LOGIN(),
    Aktion nvarchar(40) COLLATE Latin1_General_100_BIN2 NOT NULL,
    WertVorher nvarchar(max) NULL,
    WertNachher nvarchar(max) NULL,
    WiederhergestelltAus bigint NULL,
    CONSTRAINT FK_OcrSeitenHistorie_OCR FOREIGN KEY (SeitenOCRID) REFERENCES dbo.SeitenOCR (SeitenOCRID),
    CONSTRAINT UQ_OcrSeitenHistorie_Seite_Ereignis UNIQUE (SeitenOCRID, HistorieID),
    CONSTRAINT FK_OcrSeitenHistorie_Quelle FOREIGN KEY (SeitenOCRID, WiederhergestelltAus)
        REFERENCES dbo.OcrSeitenHistorie (SeitenOCRID, HistorieID),
    CONSTRAINT CK_OcrSeitenHistorie_Aktion CHECK (Aktion IN (N'OCR_IMPORTIERT', N'ORIGINAL_ERSETZT',
        N'KORREKTUR_GESPEICHERT', N'KORREKTUR_WIEDERHERGESTELLT', N'STATUS_GEAENDERT', N'PRUEFUNG_ABGESCHLOSSEN',
        N'PRUEFUNG_ZURUECKGESETZT', N'QUALITAET_GEAENDERT', N'AUFFAELLIGKEIT_GEAENDERT', N'BEMERKUNG_GEAENDERT')
        AND DATALENGTH(Aktion) = DATALENGTH(RTRIM(Aktion))),
    CONSTRAINT CK_OcrSeitenHistorie_Wiederherstellung CHECK (
        (Aktion = N'KORREKTUR_WIEDERHERGESTELLT' AND WiederhergestelltAus IS NOT NULL AND WiederhergestelltAus < HistorieID)
        OR (Aktion <> N'KORREKTUR_WIEDERHERGESTELLT' AND WiederhergestelltAus IS NULL))
);

    DECLARE @rechte nvarchar(max) =
        N'GRANT SELECT ON OBJECT::dbo.OcrSeitenbewertung TO ' + QUOTENAME(@Lesen) + N';
          GRANT SELECT ON OBJECT::dbo.OcrSeitenHistorie TO ' + QUOTENAME(@Lesen) + N';
          GRANT SELECT, INSERT, UPDATE ON OBJECT::dbo.OcrSeitenbewertung TO ' + QUOTENAME(@Schreiben) + N';
          GRANT SELECT, INSERT ON OBJECT::dbo.OcrSeitenHistorie TO ' + QUOTENAME(@Schreiben) + N';
          DENY UPDATE, DELETE ON OBJECT::dbo.OcrSeitenHistorie TO ' + QUOTENAME(@Schreiben) + N';
          DENY DELETE ON OBJECT::dbo.OcrSeitenbewertung TO ' + QUOTENAME(@Schreiben) + N';';
    EXEC sys.sp_executesql @rechte;
    EXEC sys.sp_addextendedproperty @name = N'OrdinataSchema', @value = N'R06',
         @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'OcrSeitenHistorie';

    IF (SELECT COUNT(*) FROM sys.foreign_keys
        WHERE parent_object_id IN (OBJECT_ID(N'dbo.OcrSeitenbewertung'), OBJECT_ID(N'dbo.OcrSeitenHistorie'))
          AND is_disabled = 0 AND is_not_trusted = 0) <> 3
       OR (SELECT COUNT(*) FROM sys.check_constraints
        WHERE parent_object_id IN (OBJECT_ID(N'dbo.OcrSeitenbewertung'), OBJECT_ID(N'dbo.OcrSeitenHistorie'))
          AND is_disabled = 0 AND is_not_trusted = 0) <> 5
       OR NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.OcrSeitenHistorie')
                      AND name = N'UQ_OcrSeitenHistorie_Seite_Ereignis' AND is_unique = 1 AND is_disabled = 0)
        THROW 50622, N'Nachprüfung der Objekte fehlgeschlagen.', 1;

    DECLARE @LeserechteOk bit, @SchreibrechteOk bit;
    EXECUTE AS USER = @Lesen;
    SELECT @LeserechteOk = CASE WHEN HAS_PERMS_BY_NAME(N'dbo.OcrSeitenbewertung', N'OBJECT', N'SELECT') = 1
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenHistorie', N'OBJECT', N'SELECT') = 1
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenbewertung', N'OBJECT', N'INSERT') = 0
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenbewertung', N'OBJECT', N'UPDATE') = 0
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenbewertung', N'OBJECT', N'DELETE') = 0
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenHistorie', N'OBJECT', N'INSERT') = 0
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenHistorie', N'OBJECT', N'UPDATE') = 0
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenHistorie', N'OBJECT', N'DELETE') = 0 THEN 1 ELSE 0 END;
    REVERT;
    EXECUTE AS USER = @Schreiben;
    SELECT @SchreibrechteOk = CASE WHEN HAS_PERMS_BY_NAME(N'dbo.OcrSeitenbewertung', N'OBJECT', N'SELECT') = 1
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenbewertung', N'OBJECT', N'INSERT') = 1
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenbewertung', N'OBJECT', N'UPDATE') = 1
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenbewertung', N'OBJECT', N'DELETE') = 0
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenHistorie', N'OBJECT', N'SELECT') = 1
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenHistorie', N'OBJECT', N'INSERT') = 1
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenHistorie', N'OBJECT', N'UPDATE') = 0
        AND HAS_PERMS_BY_NAME(N'dbo.OcrSeitenHistorie', N'OBJECT', N'DELETE') = 0 THEN 1 ELSE 0 END;
    REVERT;
    IF @LeserechteOk <> 1 OR @SchreibrechteOk <> 1
        THROW 50623, N'Nachprüfung der effektiven Rechte fehlgeschlagen.', 1;
    COMMIT TRANSACTION;
    SELECT N'ORD-R06.2 bereitgestellt und geprüft' AS Ergebnis;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
