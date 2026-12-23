/* ORD-NAV-04.3 - synthetische Daten fuer die Schreibabnahme des Navigationskonzepts (D1a-D1d, Erfassung).
   Aufruf nur durch ORD-NAV-04.3_Testumgebung_einrichten_Admin.ps1 im identitaetsgebundenen Testziel
   QuellenDB_TMP_R06 (Verfahren ORD-R06.2b). Parameter @Guid = GUID der Testdatenbank. Ein Batch, keine GO.

   Gebiet "NAV-Testgebiet", je Band 30 Seiten (BildIndex = Seite = LogischeSeite, Datei nav-<Jahr>-<nn>.jpg):
     1844 NAV Abnahmeband      Heft I (1-6), Heft III (13-20)          praktische Abnahme (NAV-03, J)
     1845 NAV Altkonfliktband  Heft A (1-8), Heft B (5-12) KONFLIKT     AK61 im Dialog (D1d)
     1846 NAV Testband D1      Heft I (1-6), Heft III (13-20)          automatischer SQL-Server-Test
     1847 NAV Testband Alt     Heft A (1-8), Heft B (5-12) KONFLIKT     automatischer SQL-Server-Test AK61/AK62
   Die Altkonflikte werden bewusst direkt angelegt (ohne Anwendung), weil der Bestand keinen enthaelt. */
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF @@SERVERNAME <> N'RONALD-PC\SQLEXPRESS' OR DB_NAME() <> N'QuellenDB_TMP_R06'
    OR @Guid IS NULL OR @Guid = 'EDD25FC7-A58A-4D81-9B3F-33049090C499'
    OR NOT EXISTS (SELECT 1 FROM sys.database_recovery_status WHERE database_id = DB_ID() AND database_guid = @Guid)
    THROW 50641, N'Kein gebundenes Testziel QuellenDB_TMP_R06.', 1;
IF EXISTS (SELECT 1 FROM dbo.Quelle) OR EXISTS (SELECT 1 FROM dbo.Heft)
    THROW 50642, N'Leeres Grundschema erforderlich (NAV-Daten nur einmal je Einrichtung).', 1;

BEGIN TRY
    BEGIN TRANSACTION;
    INSERT dbo.QuelleTyp (Bezeichnung) VALUES (N'Test');
    DECLARE @typ int = SCOPE_IDENTITY();
    INSERT dbo.Status (Bezeichnung) VALUES (N'Test');
    DECLARE @status int = SCOPE_IDENTITY();
    INSERT dbo.HeftEintragTyp (Bezeichnung, Sortierung, IstAktiv) VALUES (N'Verordnung', 1, 1), (N'Bekanntmachung', 2, 1);

    DECLARE @baende TABLE (Jahr int PRIMARY KEY, Titel nvarchar(100), BandID int NULL);
    INSERT @baende (Jahr, Titel) VALUES
        (1844, N'NAV Abnahmeband'), (1845, N'NAV Altkonfliktband'), (1846, N'NAV Testband D1'), (1847, N'NAV Testband Alt');
    DECLARE @jahr int = 1844, @band int;
    WHILE @jahr <= 1847
    BEGIN
        INSERT dbo.Quelle (EbeneTyp, Titel, QuelleTypID, StatusID, Land, Jahr)
        SELECT N'BAND', Titel, @typ, @status, N'NAV-Testgebiet', Jahr FROM @baende WHERE Jahr = @jahr;
        SET @band = SCOPE_IDENTITY();
        UPDATE @baende SET BandID = @band WHERE Jahr = @jahr;
        INSERT dbo.SeitenMapping (BandID, BildIndex, LogischeSeite, Dateiname)
        SELECT @band, n, CONVERT(nvarchar(20), n), CONCAT(N'nav-', @jahr, N'-', RIGHT(CONCAT(N'0', n), 2), N'.jpg')
        FROM (SELECT TOP (30) ROW_NUMBER() OVER (ORDER BY (SELECT NULL)) n FROM sys.all_objects) zahlen;
        SET @jahr += 1;
    END;

    INSERT dbo.Heft (BandID, HeftNummer, SeiteVon, SeiteBis, MappingIDVon, MappingIDBis)
    SELECT b.BandID, h.Nummer, h.Von, h.Bis,
           (SELECT MappingID FROM dbo.SeitenMapping m WHERE m.BandID = b.BandID AND m.BildIndex = h.Von),
           (SELECT MappingID FROM dbo.SeitenMapping m WHERE m.BandID = b.BandID AND m.BildIndex = h.Bis)
    FROM @baende b
    JOIN (VALUES (1844, N'I', 1, 6), (1844, N'III', 13, 20),
                 (1845, N'A', 1, 8), (1845, N'B', 5, 12),
                 (1846, N'I', 1, 6), (1846, N'III', 13, 20),
                 (1847, N'A', 1, 8), (1847, N'B', 5, 12)) h (Jahr, Nummer, Von, Bis) ON h.Jahr = b.Jahr;

    IF (SELECT COUNT(*) FROM dbo.Heft) <> 8 OR (SELECT COUNT(*) FROM dbo.SeitenMapping) <> 120
        OR EXISTS (SELECT 1 FROM dbo.Heft WHERE MappingIDVon IS NULL OR MappingIDBis IS NULL)
        THROW 50643, N'NAV-Testbestand unvollstaendig.', 1;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
SELECT COUNT(*) FROM dbo.Heft;
