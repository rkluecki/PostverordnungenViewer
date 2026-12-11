/* ORD-R06.2b: Strukturauszug aus QuellenDB, 11.12.2026. SMO ScriptData=false. */
IF DB_NAME() <> N'QuellenDB_TMP_R06' OR NOT EXISTS (
    SELECT 1 FROM sys.database_recovery_status WHERE database_id = DB_ID()
    AND database_guid = TRY_CONVERT(uniqueidentifier, SESSION_CONTEXT(N'OrdinataR06Guid')))
    THROW 50630, N'Kein gebundenes R06-Testziel.', 1;
SET XACT_ABORT ON;
BEGIN TRANSACTION;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Begriff](
	[BegriffID] [int] IDENTITY(1,1) NOT NULL,
	[Bezeichnung] [nvarchar](200) COLLATE Latin1_General_CI_AS NOT NULL,
	[Definition] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[Kategorie] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
 CONSTRAINT [PK_Begriff] PRIMARY KEY CLUSTERED
(
	[BegriffID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF),
 CONSTRAINT [UQ_Begriff_Bezeichnung] UNIQUE NONCLUSTERED
(
	[Bezeichnung] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Beteiligung](
	[BeteiligungID] [int] IDENTITY(1,1) NOT NULL,
	[QuelleID] [int] NOT NULL,
	[PersonID] [int] NULL,
	[KoerperschaftID] [int] NULL,
	[RolleID] [int] NOT NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
PRIMARY KEY CLUSTERED
(
	[BeteiligungID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE NONCLUSTERED INDEX [IX_Beteiligung_QuelleID] ON [dbo].[Beteiligung]
(
	[QuelleID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);




SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[BriefQuelleLink](
	[LinkID] [int] IDENTITY(1,1) NOT NULL,
	[QuelleID] [int] NOT NULL,
	[KatalogNr] [bigint] NOT NULL,
	[Bezugstyp] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[ErstelltAm] [datetime2](7) NULL,
PRIMARY KEY CLUSTERED
(
	[LinkID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE NONCLUSTERED INDEX [IX_BriefQuelleLink_KatalogNr] ON [dbo].[BriefQuelleLink]
(
	[KatalogNr] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
ALTER TABLE [dbo].[BriefQuelleLink] ADD  DEFAULT (sysdatetime()) FOR [ErstelltAm];

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Datei](
	[DateiID] [int] IDENTITY(1,1) NOT NULL,
	[QuelleID] [int] NOT NULL,
	[Dateityp] [nvarchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[Dateiname] [nvarchar](260) COLLATE Latin1_General_CI_AS NOT NULL,
	[Dateipfad] [nvarchar](1000) COLLATE Latin1_General_CI_AS NOT NULL,
	[Beschreibung] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[IstHauptdatei] [bit] NULL,
	[ErstelltAm] [datetime2](7) NULL,
PRIMARY KEY CLUSTERED
(
	[DateiID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE NONCLUSTERED INDEX [IX_Datei_QuelleID] ON [dbo].[Datei]
(
	[QuelleID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
ALTER TABLE [dbo].[Datei] ADD  DEFAULT ((0)) FOR [IstHauptdatei];
ALTER TABLE [dbo].[Datei] ADD  DEFAULT (sysdatetime()) FOR [ErstelltAm];

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[DokumentTyp](
	[DokumentTypID] [int] IDENTITY(1,1) NOT NULL,
	[Code] [nvarchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[Bezeichnung] [nvarchar](200) COLLATE Latin1_General_CI_AS NOT NULL,
	[Beschreibung] [nvarchar](1000) COLLATE Latin1_General_CI_AS NULL,
	[IstAktiv] [bit] NOT NULL,
	[ErstelltAm] [datetime2](7) NOT NULL,
 CONSTRAINT [PK_DokumentTyp] PRIMARY KEY CLUSTERED
(
	[DokumentTypID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
SET ANSI_PADDING ON
;
CREATE UNIQUE NONCLUSTERED INDEX [UX_DokumentTyp_Code] ON [dbo].[DokumentTyp]
(
	[Code] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, IGNORE_DUP_KEY = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
ALTER TABLE [dbo].[DokumentTyp] ADD  CONSTRAINT [DF_DokumentTyp_IstAktiv]  DEFAULT ((1)) FOR [IstAktiv];
ALTER TABLE [dbo].[DokumentTyp] ADD  CONSTRAINT [DF_DokumentTyp_ErstelltAm]  DEFAULT (sysdatetime()) FOR [ErstelltAm];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Funktion](
	[FunktionID] [int] IDENTITY(1,1) NOT NULL,
	[Bezeichnung] [nvarchar](150) COLLATE Latin1_General_CI_AS NOT NULL,
	[Beschreibung] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[Kategorie] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Sortierung] [int] NULL,
	[Aktiv] [bit] NOT NULL,
 CONSTRAINT [PK_Funktion] PRIMARY KEY CLUSTERED
(
	[FunktionID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF),
 CONSTRAINT [UQ_Funktion_Bezeichnung] UNIQUE NONCLUSTERED
(
	[Bezeichnung] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[Funktion] ADD  CONSTRAINT [DF_Funktion_Aktiv]  DEFAULT ((1)) FOR [Aktiv];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Heft](
	[HeftID] [int] IDENTITY(1,1) NOT NULL,
	[BandID] [int] NOT NULL,
	[HeftNummer] [nvarchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[Titel] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[AusgabeDatum] [date] NULL,
	[SeiteVon] [int] NULL,
	[SeiteBis] [int] NULL,
	[Bemerkung] [nvarchar](1000) COLLATE Latin1_General_CI_AS NULL,
	[Sortierung] [int] NOT NULL,
	[IstAktiv] [bit] NOT NULL,
	[Ort] [nvarchar](255) COLLATE Latin1_General_CI_AS NULL,
	[MappingIDVon] [int] NULL,
	[MappingIDBis] [int] NULL,
PRIMARY KEY CLUSTERED
(
	[HeftID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF),
 CONSTRAINT [UQ_Heft_HeftID_BandID] UNIQUE NONCLUSTERED
(
	[HeftID] ASC,
	[BandID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[Heft] ADD  DEFAULT ((0)) FOR [Sortierung];
ALTER TABLE [dbo].[Heft] ADD  DEFAULT ((1)) FOR [IstAktiv];






ALTER TABLE [dbo].[Heft]  WITH CHECK ADD  CONSTRAINT [CK_Heft_MappingSeite] CHECK  ((([MappingIDVon] IS NULL OR [SeiteVon] IS NOT NULL AND [BandID] IS NOT NULL) AND ([MappingIDBis] IS NULL OR [SeiteBis] IS NOT NULL AND [BandID] IS NOT NULL)));
ALTER TABLE [dbo].[Heft] CHECK CONSTRAINT [CK_Heft_MappingSeite];
ALTER TABLE [dbo].[Heft]  WITH CHECK ADD  CONSTRAINT [CK_Heft_Seitenbereich] CHECK  ((([SeiteVon] IS NULL OR [SeiteVon]>=(1)) AND ([SeiteBis] IS NULL OR [SeiteBis]>=(1)) AND ([SeiteVon] IS NOT NULL OR [SeiteBis] IS NULL) AND ([SeiteVon] IS NULL OR [SeiteBis] IS NULL OR [SeiteVon]<=[SeiteBis])));
ALTER TABLE [dbo].[Heft] CHECK CONSTRAINT [CK_Heft_Seitenbereich];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[HeftEintrag](
	[HeftEintragID] [int] IDENTITY(1,1) NOT NULL,
	[HeftID] [int] NOT NULL,
	[HeftEintragTypID] [int] NOT NULL,
	[Nro] [nvarchar](50) COLLATE Latin1_General_CI_AS NULL,
	[Titel] [nvarchar](500) COLLATE Latin1_General_CI_AS NOT NULL,
	[Datum] [date] NULL,
	[SeiteVon] [int] NOT NULL,
	[SeiteBis] [int] NULL,
	[Sortierung] [int] NOT NULL,
	[Bemerkung] [nvarchar](1000) COLLATE Latin1_General_CI_AS NULL,
	[IstAktiv] [bit] NOT NULL,
	[Forschungsnotiz] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[BandID] [int] NOT NULL,
	[MappingIDVon] [int] NULL,
	[MappingIDBis] [int] NULL,
PRIMARY KEY CLUSTERED
(
	[HeftEintragID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF),
 CONSTRAINT [UQ_HeftEintrag_ID_BandID] UNIQUE NONCLUSTERED
(
	[HeftEintragID] ASC,
	[BandID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[HeftEintrag] ADD  DEFAULT ((0)) FOR [Sortierung];
ALTER TABLE [dbo].[HeftEintrag] ADD  DEFAULT ((1)) FOR [IstAktiv];










ALTER TABLE [dbo].[HeftEintrag]  WITH CHECK ADD  CONSTRAINT [CK_HeftEintrag_MappingSeite] CHECK  ((([MappingIDVon] IS NULL OR [SeiteVon] IS NOT NULL AND [BandID] IS NOT NULL) AND ([MappingIDBis] IS NULL OR [SeiteBis] IS NOT NULL AND [BandID] IS NOT NULL)));
ALTER TABLE [dbo].[HeftEintrag] CHECK CONSTRAINT [CK_HeftEintrag_MappingSeite];
ALTER TABLE [dbo].[HeftEintrag]  WITH CHECK ADD  CONSTRAINT [CK_HeftEintrag_Seitenbereich] CHECK  ((([SeiteVon] IS NULL OR [SeiteVon]>=(1)) AND ([SeiteBis] IS NULL OR [SeiteBis]>=(1)) AND ([SeiteVon] IS NOT NULL OR [SeiteBis] IS NULL) AND ([SeiteVon] IS NULL OR [SeiteBis] IS NULL OR [SeiteVon]<=[SeiteBis])));
ALTER TABLE [dbo].[HeftEintrag] CHECK CONSTRAINT [CK_HeftEintrag_Seitenbereich];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[HeftEintragTyp](
	[HeftEintragTypID] [int] IDENTITY(1,1) NOT NULL,
	[Bezeichnung] [nvarchar](100) COLLATE Latin1_General_CI_AS NOT NULL,
	[Beschreibung] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[Sortierung] [int] NOT NULL,
	[IstAktiv] [bit] NOT NULL,
PRIMARY KEY CLUSTERED
(
	[HeftEintragTypID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[HeftEintragTyp] ADD  DEFAULT ((0)) FOR [Sortierung];
ALTER TABLE [dbo].[HeftEintragTyp] ADD  DEFAULT ((1)) FOR [IstAktiv];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[HilfeHinweis](
	[HilfeHinweisID] [int] IDENTITY(1,1) NOT NULL,
	[HilfeSchrittID] [int] NOT NULL,
	[Typ] [nvarchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[Text] [nvarchar](max) COLLATE Latin1_General_CI_AS NOT NULL,
	[IstAktiv] [bit] NOT NULL,
PRIMARY KEY CLUSTERED
(
	[HilfeHinweisID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[HilfeHinweis] ADD  DEFAULT ((1)) FOR [IstAktiv];


SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[HilfeSchritt](
	[HilfeSchrittID] [int] IDENTITY(1,1) NOT NULL,
	[HilfeThemaID] [int] NOT NULL,
	[Reihenfolge] [int] NOT NULL,
	[Text] [nvarchar](max) COLLATE Latin1_General_CI_AS NOT NULL,
	[IstAktiv] [bit] NOT NULL,
PRIMARY KEY CLUSTERED
(
	[HilfeSchrittID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[HilfeSchritt] ADD  DEFAULT ((1)) FOR [IstAktiv];


SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[HilfeThema](
	[HilfeThemaID] [int] IDENTITY(1,1) NOT NULL,
	[Titel] [nvarchar](200) COLLATE Latin1_General_CI_AS NOT NULL,
	[Sortierung] [int] NOT NULL,
	[IstAktiv] [bit] NOT NULL,
PRIMARY KEY CLUSTERED
(
	[HilfeThemaID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[HilfeThema] ADD  DEFAULT ((0)) FOR [Sortierung];
ALTER TABLE [dbo].[HilfeThema] ADD  DEFAULT ((1)) FOR [IstAktiv];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Inhaltseinheit](
	[InhaltseinheitID] [int] IDENTITY(1,1) NOT NULL,
	[QuelleID] [int] NULL,
	[InhaltstypID] [int] NOT NULL,
	[ParentInhaltseinheitID] [int] NULL,
	[LfdNr] [int] NULL,
	[Ueberschrift] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[Kurztitel] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[SeiteVon] [int] NULL,
	[SeiteBis] [int] NULL,
	[ZeileVon] [int] NULL,
	[ZeileBis] [int] NULL,
	[TextOriginal] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[TextBereinigt] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[OCRText] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[IstUnsicher] [bit] NOT NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[ErstelltAm] [datetime2](7) NOT NULL,
	[GeaendertAm] [datetime2](7) NOT NULL,
	[VerordnungBetreffID] [int] NULL,
	[HeftEintragID] [int] NULL,
	[BandID] [int] NULL,
	[MappingIDVon] [int] NULL,
	[MappingIDBis] [int] NULL,
 CONSTRAINT [PK_Inhaltseinheit] PRIMARY KEY CLUSTERED
(
	[InhaltseinheitID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE NONCLUSTERED INDEX [IX_Inhaltseinheit_InhaltstypID] ON [dbo].[Inhaltseinheit]
(
	[InhaltstypID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_Inhaltseinheit_ParentInhaltseinheitID] ON [dbo].[Inhaltseinheit]
(
	[ParentInhaltseinheitID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_Inhaltseinheit_QuelleID] ON [dbo].[Inhaltseinheit]
(
	[QuelleID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
ALTER TABLE [dbo].[Inhaltseinheit] ADD  CONSTRAINT [DF_Inhaltseinheit_IstUnsicher]  DEFAULT ((0)) FOR [IstUnsicher];
ALTER TABLE [dbo].[Inhaltseinheit] ADD  CONSTRAINT [DF_Inhaltseinheit_ErstelltAm]  DEFAULT (sysdatetime()) FOR [ErstelltAm];
ALTER TABLE [dbo].[Inhaltseinheit] ADD  CONSTRAINT [DF_Inhaltseinheit_GeaendertAm]  DEFAULT (sysdatetime()) FOR [GeaendertAm];














ALTER TABLE [dbo].[Inhaltseinheit]  WITH CHECK ADD  CONSTRAINT [CK_Inhaltseinheit_Band] CHECK  ((([HeftEintragID] IS NULL OR [BandID] IS NOT NULL) AND ([QuelleID] IS NULL OR [BandID] IS NOT NULL AND [BandID]=[QuelleID]) AND ([BandID] IS NULL OR [HeftEintragID] IS NOT NULL OR [QuelleID] IS NOT NULL)));
ALTER TABLE [dbo].[Inhaltseinheit] CHECK CONSTRAINT [CK_Inhaltseinheit_Band];
ALTER TABLE [dbo].[Inhaltseinheit]  WITH CHECK ADD  CONSTRAINT [CK_Inhaltseinheit_MappingSeite] CHECK  ((([MappingIDVon] IS NULL OR [SeiteVon] IS NOT NULL AND [BandID] IS NOT NULL) AND ([MappingIDBis] IS NULL OR [SeiteBis] IS NOT NULL AND [BandID] IS NOT NULL)));
ALTER TABLE [dbo].[Inhaltseinheit] CHECK CONSTRAINT [CK_Inhaltseinheit_MappingSeite];
ALTER TABLE [dbo].[Inhaltseinheit]  WITH CHECK ADD  CONSTRAINT [CK_Inhaltseinheit_Seitenbereich] CHECK  ((([SeiteVon] IS NULL OR [SeiteVon]>=(1)) AND ([SeiteBis] IS NULL OR [SeiteBis]>=(1)) AND ([SeiteVon] IS NOT NULL OR [SeiteBis] IS NULL) AND ([SeiteVon] IS NULL OR [SeiteBis] IS NULL OR [SeiteVon]<=[SeiteBis])));
ALTER TABLE [dbo].[Inhaltseinheit] CHECK CONSTRAINT [CK_Inhaltseinheit_Seitenbereich];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[InhaltseinheitBegriff](
	[InhaltseinheitBegriffID] [int] IDENTITY(1,1) NOT NULL,
	[InhaltseinheitID] [int] NOT NULL,
	[BegriffID] [int] NOT NULL,
	[Originaltext] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
 CONSTRAINT [PK_InhaltseinheitBegriff] PRIMARY KEY CLUSTERED
(
	[InhaltseinheitBegriffID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitBegriff_BegriffID] ON [dbo].[InhaltseinheitBegriff]
(
	[BegriffID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitBegriff_InhaltseinheitID] ON [dbo].[InhaltseinheitBegriff]
(
	[InhaltseinheitID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE UNIQUE NONCLUSTERED INDEX [UX_InhaltseinheitBegriff] ON [dbo].[InhaltseinheitBegriff]
(
	[InhaltseinheitID] ASC,
	[BegriffID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, IGNORE_DUP_KEY = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);




SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[InhaltseinheitKoerperschaft](
	[InhaltseinheitKoerperschaftID] [int] IDENTITY(1,1) NOT NULL,
	[InhaltseinheitID] [int] NOT NULL,
	[KoerperschaftID] [int] NOT NULL,
	[Rolle] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Originaltext] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
 CONSTRAINT [PK_InhaltseinheitKoerperschaft] PRIMARY KEY CLUSTERED
(
	[InhaltseinheitKoerperschaftID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitKoerperschaft_InhaltseinheitID] ON [dbo].[InhaltseinheitKoerperschaft]
(
	[InhaltseinheitID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitKoerperschaft_KoerperschaftID] ON [dbo].[InhaltseinheitKoerperschaft]
(
	[KoerperschaftID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
SET ANSI_PADDING ON
;
CREATE UNIQUE NONCLUSTERED INDEX [UX_InhaltseinheitKoerperschaft] ON [dbo].[InhaltseinheitKoerperschaft]
(
	[InhaltseinheitID] ASC,
	[KoerperschaftID] ASC,
	[Rolle] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, IGNORE_DUP_KEY = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);




SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[InhaltseinheitOrt](
	[InhaltseinheitOrtID] [int] IDENTITY(1,1) NOT NULL,
	[InhaltseinheitID] [int] NOT NULL,
	[OrtID] [int] NOT NULL,
	[Rolle] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Originaltext] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
 CONSTRAINT [PK_InhaltseinheitOrt] PRIMARY KEY CLUSTERED
(
	[InhaltseinheitOrtID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitOrt_InhaltseinheitID] ON [dbo].[InhaltseinheitOrt]
(
	[InhaltseinheitID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitOrt_OrtID] ON [dbo].[InhaltseinheitOrt]
(
	[OrtID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
SET ANSI_PADDING ON
;
CREATE UNIQUE NONCLUSTERED INDEX [UX_InhaltseinheitOrt] ON [dbo].[InhaltseinheitOrt]
(
	[InhaltseinheitID] ASC,
	[OrtID] ASC,
	[Rolle] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, IGNORE_DUP_KEY = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);




SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[InhaltseinheitPerson](
	[InhaltseinheitPersonID] [int] IDENTITY(1,1) NOT NULL,
	[InhaltseinheitID] [int] NOT NULL,
	[PersonID] [int] NOT NULL,
	[FunktionID] [int] NULL,
	[OrtID] [int] NULL,
	[Erwaehnungsart] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Originaltext] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
 CONSTRAINT [PK_InhaltseinheitPerson] PRIMARY KEY CLUSTERED
(
	[InhaltseinheitPersonID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitPerson_FunktionID] ON [dbo].[InhaltseinheitPerson]
(
	[FunktionID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitPerson_InhaltseinheitID] ON [dbo].[InhaltseinheitPerson]
(
	[InhaltseinheitID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitPerson_OrtID] ON [dbo].[InhaltseinheitPerson]
(
	[OrtID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_InhaltseinheitPerson_PersonID] ON [dbo].[InhaltseinheitPerson]
(
	[PersonID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE UNIQUE NONCLUSTERED INDEX [UX_InhaltseinheitPerson] ON [dbo].[InhaltseinheitPerson]
(
	[InhaltseinheitID] ASC,
	[PersonID] ASC,
	[FunktionID] ASC,
	[OrtID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, IGNORE_DUP_KEY = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);








SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Inhaltstyp](
	[InhaltstypID] [int] IDENTITY(1,1) NOT NULL,
	[Bezeichnung] [nvarchar](100) COLLATE Latin1_General_CI_AS NOT NULL,
	[Beschreibung] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[Sortierung] [int] NULL,
	[Aktiv] [bit] NOT NULL,
 CONSTRAINT [PK_Inhaltstyp] PRIMARY KEY CLUSTERED
(
	[InhaltstypID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF),
 CONSTRAINT [UQ_Inhaltstyp_Bezeichnung] UNIQUE NONCLUSTERED
(
	[Bezeichnung] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[Inhaltstyp] ADD  CONSTRAINT [DF_Inhaltstyp_Aktiv]  DEFAULT ((1)) FOR [Aktiv];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Koerperschaft](
	[KoerperschaftID] [int] IDENTITY(1,1) NOT NULL,
	[Name] [nvarchar](300) COLLATE Latin1_General_CI_AS NOT NULL,
	[Ort] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
PRIMARY KEY CLUSTERED
(
	[KoerperschaftID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[OcrPruefentscheidung](
	[OcrPruefentscheidungID] [int] IDENTITY(1,1) NOT NULL,
	[BandID] [int] NOT NULL,
	[BildIndex] [int] NOT NULL,
	[Entscheidungsart] [nvarchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[Bemerkung] [nvarchar](1000) COLLATE Latin1_General_CI_AS NULL,
	[GepruefteQuelle] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[IstErledigt] [bit] NOT NULL,
	[GeprueftAm] [datetime2](0) NOT NULL,
	[MappingID] [int] NOT NULL,
 CONSTRAINT [PK_OcrPruefentscheidung] PRIMARY KEY CLUSTERED
(
	[OcrPruefentscheidungID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF),
 CONSTRAINT [UQ_OcrPruefentscheidung_MappingID] UNIQUE NONCLUSTERED
(
	[MappingID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[OcrPruefentscheidung] ADD  CONSTRAINT [DF_OcrPruefentscheidung_IstErledigt]  DEFAULT ((1)) FOR [IstErledigt];
ALTER TABLE [dbo].[OcrPruefentscheidung] ADD  CONSTRAINT [DF_OcrPruefentscheidung_GeprueftAm]  DEFAULT (sysdatetime()) FOR [GeprueftAm];




SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[OrdinataOcrKontrolle](
	[OrdinataOcrKontrolleID] [int] IDENTITY(1,1) NOT NULL,
	[QuelleID] [int] NULL,
	[GebietBezeichnung] [nvarchar](200) COLLATE Latin1_General_CI_AS NOT NULL,
	[JahrVon] [int] NULL,
	[JahrBis] [int] NULL,
	[BandJahrAnzeige] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[UnterbandTitel] [nvarchar](300) COLLATE Latin1_General_CI_AS NULL,
	[QuellenTitel] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[ArchivName] [nvarchar](300) COLLATE Latin1_General_CI_AS NULL,
	[QuellenUrl] [nvarchar](1000) COLLATE Latin1_General_CI_AS NULL,
	[ManifestId] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[QuellenStatus] [varchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[Erschliessbarkeit] [varchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[OcrStatus] [varchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[ImportStatus] [varchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[PruefStatus] [varchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[Prioritaet] [varchar](30) COLLATE Latin1_General_CI_AS NOT NULL,
	[SeitenGesamt] [int] NULL,
	[SeitenMitOcr] [int] NULL,
	[SeitenOhneOcr] [int] NULL,
	[NaechsterSchritt] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[IstErledigt] [bit] NOT NULL,
	[ErstelltAm] [datetime2](7) NOT NULL,
	[GeaendertAm] [datetime2](7) NULL,
	[ZuletztGeprueftAm] [datetime2](7) NULL,
 CONSTRAINT [PK_OrdinataOcrKontrolle] PRIMARY KEY CLUSTERED
(
	[OrdinataOcrKontrolleID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[OrdinataOcrKontrolle] ADD  CONSTRAINT [DF_OrdinataOcrKontrolle_QuellenStatus]  DEFAULT ('UNBEKANNT') FOR [QuellenStatus];
ALTER TABLE [dbo].[OrdinataOcrKontrolle] ADD  CONSTRAINT [DF_OrdinataOcrKontrolle_Erschliessbarkeit]  DEFAULT ('GUT') FOR [Erschliessbarkeit];
ALTER TABLE [dbo].[OrdinataOcrKontrolle] ADD  CONSTRAINT [DF_OrdinataOcrKontrolle_OcrStatus]  DEFAULT ('UNBEKANNT') FOR [OcrStatus];
ALTER TABLE [dbo].[OrdinataOcrKontrolle] ADD  CONSTRAINT [DF_OrdinataOcrKontrolle_ImportStatus]  DEFAULT ('NICHT_ANGELEGT') FOR [ImportStatus];
ALTER TABLE [dbo].[OrdinataOcrKontrolle] ADD  CONSTRAINT [DF_OrdinataOcrKontrolle_PruefStatus]  DEFAULT ('NICHT_GEPRUEFT') FOR [PruefStatus];
ALTER TABLE [dbo].[OrdinataOcrKontrolle] ADD  CONSTRAINT [DF_OrdinataOcrKontrolle_Prioritaet]  DEFAULT ('MITTEL') FOR [Prioritaet];
ALTER TABLE [dbo].[OrdinataOcrKontrolle] ADD  CONSTRAINT [DF_OrdinataOcrKontrolle_IstErledigt]  DEFAULT ((0)) FOR [IstErledigt];
ALTER TABLE [dbo].[OrdinataOcrKontrolle] ADD  CONSTRAINT [DF_OrdinataOcrKontrolle_ErstelltAm]  DEFAULT (sysdatetime()) FOR [ErstelltAm];


ALTER TABLE [dbo].[OrdinataOcrKontrolle]  WITH CHECK ADD  CONSTRAINT [CK_OrdinataOcrKontrolle_Erschliessbarkeit] CHECK  (([Erschliessbarkeit]='DERZEIT_NICHT_ERSCHLIESSBAR' OR [Erschliessbarkeit]='QUELLE_VORHANDEN_OCR_FEHLT' OR [Erschliessbarkeit]='NUR_EINZELFUNDE' OR [Erschliessbarkeit]='SCHWIERIG' OR [Erschliessbarkeit]='TEILWEISE' OR [Erschliessbarkeit]='GUT'));
ALTER TABLE [dbo].[OrdinataOcrKontrolle] CHECK CONSTRAINT [CK_OrdinataOcrKontrolle_Erschliessbarkeit];
ALTER TABLE [dbo].[OrdinataOcrKontrolle]  WITH CHECK ADD  CONSTRAINT [CK_OrdinataOcrKontrolle_ImportStatus] CHECK  (([ImportStatus]='IMPORT_FEHLER' OR [ImportStatus]='VOLLSTAENDIG_IMPORTIERT' OR [ImportStatus]='TEILWEISE_IMPORTIERT' OR [ImportStatus]='NICHT_IMPORTIERT' OR [ImportStatus]='BAND_ANGELEGT' OR [ImportStatus]='NICHT_ANGELEGT'));
ALTER TABLE [dbo].[OrdinataOcrKontrolle] CHECK CONSTRAINT [CK_OrdinataOcrKontrolle_ImportStatus];
ALTER TABLE [dbo].[OrdinataOcrKontrolle]  WITH CHECK ADD  CONSTRAINT [CK_OrdinataOcrKontrolle_Jahre] CHECK  (([JahrVon] IS NULL OR [JahrBis] IS NULL OR [JahrBis]>=[JahrVon]));
ALTER TABLE [dbo].[OrdinataOcrKontrolle] CHECK CONSTRAINT [CK_OrdinataOcrKontrolle_Jahre];
ALTER TABLE [dbo].[OrdinataOcrKontrolle]  WITH CHECK ADD  CONSTRAINT [CK_OrdinataOcrKontrolle_OcrStatus] CHECK  (([OcrStatus]='MAGISTER_VORGESEHEN' OR [OcrStatus]='EIGENE_OCR_NOETIG' OR [OcrStatus]='OCR_FEHLERHAFT' OR [OcrStatus]='OCR_VOLLSTAENDIG' OR [OcrStatus]='OCR_TEILWEISE' OR [OcrStatus]='OCR_FEHLT' OR [OcrStatus]='UNBEKANNT'));
ALTER TABLE [dbo].[OrdinataOcrKontrolle] CHECK CONSTRAINT [CK_OrdinataOcrKontrolle_OcrStatus];
ALTER TABLE [dbo].[OrdinataOcrKontrolle]  WITH CHECK ADD  CONSTRAINT [CK_OrdinataOcrKontrolle_Prioritaet] CHECK  (([Prioritaet]='NIEDRIG' OR [Prioritaet]='MITTEL' OR [Prioritaet]='HOCH' OR [Prioritaet]='SEHR_HOCH'));
ALTER TABLE [dbo].[OrdinataOcrKontrolle] CHECK CONSTRAINT [CK_OrdinataOcrKontrolle_Prioritaet];
ALTER TABLE [dbo].[OrdinataOcrKontrolle]  WITH CHECK ADD  CONSTRAINT [CK_OrdinataOcrKontrolle_PruefStatus] CHECK  (([PruefStatus]='NACHPRUEFUNG_NOETIG' OR [PruefStatus]='GEPRUEFT' OR [PruefStatus]='TEILWEISE_GEPRUEFT' OR [PruefStatus]='NICHT_GEPRUEFT'));
ALTER TABLE [dbo].[OrdinataOcrKontrolle] CHECK CONSTRAINT [CK_OrdinataOcrKontrolle_PruefStatus];
ALTER TABLE [dbo].[OrdinataOcrKontrolle]  WITH CHECK ADD  CONSTRAINT [CK_OrdinataOcrKontrolle_QuellenStatus] CHECK  (([QuellenStatus]='NICHT_DIGITAL' OR [QuellenStatus]='NUR_EINZELFUNDE' OR [QuellenStatus]='QUELLE_TEILWEISE' OR [QuellenStatus]='QUELLE_GEFUNDEN' OR [QuellenStatus]='QUELLE_FEHLT' OR [QuellenStatus]='UNBEKANNT'));
ALTER TABLE [dbo].[OrdinataOcrKontrolle] CHECK CONSTRAINT [CK_OrdinataOcrKontrolle_QuellenStatus];
ALTER TABLE [dbo].[OrdinataOcrKontrolle]  WITH CHECK ADD  CONSTRAINT [CK_OrdinataOcrKontrolle_Seiten] CHECK  ((([SeitenGesamt] IS NULL OR [SeitenGesamt]>=(0)) AND ([SeitenMitOcr] IS NULL OR [SeitenMitOcr]>=(0)) AND ([SeitenOhneOcr] IS NULL OR [SeitenOhneOcr]>=(0))));
ALTER TABLE [dbo].[OrdinataOcrKontrolle] CHECK CONSTRAINT [CK_OrdinataOcrKontrolle_Seiten];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[OrdinataOcrKontrolle_Sicherung_20260726_ExcelImport](
	[OrdinataOcrKontrolleID] [int] IDENTITY(1,1) NOT NULL,
	[QuelleID] [int] NULL,
	[GebietBezeichnung] [nvarchar](200) COLLATE Latin1_General_CI_AS NOT NULL,
	[JahrVon] [int] NULL,
	[JahrBis] [int] NULL,
	[BandJahrAnzeige] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[UnterbandTitel] [nvarchar](300) COLLATE Latin1_General_CI_AS NULL,
	[QuellenTitel] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[ArchivName] [nvarchar](300) COLLATE Latin1_General_CI_AS NULL,
	[QuellenUrl] [nvarchar](1000) COLLATE Latin1_General_CI_AS NULL,
	[ManifestId] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[QuellenStatus] [varchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[Erschliessbarkeit] [varchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[OcrStatus] [varchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[ImportStatus] [varchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[PruefStatus] [varchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[Prioritaet] [varchar](30) COLLATE Latin1_General_CI_AS NOT NULL,
	[SeitenGesamt] [int] NULL,
	[SeitenMitOcr] [int] NULL,
	[SeitenOhneOcr] [int] NULL,
	[NaechsterSchritt] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[IstErledigt] [bit] NOT NULL,
	[ErstelltAm] [datetime2](7) NOT NULL,
	[GeaendertAm] [datetime2](7) NULL,
	[ZuletztGeprueftAm] [datetime2](7) NULL
)
;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Ort](
	[OrtID] [int] IDENTITY(1,1) NOT NULL,
	[OrtName] [nvarchar](200) COLLATE Latin1_General_CI_AS NOT NULL,
	[OrtNameHistorisch] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[HeutigerName] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[Ortstyp] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Land] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Region] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
 CONSTRAINT [PK_Ort] PRIMARY KEY CLUSTERED
(
	[OrtID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Person](
	[PersonID] [int] IDENTITY(1,1) NOT NULL,
	[Anzeigename] [nvarchar](300) COLLATE Latin1_General_CI_AS NOT NULL,
	[Nachname] [nvarchar](150) COLLATE Latin1_General_CI_AS NULL,
	[Vorname] [nvarchar](150) COLLATE Latin1_General_CI_AS NULL,
	[Titel] [nvarchar](150) COLLATE Latin1_General_CI_AS NULL,
	[Namenszusatz] [nvarchar](150) COLLATE Latin1_General_CI_AS NULL,
	[Geburtsdatum] [date] NULL,
	[Sterbedatum] [date] NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
PRIMARY KEY CLUSTERED
(
	[PersonID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Quelle](
	[QuelleID] [int] IDENTITY(1,1) NOT NULL,
	[ParentQuelleID] [int] NULL,
	[EbeneTyp] [nvarchar](20) COLLATE Latin1_General_CI_AS NOT NULL,
	[EbeneSortierung] [int] NULL,
	[Titel] [nvarchar](500) COLLATE Latin1_General_CI_AS NOT NULL,
	[Kurztitel] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[Betreff] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[QuelleTypID] [int] NOT NULL,
	[DatumVon] [date] NULL,
	[DatumBis] [date] NULL,
	[Jahr] [int] NULL,
	[Jahrgang] [nvarchar](50) COLLATE Latin1_General_CI_AS NULL,
	[Band] [nvarchar](50) COLLATE Latin1_General_CI_AS NULL,
	[Nummer] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[NummerZusatz] [nvarchar](50) COLLATE Latin1_General_CI_AS NULL,
	[SeiteVon] [int] NULL,
	[SeiteBis] [int] NULL,
	[SeitenText] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Sprache] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Land] [nvarchar](100) COLLATE Latin1_General_CI_AS NULL,
	[Region] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[Ort] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[Signatur] [nvarchar](300) COLLATE Latin1_General_CI_AS NULL,
	[Fundstelle] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[AusstellerText] [nvarchar](300) COLLATE Latin1_General_CI_AS NULL,
	[Beschreibung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[Bemerkung] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[StatusID] [int] NOT NULL,
	[ErstelltAm] [datetime2](7) NULL,
	[GeaendertAm] [datetime2](7) NULL,
	[JahrVon] [int] NULL,
	[JahrBis] [int] NULL,
	[BandOrdner] [varchar](100) COLLATE Latin1_General_CI_AS NULL,
PRIMARY KEY CLUSTERED
(
	[QuelleID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
SET ANSI_PADDING ON
;
CREATE NONCLUSTERED INDEX [IX_Quelle_Band] ON [dbo].[Quelle]
(
	[Band] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
SET ANSI_PADDING ON
;
CREATE NONCLUSTERED INDEX [IX_Quelle_Betreff] ON [dbo].[Quelle]
(
	[Betreff] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
SET ANSI_PADDING ON
;
CREATE NONCLUSTERED INDEX [IX_Quelle_EbeneTyp] ON [dbo].[Quelle]
(
	[EbeneTyp] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_Quelle_Jahr] ON [dbo].[Quelle]
(
	[Jahr] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
SET ANSI_PADDING ON
;
CREATE NONCLUSTERED INDEX [IX_Quelle_Nummer] ON [dbo].[Quelle]
(
	[Nummer] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_Quelle_ParentQuelleID] ON [dbo].[Quelle]
(
	[ParentQuelleID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
SET ANSI_PADDING ON
;
CREATE UNIQUE NONCLUSTERED INDEX [UX_Quelle_Hauptband_Land_Jahr] ON [dbo].[Quelle]
(
	[Land] ASC,
	[Jahr] ASC
)
WHERE ([EbeneTyp]=N'BAND' AND [ParentQuelleID] IS NULL)
WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, IGNORE_DUP_KEY = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
ALTER TABLE [dbo].[Quelle] ADD  DEFAULT (sysdatetime()) FOR [ErstelltAm];
ALTER TABLE [dbo].[Quelle] ADD  DEFAULT (sysdatetime()) FOR [GeaendertAm];






ALTER TABLE [dbo].[Quelle]  WITH CHECK ADD  CONSTRAINT [CK_Quelle_EbeneTyp] CHECK  (([EbeneTyp]='VEROEFFENTLICHUNG' OR [EbeneTyp]='HEFT' OR [EbeneTyp]='BAND'));
ALTER TABLE [dbo].[Quelle] CHECK CONSTRAINT [CK_Quelle_EbeneTyp];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[QuelleKoerperschaftHistorie](
	[QuelleKoerperschaftHistorieID] [int] IDENTITY(1,1) NOT NULL,
	[QuelleID] [int] NOT NULL,
	[KoerperschaftID] [int] NOT NULL,
	[RolleText] [nvarchar](200) COLLATE Latin1_General_CI_AS NULL,
	[GueltigVon] [date] NULL,
	[GueltigBis] [date] NULL,
	[Bemerkung] [nvarchar](1000) COLLATE Latin1_General_CI_AS NULL,
	[ErstelltAm] [datetime2](7) NOT NULL,
 CONSTRAINT [PK_QuelleKoerperschaftHistorie] PRIMARY KEY CLUSTERED
(
	[QuelleKoerperschaftHistorieID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE NONCLUSTERED INDEX [IX_QKH_KoerperschaftID] ON [dbo].[QuelleKoerperschaftHistorie]
(
	[KoerperschaftID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_QKH_QuelleID] ON [dbo].[QuelleKoerperschaftHistorie]
(
	[QuelleID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
ALTER TABLE [dbo].[QuelleKoerperschaftHistorie] ADD  CONSTRAINT [DF_QuelleKoerperschaftHistorie_ErstelltAm]  DEFAULT (sysdatetime()) FOR [ErstelltAm];




SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[QuelleSchlagwort](
	[QuelleID] [int] NOT NULL,
	[SchlagwortID] [int] NOT NULL,
PRIMARY KEY CLUSTERED
(
	[QuelleID] ASC,
	[SchlagwortID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;


SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[QuelleTyp](
	[QuelleTypID] [int] IDENTITY(1,1) NOT NULL,
	[Bezeichnung] [nvarchar](100) COLLATE Latin1_General_CI_AS NOT NULL,
	[Beschreibung] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[Sortierung] [int] NULL,
	[Aktiv] [bit] NULL,
PRIMARY KEY CLUSTERED
(
	[QuelleTypID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[QuelleTyp] ADD  DEFAULT ((0)) FOR [Sortierung];
ALTER TABLE [dbo].[QuelleTyp] ADD  DEFAULT ((1)) FOR [Aktiv];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Rolle](
	[RolleID] [int] IDENTITY(1,1) NOT NULL,
	[Bezeichnung] [nvarchar](100) COLLATE Latin1_General_CI_AS NOT NULL,
	[Beschreibung] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[Sortierung] [int] NULL,
	[Aktiv] [bit] NULL,
PRIMARY KEY CLUSTERED
(
	[RolleID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[Rolle] ADD  DEFAULT ((0)) FOR [Sortierung];
ALTER TABLE [dbo].[Rolle] ADD  DEFAULT ((1)) FOR [Aktiv];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Schlagwort](
	[SchlagwortID] [int] IDENTITY(1,1) NOT NULL,
	[Bezeichnung] [nvarchar](150) COLLATE Latin1_General_CI_AS NOT NULL,
	[Beschreibung] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
PRIMARY KEY CLUSTERED
(
	[SchlagwortID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[SeitenMapping](
	[MappingID] [int] IDENTITY(1,1) NOT NULL,
	[BandID] [int] NOT NULL,
	[BildIndex] [int] NOT NULL,
	[LogischeSeite] [nvarchar](20) COLLATE Latin1_General_CI_AS NOT NULL,
	[Dateiname] [nvarchar](255) COLLATE Latin1_General_CI_AS NOT NULL,
PRIMARY KEY CLUSTERED
(
	[MappingID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF),
 CONSTRAINT [UQ_SeitenMapping_Band_Dateiname] UNIQUE NONCLUSTERED
(
	[BandID] ASC,
	[Dateiname] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF),
 CONSTRAINT [UQ_SeitenMapping_MappingID_BandID] UNIQUE NONCLUSTERED
(
	[MappingID] ASC,
	[BandID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE UNIQUE NONCLUSTERED INDEX [UX_SeitenMapping_Band_BildIndex] ON [dbo].[SeitenMapping]
(
	[BandID] ASC,
	[BildIndex] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, IGNORE_DUP_KEY = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
SET ANSI_PADDING ON
;
CREATE UNIQUE NONCLUSTERED INDEX [UX_SeitenMapping_Band_LogischeSeite] ON [dbo].[SeitenMapping]
(
	[BandID] ASC,
	[LogischeSeite] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, IGNORE_DUP_KEY = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);


ALTER TABLE [dbo].[SeitenMapping]  WITH CHECK ADD  CONSTRAINT [CK_SeitenMapping_BildIndex_positiv] CHECK  (([BildIndex]>=(1)));
ALTER TABLE [dbo].[SeitenMapping] CHECK CONSTRAINT [CK_SeitenMapping_BildIndex_positiv];
ALTER TABLE [dbo].[SeitenMapping]  WITH CHECK ADD  CONSTRAINT [CK_SeitenMapping_LogischeSeite_BildIndex] CHECK  (([LogischeSeite]=CONVERT([nvarchar](20),[BildIndex])));
ALTER TABLE [dbo].[SeitenMapping] CHECK CONSTRAINT [CK_SeitenMapping_LogischeSeite_BildIndex];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[SeitenOCR](
	[SeitenOCRID] [int] IDENTITY(1,1) NOT NULL,
	[BandID] [int] NOT NULL,
	[BildIndex] [int] NOT NULL,
	[Dateiname] [nvarchar](255) COLLATE Latin1_General_CI_AS NOT NULL,
	[LogischeSeite] [nvarchar](50) COLLATE Latin1_General_CI_AS NULL,
	[OCRText] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[OCRQuelle] [nvarchar](255) COLLATE Latin1_General_CI_AS NULL,
	[OCRFormat] [nvarchar](50) COLLATE Latin1_General_CI_AS NULL,
	[ErstelltAm] [datetime2](7) NOT NULL,
	[GeaendertAm] [datetime2](7) NULL,
	[OCRTextKorrigiert] [nvarchar](max) COLLATE Latin1_General_CI_AS NULL,
	[OCRKorrekturStatus] [nvarchar](50) COLLATE Latin1_General_CI_AS NULL,
	[KorrigiertAm] [datetime2](7) NULL,
	[GeprueftAm] [datetime2](7) NULL,
	[MappingID] [int] NOT NULL,
PRIMARY KEY CLUSTERED
(
	[SeitenOCRID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF),
 CONSTRAINT [UQ_SeitenOCR_BandID_Dateiname] UNIQUE NONCLUSTERED
(
	[BandID] ASC,
	[Dateiname] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF),
 CONSTRAINT [UQ_SeitenOCR_MappingID] UNIQUE NONCLUSTERED
(
	[MappingID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[SeitenOCR] ADD  CONSTRAINT [DF_SeitenOCR_ErstelltAm]  DEFAULT (sysutcdatetime()) FOR [ErstelltAm];




SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[Status](
	[StatusID] [int] IDENTITY(1,1) NOT NULL,
	[Bezeichnung] [nvarchar](100) COLLATE Latin1_General_CI_AS NOT NULL,
	[Beschreibung] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[Sortierung] [int] NULL,
	[Aktiv] [bit] NULL,
PRIMARY KEY CLUSTERED
(
	[StatusID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
ALTER TABLE [dbo].[Status] ADD  DEFAULT ((0)) FOR [Sortierung];
ALTER TABLE [dbo].[Status] ADD  DEFAULT ((1)) FOR [Aktiv];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[VerordnungBetreff](
	[VerordnungBetreffID] [int] IDENTITY(1,1) NOT NULL,
	[Gebiet] [nvarchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[BandJahr] [nvarchar](20) COLLATE Latin1_General_CI_AS NOT NULL,
	[SeiteVon] [int] NOT NULL,
	[SeiteBis] [int] NOT NULL,
	[Titel] [nvarchar](500) COLLATE Latin1_General_CI_AS NOT NULL,
	[Bemerkung] [nvarchar](1000) COLLATE Latin1_General_CI_AS NULL,
	[AngelegtAm] [datetime2](7) NOT NULL,
	[GeaendertAm] [datetime2](7) NULL,
	[Nummer] [nvarchar](50) COLLATE Latin1_General_CI_AS NULL,
	[NummerZusatz] [nvarchar](50) COLLATE Latin1_General_CI_AS NULL,
	[QuelleID] [int] NULL,
	[DokumentTypID] [int] NULL,
	[KoerperschaftID] [int] NULL,
	[AusstellerText] [nvarchar](500) COLLATE Latin1_General_CI_AS NULL,
	[IstAllgemeinerEintrag] [bit] NOT NULL,
	[Fachnotiz] [nvarchar](1000) COLLATE Latin1_General_CI_AS NULL,
	[InhaltstypID] [int] NULL,
	[HeftEintragID] [int] NULL,
 CONSTRAINT [PK_VerordnungBetreff] PRIMARY KEY CLUSTERED
(
	[VerordnungBetreffID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
CREATE NONCLUSTERED INDEX [IX_VerordnungBetreff_DokumentTypID] ON [dbo].[VerordnungBetreff]
(
	[DokumentTypID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
SET ANSI_PADDING ON
;
CREATE NONCLUSTERED INDEX [IX_VerordnungBetreff_Gebiet_BandJahr_SeiteVon] ON [dbo].[VerordnungBetreff]
(
	[Gebiet] ASC,
	[BandJahr] ASC,
	[SeiteVon] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
SET ANSI_PADDING ON
;
CREATE NONCLUSTERED INDEX [IX_VerordnungBetreff_Nummer] ON [dbo].[VerordnungBetreff]
(
	[Nummer] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_VerordnungBetreff_QuelleID] ON [dbo].[VerordnungBetreff]
(
	[QuelleID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
ALTER TABLE [dbo].[VerordnungBetreff] ADD  CONSTRAINT [DF_VerordnungBetreff_AngelegtAm]  DEFAULT (sysdatetime()) FOR [AngelegtAm];
ALTER TABLE [dbo].[VerordnungBetreff] ADD  CONSTRAINT [DF_VerordnungBetreff_IstAllgemeinerEintrag]  DEFAULT ((0)) FOR [IstAllgemeinerEintrag];




ALTER TABLE [dbo].[VerordnungBetreff]  WITH CHECK ADD  CONSTRAINT [CK_VerordnungBetreff_Seitenbereich] CHECK  (([SeiteVon]>(0) AND [SeiteBis]>(0) AND [SeiteVon]<=[SeiteBis]));
ALTER TABLE [dbo].[VerordnungBetreff] CHECK CONSTRAINT [CK_VerordnungBetreff_Seitenbereich];
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
CREATE TABLE [dbo].[VerordnungBetreffBeziehung](
	[VerordnungBetreffBeziehungID] [int] IDENTITY(1,1) NOT NULL,
	[VonVerordnungBetreffID] [int] NOT NULL,
	[ZuVerordnungBetreffID] [int] NOT NULL,
	[BeziehungsTyp] [nvarchar](50) COLLATE Latin1_General_CI_AS NOT NULL,
	[Bemerkung] [nvarchar](1000) COLLATE Latin1_General_CI_AS NULL,
	[ErstelltAm] [datetime2](7) NOT NULL,
 CONSTRAINT [PK_VerordnungBetreffBeziehung] PRIMARY KEY CLUSTERED
(
	[VerordnungBetreffBeziehungID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF)
)
;
SET ANSI_PADDING ON
;
CREATE NONCLUSTERED INDEX [IX_VBB_BeziehungsTyp] ON [dbo].[VerordnungBetreffBeziehung]
(
	[BeziehungsTyp] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_VBB_VonVerordnungBetreffID] ON [dbo].[VerordnungBetreffBeziehung]
(
	[VonVerordnungBetreffID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
CREATE NONCLUSTERED INDEX [IX_VBB_ZuVerordnungBetreffID] ON [dbo].[VerordnungBetreffBeziehung]
(
	[ZuVerordnungBetreffID] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF);
ALTER TABLE [dbo].[VerordnungBetreffBeziehung] ADD  CONSTRAINT [DF_VerordnungBetreffBeziehung_ErstelltAm]  DEFAULT (sysdatetime()) FOR [ErstelltAm];
































































































ALTER TABLE [dbo].[Beteiligung]  WITH CHECK ADD FOREIGN KEY([KoerperschaftID])
REFERENCES [dbo].[Koerperschaft] ([KoerperschaftID]);
ALTER TABLE [dbo].[Beteiligung]  WITH CHECK ADD FOREIGN KEY([PersonID])
REFERENCES [dbo].[Person] ([PersonID]);
ALTER TABLE [dbo].[Beteiligung]  WITH CHECK ADD FOREIGN KEY([QuelleID])
REFERENCES [dbo].[Quelle] ([QuelleID])
ON DELETE CASCADE;
ALTER TABLE [dbo].[Beteiligung]  WITH CHECK ADD FOREIGN KEY([RolleID])
REFERENCES [dbo].[Rolle] ([RolleID]);
ALTER TABLE [dbo].[BriefQuelleLink]  WITH CHECK ADD FOREIGN KEY([QuelleID])
REFERENCES [dbo].[Quelle] ([QuelleID])
ON DELETE CASCADE;
ALTER TABLE [dbo].[Datei]  WITH CHECK ADD FOREIGN KEY([QuelleID])
REFERENCES [dbo].[Quelle] ([QuelleID])
ON DELETE CASCADE;
ALTER TABLE [dbo].[Heft]  WITH CHECK ADD  CONSTRAINT [FK_Heft_MappingBis] FOREIGN KEY([MappingIDBis], [BandID])
REFERENCES [dbo].[SeitenMapping] ([MappingID], [BandID]);
ALTER TABLE [dbo].[Heft] CHECK CONSTRAINT [FK_Heft_MappingBis];
ALTER TABLE [dbo].[Heft]  WITH CHECK ADD  CONSTRAINT [FK_Heft_MappingVon] FOREIGN KEY([MappingIDVon], [BandID])
REFERENCES [dbo].[SeitenMapping] ([MappingID], [BandID]);
ALTER TABLE [dbo].[Heft] CHECK CONSTRAINT [FK_Heft_MappingVon];
ALTER TABLE [dbo].[Heft]  WITH CHECK ADD  CONSTRAINT [FK_Heft_Quelle] FOREIGN KEY([BandID])
REFERENCES [dbo].[Quelle] ([QuelleID]);
ALTER TABLE [dbo].[Heft] CHECK CONSTRAINT [FK_Heft_Quelle];
ALTER TABLE [dbo].[HeftEintrag]  WITH CHECK ADD  CONSTRAINT [FK_HeftEintrag_Heft] FOREIGN KEY([HeftID])
REFERENCES [dbo].[Heft] ([HeftID]);
ALTER TABLE [dbo].[HeftEintrag] CHECK CONSTRAINT [FK_HeftEintrag_Heft];
ALTER TABLE [dbo].[HeftEintrag]  WITH CHECK ADD  CONSTRAINT [FK_HeftEintrag_HeftBand] FOREIGN KEY([HeftID], [BandID])
REFERENCES [dbo].[Heft] ([HeftID], [BandID]);
ALTER TABLE [dbo].[HeftEintrag] CHECK CONSTRAINT [FK_HeftEintrag_HeftBand];
ALTER TABLE [dbo].[HeftEintrag]  WITH CHECK ADD  CONSTRAINT [FK_HeftEintrag_HeftEintragTyp] FOREIGN KEY([HeftEintragTypID])
REFERENCES [dbo].[HeftEintragTyp] ([HeftEintragTypID]);
ALTER TABLE [dbo].[HeftEintrag] CHECK CONSTRAINT [FK_HeftEintrag_HeftEintragTyp];
ALTER TABLE [dbo].[HeftEintrag]  WITH CHECK ADD  CONSTRAINT [FK_HeftEintrag_MappingBis] FOREIGN KEY([MappingIDBis], [BandID])
REFERENCES [dbo].[SeitenMapping] ([MappingID], [BandID]);
ALTER TABLE [dbo].[HeftEintrag] CHECK CONSTRAINT [FK_HeftEintrag_MappingBis];
ALTER TABLE [dbo].[HeftEintrag]  WITH CHECK ADD  CONSTRAINT [FK_HeftEintrag_MappingVon] FOREIGN KEY([MappingIDVon], [BandID])
REFERENCES [dbo].[SeitenMapping] ([MappingID], [BandID]);
ALTER TABLE [dbo].[HeftEintrag] CHECK CONSTRAINT [FK_HeftEintrag_MappingVon];
ALTER TABLE [dbo].[HilfeHinweis]  WITH CHECK ADD  CONSTRAINT [FK_HilfeHinweis_HilfeSchritt] FOREIGN KEY([HilfeSchrittID])
REFERENCES [dbo].[HilfeSchritt] ([HilfeSchrittID]);
ALTER TABLE [dbo].[HilfeHinweis] CHECK CONSTRAINT [FK_HilfeHinweis_HilfeSchritt];
ALTER TABLE [dbo].[HilfeSchritt]  WITH CHECK ADD  CONSTRAINT [FK_HilfeSchritt_HilfeThema] FOREIGN KEY([HilfeThemaID])
REFERENCES [dbo].[HilfeThema] ([HilfeThemaID]);
ALTER TABLE [dbo].[HilfeSchritt] CHECK CONSTRAINT [FK_HilfeSchritt_HilfeThema];
ALTER TABLE [dbo].[Inhaltseinheit]  WITH CHECK ADD  CONSTRAINT [FK_Inhaltseinheit_HeftEintrag] FOREIGN KEY([HeftEintragID])
REFERENCES [dbo].[HeftEintrag] ([HeftEintragID]);
ALTER TABLE [dbo].[Inhaltseinheit] CHECK CONSTRAINT [FK_Inhaltseinheit_HeftEintrag];
ALTER TABLE [dbo].[Inhaltseinheit]  WITH CHECK ADD  CONSTRAINT [FK_Inhaltseinheit_HeftEintragBand] FOREIGN KEY([HeftEintragID], [BandID])
REFERENCES [dbo].[HeftEintrag] ([HeftEintragID], [BandID]);
ALTER TABLE [dbo].[Inhaltseinheit] CHECK CONSTRAINT [FK_Inhaltseinheit_HeftEintragBand];
ALTER TABLE [dbo].[Inhaltseinheit]  WITH CHECK ADD  CONSTRAINT [FK_Inhaltseinheit_Inhaltstyp] FOREIGN KEY([InhaltstypID])
REFERENCES [dbo].[Inhaltstyp] ([InhaltstypID]);
ALTER TABLE [dbo].[Inhaltseinheit] CHECK CONSTRAINT [FK_Inhaltseinheit_Inhaltstyp];
ALTER TABLE [dbo].[Inhaltseinheit]  WITH CHECK ADD  CONSTRAINT [FK_Inhaltseinheit_MappingBis] FOREIGN KEY([MappingIDBis], [BandID])
REFERENCES [dbo].[SeitenMapping] ([MappingID], [BandID]);
ALTER TABLE [dbo].[Inhaltseinheit] CHECK CONSTRAINT [FK_Inhaltseinheit_MappingBis];
ALTER TABLE [dbo].[Inhaltseinheit]  WITH CHECK ADD  CONSTRAINT [FK_Inhaltseinheit_MappingVon] FOREIGN KEY([MappingIDVon], [BandID])
REFERENCES [dbo].[SeitenMapping] ([MappingID], [BandID]);
ALTER TABLE [dbo].[Inhaltseinheit] CHECK CONSTRAINT [FK_Inhaltseinheit_MappingVon];
ALTER TABLE [dbo].[Inhaltseinheit]  WITH CHECK ADD  CONSTRAINT [FK_Inhaltseinheit_Parent] FOREIGN KEY([ParentInhaltseinheitID])
REFERENCES [dbo].[Inhaltseinheit] ([InhaltseinheitID]);
ALTER TABLE [dbo].[Inhaltseinheit] CHECK CONSTRAINT [FK_Inhaltseinheit_Parent];
ALTER TABLE [dbo].[Inhaltseinheit]  WITH CHECK ADD  CONSTRAINT [FK_Inhaltseinheit_Quelle] FOREIGN KEY([QuelleID])
REFERENCES [dbo].[Quelle] ([QuelleID]);
ALTER TABLE [dbo].[Inhaltseinheit] CHECK CONSTRAINT [FK_Inhaltseinheit_Quelle];
ALTER TABLE [dbo].[InhaltseinheitBegriff]  WITH CHECK ADD  CONSTRAINT [FK_InhaltseinheitBegriff_Begriff] FOREIGN KEY([BegriffID])
REFERENCES [dbo].[Begriff] ([BegriffID]);
ALTER TABLE [dbo].[InhaltseinheitBegriff] CHECK CONSTRAINT [FK_InhaltseinheitBegriff_Begriff];
ALTER TABLE [dbo].[InhaltseinheitBegriff]  WITH CHECK ADD  CONSTRAINT [FK_InhaltseinheitBegriff_Inhaltseinheit] FOREIGN KEY([InhaltseinheitID])
REFERENCES [dbo].[Inhaltseinheit] ([InhaltseinheitID]);
ALTER TABLE [dbo].[InhaltseinheitBegriff] CHECK CONSTRAINT [FK_InhaltseinheitBegriff_Inhaltseinheit];
ALTER TABLE [dbo].[InhaltseinheitKoerperschaft]  WITH CHECK ADD  CONSTRAINT [FK_InhaltseinheitKoerperschaft_Inhaltseinheit] FOREIGN KEY([InhaltseinheitID])
REFERENCES [dbo].[Inhaltseinheit] ([InhaltseinheitID]);
ALTER TABLE [dbo].[InhaltseinheitKoerperschaft] CHECK CONSTRAINT [FK_InhaltseinheitKoerperschaft_Inhaltseinheit];
ALTER TABLE [dbo].[InhaltseinheitKoerperschaft]  WITH CHECK ADD  CONSTRAINT [FK_InhaltseinheitKoerperschaft_Koerperschaft] FOREIGN KEY([KoerperschaftID])
REFERENCES [dbo].[Koerperschaft] ([KoerperschaftID]);
ALTER TABLE [dbo].[InhaltseinheitKoerperschaft] CHECK CONSTRAINT [FK_InhaltseinheitKoerperschaft_Koerperschaft];
ALTER TABLE [dbo].[InhaltseinheitOrt]  WITH CHECK ADD  CONSTRAINT [FK_InhaltseinheitOrt_Inhaltseinheit] FOREIGN KEY([InhaltseinheitID])
REFERENCES [dbo].[Inhaltseinheit] ([InhaltseinheitID]);
ALTER TABLE [dbo].[InhaltseinheitOrt] CHECK CONSTRAINT [FK_InhaltseinheitOrt_Inhaltseinheit];
ALTER TABLE [dbo].[InhaltseinheitOrt]  WITH CHECK ADD  CONSTRAINT [FK_InhaltseinheitOrt_Ort] FOREIGN KEY([OrtID])
REFERENCES [dbo].[Ort] ([OrtID]);
ALTER TABLE [dbo].[InhaltseinheitOrt] CHECK CONSTRAINT [FK_InhaltseinheitOrt_Ort];
ALTER TABLE [dbo].[InhaltseinheitPerson]  WITH CHECK ADD  CONSTRAINT [FK_InhaltseinheitPerson_Funktion] FOREIGN KEY([FunktionID])
REFERENCES [dbo].[Funktion] ([FunktionID]);
ALTER TABLE [dbo].[InhaltseinheitPerson] CHECK CONSTRAINT [FK_InhaltseinheitPerson_Funktion];
ALTER TABLE [dbo].[InhaltseinheitPerson]  WITH CHECK ADD  CONSTRAINT [FK_InhaltseinheitPerson_Inhaltseinheit] FOREIGN KEY([InhaltseinheitID])
REFERENCES [dbo].[Inhaltseinheit] ([InhaltseinheitID]);
ALTER TABLE [dbo].[InhaltseinheitPerson] CHECK CONSTRAINT [FK_InhaltseinheitPerson_Inhaltseinheit];
ALTER TABLE [dbo].[InhaltseinheitPerson]  WITH CHECK ADD  CONSTRAINT [FK_InhaltseinheitPerson_Ort] FOREIGN KEY([OrtID])
REFERENCES [dbo].[Ort] ([OrtID]);
ALTER TABLE [dbo].[InhaltseinheitPerson] CHECK CONSTRAINT [FK_InhaltseinheitPerson_Ort];
ALTER TABLE [dbo].[InhaltseinheitPerson]  WITH CHECK ADD  CONSTRAINT [FK_InhaltseinheitPerson_Person] FOREIGN KEY([PersonID])
REFERENCES [dbo].[Person] ([PersonID]);
ALTER TABLE [dbo].[InhaltseinheitPerson] CHECK CONSTRAINT [FK_InhaltseinheitPerson_Person];
ALTER TABLE [dbo].[OcrPruefentscheidung]  WITH CHECK ADD  CONSTRAINT [FK_OcrPruefentscheidung_Mapping] FOREIGN KEY([MappingID], [BandID])
REFERENCES [dbo].[SeitenMapping] ([MappingID], [BandID]);
ALTER TABLE [dbo].[OcrPruefentscheidung] CHECK CONSTRAINT [FK_OcrPruefentscheidung_Mapping];
ALTER TABLE [dbo].[OcrPruefentscheidung]  WITH CHECK ADD  CONSTRAINT [FK_OcrPruefentscheidung_Quelle] FOREIGN KEY([BandID])
REFERENCES [dbo].[Quelle] ([QuelleID]);
ALTER TABLE [dbo].[OcrPruefentscheidung] CHECK CONSTRAINT [FK_OcrPruefentscheidung_Quelle];
ALTER TABLE [dbo].[OrdinataOcrKontrolle]  WITH CHECK ADD  CONSTRAINT [FK_OrdinataOcrKontrolle_Quelle] FOREIGN KEY([QuelleID])
REFERENCES [dbo].[Quelle] ([QuelleID]);
ALTER TABLE [dbo].[OrdinataOcrKontrolle] CHECK CONSTRAINT [FK_OrdinataOcrKontrolle_Quelle];
ALTER TABLE [dbo].[Quelle]  WITH CHECK ADD  CONSTRAINT [FK_Quelle_ParentQuelle] FOREIGN KEY([ParentQuelleID])
REFERENCES [dbo].[Quelle] ([QuelleID]);
ALTER TABLE [dbo].[Quelle] CHECK CONSTRAINT [FK_Quelle_ParentQuelle];
ALTER TABLE [dbo].[Quelle]  WITH CHECK ADD  CONSTRAINT [FK_Quelle_QuelleTyp] FOREIGN KEY([QuelleTypID])
REFERENCES [dbo].[QuelleTyp] ([QuelleTypID]);
ALTER TABLE [dbo].[Quelle] CHECK CONSTRAINT [FK_Quelle_QuelleTyp];
ALTER TABLE [dbo].[Quelle]  WITH CHECK ADD  CONSTRAINT [FK_Quelle_Status] FOREIGN KEY([StatusID])
REFERENCES [dbo].[Status] ([StatusID]);
ALTER TABLE [dbo].[Quelle] CHECK CONSTRAINT [FK_Quelle_Status];
ALTER TABLE [dbo].[QuelleKoerperschaftHistorie]  WITH CHECK ADD  CONSTRAINT [FK_QKH_Koerperschaft] FOREIGN KEY([KoerperschaftID])
REFERENCES [dbo].[Koerperschaft] ([KoerperschaftID]);
ALTER TABLE [dbo].[QuelleKoerperschaftHistorie] CHECK CONSTRAINT [FK_QKH_Koerperschaft];
ALTER TABLE [dbo].[QuelleKoerperschaftHistorie]  WITH CHECK ADD  CONSTRAINT [FK_QKH_Quelle] FOREIGN KEY([QuelleID])
REFERENCES [dbo].[Quelle] ([QuelleID]);
ALTER TABLE [dbo].[QuelleKoerperschaftHistorie] CHECK CONSTRAINT [FK_QKH_Quelle];
ALTER TABLE [dbo].[QuelleSchlagwort]  WITH CHECK ADD FOREIGN KEY([QuelleID])
REFERENCES [dbo].[Quelle] ([QuelleID])
ON DELETE CASCADE;
ALTER TABLE [dbo].[QuelleSchlagwort]  WITH CHECK ADD FOREIGN KEY([SchlagwortID])
REFERENCES [dbo].[Schlagwort] ([SchlagwortID])
ON DELETE CASCADE;
ALTER TABLE [dbo].[SeitenMapping]  WITH CHECK ADD  CONSTRAINT [FK_SeitenMapping_Quelle] FOREIGN KEY([BandID])
REFERENCES [dbo].[Quelle] ([QuelleID]);
ALTER TABLE [dbo].[SeitenMapping] CHECK CONSTRAINT [FK_SeitenMapping_Quelle];
ALTER TABLE [dbo].[SeitenOCR]  WITH CHECK ADD  CONSTRAINT [FK_SeitenOCR_Mapping] FOREIGN KEY([MappingID], [BandID])
REFERENCES [dbo].[SeitenMapping] ([MappingID], [BandID]);
ALTER TABLE [dbo].[SeitenOCR] CHECK CONSTRAINT [FK_SeitenOCR_Mapping];
ALTER TABLE [dbo].[SeitenOCR]  WITH CHECK ADD  CONSTRAINT [FK_SeitenOCR_Quelle] FOREIGN KEY([BandID])
REFERENCES [dbo].[Quelle] ([QuelleID]);
ALTER TABLE [dbo].[SeitenOCR] CHECK CONSTRAINT [FK_SeitenOCR_Quelle];
ALTER TABLE [dbo].[VerordnungBetreff]  WITH CHECK ADD  CONSTRAINT [FK_VerordnungBetreff_HeftEintrag] FOREIGN KEY([HeftEintragID])
REFERENCES [dbo].[HeftEintrag] ([HeftEintragID]);
ALTER TABLE [dbo].[VerordnungBetreff] CHECK CONSTRAINT [FK_VerordnungBetreff_HeftEintrag];
ALTER TABLE [dbo].[VerordnungBetreff]  WITH CHECK ADD  CONSTRAINT [FK_VerordnungBetreff_Inhaltstyp] FOREIGN KEY([InhaltstypID])
REFERENCES [dbo].[Inhaltstyp] ([InhaltstypID]);
ALTER TABLE [dbo].[VerordnungBetreff] CHECK CONSTRAINT [FK_VerordnungBetreff_Inhaltstyp];
ALTER TABLE [dbo].[VerordnungBetreffBeziehung]  WITH CHECK ADD  CONSTRAINT [FK_VBB_VonVerordnungBetreff] FOREIGN KEY([VonVerordnungBetreffID])
REFERENCES [dbo].[VerordnungBetreff] ([VerordnungBetreffID]);
ALTER TABLE [dbo].[VerordnungBetreffBeziehung] CHECK CONSTRAINT [FK_VBB_VonVerordnungBetreff];
ALTER TABLE [dbo].[VerordnungBetreffBeziehung]  WITH CHECK ADD  CONSTRAINT [FK_VBB_ZuVerordnungBetreff] FOREIGN KEY([ZuVerordnungBetreffID])
REFERENCES [dbo].[VerordnungBetreff] ([VerordnungBetreffID]);
ALTER TABLE [dbo].[VerordnungBetreffBeziehung] CHECK CONSTRAINT [FK_VBB_ZuVerordnungBetreff];
COMMIT TRANSACTION;
