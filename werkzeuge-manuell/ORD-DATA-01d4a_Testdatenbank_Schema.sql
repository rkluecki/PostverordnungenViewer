/*
  ORD-DATA-01d.4a - Schema der temporaeren Testdatenbank QuellenDB_TMP_D4A
  Automatisch erzeugt durch betrieb/nachweise/ORD-DATA-01d.4a/generator/erzeuge_testschema.py aus der lesenden
  Katalogfeststellung A1 der QuellenDB (09.12.2026). Nicht von Hand aendern. Nur in einer leeren Datenbank
  QuellenDB_TMP_D4A ausfuehren (Aufruf durch ORD-DATA-01d4a_Testdatenbank_einrichten_Admin.ps1).
  Weggelassene FKs (Ziel/Quelle ausserhalb des Umfangs, ausserhalb des Abnahmeumfangs): FK_InhaltseinheitBegriff_Begriff, FK_InhaltseinheitKoerperschaft_Koerperschaft, FK_InhaltseinheitOrt_Ort, FK_InhaltseinheitPerson_Funktion, FK_InhaltseinheitPerson_Ort, FK_InhaltseinheitPerson_Person, FK_QKH_Koerperschaft, FK_VBB_VonVerordnungBetreff, FK_VBB_ZuVerordnungBetreff, FK__Beteiligu__Koerp__70DDC3D8, FK__Beteiligu__Perso__6FE99F9F, FK__Beteiligu__Rolle__71D1E811, FK__QuelleSch__Schla__6477ECF3
*/
DECLARE @d4aGuid uniqueidentifier = TRY_CONVERT(uniqueidentifier, SESSION_CONTEXT(N'OrdinataD4aGuid'));
IF ISNULL(@@SERVERNAME, N'') <> N'RONALD-PC\SQLEXPRESS'
    OR ISNULL(DB_NAME(), N'') <> N'QuellenDB_TMP_D4A'
    OR @d4aGuid IS NULL OR @d4aGuid = 'EDD25FC7-A58A-4D81-9B3F-33049090C499'
    OR NOT EXISTS (SELECT 1 FROM sys.database_recovery_status WHERE database_id = DB_ID() AND database_guid = @d4aGuid)
    THROW 50401, N'D4A-Zielidentitaet fehlt oder weicht ab.', 1;
IF EXISTS (SELECT 1 FROM sys.objects WHERE is_ms_shipped = 0) THROW 50402, N'QuellenDB_TMP_D4A ist nicht leer - Schema wird nicht angelegt.', 1;

