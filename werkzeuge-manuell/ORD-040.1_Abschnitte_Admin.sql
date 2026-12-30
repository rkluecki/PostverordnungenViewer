/*
  ORD-040.1: Datenbasis der Abschnittserfassung (zweite Stufe in dbo.Inhaltseinheit).
  Aufruf nur über ORD-040.1_Abschnitte_Admin.ps1 mit expliziter Instanz, Datenbank und Ziel-GUID. Kein USE, kein GO.
  Produktiv erst nach gesonderter Freigabe, Datensicherung und lesender Bestandsprüfung P19-P22.

  Ergänzt ausschließlich Regeln; kein Datensatz wird geändert (Prüfsumme aller gespeicherten Spalten vorher/nachher).
    Stufe, ElternStufe                       berechnet und gespeichert (1/2 bzw. NULL/1), keine Pflege im Programm
    UQ_Inhaltseinheit_ID_HeftEintrag_Stufe   Ziel des zusammengesetzten Fremdschlüssels
    FK_Inhaltseinheit_Abschnitt              Elternteil im selben Hefteintrag und in Stufe 1; schließt Selbstbezug,
                                             Zyklus und dritte Stufe aus; kein Mitlöschen (NO ACTION)
    CK_Inhaltseinheit_Abschnitt              Abschnitt nur mit Hefteintrag, Nummer (ab 1) und Anfangsseite
    UX_Inhaltseinheit_HeftEintrag_LfdNr      Nummer eindeutig je Hefteintrag (Stufe 1)
    UX_Inhaltseinheit_Parent_LfdNr           Nummer eindeutig je Inhaltseinheit (Stufe 2)
    OrdinataAbschnitt (erweiterte Eigenschaft) Kennung an beiden Spalten, Prüfregeln und Filterindizes; erst nach Vergleich des
                                             vollständigen Definitionstexts gesetzt, geht beim Neuanlegen verloren
  Versionsvertrag: CK_Inhaltseinheit_Seitenbereich wird (inhaltlich unverändert) in ..._Stufen umbenannt. Ordinata 1.0.0
  und 1.0.1 verlangen den alten Namen beim Start und arbeiten danach nur lesend. Den alten Namen nicht wieder anlegen.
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
       OR NOT EXISTS (SELECT 1 FROM sys.check_constraints WHERE parent_object_id = @t
                      AND name = N'CK_Inhaltseinheit_Seitenbereich' AND is_disabled = 0 AND is_not_trusted = 0)
       OR NOT EXISTS (SELECT 1 FROM sys.foreign_keys WHERE parent_object_id = @t
                      AND name = N'FK_Inhaltseinheit_Parent' AND is_disabled = 0 AND is_not_trusted = 0
                      AND delete_referential_action = 0)
       OR NOT EXISTS (SELECT 1 FROM sys.foreign_keys WHERE parent_object_id = @t
                      AND name = N'FK_Inhaltseinheit_HeftEintragBand' AND is_disabled = 0 AND is_not_trusted = 0)
       OR EXISTS (SELECT 1 FROM sys.columns WHERE object_id = @t AND name IN (N'Stufe', N'ElternStufe'))
       OR EXISTS (SELECT 1 FROM sys.objects WHERE name IN (N'CK_Inhaltseinheit_Seitenbereich_Stufen',
                      N'CK_Inhaltseinheit_Abschnitt', N'FK_Inhaltseinheit_Abschnitt', N'UQ_Inhaltseinheit_ID_HeftEintrag_Stufe'))
       OR EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = @t
                  AND name IN (N'UX_Inhaltseinheit_HeftEintrag_LfdNr', N'UX_Inhaltseinheit_Parent_LfdNr'))
        THROW 50702, N'Unerwarteter Objektstand. Nichts wurde geändert.', 1;

    IF EXISTS (SELECT 1 FROM dbo.Inhaltseinheit WHERE ParentInhaltseinheitID IS NOT NULL)
        THROW 50703, N'Es gibt bereits Datensätze mit Elternteil. Nichts wurde geändert.', 1;
    IF EXISTS (SELECT 1 FROM dbo.Inhaltseinheit WHERE HeftEintragID IS NOT NULL AND LfdNr IS NOT NULL
               GROUP BY HeftEintragID, LfdNr HAVING COUNT(*) > 1)
        THROW 50704, N'Doppelte Ordnungsnummern im Bestand. Nichts wurde geändert; fachliche Klärung nötig.', 1;

    -- Prüfsumme über alle gespeicherten Spalten (ohne berechnete), Zeilen nach Schlüssel geordnet
    DECLARE @summe nvarchar(max) = N'SELECT @h = HASHBYTES(''SHA2_256'', ISNULL((SELECT '
        + (SELECT STRING_AGG(CONVERT(nvarchar(max), QUOTENAME(name)), N', ') WITHIN GROUP (ORDER BY column_id)
           FROM sys.columns WHERE object_id = @t AND is_computed = 0)
        + N' FROM dbo.Inhaltseinheit ORDER BY InhaltseinheitID FOR JSON PATH, INCLUDE_NULL_VALUES), N''''))';
    DECLARE @vorher varbinary(32), @nachher varbinary(32);
    EXEC sys.sp_executesql @summe, N'@h varbinary(32) OUTPUT', @h = @vorher OUTPUT;

    ALTER TABLE dbo.Inhaltseinheit ADD
        Stufe AS (CASE WHEN ParentInhaltseinheitID IS NULL THEN CONVERT(tinyint, 1) ELSE CONVERT(tinyint, 2) END) PERSISTED NOT NULL,
        ElternStufe AS (CASE WHEN ParentInhaltseinheitID IS NULL THEN CONVERT(tinyint, NULL) ELSE CONVERT(tinyint, 1) END) PERSISTED;
    EXEC sys.sp_executesql N'
        ALTER TABLE dbo.Inhaltseinheit ADD CONSTRAINT UQ_Inhaltseinheit_ID_HeftEintrag_Stufe
            UNIQUE (InhaltseinheitID, HeftEintragID, Stufe);
        ALTER TABLE dbo.Inhaltseinheit WITH CHECK ADD CONSTRAINT FK_Inhaltseinheit_Abschnitt
            FOREIGN KEY (ParentInhaltseinheitID, HeftEintragID, ElternStufe)
            REFERENCES dbo.Inhaltseinheit (InhaltseinheitID, HeftEintragID, Stufe);
        ALTER TABLE dbo.Inhaltseinheit WITH CHECK ADD CONSTRAINT CK_Inhaltseinheit_Abschnitt CHECK (
            ParentInhaltseinheitID IS NULL
            OR (HeftEintragID IS NOT NULL AND LfdNr IS NOT NULL AND LfdNr >= 1 AND SeiteVon IS NOT NULL));
        CREATE UNIQUE NONCLUSTERED INDEX UX_Inhaltseinheit_HeftEintrag_LfdNr ON dbo.Inhaltseinheit (HeftEintragID, LfdNr)
            WHERE ParentInhaltseinheitID IS NULL AND HeftEintragID IS NOT NULL AND LfdNr IS NOT NULL;
        CREATE UNIQUE NONCLUSTERED INDEX UX_Inhaltseinheit_Parent_LfdNr ON dbo.Inhaltseinheit (ParentInhaltseinheitID, LfdNr)
            WHERE ParentInhaltseinheitID IS NOT NULL;';
    EXEC sys.sp_rename N'dbo.CK_Inhaltseinheit_Seitenbereich', N'CK_Inhaltseinheit_Seitenbereich_Stufen', N'OBJECT';

    EXEC sys.sp_executesql @summe, N'@h varbinary(32) OUTPUT', @h = @nachher OUTPUT;
    IF @vorher IS NULL OR @nachher IS NULL OR @vorher <> @nachher OR @anzahl <> (SELECT COUNT(*) FROM dbo.Inhaltseinheit)
        THROW 50705, N'Der Datenbestand hat sich verändert. Migration zurückgenommen.', 1;
    IF (SELECT COUNT(*) FROM sys.check_constraints WHERE parent_object_id = @t AND is_disabled = 0 AND is_not_trusted = 0
            AND name IN (N'CK_Inhaltseinheit_Seitenbereich_Stufen', N'CK_Inhaltseinheit_Abschnitt')) <> 2
       OR NOT EXISTS (SELECT 1 FROM sys.foreign_keys WHERE parent_object_id = @t AND name = N'FK_Inhaltseinheit_Abschnitt'
            AND is_disabled = 0 AND is_not_trusted = 0 AND delete_referential_action = 0 AND update_referential_action = 0)
       OR (SELECT COUNT(*) FROM sys.indexes WHERE object_id = @t AND is_unique = 1 AND is_disabled = 0
            AND name IN (N'UX_Inhaltseinheit_HeftEintrag_LfdNr', N'UX_Inhaltseinheit_Parent_LfdNr',
                         N'UQ_Inhaltseinheit_ID_HeftEintrag_Stufe')) <> 3
        THROW 50706, N'Nachprüfung der Objekte fehlgeschlagen.', 1;
    -- Volltextvergleich der Definitionen (für die Leseanmeldung des Programms nicht sichtbar), danach Kennung setzen
    IF EXISTS (SELECT 1 FROM (VALUES
        (N'Stufe', N'(case when [ParentInhaltseinheitID] IS NULL then CONVERT([tinyint],(1)) else CONVERT([tinyint],(2)) end)'),
        (N'ElternStufe', N'(case when [ParentInhaltseinheitID] IS NULL then CONVERT([tinyint],NULL) else CONVERT([tinyint],(1)) end)'),
        (N'CK_Inhaltseinheit_Abschnitt', N'([ParentInhaltseinheitID] IS NULL OR [HeftEintragID] IS NOT NULL AND [LfdNr] IS NOT NULL AND [LfdNr]>=(1) AND [SeiteVon] IS NOT NULL)'),
        (N'CK_Inhaltseinheit_Seitenbereich_Stufen', N'(([SeiteVon] IS NULL OR [SeiteVon]>=(1)) AND ([SeiteBis] IS NULL OR [SeiteBis]>=(1)) AND ([SeiteVon] IS NOT NULL OR [SeiteBis] IS NULL) AND ([SeiteVon] IS NULL OR [SeiteBis] IS NULL OR [SeiteVon]<=[SeiteBis]))'),
        (N'UX_Inhaltseinheit_HeftEintrag_LfdNr', N'([ParentInhaltseinheitID] IS NULL AND [HeftEintragID] IS NOT NULL AND [LfdNr] IS NOT NULL)'),
        (N'UX_Inhaltseinheit_Parent_LfdNr', N'([ParentInhaltseinheitID] IS NOT NULL)')
        ) s (Name, Soll)
        LEFT JOIN (SELECT name, definition FROM sys.computed_columns WHERE object_id = @t
                   UNION ALL SELECT name, definition FROM sys.check_constraints WHERE parent_object_id = @t
                   UNION ALL SELECT name, filter_definition FROM sys.indexes WHERE object_id = @t AND has_filter = 1) i ON i.name = s.Name
        WHERE i.definition IS NULL OR i.definition COLLATE Latin1_General_100_BIN2 <> s.Soll)
        THROW 50709, N'Definition eines Schutzobjekts weicht ab. Migration zurückgenommen.', 1;
    DECLARE @name sysname, @art varchar(20), @wert nvarchar(200);
    DECLARE kennungen CURSOR LOCAL FAST_FORWARD FOR SELECT n, a FROM (VALUES (N'Stufe', 'COLUMN'), (N'ElternStufe', 'COLUMN'),
        (N'CK_Inhaltseinheit_Abschnitt', 'CONSTRAINT'), (N'CK_Inhaltseinheit_Seitenbereich_Stufen', 'CONSTRAINT'),
        (N'UX_Inhaltseinheit_HeftEintrag_LfdNr', 'INDEX'), (N'UX_Inhaltseinheit_Parent_LfdNr', 'INDEX')) k (n, a);
    OPEN kennungen;
    FETCH NEXT FROM kennungen INTO @name, @art;
    WHILE @@FETCH_STATUS = 0
    BEGIN
        SET @wert = N'ORD-040.1a:' + @name;
        EXEC sys.sp_addextendedproperty @name = N'OrdinataAbschnitt', @value = @wert, @level0type = N'SCHEMA', @level0name = N'dbo',
             @level1type = N'TABLE', @level1name = N'Inhaltseinheit', @level2type = @art, @level2name = @name;
        FETCH NEXT FROM kennungen INTO @name, @art;
    END;
    COMMIT TRANSACTION;
    SELECT CONCAT(N'ORD-040.1 bereitgestellt; Zeilen ', @anzahl, N'; Prüfsumme vorher = nachher ',
                  CONVERT(varchar(64), @nachher, 2)) AS Ergebnis;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
