/*
  ORD-SEC-02b (E5) - Schema der temporaeren Testdatenbank QuellenDB_TMP_SEC02B
  =============================================================================
  Abgeleitet aus QuellenDB_Schema_2026-12-05.sql: die 13 Ordinata-Tabellen mit Spalten, Primaerschluesseln,
  eindeutigen Indizes, Standardwerten, CHECK auf Quelle.EbeneTyp und den Fremdschluesseln zwischen diesen
  Tabellen. Bewusst wie in Produktion OHNE FK auf Heft.BandID, SeitenMapping.BandID, SeitenOCR.BandID,
  OcrPruefentscheidung.BandID und Inhaltseinheit.HeftEintragID (Schutz muss aus der Anwendung kommen).
  Nicht enthalten: FKs auf Tabellen ausserhalb der 13 (QuelleTyp, Status, VerordnungBetreff, ...).
  Wird nur von ORD-SEC-02b_Testdatenbank_einrichten_Admin.ps1 in der neuen Testdatenbank ausgefuehrt.
*/
-- ORD-SEC-02b.1 (W7): nur genau in der Testdatenbank, und nur solange sie noch leer ist
IF DB_NAME() <> N'QuellenDB_TMP_SEC02B'
    THROW 50301, N'Schema nur in der Datenbank QuellenDB_TMP_SEC02B anlegen.', 1;
IF EXISTS (SELECT 1 FROM sys.objects WHERE is_ms_shipped = 0)
    THROW 50302, N'QuellenDB_TMP_SEC02B ist nicht leer - Schema wird nicht angelegt.', 1;

CREATE TABLE dbo.Quelle (
    QuelleID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_Quelle PRIMARY KEY,
    ParentQuelleID int NULL, EbeneTyp nvarchar(20) NOT NULL, EbeneSortierung int NULL,
    Titel nvarchar(500) NOT NULL, Kurztitel nvarchar(200) NULL, Betreff nvarchar(500) NULL, QuelleTypID int NOT NULL,
    DatumVon date NULL, DatumBis date NULL, Jahr int NULL, Jahrgang nvarchar(50) NULL, Band nvarchar(50) NULL,
    Nummer nvarchar(100) NULL, NummerZusatz nvarchar(50) NULL, SeiteVon int NULL, SeiteBis int NULL,
    SeitenText nvarchar(100) NULL, Sprache nvarchar(100) NULL, Land nvarchar(100) NULL, Region nvarchar(200) NULL,
    Ort nvarchar(200) NULL, Signatur nvarchar(300) NULL, Fundstelle nvarchar(500) NULL, AusstellerText nvarchar(300) NULL,
    Beschreibung nvarchar(max) NULL, Bemerkung nvarchar(max) NULL, StatusID int NOT NULL,
    ErstelltAm datetime2(7) NULL CONSTRAINT DF_Quelle_ErstelltAm DEFAULT (sysdatetime()),
    GeaendertAm datetime2(7) NULL CONSTRAINT DF_Quelle_GeaendertAm DEFAULT (sysdatetime()),
    JahrVon int NULL, JahrBis int NULL, BandOrdner varchar(100) NULL,
    CONSTRAINT CK_Quelle_EbeneTyp CHECK (EbeneTyp = 'VEROEFFENTLICHUNG' OR EbeneTyp = 'HEFT' OR EbeneTyp = 'BAND'),
    CONSTRAINT FK_Quelle_ParentQuelle FOREIGN KEY (ParentQuelleID) REFERENCES dbo.Quelle (QuelleID));

CREATE TABLE dbo.Heft (
    HeftID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_Heft PRIMARY KEY,
    BandID int NOT NULL, HeftNummer nvarchar(50) NOT NULL, Titel nvarchar(500) NULL, AusgabeDatum date NULL,
    SeiteVon int NULL, SeiteBis int NULL, Bemerkung nvarchar(1000) NULL,
    Sortierung int NOT NULL CONSTRAINT DF_Heft_Sortierung DEFAULT (0),
    IstAktiv bit NOT NULL CONSTRAINT DF_Heft_IstAktiv DEFAULT (1), Ort nvarchar(255) NULL);

CREATE TABLE dbo.HeftEintragTyp (
    HeftEintragTypID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_HeftEintragTyp PRIMARY KEY,
    Bezeichnung nvarchar(100) NOT NULL, Beschreibung nvarchar(500) NULL,
    Sortierung int NOT NULL CONSTRAINT DF_HeftEintragTyp_Sortierung DEFAULT (0),
    IstAktiv bit NOT NULL CONSTRAINT DF_HeftEintragTyp_IstAktiv DEFAULT (1));