CREATE TABLE dbo.[Beteiligung] (
    [BeteiligungID] int IDENTITY(1,1) NOT NULL,
    [QuelleID] int NOT NULL,
    [PersonID] int NULL,
    [KoerperschaftID] int NULL,
    [RolleID] int NOT NULL,
    [Bemerkung] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    CONSTRAINT [PK__Beteilig__C73602A6C76A4F1B] PRIMARY KEY CLUSTERED ([BeteiligungID])
);
CREATE TABLE dbo.[BriefQuelleLink] (
    [LinkID] int IDENTITY(1,1) NOT NULL,
    [QuelleID] int NOT NULL,
    [KatalogNr] bigint NOT NULL,
    [Bezugstyp] nvarchar(100) COLLATE Latin1_General_CI_AS NULL,
    [Bemerkung] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [ErstelltAm] datetime2(7) NULL CONSTRAINT [DF__BriefQuel__Erste__6754599E] DEFAULT (sysdatetime()),
    CONSTRAINT [PK__BriefQue__2D1221555A9E1EDE] PRIMARY KEY CLUSTERED ([LinkID])
);
CREATE TABLE dbo.[Datei] (
    [DateiID] int IDENTITY(1,1) NOT NULL,
    [QuelleID] int NOT NULL,
    [Dateityp] nvarchar(50) COLLATE Latin1_General_CI_AS NOT NULL,
    [Dateiname] nvarchar(260) COLLATE Latin1_General_CI_AS NOT NULL,
    [Dateipfad] nvarchar(1000) COLLATE Latin1_General_CI_AS NOT NULL,
    [Beschreibung] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [IstHauptdatei] bit NULL CONSTRAINT [DF__Datei__IstHauptd__5EBF139D] DEFAULT ((0)),
    [ErstelltAm] datetime2(7) NULL CONSTRAINT [DF__Datei__ErstelltA__5FB337D6] DEFAULT (sysdatetime()),
    CONSTRAINT [PK__Datei__191F9ED41BD88EFB] PRIMARY KEY CLUSTERED ([DateiID])
);
CREATE TABLE dbo.[Heft] (
    [HeftID] int IDENTITY(1,1) NOT NULL,
    [BandID] int NOT NULL,
    [HeftNummer] nvarchar(50) COLLATE Latin1_General_CI_AS NOT NULL,
    [Titel] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [AusgabeDatum] date NULL,
    [SeiteVon] int NULL,
    [SeiteBis] int NULL,
    [Bemerkung] nvarchar(1000) COLLATE Latin1_General_CI_AS NULL,
    [Sortierung] int NOT NULL CONSTRAINT [DF__Heft__Sortierung__0880433F] DEFAULT ((0)),
    [IstAktiv] bit NOT NULL CONSTRAINT [DF__Heft__IstAktiv__09746778] DEFAULT ((1)),
    [Ort] nvarchar(255) COLLATE Latin1_General_CI_AS NULL,
    CONSTRAINT [PK__Heft__736D65D6845166CD] PRIMARY KEY CLUSTERED ([HeftID])
);
CREATE TABLE dbo.[HeftEintrag] (
    [HeftEintragID] int IDENTITY(1,1) NOT NULL,
    [HeftID] int NOT NULL,
    [HeftEintragTypID] int NOT NULL,
    [Nro] nvarchar(50) COLLATE Latin1_General_CI_AS NULL,
    [Titel] nvarchar(500) COLLATE Latin1_General_CI_AS NOT NULL,
    [Datum] date NULL,
    [SeiteVon] int NOT NULL,
    [SeiteBis] int NULL,
    [Sortierung] int NOT NULL CONSTRAINT [DF__HeftEintr__Sorti__10216507] DEFAULT ((0)),
    [Bemerkung] nvarchar(1000) COLLATE Latin1_General_CI_AS NULL,
    [IstAktiv] bit NOT NULL CONSTRAINT [DF__HeftEintr__IstAk__11158940] DEFAULT ((1)),
    [Forschungsnotiz] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    CONSTRAINT [PK__HeftEint__76E0586C6CF1A4E9] PRIMARY KEY CLUSTERED ([HeftEintragID])
);
CREATE TABLE dbo.[HeftEintragTyp] (
    [HeftEintragTypID] int IDENTITY(1,1) NOT NULL,
    [Bezeichnung] nvarchar(100) COLLATE Latin1_General_CI_AS NOT NULL,
    [Beschreibung] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [Sortierung] int NOT NULL CONSTRAINT [DF__HeftEintr__Sorti__0C50D423] DEFAULT ((0)),
    [IstAktiv] bit NOT NULL CONSTRAINT [DF__HeftEintr__IstAk__0D44F85C] DEFAULT ((1)),
    CONSTRAINT [PK__HeftEint__DB9D01A06CDF6C94] PRIMARY KEY CLUSTERED ([HeftEintragTypID])
);
CREATE TABLE dbo.[HilfeHinweis] (
    [HilfeHinweisID] int IDENTITY(1,1) NOT NULL,
    [HilfeSchrittID] int NOT NULL,
    [Typ] nvarchar(50) COLLATE Latin1_General_CI_AS NOT NULL,
    [Text] nvarchar(max) COLLATE Latin1_General_CI_AS NOT NULL,
    [IstAktiv] bit NOT NULL CONSTRAINT [DF__HilfeHinw__IstAk__5C6CB6D7] DEFAULT ((1)),
    CONSTRAINT [PK__HilfeHin__20CFC92A0C33732E] PRIMARY KEY CLUSTERED ([HilfeHinweisID])
);
CREATE TABLE dbo.[HilfeSchritt] (
    [HilfeSchrittID] int IDENTITY(1,1) NOT NULL,
    [HilfeThemaID] int NOT NULL,
    [Reihenfolge] int NOT NULL,
    [Text] nvarchar(max) COLLATE Latin1_General_CI_AS NOT NULL,
    [IstAktiv] bit NOT NULL CONSTRAINT [DF__HilfeSchr__IstAk__589C25F3] DEFAULT ((1)),
    CONSTRAINT [PK__HilfeSch__90D8F7217BD811DD] PRIMARY KEY CLUSTERED ([HilfeSchrittID])
);
CREATE TABLE dbo.[HilfeThema] (
    [HilfeThemaID] int IDENTITY(1,1) NOT NULL,
    [Titel] nvarchar(200) COLLATE Latin1_General_CI_AS NOT NULL,
    [Sortierung] int NOT NULL CONSTRAINT [DF__HilfeThem__Sorti__54CB950F] DEFAULT ((0)),
    [IstAktiv] bit NOT NULL CONSTRAINT [DF__HilfeThem__IstAk__55BFB948] DEFAULT ((1)),
    CONSTRAINT [PK__HilfeThe__9B9B94A4C296EE73] PRIMARY KEY CLUSTERED ([HilfeThemaID])
);
CREATE TABLE dbo.[Inhaltseinheit] (
    [InhaltseinheitID] int IDENTITY(1,1) NOT NULL,
    [QuelleID] int NULL,
    [InhaltstypID] int NOT NULL,
    [ParentInhaltseinheitID] int NULL,
    [LfdNr] int NULL,
    [Ueberschrift] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [Kurztitel] nvarchar(200) COLLATE Latin1_General_CI_AS NULL,
    [SeiteVon] int NULL,
    [SeiteBis] int NULL,
    [ZeileVon] int NULL,
    [ZeileBis] int NULL,
    [TextOriginal] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [TextBereinigt] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [OCRText] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [IstUnsicher] bit NOT NULL CONSTRAINT [DF_Inhaltseinheit_IstUnsicher] DEFAULT ((0)),
    [Bemerkung] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [ErstelltAm] datetime2(7) NOT NULL CONSTRAINT [DF_Inhaltseinheit_ErstelltAm] DEFAULT (sysdatetime()),
    [GeaendertAm] datetime2(7) NOT NULL CONSTRAINT [DF_Inhaltseinheit_GeaendertAm] DEFAULT (sysdatetime()),
    [VerordnungBetreffID] int NULL,
    [HeftEintragID] int NULL,
    CONSTRAINT [PK_Inhaltseinheit] PRIMARY KEY CLUSTERED ([InhaltseinheitID])
);
CREATE TABLE dbo.[InhaltseinheitBegriff] (
    [InhaltseinheitBegriffID] int IDENTITY(1,1) NOT NULL,
    [InhaltseinheitID] int NOT NULL,
    [BegriffID] int NOT NULL,
    [Originaltext] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [Bemerkung] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    CONSTRAINT [PK_InhaltseinheitBegriff] PRIMARY KEY CLUSTERED ([InhaltseinheitBegriffID])
);
CREATE TABLE dbo.[InhaltseinheitKoerperschaft] (
    [InhaltseinheitKoerperschaftID] int IDENTITY(1,1) NOT NULL,
    [InhaltseinheitID] int NOT NULL,
    [KoerperschaftID] int NOT NULL,
    [Rolle] nvarchar(100) COLLATE Latin1_General_CI_AS NULL,
    [Originaltext] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [Bemerkung] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    CONSTRAINT [PK_InhaltseinheitKoerperschaft] PRIMARY KEY CLUSTERED ([InhaltseinheitKoerperschaftID])
);
CREATE TABLE dbo.[InhaltseinheitOrt] (
    [InhaltseinheitOrtID] int IDENTITY(1,1) NOT NULL,
    [InhaltseinheitID] int NOT NULL,
    [OrtID] int NOT NULL,
    [Rolle] nvarchar(100) COLLATE Latin1_General_CI_AS NULL,
    [Originaltext] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [Bemerkung] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    CONSTRAINT [PK_InhaltseinheitOrt] PRIMARY KEY CLUSTERED ([InhaltseinheitOrtID])
);
CREATE TABLE dbo.[InhaltseinheitPerson] (
    [InhaltseinheitPersonID] int IDENTITY(1,1) NOT NULL,
    [InhaltseinheitID] int NOT NULL,
    [PersonID] int NOT NULL,
    [FunktionID] int NULL,
    [OrtID] int NULL,
    [Erwaehnungsart] nvarchar(100) COLLATE Latin1_General_CI_AS NULL,
    [Originaltext] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [Bemerkung] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    CONSTRAINT [PK_InhaltseinheitPerson] PRIMARY KEY CLUSTERED ([InhaltseinheitPersonID])
);
CREATE TABLE dbo.[Inhaltstyp] (
    [InhaltstypID] int IDENTITY(1,1) NOT NULL,
    [Bezeichnung] nvarchar(100) COLLATE Latin1_General_CI_AS NOT NULL,
    [Beschreibung] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [Sortierung] int NULL,
    [Aktiv] bit NOT NULL CONSTRAINT [DF_Inhaltstyp_Aktiv] DEFAULT ((1)),
    CONSTRAINT [PK_Inhaltstyp] PRIMARY KEY CLUSTERED ([InhaltstypID]),
    CONSTRAINT [UQ_Inhaltstyp_Bezeichnung] UNIQUE NONCLUSTERED ([Bezeichnung])
);
CREATE TABLE dbo.[OcrPruefentscheidung] (
    [OcrPruefentscheidungID] int IDENTITY(1,1) NOT NULL,
    [BandID] int NOT NULL,
    [BildIndex] int NOT NULL,
    [Entscheidungsart] nvarchar(50) COLLATE Latin1_General_CI_AS NOT NULL,
    [Bemerkung] nvarchar(1000) COLLATE Latin1_General_CI_AS NULL,
    [GepruefteQuelle] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [IstErledigt] bit NOT NULL CONSTRAINT [DF_OcrPruefentscheidung_IstErledigt] DEFAULT ((1)),
    [GeprueftAm] datetime2(0) NOT NULL CONSTRAINT [DF_OcrPruefentscheidung_GeprueftAm] DEFAULT (sysdatetime()),
    CONSTRAINT [PK_OcrPruefentscheidung] PRIMARY KEY CLUSTERED ([OcrPruefentscheidungID]),
    CONSTRAINT [UQ_OcrPruefentscheidung_Band_Bild] UNIQUE NONCLUSTERED ([BandID], [BildIndex])
);
CREATE TABLE dbo.[OrdinataOcrKontrolle] (
    [OrdinataOcrKontrolleID] int IDENTITY(1,1) NOT NULL,
    [QuelleID] int NULL,
    [GebietBezeichnung] nvarchar(200) COLLATE Latin1_General_CI_AS NOT NULL,
    [JahrVon] int NULL,
    [JahrBis] int NULL,
    [BandJahrAnzeige] nvarchar(100) COLLATE Latin1_General_CI_AS NULL,
    [UnterbandTitel] nvarchar(300) COLLATE Latin1_General_CI_AS NULL,
    [QuellenTitel] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [ArchivName] nvarchar(300) COLLATE Latin1_General_CI_AS NULL,
    [QuellenUrl] nvarchar(1000) COLLATE Latin1_General_CI_AS NULL,
    [ManifestId] nvarchar(200) COLLATE Latin1_General_CI_AS NULL,
    [QuellenStatus] varchar(50) COLLATE Latin1_General_CI_AS NOT NULL CONSTRAINT [DF_OrdinataOcrKontrolle_QuellenStatus] DEFAULT ('UNBEKANNT'),
    [Erschliessbarkeit] varchar(50) COLLATE Latin1_General_CI_AS NOT NULL CONSTRAINT [DF_OrdinataOcrKontrolle_Erschliessbarkeit] DEFAULT ('GUT'),
    [OcrStatus] varchar(50) COLLATE Latin1_General_CI_AS NOT NULL CONSTRAINT [DF_OrdinataOcrKontrolle_OcrStatus] DEFAULT ('UNBEKANNT'),
    [ImportStatus] varchar(50) COLLATE Latin1_General_CI_AS NOT NULL CONSTRAINT [DF_OrdinataOcrKontrolle_ImportStatus] DEFAULT ('NICHT_ANGELEGT'),
    [PruefStatus] varchar(50) COLLATE Latin1_General_CI_AS NOT NULL CONSTRAINT [DF_OrdinataOcrKontrolle_PruefStatus] DEFAULT ('NICHT_GEPRUEFT'),
    [Prioritaet] varchar(30) COLLATE Latin1_General_CI_AS NOT NULL CONSTRAINT [DF_OrdinataOcrKontrolle_Prioritaet] DEFAULT ('MITTEL'),
    [SeitenGesamt] int NULL,
    [SeitenMitOcr] int NULL,
    [SeitenOhneOcr] int NULL,
    [NaechsterSchritt] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [Bemerkung] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [IstErledigt] bit NOT NULL CONSTRAINT [DF_OrdinataOcrKontrolle_IstErledigt] DEFAULT ((0)),
    [ErstelltAm] datetime2(7) NOT NULL CONSTRAINT [DF_OrdinataOcrKontrolle_ErstelltAm] DEFAULT (sysdatetime()),
    [GeaendertAm] datetime2(7) NULL,
    [ZuletztGeprueftAm] datetime2(7) NULL,
    CONSTRAINT [PK_OrdinataOcrKontrolle] PRIMARY KEY CLUSTERED ([OrdinataOcrKontrolleID]),
    CONSTRAINT [CK_OrdinataOcrKontrolle_Erschliessbarkeit] CHECK ([Erschliessbarkeit]='DERZEIT_NICHT_ERSCHLIESSBAR' OR [Erschliessbarkeit]='QUELLE_VORHANDEN_OCR_FEHLT' OR [Erschliessbarkeit]='NUR_EINZELFUNDE' OR [Erschliessbarkeit]='SCHWIERIG' OR [Erschliessbarkeit]='TEILWEISE' OR [Erschliessbarkeit]='GUT'),
    CONSTRAINT [CK_OrdinataOcrKontrolle_ImportStatus] CHECK ([ImportStatus]='IMPORT_FEHLER' OR [ImportStatus]='VOLLSTAENDIG_IMPORTIERT' OR [ImportStatus]='TEILWEISE_IMPORTIERT' OR [ImportStatus]='NICHT_IMPORTIERT' OR [ImportStatus]='BAND_ANGELEGT' OR [ImportStatus]='NICHT_ANGELEGT'),
    CONSTRAINT [CK_OrdinataOcrKontrolle_Jahre] CHECK ([JahrVon] IS NULL OR [JahrBis] IS NULL OR [JahrBis]>=[JahrVon]),
    CONSTRAINT [CK_OrdinataOcrKontrolle_OcrStatus] CHECK ([OcrStatus]='MAGISTER_VORGESEHEN' OR [OcrStatus]='EIGENE_OCR_NOETIG' OR [OcrStatus]='OCR_FEHLERHAFT' OR [OcrStatus]='OCR_VOLLSTAENDIG' OR [OcrStatus]='OCR_TEILWEISE' OR [OcrStatus]='OCR_FEHLT' OR [OcrStatus]='UNBEKANNT'),
    CONSTRAINT [CK_OrdinataOcrKontrolle_Prioritaet] CHECK ([Prioritaet]='NIEDRIG' OR [Prioritaet]='MITTEL' OR [Prioritaet]='HOCH' OR [Prioritaet]='SEHR_HOCH'),
    CONSTRAINT [CK_OrdinataOcrKontrolle_PruefStatus] CHECK ([PruefStatus]='NACHPRUEFUNG_NOETIG' OR [PruefStatus]='GEPRUEFT' OR [PruefStatus]='TEILWEISE_GEPRUEFT' OR [PruefStatus]='NICHT_GEPRUEFT'),
    CONSTRAINT [CK_OrdinataOcrKontrolle_QuellenStatus] CHECK ([QuellenStatus]='NICHT_DIGITAL' OR [QuellenStatus]='NUR_EINZELFUNDE' OR [QuellenStatus]='QUELLE_TEILWEISE' OR [QuellenStatus]='QUELLE_GEFUNDEN' OR [QuellenStatus]='QUELLE_FEHLT' OR [QuellenStatus]='UNBEKANNT'),
    CONSTRAINT [CK_OrdinataOcrKontrolle_Seiten] CHECK (([SeitenGesamt] IS NULL OR [SeitenGesamt]>=(0)) AND ([SeitenMitOcr] IS NULL OR [SeitenMitOcr]>=(0)) AND ([SeitenOhneOcr] IS NULL OR [SeitenOhneOcr]>=(0)))
);
CREATE TABLE dbo.[Quelle] (
    [QuelleID] int IDENTITY(1,1) NOT NULL,
    [ParentQuelleID] int NULL,
    [EbeneTyp] nvarchar(20) COLLATE Latin1_General_CI_AS NOT NULL,
    [EbeneSortierung] int NULL,
    [Titel] nvarchar(500) COLLATE Latin1_General_CI_AS NOT NULL,
    [Kurztitel] nvarchar(200) COLLATE Latin1_General_CI_AS NULL,
    [Betreff] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [QuelleTypID] int NOT NULL,
    [DatumVon] date NULL,
    [DatumBis] date NULL,
    [Jahr] int NULL,
    [Jahrgang] nvarchar(50) COLLATE Latin1_General_CI_AS NULL,
    [Band] nvarchar(50) COLLATE Latin1_General_CI_AS NULL,
    [Nummer] nvarchar(100) COLLATE Latin1_General_CI_AS NULL,
    [NummerZusatz] nvarchar(50) COLLATE Latin1_General_CI_AS NULL,
    [SeiteVon] int NULL,
    [SeiteBis] int NULL,
    [SeitenText] nvarchar(100) COLLATE Latin1_General_CI_AS NULL,
    [Sprache] nvarchar(100) COLLATE Latin1_General_CI_AS NULL,
    [Land] nvarchar(100) COLLATE Latin1_General_CI_AS NULL,
    [Region] nvarchar(200) COLLATE Latin1_General_CI_AS NULL,
    [Ort] nvarchar(200) COLLATE Latin1_General_CI_AS NULL,
    [Signatur] nvarchar(300) COLLATE Latin1_General_CI_AS NULL,
    [Fundstelle] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [AusstellerText] nvarchar(300) COLLATE Latin1_General_CI_AS NULL,
    [Beschreibung] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [Bemerkung] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [StatusID] int NOT NULL,
    [ErstelltAm] datetime2(7) NULL CONSTRAINT [DF__Quelle__Erstellt__571DF1D5] DEFAULT (sysdatetime()),
    [GeaendertAm] datetime2(7) NULL CONSTRAINT [DF__Quelle__Geaender__5812160E] DEFAULT (sysdatetime()),
    [JahrVon] int NULL,
    [JahrBis] int NULL,
    [BandOrdner] varchar(100) COLLATE Latin1_General_CI_AS NULL,
    CONSTRAINT [PK__Quelle__5F2A43F7CFA25751] PRIMARY KEY CLUSTERED ([QuelleID]),
    CONSTRAINT [CK_Quelle_EbeneTyp] CHECK ([EbeneTyp]='VEROEFFENTLICHUNG' OR [EbeneTyp]='HEFT' OR [EbeneTyp]='BAND')
);
CREATE TABLE dbo.[QuelleKoerperschaftHistorie] (
    [QuelleKoerperschaftHistorieID] int IDENTITY(1,1) NOT NULL,
    [QuelleID] int NOT NULL,
    [KoerperschaftID] int NOT NULL,
    [RolleText] nvarchar(200) COLLATE Latin1_General_CI_AS NULL,
    [GueltigVon] date NULL,
    [GueltigBis] date NULL,
    [Bemerkung] nvarchar(1000) COLLATE Latin1_General_CI_AS NULL,
    [ErstelltAm] datetime2(7) NOT NULL CONSTRAINT [DF_QuelleKoerperschaftHistorie_ErstelltAm] DEFAULT (sysdatetime()),
    CONSTRAINT [PK_QuelleKoerperschaftHistorie] PRIMARY KEY CLUSTERED ([QuelleKoerperschaftHistorieID])
);
CREATE TABLE dbo.[QuelleSchlagwort] (
    [QuelleID] int NOT NULL,
    [SchlagwortID] int NOT NULL,
    CONSTRAINT [PK__QuelleSc__30BB0B9CC5ABF569] PRIMARY KEY CLUSTERED ([QuelleID], [SchlagwortID])
);
CREATE TABLE dbo.[QuelleTyp] (
    [QuelleTypID] int IDENTITY(1,1) NOT NULL,
    [Bezeichnung] nvarchar(100) COLLATE Latin1_General_CI_AS NOT NULL,
    [Beschreibung] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [Sortierung] int NULL CONSTRAINT [DF__QuelleTyp__Sorti__49C3F6B7] DEFAULT ((0)),
    [Aktiv] bit NULL CONSTRAINT [DF__QuelleTyp__Aktiv__4AB81AF0] DEFAULT ((1)),
    CONSTRAINT [PK__QuelleTy__7EEDBA5C2455A8E3] PRIMARY KEY CLUSTERED ([QuelleTypID])
);
CREATE TABLE dbo.[SeitenMapping] (
    [MappingID] int IDENTITY(1,1) NOT NULL,
    [BandID] int NOT NULL,
    [BildIndex] int NOT NULL,
    [LogischeSeite] nvarchar(20) COLLATE Latin1_General_CI_AS NOT NULL,
    [Dateiname] nvarchar(255) COLLATE Latin1_General_CI_AS NULL,
    CONSTRAINT [PK__SeitenMa__8B5781BD85D32754] PRIMARY KEY CLUSTERED ([MappingID])
);
CREATE TABLE dbo.[SeitenOCR] (
    [SeitenOCRID] int IDENTITY(1,1) NOT NULL,
    [BandID] int NOT NULL,
    [BildIndex] int NOT NULL,
    [Dateiname] nvarchar(255) COLLATE Latin1_General_CI_AS NOT NULL,
    [LogischeSeite] nvarchar(50) COLLATE Latin1_General_CI_AS NULL,
    [OCRText] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [OCRQuelle] nvarchar(255) COLLATE Latin1_General_CI_AS NULL,
    [OCRFormat] nvarchar(50) COLLATE Latin1_General_CI_AS NULL,
    [ErstelltAm] datetime2(7) NOT NULL CONSTRAINT [DF_SeitenOCR_ErstelltAm] DEFAULT (sysutcdatetime()),
    [GeaendertAm] datetime2(7) NULL,
    [OCRTextKorrigiert] nvarchar(max) COLLATE Latin1_General_CI_AS NULL,
    [OCRKorrekturStatus] nvarchar(50) COLLATE Latin1_General_CI_AS NULL,
    [KorrigiertAm] datetime2(7) NULL,
    [GeprueftAm] datetime2(7) NULL,
    CONSTRAINT [PK__SeitenOC__5467CD7595EB4684] PRIMARY KEY CLUSTERED ([SeitenOCRID]),
    CONSTRAINT [UQ_SeitenOCR_BandID_Dateiname] UNIQUE NONCLUSTERED ([BandID], [Dateiname])
);
CREATE TABLE dbo.[Status] (
    [StatusID] int IDENTITY(1,1) NOT NULL,
    [Bezeichnung] nvarchar(100) COLLATE Latin1_General_CI_AS NOT NULL,
    [Beschreibung] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [Sortierung] int NULL CONSTRAINT [DF__Status__Sortieru__4D94879B] DEFAULT ((0)),
    [Aktiv] bit NULL CONSTRAINT [DF__Status__Aktiv__4E88ABD4] DEFAULT ((1)),
    CONSTRAINT [PK__Status__C8EE204322301076] PRIMARY KEY CLUSTERED ([StatusID])
);
CREATE TABLE dbo.[VerordnungBetreff] (
    [VerordnungBetreffID] int IDENTITY(1,1) NOT NULL,
    [Gebiet] nvarchar(50) COLLATE Latin1_General_CI_AS NOT NULL,
    [BandJahr] nvarchar(20) COLLATE Latin1_General_CI_AS NOT NULL,
    [SeiteVon] int NOT NULL,
    [SeiteBis] int NOT NULL,
    [Titel] nvarchar(500) COLLATE Latin1_General_CI_AS NOT NULL,
    [Bemerkung] nvarchar(1000) COLLATE Latin1_General_CI_AS NULL,
    [AngelegtAm] datetime2(7) NOT NULL CONSTRAINT [DF_VerordnungBetreff_AngelegtAm] DEFAULT (sysdatetime()),
    [GeaendertAm] datetime2(7) NULL,
    [Nummer] nvarchar(50) COLLATE Latin1_General_CI_AS NULL,
    [NummerZusatz] nvarchar(50) COLLATE Latin1_General_CI_AS NULL,
    [QuelleID] int NULL,
    [DokumentTypID] int NULL,
    [KoerperschaftID] int NULL,
    [AusstellerText] nvarchar(500) COLLATE Latin1_General_CI_AS NULL,
    [IstAllgemeinerEintrag] bit NOT NULL CONSTRAINT [DF_VerordnungBetreff_IstAllgemeinerEintrag] DEFAULT ((0)),
    [Fachnotiz] nvarchar(1000) COLLATE Latin1_General_CI_AS NULL,
    [InhaltstypID] int NULL,
    [HeftEintragID] int NULL,
    CONSTRAINT [PK_VerordnungBetreff] PRIMARY KEY CLUSTERED ([VerordnungBetreffID]),
    CONSTRAINT [CK_VerordnungBetreff_Seitenbereich] CHECK ([SeiteVon]>(0) AND [SeiteBis]>(0) AND [SeiteVon]<=[SeiteBis])
);

