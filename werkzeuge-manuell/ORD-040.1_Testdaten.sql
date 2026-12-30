/* ORD-040.1 - synthetische Daten für AbschnittSqlServerTest, zusätzlich zu ORD-NAV-04.3_Testdaten.sql und VOR der
   Migration einzuspielen. Nur im identitätsgebundenen Testziel QuellenDB_TMP_R06; Parameter @Guid. Ein Batch.
   Band 1848: Heft T (1-30); Hefteinträge A (5-20) und B (5-20) für die Tests, "Bestand" (1-30) mit Altdaten. */
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF @@SERVERNAME <> N'RONALD-PC\SQLEXPRESS' OR DB_NAME() <> N'QuellenDB_TMP_R06'
    OR @Guid IS NULL OR @Guid = 'EDD25FC7-A58A-4D81-9B3F-33049090C499'
    OR NOT EXISTS (SELECT 1 FROM sys.database_recovery_status WHERE database_id = DB_ID() AND database_guid = @Guid)
    THROW 50710, N'Kein gebundenes Testziel QuellenDB_TMP_R06.', 1;
IF EXISTS (SELECT 1 FROM dbo.Quelle WHERE Jahr = 1848) OR EXISTS (SELECT 1 FROM dbo.Inhaltseinheit)
    THROW 50711, N'Testdaten ORD-040.1 sind bereits vorhanden.', 1;
BEGIN TRY
    BEGIN TRANSACTION;
    INSERT dbo.Quelle (EbeneTyp, Titel, QuelleTypID, StatusID, Land, Jahr)
    SELECT N'BAND', N'Abschnitte Testband', MIN(QuelleTypID), MIN(StatusID), N'NAV-Testgebiet', 1848 FROM dbo.Quelle;
    DECLARE @band int = SCOPE_IDENTITY();
    INSERT dbo.SeitenMapping (BandID, BildIndex, LogischeSeite, Dateiname)
    SELECT @band, n, CONVERT(nvarchar(20), n), CONCAT(N'abs-', RIGHT(CONCAT(N'0', n), 2), N'.jpg')
    FROM (SELECT TOP (30) ROW_NUMBER() OVER (ORDER BY (SELECT NULL)) n FROM sys.all_objects) z;
    INSERT dbo.Heft (BandID, HeftNummer, SeiteVon, SeiteBis) VALUES (@band, N'T', 1, 30);
    DECLARE @heft int = SCOPE_IDENTITY();
    INSERT dbo.HeftEintrag (HeftID, HeftEintragTypID, Titel, SeiteVon, SeiteBis, BandID)
    SELECT @heft, (SELECT MIN(HeftEintragTypID) FROM dbo.HeftEintragTyp), t, v, b, @band
    FROM (VALUES (N'ABS-A', 5, 20), (N'ABS-B', 5, 20), (N'ABS-Bestand', 1, 30)) x (t, v, b);
    INSERT dbo.Inhaltstyp (Bezeichnung, Sortierung, Aktiv) VALUES (N'Abschnitt', 10, 1), (N'Bekanntmachung', 30, 1);
    DECLARE @e int = (SELECT HeftEintragID FROM dbo.HeftEintrag WHERE Titel = N'ABS-Bestand');
    -- Altbestand mit Lücke, ohne Nummer, Nummer 0, ohne Endseite, Sonderzeichen und altem Änderungsdatum
    INSERT dbo.Inhaltseinheit (HeftEintragID, InhaltstypID, LfdNr, Ueberschrift, SeiteVon, SeiteBis, Bemerkung, BandID, ErstelltAm, GeaendertAm)
    SELECT @e, (SELECT MIN(InhaltstypID) FROM dbo.Inhaltstyp), nr, t, v, b, bem, @band, '2026-01-02T03:04:05.1234567', '2026-01-02T03:04:05.1234567'
    FROM (VALUES (0, N'Null', 1, 2, NULL), (1, N'Größe § 4 „Test“', 2, 5, N'Zeile 1' + NCHAR(13) + NCHAR(10) + N'Zeile 2'),
                 (3, N'Lücke', 5, NULL, N''), (NULL, N'ohne Nr. A', 6, 6, NULL), (NULL, N'ohne Nr. B', 7, 9, NULL)) x (nr, t, v, b, bem);
    -- Stabiler Mapping-Bezug wie beim Anlegen über das Programm (Voraussetzung jeder Umordnung)
    UPDATE b SET MappingIDVon = mv.MappingID, MappingIDBis = mb.MappingID FROM dbo.Heft b
        JOIN dbo.SeitenMapping mv ON mv.BandID = b.BandID AND mv.BildIndex = b.SeiteVon
        LEFT JOIN dbo.SeitenMapping mb ON mb.BandID = b.BandID AND mb.BildIndex = b.SeiteBis WHERE b.BandID = @band;
    UPDATE b SET MappingIDVon = mv.MappingID, MappingIDBis = mb.MappingID FROM dbo.HeftEintrag b
        JOIN dbo.SeitenMapping mv ON mv.BandID = b.BandID AND mv.BildIndex = b.SeiteVon
        LEFT JOIN dbo.SeitenMapping mb ON mb.BandID = b.BandID AND mb.BildIndex = b.SeiteBis WHERE b.BandID = @band;
    UPDATE b SET MappingIDVon = mv.MappingID, MappingIDBis = mb.MappingID FROM dbo.Inhaltseinheit b
        JOIN dbo.SeitenMapping mv ON mv.BandID = b.BandID AND mv.BildIndex = b.SeiteVon
        LEFT JOIN dbo.SeitenMapping mb ON mb.BandID = b.BandID AND mb.BildIndex = b.SeiteBis WHERE b.BandID = @band;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
SELECT COUNT(*) FROM dbo.Inhaltseinheit;