CREATE TABLE dbo.HeftEintrag (
    HeftEintragID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_HeftEintrag PRIMARY KEY,
    HeftID int NOT NULL, HeftEintragTypID int NOT NULL, Nro nvarchar(50) NULL, Titel nvarchar(500) NOT NULL,
    Datum date NULL, SeiteVon int NOT NULL, SeiteBis int NULL,
    Sortierung int NOT NULL CONSTRAINT DF_HeftEintrag_Sortierung DEFAULT (0), Bemerkung nvarchar(1000) NULL,
    IstAktiv bit NOT NULL CONSTRAINT DF_HeftEintrag_IstAktiv DEFAULT (1), Forschungsnotiz nvarchar(max) NULL,
    CONSTRAINT FK_HeftEintrag_Heft FOREIGN KEY (HeftID) REFERENCES dbo.Heft (HeftID),
    CONSTRAINT FK_HeftEintrag_HeftEintragTyp FOREIGN KEY (HeftEintragTypID) REFERENCES dbo.HeftEintragTyp (HeftEintragTypID));

CREATE TABLE dbo.Inhaltstyp (
    InhaltstypID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_Inhaltstyp PRIMARY KEY,
    Bezeichnung nvarchar(100) NOT NULL CONSTRAINT UQ_Inhaltstyp_Bezeichnung UNIQUE,
    Beschreibung nvarchar(500) NULL, Sortierung int NULL, Aktiv bit NOT NULL);

CREATE TABLE dbo.Inhaltseinheit (
    InhaltseinheitID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_Inhaltseinheit PRIMARY KEY,
    QuelleID int NULL, InhaltstypID int NOT NULL, ParentInhaltseinheitID int NULL, LfdNr int NULL,
    Ueberschrift nvarchar(500) NULL, Kurztitel nvarchar(200) NULL, SeiteVon int NULL, SeiteBis int NULL,
    ZeileVon int NULL, ZeileBis int NULL, TextOriginal nvarchar(max) NULL, TextBereinigt nvarchar(max) NULL,
    OCRText nvarchar(max) NULL, IstUnsicher bit NOT NULL CONSTRAINT DF_Inhaltseinheit_IstUnsicher DEFAULT (0),
    Bemerkung nvarchar(max) NULL,
    ErstelltAm datetime2(7) NOT NULL CONSTRAINT DF_Inhaltseinheit_ErstelltAm DEFAULT (sysdatetime()),
    GeaendertAm datetime2(7) NOT NULL CONSTRAINT DF_Inhaltseinheit_GeaendertAm DEFAULT (sysdatetime()),
    VerordnungBetreffID int NULL, HeftEintragID int NULL,
    CONSTRAINT FK_Inhaltseinheit_Inhaltstyp FOREIGN KEY (InhaltstypID) REFERENCES dbo.Inhaltstyp (InhaltstypID),
    CONSTRAINT FK_Inhaltseinheit_Parent FOREIGN KEY (ParentInhaltseinheitID) REFERENCES dbo.Inhaltseinheit (InhaltseinheitID),
    CONSTRAINT FK_Inhaltseinheit_Quelle FOREIGN KEY (QuelleID) REFERENCES dbo.Quelle (QuelleID));

CREATE TABLE dbo.SeitenMapping (
    MappingID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_SeitenMapping PRIMARY KEY,
    BandID int NOT NULL, BildIndex int NOT NULL, LogischeSeite nvarchar(20) NOT NULL, Dateiname nvarchar(255) NULL);
CREATE UNIQUE NONCLUSTERED INDEX UX_SeitenMapping_Band_BildIndex ON dbo.SeitenMapping (BandID, BildIndex);
CREATE UNIQUE NONCLUSTERED INDEX UX_SeitenMapping_Band_LogischeSeite ON dbo.SeitenMapping (BandID, LogischeSeite);

CREATE TABLE dbo.SeitenOCR (
    SeitenOCRID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_SeitenOCR PRIMARY KEY,
    BandID int NOT NULL, BildIndex int NOT NULL, Dateiname nvarchar(255) NOT NULL, LogischeSeite nvarchar(50) NULL,
    OCRText nvarchar(max) NULL, OCRQuelle nvarchar(255) NULL, OCRFormat nvarchar(50) NULL,
    ErstelltAm datetime2(7) NOT NULL CONSTRAINT DF_SeitenOCR_ErstelltAm DEFAULT (sysutcdatetime()),
    GeaendertAm datetime2(7) NULL, OCRTextKorrigiert nvarchar(max) NULL, OCRKorrekturStatus nvarchar(50) NULL,
    KorrigiertAm datetime2(7) NULL, GeprueftAm datetime2(7) NULL,
    CONSTRAINT UQ_SeitenOCR_BandID_Dateiname UNIQUE (BandID, Dateiname));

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