CREATE NONCLUSTERED INDEX [IX_Beteiligung_QuelleID] ON dbo.[Beteiligung] ([QuelleID]);
CREATE NONCLUSTERED INDEX [IX_BriefQuelleLink_KatalogNr] ON dbo.[BriefQuelleLink] ([KatalogNr]);
CREATE NONCLUSTERED INDEX [IX_Datei_QuelleID] ON dbo.[Datei] ([QuelleID]);
CREATE NONCLUSTERED INDEX [IX_Inhaltseinheit_QuelleID] ON dbo.[Inhaltseinheit] ([QuelleID]);
CREATE NONCLUSTERED INDEX [IX_Inhaltseinheit_InhaltstypID] ON dbo.[Inhaltseinheit] ([InhaltstypID]);
CREATE NONCLUSTERED INDEX [IX_Inhaltseinheit_ParentInhaltseinheitID] ON dbo.[Inhaltseinheit] ([ParentInhaltseinheitID]);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitBegriff_InhaltseinheitID] ON dbo.[InhaltseinheitBegriff] ([InhaltseinheitID]);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitBegriff_BegriffID] ON dbo.[InhaltseinheitBegriff] ([BegriffID]);
CREATE UNIQUE NONCLUSTERED INDEX [UX_InhaltseinheitBegriff] ON dbo.[InhaltseinheitBegriff] ([InhaltseinheitID], [BegriffID]);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitKoerperschaft_InhaltseinheitID] ON dbo.[InhaltseinheitKoerperschaft] ([InhaltseinheitID]);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitKoerperschaft_KoerperschaftID] ON dbo.[InhaltseinheitKoerperschaft] ([KoerperschaftID]);
CREATE UNIQUE NONCLUSTERED INDEX [UX_InhaltseinheitKoerperschaft] ON dbo.[InhaltseinheitKoerperschaft] ([InhaltseinheitID], [KoerperschaftID], [Rolle]);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitOrt_InhaltseinheitID] ON dbo.[InhaltseinheitOrt] ([InhaltseinheitID]);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitOrt_OrtID] ON dbo.[InhaltseinheitOrt] ([OrtID]);
CREATE UNIQUE NONCLUSTERED INDEX [UX_InhaltseinheitOrt] ON dbo.[InhaltseinheitOrt] ([InhaltseinheitID], [OrtID], [Rolle]);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitPerson_InhaltseinheitID] ON dbo.[InhaltseinheitPerson] ([InhaltseinheitID]);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitPerson_PersonID] ON dbo.[InhaltseinheitPerson] ([PersonID]);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitPerson_FunktionID] ON dbo.[InhaltseinheitPerson] ([FunktionID]);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitPerson_OrtID] ON dbo.[InhaltseinheitPerson] ([OrtID]);
CREATE UNIQUE NONCLUSTERED INDEX [UX_InhaltseinheitPerson] ON dbo.[InhaltseinheitPerson] ([InhaltseinheitID], [PersonID], [FunktionID], [OrtID]);
CREATE NONCLUSTERED INDEX [IX_Quelle_ParentQuelleID] ON dbo.[Quelle] ([ParentQuelleID]);
CREATE NONCLUSTERED INDEX [IX_Quelle_EbeneTyp] ON dbo.[Quelle] ([EbeneTyp]);
CREATE NONCLUSTERED INDEX [IX_Quelle_Betreff] ON dbo.[Quelle] ([Betreff]);
CREATE NONCLUSTERED INDEX [IX_Quelle_Jahr] ON dbo.[Quelle] ([Jahr]);
CREATE NONCLUSTERED INDEX [IX_Quelle_Band] ON dbo.[Quelle] ([Band]);
CREATE NONCLUSTERED INDEX [IX_Quelle_Nummer] ON dbo.[Quelle] ([Nummer]);
CREATE UNIQUE NONCLUSTERED INDEX [UX_Quelle_Hauptband_Land_Jahr] ON dbo.[Quelle] ([Land], [Jahr]) WHERE ([EbeneTyp]=N'BAND' AND [ParentQuelleID] IS NULL);
CREATE NONCLUSTERED INDEX [IX_QKH_QuelleID] ON dbo.[QuelleKoerperschaftHistorie] ([QuelleID]);
CREATE NONCLUSTERED INDEX [IX_QKH_KoerperschaftID] ON dbo.[QuelleKoerperschaftHistorie] ([KoerperschaftID]);
CREATE UNIQUE NONCLUSTERED INDEX [UX_SeitenMapping_Band_BildIndex] ON dbo.[SeitenMapping] ([BandID], [BildIndex]);
CREATE UNIQUE NONCLUSTERED INDEX [UX_SeitenMapping_Band_LogischeSeite] ON dbo.[SeitenMapping] ([BandID], [LogischeSeite]);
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

