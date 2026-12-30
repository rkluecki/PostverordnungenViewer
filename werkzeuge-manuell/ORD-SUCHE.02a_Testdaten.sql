/* ORD-SUCHE.02a - synthetische Daten für die Recherchetests, zusätzlich zu ORD-NAV-04.3 und ORD-040.1, NACH der
   Migration ORD-040.1. Nur im identitätsgebundenen Testziel QuellenDB_TMP_R06; Parameter @Guid. Ein Batch.
   Mehrjahresband 1850-1855 in eigenem Gebiet (8 Seiten), dazu eine
   OCR-Seite im Band 1848 des anderen Gebiets. "Prinzbach" steht je einmal in jeder fachlichen Ebene. */
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF @@SERVERNAME <> N'RONALD-PC\SQLEXPRESS' OR DB_NAME() <> N'QuellenDB_TMP_R06'
    OR @Guid IS NULL OR @Guid = 'EDD25FC7-A58A-4D81-9B3F-33049090C499'
    OR NOT EXISTS (SELECT 1 FROM sys.database_recovery_status WHERE database_id = DB_ID() AND database_guid = @Guid)
    THROW 50720, N'Kein gebundenes Testziel QuellenDB_TMP_R06.', 1;
IF COL_LENGTH(N'dbo.Inhaltseinheit', N'Stufe') IS NULL
    THROW 50721, N'Migration ORD-040.1 erforderlich.', 1;
IF EXISTS (SELECT 1 FROM dbo.Quelle WHERE Land = N'SUCH-Testgebiet') OR EXISTS (SELECT 1 FROM dbo.SeitenOCR)
    THROW 50722, N'Testdaten ORD-SUCHE.02a sind bereits vorhanden.', 1;
BEGIN TRY
    BEGIN TRANSACTION;
    DECLARE @nl nchar(2) = NCHAR(13) + NCHAR(10);
    INSERT dbo.Quelle (EbeneTyp, Titel, QuelleTypID, StatusID, Land, Jahr, JahrVon, JahrBis)
    SELECT N'BAND', N'Suche Testband', MIN(QuelleTypID), MIN(StatusID), N'SUCH-Testgebiet', 1850, 1850, 1855 FROM dbo.Quelle;
    DECLARE @band int = SCOPE_IDENTITY();
    INSERT dbo.SeitenMapping (BandID, BildIndex, LogischeSeite, Dateiname)
    SELECT @band, n, CONVERT(nvarchar(20), n), CONCAT(N'such-0', n, N'.jpg')
    FROM (VALUES (1),(2),(3),(4),(5),(6),(7),(8)) z (n);
    INSERT dbo.Heft (BandID, HeftNummer, SeiteVon, SeiteBis) VALUES (@band, N'S', 1, 8);
    DECLARE @heft int = SCOPE_IDENTITY(), @typ int = (SELECT MIN(HeftEintragTypID) FROM dbo.HeftEintragTyp);
    INSERT dbo.HeftEintrag (HeftID, HeftEintragTypID, Nro, Titel, Datum, SeiteVon, SeiteBis, Bemerkung, Forschungsnotiz, BandID)
    VALUES (@heft, @typ, N'16', N'Vorgänger', NULL, 1, 8, NULL, NULL, @band);
    INSERT dbo.HeftEintrag (HeftID, HeftEintragTypID, Nro, Titel, Datum, SeiteVon, SeiteBis, Bemerkung, Forschungsnotiz, BandID)
    VALUES (@heft, @typ, N'17', N'Botenordnung Prinzbach', '1850-03-02', 3, 7, N'Taxe 100 %', N'Kurswechsel vermutet', @band);
    DECLARE @e int = SCOPE_IDENTITY(), @it int = (SELECT MIN(InhaltstypID) FROM dbo.Inhaltstyp);
    INSERT dbo.Inhaltseinheit (HeftEintragID, InhaltstypID, LfdNr, Ueberschrift, SeiteVon, SeiteBis, BandID)
    VALUES (@e, @it, 1, N'Einleitung', 3, 4, @band), (@e, @it, 2, N'Taxe nach Prinzbach', 4, 7, @band);
    DECLARE @i int = (SELECT InhaltseinheitID FROM dbo.Inhaltseinheit WHERE HeftEintragID = @e AND LfdNr = 2);
    INSERT dbo.Inhaltseinheit (HeftEintragID, InhaltstypID, LfdNr, Ueberschrift, SeiteVon, SeiteBis, BandID, ParentInhaltseinheitID)
    VALUES (@e, @it, 1, N'Porto', 4, 5, @band, @i), (@e, @it, 2, N'Bote bis Prinzbach', 6, NULL, @band, @i);

    INSERT dbo.SeitenOCR (BandID, BildIndex, Dateiname, LogischeSeite, OCRText, OCRTextKorrigiert, OCRQuelle, OCRFormat, MappingID)
    SELECT @band, m.BildIndex, m.Dateiname, m.LogischeSeite, x.o, x.k, N'Test', N'TXT', m.MappingID
    FROM (VALUES (1, N'Ohne das gesuchte Wort. 100 % [x]_y', NULL),
                 (2, N'Der Bote geht nach Prinz-' + @nl + N'bach und zurück.', NULL),
                 (3, N'Der Bote geht nach Prinz' + @nl + N'bach und zurück.', NULL),
                 (4, N'Weg nach Pnnzbach.', N'Weg nach Prinzbach.'),
                 (5, N'Prinzbach, dann wieder Prinzbach.', NULL),
                 (7, N'Die Poſt für Größe ' + NCHAR(55357) + NCHAR(56832) + N' danach Ende.', NULL),
                 (8, NULL, NULL)) x (n, o, k)
    JOIN dbo.SeitenMapping m ON m.BandID = @band AND m.BildIndex = x.n;
    INSERT dbo.SeitenOCR (BandID, BildIndex, Dateiname, LogischeSeite, OCRText, OCRQuelle, OCRFormat, MappingID)
    SELECT m.BandID, m.BildIndex, m.Dateiname, m.LogischeSeite, N'Prinzbach in anderem Gebiet.', N'Test', N'TXT', m.MappingID
    FROM dbo.SeitenMapping m JOIN dbo.Quelle q ON q.QuelleID = m.BandID WHERE q.Jahr = 1848 AND m.BildIndex = 12;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
SELECT COUNT(*) FROM dbo.SeitenOCR;