CREATE TABLE dbo.OcrPruefentscheidung (
    OcrPruefentscheidungID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_OcrPruefentscheidung PRIMARY KEY,
    BandID int NOT NULL, BildIndex int NOT NULL, Entscheidungsart nvarchar(50) NOT NULL, Bemerkung nvarchar(1000) NULL,
    GepruefteQuelle nvarchar(500) NULL, IstErledigt bit NOT NULL CONSTRAINT DF_OcrPruefentscheidung_IstErledigt DEFAULT (1),
    GeprueftAm datetime2(0) NOT NULL CONSTRAINT DF_OcrPruefentscheidung_GeprueftAm DEFAULT (sysdatetime()),
    CONSTRAINT UQ_OcrPruefentscheidung_Band_Bild UNIQUE (BandID, BildIndex));

CREATE TABLE dbo.OrdinataOcrKontrolle (
    OrdinataOcrKontrolleID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_OrdinataOcrKontrolle PRIMARY KEY,
    QuelleID int NULL, GebietBezeichnung nvarchar(200) NOT NULL, JahrVon int NULL, JahrBis int NULL,
    BandJahrAnzeige nvarchar(100) NULL, UnterbandTitel nvarchar(300) NULL, QuellenTitel nvarchar(500) NULL,
    ArchivName nvarchar(300) NULL, QuellenUrl nvarchar(1000) NULL, ManifestId nvarchar(200) NULL,
    QuellenStatus varchar(50) NOT NULL CONSTRAINT DF_OOK_QuellenStatus DEFAULT ('UNBEKANNT'),
    Erschliessbarkeit varchar(50) NOT NULL CONSTRAINT DF_OOK_Erschliessbarkeit DEFAULT ('GUT'),
    OcrStatus varchar(50) NOT NULL CONSTRAINT DF_OOK_OcrStatus DEFAULT ('UNBEKANNT'),
    ImportStatus varchar(50) NOT NULL CONSTRAINT DF_OOK_ImportStatus DEFAULT ('NICHT_ANGELEGT'),
    PruefStatus varchar(50) NOT NULL CONSTRAINT DF_OOK_PruefStatus DEFAULT ('NICHT_GEPRUEFT'),
    Prioritaet varchar(30) NOT NULL CONSTRAINT DF_OOK_Prioritaet DEFAULT ('MITTEL'),
    SeitenGesamt int NULL, SeitenMitOcr int NULL, SeitenOhneOcr int NULL, NaechsterSchritt nvarchar(500) NULL,
    Bemerkung nvarchar(max) NULL, IstErledigt bit NOT NULL CONSTRAINT DF_OOK_IstErledigt DEFAULT (0),
    ErstelltAm datetime2(7) NOT NULL CONSTRAINT DF_OOK_ErstelltAm DEFAULT (sysdatetime()),
    GeaendertAm datetime2(7) NULL, ZuletztGeprueftAm datetime2(7) NULL,
    CONSTRAINT FK_OrdinataOcrKontrolle_Quelle FOREIGN KEY (QuelleID) REFERENCES dbo.Quelle (QuelleID));

CREATE TABLE dbo.HilfeThema (
    HilfeThemaID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_HilfeThema PRIMARY KEY,
    Titel nvarchar(200) NOT NULL, Sortierung int NOT NULL CONSTRAINT DF_HilfeThema_Sortierung DEFAULT (0),
    IstAktiv bit NOT NULL CONSTRAINT DF_HilfeThema_IstAktiv DEFAULT (1));
CREATE TABLE dbo.HilfeSchritt (
    HilfeSchrittID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_HilfeSchritt PRIMARY KEY,
    HilfeThemaID int NOT NULL, Reihenfolge int NOT NULL, Text nvarchar(max) NOT NULL,
    IstAktiv bit NOT NULL CONSTRAINT DF_HilfeSchritt_IstAktiv DEFAULT (1),
    CONSTRAINT FK_HilfeSchritt_HilfeThema FOREIGN KEY (HilfeThemaID) REFERENCES dbo.HilfeThema (HilfeThemaID));
CREATE TABLE dbo.HilfeHinweis (
    HilfeHinweisID int IDENTITY(1,1) NOT NULL CONSTRAINT PK_HilfeHinweis PRIMARY KEY,
    HilfeSchrittID int NOT NULL, Typ nvarchar(50) NOT NULL, Text nvarchar(max) NOT NULL,
    IstAktiv bit NOT NULL CONSTRAINT DF_HilfeHinweis_IstAktiv DEFAULT (1),
    CONSTRAINT FK_HilfeHinweis_HilfeSchritt FOREIGN KEY (HilfeSchrittID) REFERENCES dbo.HilfeSchritt (HilfeSchrittID));

-- synthetische Stammdaten
INSERT INTO dbo.HeftEintragTyp (Bezeichnung, Sortierung, IstAktiv) VALUES (N'Verordnung', 1, 1);
INSERT INTO dbo.Inhaltstyp (Bezeichnung, Sortierung, Aktiv) VALUES (N'Text', 1, 1);