CREATE NONCLUSTERED INDEX [IX_VerordnungBetreff_Gebiet_BandJahr_SeiteVon] ON dbo.[VerordnungBetreff] ([Gebiet], [BandJahr], [SeiteVon]);
CREATE NONCLUSTERED INDEX [IX_VerordnungBetreff_Nummer] ON dbo.[VerordnungBetreff] ([Nummer]);
CREATE NONCLUSTERED INDEX [IX_VerordnungBetreff_QuelleID] ON dbo.[VerordnungBetreff] ([QuelleID]);
CREATE NONCLUSTERED INDEX [IX_VerordnungBetreff_DokumentTypID] ON dbo.[VerordnungBetreff] ([DokumentTypID]);

ALTER TABLE dbo.[Beteiligung] WITH CHECK ADD CONSTRAINT [FK__Beteiligu__Quell__6EF57B66] FOREIGN KEY ([QuelleID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE CASCADE ON UPDATE NO ACTION;
ALTER TABLE dbo.[BriefQuelleLink] WITH CHECK ADD CONSTRAINT [FK__BriefQuel__Quell__68487DD7] FOREIGN KEY ([QuelleID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE CASCADE ON UPDATE NO ACTION;
ALTER TABLE dbo.[Datei] WITH CHECK ADD CONSTRAINT [FK__Datei__QuelleID__60A75C0F] FOREIGN KEY ([QuelleID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE CASCADE ON UPDATE NO ACTION;
ALTER TABLE dbo.[QuelleSchlagwort] WITH CHECK ADD CONSTRAINT [FK__QuelleSch__Quell__6383C8BA] FOREIGN KEY ([QuelleID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE CASCADE ON UPDATE NO ACTION;
ALTER TABLE dbo.[Heft] WITH CHECK ADD CONSTRAINT [FK_Heft_Quelle] FOREIGN KEY ([BandID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[HeftEintrag] WITH CHECK ADD CONSTRAINT [FK_HeftEintrag_Heft] FOREIGN KEY ([HeftID]) REFERENCES dbo.[Heft] ([HeftID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[HeftEintrag] WITH CHECK ADD CONSTRAINT [FK_HeftEintrag_HeftEintragTyp] FOREIGN KEY ([HeftEintragTypID]) REFERENCES dbo.[HeftEintragTyp] ([HeftEintragTypID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[HilfeHinweis] WITH CHECK ADD CONSTRAINT [FK_HilfeHinweis_HilfeSchritt] FOREIGN KEY ([HilfeSchrittID]) REFERENCES dbo.[HilfeSchritt] ([HilfeSchrittID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[HilfeSchritt] WITH CHECK ADD CONSTRAINT [FK_HilfeSchritt_HilfeThema] FOREIGN KEY ([HilfeThemaID]) REFERENCES dbo.[HilfeThema] ([HilfeThemaID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[Inhaltseinheit] WITH CHECK ADD CONSTRAINT [FK_Inhaltseinheit_HeftEintrag] FOREIGN KEY ([HeftEintragID]) REFERENCES dbo.[HeftEintrag] ([HeftEintragID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[Inhaltseinheit] WITH CHECK ADD CONSTRAINT [FK_Inhaltseinheit_Inhaltstyp] FOREIGN KEY ([InhaltstypID]) REFERENCES dbo.[Inhaltstyp] ([InhaltstypID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[Inhaltseinheit] WITH CHECK ADD CONSTRAINT [FK_Inhaltseinheit_Parent] FOREIGN KEY ([ParentInhaltseinheitID]) REFERENCES dbo.[Inhaltseinheit] ([InhaltseinheitID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[Inhaltseinheit] WITH CHECK ADD CONSTRAINT [FK_Inhaltseinheit_Quelle] FOREIGN KEY ([QuelleID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[InhaltseinheitBegriff] WITH CHECK ADD CONSTRAINT [FK_InhaltseinheitBegriff_Inhaltseinheit] FOREIGN KEY ([InhaltseinheitID]) REFERENCES dbo.[Inhaltseinheit] ([InhaltseinheitID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[InhaltseinheitKoerperschaft] WITH CHECK ADD CONSTRAINT [FK_InhaltseinheitKoerperschaft_Inhaltseinheit] FOREIGN KEY ([InhaltseinheitID]) REFERENCES dbo.[Inhaltseinheit] ([InhaltseinheitID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[InhaltseinheitOrt] WITH CHECK ADD CONSTRAINT [FK_InhaltseinheitOrt_Inhaltseinheit] FOREIGN KEY ([InhaltseinheitID]) REFERENCES dbo.[Inhaltseinheit] ([InhaltseinheitID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[InhaltseinheitPerson] WITH CHECK ADD CONSTRAINT [FK_InhaltseinheitPerson_Inhaltseinheit] FOREIGN KEY ([InhaltseinheitID]) REFERENCES dbo.[Inhaltseinheit] ([InhaltseinheitID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[OcrPruefentscheidung] WITH CHECK ADD CONSTRAINT [FK_OcrPruefentscheidung_Quelle] FOREIGN KEY ([BandID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[OrdinataOcrKontrolle] WITH CHECK ADD CONSTRAINT [FK_OrdinataOcrKontrolle_Quelle] FOREIGN KEY ([QuelleID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[QuelleKoerperschaftHistorie] WITH CHECK ADD CONSTRAINT [FK_QKH_Quelle] FOREIGN KEY ([QuelleID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[Quelle] WITH CHECK ADD CONSTRAINT [FK_Quelle_ParentQuelle] FOREIGN KEY ([ParentQuelleID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[Quelle] WITH CHECK ADD CONSTRAINT [FK_Quelle_QuelleTyp] FOREIGN KEY ([QuelleTypID]) REFERENCES dbo.[QuelleTyp] ([QuelleTypID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[Quelle] WITH CHECK ADD CONSTRAINT [FK_Quelle_Status] FOREIGN KEY ([StatusID]) REFERENCES dbo.[Status] ([StatusID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[SeitenMapping] WITH CHECK ADD CONSTRAINT [FK_SeitenMapping_Quelle] FOREIGN KEY ([BandID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[SeitenOCR] WITH CHECK ADD CONSTRAINT [FK_SeitenOCR_Quelle] FOREIGN KEY ([BandID]) REFERENCES dbo.[Quelle] ([QuelleID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[VerordnungBetreff] WITH CHECK ADD CONSTRAINT [FK_VerordnungBetreff_HeftEintrag] FOREIGN KEY ([HeftEintragID]) REFERENCES dbo.[HeftEintrag] ([HeftEintragID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.[VerordnungBetreff] WITH CHECK ADD CONSTRAINT [FK_VerordnungBetreff_Inhaltstyp] FOREIGN KEY ([InhaltstypID]) REFERENCES dbo.[Inhaltstyp] ([InhaltstypID]) ON DELETE NO ACTION ON UPDATE NO ACTION;
