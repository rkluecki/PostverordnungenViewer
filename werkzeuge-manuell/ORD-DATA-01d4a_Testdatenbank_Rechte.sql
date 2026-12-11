/*
  ORD-DATA-01d.4a - Rechte der Test-Logins in QuellenDB_TMP_D4A, abgeleitet aus der lesenden Rechtefeststellung A1b der
  QuellenDB (Ordinata_Pruefung -> Ordinata_TMP_D4A_Lesen, Ordinata_Schreiben -> Ordinata_TMP_D4A_Schreiben).
  Diagramm-DENYs entfallen (Diagrammobjekte existieren in der Testdatenbank nicht). Automatisch erzeugt.
*/
DECLARE @d4aGuid uniqueidentifier = TRY_CONVERT(uniqueidentifier, SESSION_CONTEXT(N'OrdinataD4aGuid'));
IF ISNULL(@@SERVERNAME, N'') <> N'RONALD-PC\SQLEXPRESS'
    OR ISNULL(DB_NAME(), N'') <> N'QuellenDB_TMP_D4A'
    OR @d4aGuid IS NULL OR @d4aGuid = 'EDD25FC7-A58A-4D81-9B3F-33049090C499'
    OR NOT EXISTS (SELECT 1 FROM sys.database_recovery_status WHERE database_id = DB_ID() AND database_guid = @d4aGuid)
    THROW 50401, N'D4A-Zielidentitaet fehlt oder weicht ab.', 1;
DENY DELETE TO [Ordinata_TMP_D4A_Lesen];
DENY INSERT TO [Ordinata_TMP_D4A_Lesen];
DENY UPDATE TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[Heft] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[HeftEintrag] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[HeftEintragTyp] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[HilfeHinweis] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[HilfeSchritt] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[HilfeThema] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[Inhaltseinheit] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[Inhaltstyp] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[OcrPruefentscheidung] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[OrdinataOcrKontrolle] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[Quelle] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[SeitenMapping] TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.[SeitenOCR] TO [Ordinata_TMP_D4A_Lesen];
GRANT DELETE ON OBJECT::dbo.[Heft] TO [Ordinata_TMP_D4A_Schreiben];
GRANT DELETE ON OBJECT::dbo.[HilfeHinweis] TO [Ordinata_TMP_D4A_Schreiben];
GRANT DELETE ON OBJECT::dbo.[HilfeSchritt] TO [Ordinata_TMP_D4A_Schreiben];
GRANT DELETE ON OBJECT::dbo.[HilfeThema] TO [Ordinata_TMP_D4A_Schreiben];
GRANT DELETE ON OBJECT::dbo.[Inhaltseinheit] TO [Ordinata_TMP_D4A_Schreiben];
GRANT DELETE ON OBJECT::dbo.[OrdinataOcrKontrolle] TO [Ordinata_TMP_D4A_Schreiben];
GRANT DELETE ON OBJECT::dbo.[Quelle] TO [Ordinata_TMP_D4A_Schreiben];
GRANT DELETE ON OBJECT::dbo.[SeitenMapping] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[Heft] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[HeftEintrag] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[HilfeHinweis] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[HilfeSchritt] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[HilfeThema] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[Inhaltseinheit] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[OcrPruefentscheidung] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[OrdinataOcrKontrolle] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[Quelle] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[SeitenMapping] TO [Ordinata_TMP_D4A_Schreiben];
GRANT INSERT ON OBJECT::dbo.[SeitenOCR] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[Heft] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[HeftEintrag] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[HeftEintragTyp] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[HilfeHinweis] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[HilfeSchritt] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[HilfeThema] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[Inhaltseinheit] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[Inhaltstyp] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[OcrPruefentscheidung] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[OrdinataOcrKontrolle] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[Quelle] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[SeitenMapping] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.[SeitenOCR] TO [Ordinata_TMP_D4A_Schreiben];
GRANT UPDATE ON OBJECT::dbo.[Heft] TO [Ordinata_TMP_D4A_Schreiben];
GRANT UPDATE ON OBJECT::dbo.[HeftEintrag] TO [Ordinata_TMP_D4A_Schreiben];
GRANT UPDATE ON OBJECT::dbo.[HilfeHinweis] TO [Ordinata_TMP_D4A_Schreiben];
GRANT UPDATE ON OBJECT::dbo.[HilfeSchritt] TO [Ordinata_TMP_D4A_Schreiben];
GRANT UPDATE ON OBJECT::dbo.[Inhaltseinheit] TO [Ordinata_TMP_D4A_Schreiben];
GRANT UPDATE ON OBJECT::dbo.[OcrPruefentscheidung] TO [Ordinata_TMP_D4A_Schreiben];
GRANT UPDATE ON OBJECT::dbo.[OrdinataOcrKontrolle] TO [Ordinata_TMP_D4A_Schreiben];
GRANT UPDATE ON OBJECT::dbo.[SeitenMapping] TO [Ordinata_TMP_D4A_Schreiben];
GRANT UPDATE ON OBJECT::dbo.[SeitenOCR] TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT ON OBJECT::dbo.OcrSeitenbewertung TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT ON OBJECT::dbo.OcrSeitenHistorie TO [Ordinata_TMP_D4A_Lesen];
GRANT SELECT, INSERT, UPDATE ON OBJECT::dbo.OcrSeitenbewertung TO [Ordinata_TMP_D4A_Schreiben];
GRANT SELECT, INSERT ON OBJECT::dbo.OcrSeitenHistorie TO [Ordinata_TMP_D4A_Schreiben];
DENY UPDATE, DELETE ON OBJECT::dbo.OcrSeitenHistorie TO [Ordinata_TMP_D4A_Schreiben];
DENY DELETE ON OBJECT::dbo.OcrSeitenbewertung TO [Ordinata_TMP_D4A_Schreiben];
