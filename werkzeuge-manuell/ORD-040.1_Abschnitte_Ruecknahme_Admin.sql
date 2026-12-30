/*
  ORD-040.1: Rücknahme der Schemaergänzung. Aufruf nur über ORD-040.1_Abschnitte_Admin.ps1 -Aktion Ruecknahme.
  Nur möglich, solange kein Abschnitt erfasst ist: Vorhandene Abschnitte werden weder gelöscht noch umgewandelt,
  das Skript bricht dann ohne Änderung ab. Danach ist Ordinata 1.0.1 wieder schreibend nutzbar.
*/
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 5000;

IF @@TRANCOUNT <> 0 OR @Ziel IS NULL OR @Server IS NULL OR @Guid IS NULL
   OR @Ziel COLLATE Latin1_General_100_BIN2 NOT IN (N'QuellenDB', N'QuellenDB_TMP_R06')
   OR DB_NAME() COLLATE Latin1_General_100_BIN2 <> @Ziel
   OR CONVERT(sysname, SERVERPROPERTY('ServerName')) COLLATE Latin1_General_100_BIN2 <> @Server
   OR NOT EXISTS (SELECT 1 FROM sys.database_recovery_status WHERE database_id = DB_ID() AND database_guid = @Guid)
    THROW 50700, N'Zielidentität unzulässig.', 1;

BEGIN TRY
    BEGIN TRANSACTION;
    DECLARE @sperre int, @t int = OBJECT_ID(N'dbo.Inhaltseinheit', N'U');
    EXEC @sperre = sys.sp_getapplock @Resource = N'Ordinata.ORD-040.Schema', @LockMode = N'Exclusive',
         @LockOwner = N'Transaction', @LockTimeout = 0;
    IF @sperre < 0 THROW 50701, N'Eine andere Schemaoperation ORD-040 ist aktiv.', 1;
    DECLARE @anzahl int = (SELECT COUNT(*) FROM dbo.Inhaltseinheit WITH (TABLOCKX, HOLDLOCK));

    IF @t IS NULL
       OR (SELECT COUNT(*) FROM sys.columns WHERE object_id = @t AND is_computed = 1 AND name IN (N'Stufe', N'ElternStufe')) <> 2
       OR (SELECT COUNT(*) FROM sys.objects WHERE parent_object_id = @t AND name IN (N'CK_Inhaltseinheit_Seitenbereich_Stufen',
              N'CK_Inhaltseinheit_Abschnitt', N'FK_Inhaltseinheit_Abschnitt', N'UQ_Inhaltseinheit_ID_HeftEintrag_Stufe')) <> 4
        THROW 50707, N'Erwarteter Stand ORD-040.1 fehlt. Nichts wurde geändert.', 1;
    IF EXISTS (SELECT 1 FROM dbo.Inhaltseinheit WHERE ParentInhaltseinheitID IS NOT NULL)
        THROW 50708, N'Es sind Abschnitte erfasst. Rücknahme ohne Datenverlust gesondert abstimmen; nichts wurde geändert.', 1;

    DECLARE @summe nvarchar(max) = N'SELECT @h = HASHBYTES(''SHA2_256'', ISNULL((SELECT '
        + (SELECT STRING_AGG(CONVERT(nvarchar(max), QUOTENAME(name)), N', ') WITHIN GROUP (ORDER BY column_id)
           FROM sys.columns WHERE object_id = @t AND is_computed = 0)
        + N' FROM dbo.Inhaltseinheit ORDER BY InhaltseinheitID FOR JSON PATH, INCLUDE_NULL_VALUES), N''''))';
    DECLARE @vorher varbinary(32), @nachher varbinary(32);
    EXEC sys.sp_executesql @summe, N'@h varbinary(32) OUTPUT', @h = @vorher OUTPUT;

    DROP INDEX UX_Inhaltseinheit_Parent_LfdNr ON dbo.Inhaltseinheit;
    DROP INDEX UX_Inhaltseinheit_HeftEintrag_LfdNr ON dbo.Inhaltseinheit;
    -- Kennungen der gelöschten Objekte entfallen mit ihnen; die umbenannte Prüfregel bleibt bestehen
    IF EXISTS (SELECT 1 FROM sys.extended_properties WHERE class = 1 AND name = N'OrdinataAbschnitt'
               AND major_id = OBJECT_ID(N'dbo.CK_Inhaltseinheit_Seitenbereich_Stufen'))
        EXEC sys.sp_dropextendedproperty @name = N'OrdinataAbschnitt', @level0type = N'SCHEMA', @level0name = N'dbo',
             @level1type = N'TABLE', @level1name = N'Inhaltseinheit', @level2type = N'CONSTRAINT',
             @level2name = N'CK_Inhaltseinheit_Seitenbereich_Stufen';
    ALTER TABLE dbo.Inhaltseinheit DROP CONSTRAINT CK_Inhaltseinheit_Abschnitt, FK_Inhaltseinheit_Abschnitt;
    ALTER TABLE dbo.Inhaltseinheit DROP CONSTRAINT UQ_Inhaltseinheit_ID_HeftEintrag_Stufe;
    ALTER TABLE dbo.Inhaltseinheit DROP COLUMN ElternStufe, Stufe;
    EXEC sys.sp_rename N'dbo.CK_Inhaltseinheit_Seitenbereich_Stufen', N'CK_Inhaltseinheit_Seitenbereich', N'OBJECT';

    EXEC sys.sp_executesql @summe, N'@h varbinary(32) OUTPUT', @h = @nachher OUTPUT;
    IF @vorher IS NULL OR @nachher IS NULL OR @vorher <> @nachher OR @anzahl <> (SELECT COUNT(*) FROM dbo.Inhaltseinheit)
        THROW 50705, N'Der Datenbestand hat sich verändert. Rücknahme abgebrochen.', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.check_constraints WHERE parent_object_id = @t
                   AND name = N'CK_Inhaltseinheit_Seitenbereich' AND is_disabled = 0 AND is_not_trusted = 0)
        THROW 50706, N'Nachprüfung der Rücknahme fehlgeschlagen.', 1;
    COMMIT TRANSACTION;
    SELECT CONCAT(N'ORD-040.1 zurückgenommen; Zeilen ', @anzahl, N'; Prüfsumme vorher = nachher ',
                  CONVERT(varchar(64), @nachher, 2)) AS Ergebnis;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
