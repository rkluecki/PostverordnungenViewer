/*
  ORD-SEC-02b / ORD-SEC-02c.4b - Integritaets-Constraints (NICHT AUSFUEHREN ohne ausdrueckliche Freigabe)
  =====================================================================================================
  Status: ausfuehrungsbereit vorbereitet (ORD-SEC-02c.4b). Geschuetzt durch SET NOEXEC ON und Zielbindung.

  Befund (lesende Pruefung ORD-SEC-02c.4a, 07.12.2026, QuellenDB):
  - Kein FK: Heft.BandID, SeitenMapping.BandID, SeitenOCR.BandID, OcrPruefentscheidung.BandID (-> Quelle),
    Inhaltseinheit.HeftEintragID (-> HeftEintrag). Alle Spalten int, referenziert jeweils der Primaerschluessel.
  - 0 verwaiste Zeilen in allen fuenf Beziehungen (60 SeitenMapping-Waisen in ORD-SEC-02c.3 geloescht).
  - 0 Dubletten bei Hauptbaenden (Land, Jahr); Land/Jahr ohne NULL. Kollation Latin1_General_CI_AS.
  - Bestehende FKs mit ON DELETE CASCADE auf dbo.Quelle (Datei, QuelleSchlagwort, BriefQuelleLink,
    Beteiligung) werden von diesem Skript NICHT veraendert; ihre Anzahl wird vor und nach der Aenderung verglichen.

  Wirkung: Die Anwendung prueft Abhaengigkeiten bereits selbst (DELETE ... AND NOT EXISTS mit UPDLOCK/HOLDLOCK,
  Dublettenpruefung beim Band-Anlegen). Die Constraints schuetzen zusaetzlich gegen Aenderungen ausserhalb der
  Anwendung (SSMS, Fremdwerkzeuge). Alle neuen FKs: WITH CHECK, ON DELETE/UPDATE NO ACTION (keine Kaskade).

  Ablauf: Ordinata beenden - Vollsicherung durch den Auftraggeber - Zielwerte (Teil 0) eintragen -
  SET NOEXEC ON (unten) entfernen - als EIN Batch ausfuehren (SSMS oder sqlcmd) - ausgegebene Lauf-ID
  protokollieren (Voraussetzung der Ruecknahme) - lesende Nachkontrolle.
  Die Datei enthaelt kein GO: jedes THROW beendet den gesamten Lauf; offene Transaktion wird zurueckgerollt.
*/
SET NOEXEC ON;   -- Schutz: vor einer freigegebenen Ausfuehrung bewusst entfernen

/* Teil S (ORD-SEC-02c.4d, K1) - Sitzungszustand VOR jeder anderen Anweisung (vor Zielabfragen, XACT_ABORT,
   Tabellenzugriffen). Unzulaessig: offene Transaktion (@@TRANCOUNT > 0) oder IMPLICIT_TRANSACTIONS ON
   (@@OPTIONS-Bit 2; jede Tabellenabfrage wuerde sonst eine Transaktion oeffnen).
   Abbruch bewusst mit RAISERROR + GOTO statt THROW: THROW wuerde bei bereits aktivem XACT_ABORT eine fremde
   Transaktion zurueckrollen; RAISERROR beachtet XACT_ABORT nicht und laesst sie unveraendert. */
IF @@TRANCOUNT <> 0 OR (@@OPTIONS & 2) <> 0
BEGIN
    RAISERROR(N'Sitzung unzulaessig: offene Transaktion oder IMPLICIT_TRANSACTIONS ON. Keine Aenderung; bestehende Transaktion unberuehrt.', 16, 1);
    GOTO Ende;
END;

SET XACT_ABORT ON;
-- Pflichtoptionen fuer gefilterte Indizes (ausdruecklich, unabhaengig von SSMS-/sqlcmd-Voreinstellungen)
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;

/* Teil 0 - Zielbindung. Vor einer freigegebenen Ausfuehrung die Werte des vorgesehenen Ziels eintragen
   (aus ordinata.properties: db.servername, db.name, db.guid, db.erstelltAm). Ohne eingetragene oder bei
   abweichender Identitaet bricht das Skript vor jeder Aenderung ab - auch bei einer gleich aufgebauten
   anderen Datenbank. */
DECLARE @zielServer    sysname          = NULL;   -- z. B. N'RECHNER\INSTANZ'
DECLARE @zielDatenbank sysname          = NULL;   -- z. B. N'QuellenDB'
DECLARE @zielGuid      uniqueidentifier = NULL;   -- db.guid
DECLARE @zielErstellt  datetime         = NULL;   -- db.erstelltAm
IF @zielServer IS NULL OR @zielDatenbank IS NULL OR @zielGuid IS NULL OR @zielErstellt IS NULL
    THROW 50311, N'Zielbindung fehlt: @zielServer, @zielDatenbank, @zielGuid und @zielErstellt eintragen.', 1;
-- Ist-Werte erst lesen; ein fehlender Ist-Wert (NULL) fuehrt ausdruecklich zur Abweisung.
DECLARE @istServer    sysname          = @@SERVERNAME;
DECLARE @istDatenbank sysname          = DB_NAME();
DECLARE @istGuid      uniqueidentifier = (SELECT database_guid FROM sys.database_recovery_status WHERE database_id = DB_ID());
DECLARE @istErstellt  datetime         = (SELECT create_date FROM sys.databases WHERE database_id = DB_ID());
IF @istServer IS NULL OR @istDatenbank IS NULL OR @istGuid IS NULL OR @istErstellt IS NULL
    THROW 50313, N'Ist-Identitaet nicht vollstaendig ermittelbar (Server, Datenbank, GUID oder Erstellungszeit). Keine Aenderung.', 1;
IF @istServer <> @zielServer OR @istDatenbank <> @zielDatenbank OR @istGuid <> @zielGuid OR @istErstellt <> @zielErstellt
    THROW 50312, N'Zielidentitaet abweichend (Server, Datenbank, GUID oder Erstellungszeit). Keine Aenderung.', 1;

/* Teil 0b - SET-Optionen wirksam (Transaktionszustand: Teil S und unmittelbar vor BEGIN TRANSACTION) */
IF SESSIONPROPERTY('ANSI_NULLS') <> 1 OR SESSIONPROPERTY('ANSI_PADDING') <> 1 OR SESSIONPROPERTY('ANSI_WARNINGS') <> 1
   OR SESSIONPROPERTY('ARITHABORT') <> 1 OR SESSIONPROPERTY('CONCAT_NULL_YIELDS_NULL') <> 1
   OR SESSIONPROPERTY('QUOTED_IDENTIFIER') <> 1 OR SESSIONPROPERTY('NUMERIC_ROUNDABORT') <> 0
    THROW 50314, N'SET-Optionen fuer gefilterte Indizes nicht wirksam. Keine Aenderung.', 1;

-- Protokoll: tatsaechliche Server-Version (lesend)
SELECT N'Server' AS Teil,
       CAST(SERVERPROPERTY('ProductVersion') AS nvarchar(32))      AS ProductVersion,
       CAST(SERVERPROPERTY('ProductMajorVersion') AS nvarchar(8))  AS MajorVersion,
       CAST(SERVERPROPERTY('ProductLevel') AS nvarchar(32))        AS ProductLevel,
       CAST(SERVERPROPERTY('ProductUpdateLevel') AS nvarchar(32))  AS UpdateLevel,
       CAST(SERVERPROPERTY('Edition') AS nvarchar(128))            AS Edition,
       (SELECT compatibility_level FROM sys.databases WHERE database_id = DB_ID()) AS Kompatibilitaet;

/* Teil 1 - Vorpruefung (lesend), Abbruch bei jeder Abweichung */
DECLARE @waisen int =
      (SELECT COUNT(*) FROM dbo.Heft AS h WHERE NOT EXISTS (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = h.BandID))
    + (SELECT COUNT(*) FROM dbo.SeitenMapping AS m WHERE NOT EXISTS (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = m.BandID))
    + (SELECT COUNT(*) FROM dbo.SeitenOCR AS o WHERE NOT EXISTS (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = o.BandID))
    + (SELECT COUNT(*) FROM dbo.OcrPruefentscheidung AS p WHERE NOT EXISTS (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = p.BandID))
    + (SELECT COUNT(*) FROM dbo.Inhaltseinheit AS i WHERE i.HeftEintragID IS NOT NULL
          AND NOT EXISTS (SELECT 1 FROM dbo.HeftEintrag AS e WHERE e.HeftEintragID = i.HeftEintragID));
IF @waisen <> 0
    THROW 50316, N'Vorpruefung: verwaiste Datensaetze vorhanden. Keine Aenderung.', 1;

DECLARE @dubletten int = (SELECT COUNT(*) FROM (
    SELECT q.Land, q.Jahr FROM dbo.Quelle AS q
    WHERE q.EbeneTyp = N'BAND' AND q.ParentQuelleID IS NULL
    GROUP BY q.Land, q.Jahr HAVING COUNT(*) > 1) AS d);
IF @dubletten <> 0
    THROW 50317, N'Vorpruefung: Hauptband-Dubletten (Land, Jahr) vorhanden. Keine Aenderung.', 1;

IF EXISTS (SELECT 1 FROM sys.objects WHERE name IN (N'FK_Heft_Quelle', N'FK_SeitenMapping_Quelle', N'FK_SeitenOCR_Quelle',
                                                     N'FK_OcrPruefentscheidung_Quelle', N'FK_Inhaltseinheit_HeftEintrag'))
   OR EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.Quelle') AND name = N'UX_Quelle_Hauptband_Land_Jahr')
    THROW 50318, N'Vorpruefung: Constraint- oder Indexname bereits vorhanden. Keine Aenderung.', 1;

-- K2: Herkunftsnachweis. Jeder Lauf erhaelt eine Lauf-ID; die Migration kennzeichnet alle sechs Objekte und
-- die Datenbank in derselben Transaktion (Extended Property). Nur so gekennzeichnete Objekte darf
-- ORD-SEC-02c4_Constraints_Ruecknahme_Admin.sql entfernen. Ein bereits vorhandener Laufnachweis -> Abbruch.
IF EXISTS (SELECT 1 FROM sys.extended_properties WHERE class = 0 AND name = N'Ordinata_Migration_ORD-SEC-02c.4')
   OR EXISTS (SELECT 1 FROM sys.extended_properties WHERE name = N'Ordinata_Migration')
    THROW 50319, N'Vorpruefung: Migrationsnachweis ORD-SEC-02c.4 bereits vorhanden. Keine Aenderung.', 1;
DECLARE @laufId uniqueidentifier = NEWID();
DECLARE @marke  nvarchar(60)     = N'ORD-SEC-02c.4;' + CONVERT(nvarchar(36), @laufId);

-- Bestehende Kaskaden-FKs (werden nicht veraendert; Vergleich nach der Aenderung)
DECLARE @kaskadenVorher int = (SELECT COUNT(*) FROM sys.foreign_keys
    WHERE delete_referential_action <> 0 OR update_referential_action <> 0);

/* Teil 2 - Aenderung in EINER Transaktion. K1: unmittelbar davor erneut pruefen, dass keine Transaktion
   offen ist; der eigene COMMIT schliesst damit die Transaktion vollstaendig ab (@@TRANCOUNT 1 -> 0). */
IF @@TRANCOUNT <> 0 OR (@@OPTIONS & 2) <> 0
BEGIN
    RAISERROR(N'Sitzung unzulaessig vor BEGIN TRANSACTION. Keine Aenderung.', 16, 1);
    GOTO Ende;
END;
BEGIN TRANSACTION;

ALTER TABLE dbo.Heft WITH CHECK
    ADD CONSTRAINT FK_Heft_Quelle FOREIGN KEY (BandID) REFERENCES dbo.Quelle (QuelleID)
    ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.SeitenMapping WITH CHECK
    ADD CONSTRAINT FK_SeitenMapping_Quelle FOREIGN KEY (BandID) REFERENCES dbo.Quelle (QuelleID)
    ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.SeitenOCR WITH CHECK
    ADD CONSTRAINT FK_SeitenOCR_Quelle FOREIGN KEY (BandID) REFERENCES dbo.Quelle (QuelleID)
    ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.OcrPruefentscheidung WITH CHECK
    ADD CONSTRAINT FK_OcrPruefentscheidung_Quelle FOREIGN KEY (BandID) REFERENCES dbo.Quelle (QuelleID)
    ON DELETE NO ACTION ON UPDATE NO ACTION;
ALTER TABLE dbo.Inhaltseinheit WITH CHECK
    ADD CONSTRAINT FK_Inhaltseinheit_HeftEintrag FOREIGN KEY (HeftEintragID) REFERENCES dbo.HeftEintrag (HeftEintragID)
    ON DELETE NO ACTION ON UPDATE NO ACTION;

-- Dublettenschutz Hauptbaende (Land, Jahr); Unterbaende (ParentQuelleID NOT NULL) ausgenommen
CREATE UNIQUE NONCLUSTERED INDEX UX_Quelle_Hauptband_Land_Jahr
    ON dbo.Quelle (Land, Jahr)
    WHERE EbeneTyp = N'BAND' AND ParentQuelleID IS NULL;

-- K2: Herkunftskennzeichnung (gleiche Transaktion wie die Anlage)
EXEC sys.sp_addextendedproperty @name = N'Ordinata_Migration', @value = @marke,
     @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'Heft',
     @level2type = N'CONSTRAINT', @level2name = N'FK_Heft_Quelle';
EXEC sys.sp_addextendedproperty @name = N'Ordinata_Migration', @value = @marke,
     @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'SeitenMapping',
     @level2type = N'CONSTRAINT', @level2name = N'FK_SeitenMapping_Quelle';
EXEC sys.sp_addextendedproperty @name = N'Ordinata_Migration', @value = @marke,
     @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'SeitenOCR',
     @level2type = N'CONSTRAINT', @level2name = N'FK_SeitenOCR_Quelle';
EXEC sys.sp_addextendedproperty @name = N'Ordinata_Migration', @value = @marke,
     @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'OcrPruefentscheidung',
     @level2type = N'CONSTRAINT', @level2name = N'FK_OcrPruefentscheidung_Quelle';
EXEC sys.sp_addextendedproperty @name = N'Ordinata_Migration', @value = @marke,
     @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'Inhaltseinheit',
     @level2type = N'CONSTRAINT', @level2name = N'FK_Inhaltseinheit_HeftEintrag';
EXEC sys.sp_addextendedproperty @name = N'Ordinata_Migration', @value = @marke,
     @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'Quelle',
     @level2type = N'INDEX', @level2name = N'UX_Quelle_Hauptband_Land_Jahr';
EXEC sys.sp_addextendedproperty @name = N'Ordinata_Migration_ORD-SEC-02c.4', @value = @marke;

/* Teil 3 - Abschlusspruefung vor COMMIT; jede Abweichung -> ROLLBACK */
DECLARE @soll TABLE (Name sysname, Kind sysname, KindSpalte sysname, Eltern sysname, ElternSpalte sysname);
INSERT INTO @soll VALUES
    (N'FK_Heft_Quelle',                 N'Heft',                 N'BandID',        N'Quelle',      N'QuelleID'),
    (N'FK_SeitenMapping_Quelle',        N'SeitenMapping',        N'BandID',        N'Quelle',      N'QuelleID'),
    (N'FK_SeitenOCR_Quelle',            N'SeitenOCR',            N'BandID',        N'Quelle',      N'QuelleID'),
    (N'FK_OcrPruefentscheidung_Quelle', N'OcrPruefentscheidung', N'BandID',        N'Quelle',      N'QuelleID'),
    (N'FK_Inhaltseinheit_HeftEintrag',  N'Inhaltseinheit',       N'HeftEintragID', N'HeftEintrag', N'HeftEintragID');

DECLARE @fkOk int = (SELECT COUNT(*) FROM @soll AS s
    JOIN sys.foreign_keys AS fk
      ON fk.name = s.Name
     AND fk.parent_object_id     = OBJECT_ID(N'dbo.' + s.Kind)
     AND fk.referenced_object_id = OBJECT_ID(N'dbo.' + s.Eltern)
    WHERE fk.is_disabled = 0
      AND fk.is_not_trusted = 0
      AND fk.delete_referential_action = 0      -- NO_ACTION
      AND fk.update_referential_action = 0      -- NO_ACTION
      AND (SELECT COUNT(*) FROM sys.foreign_key_columns AS c WHERE c.constraint_object_id = fk.object_id) = 1
      AND EXISTS (SELECT 1 FROM sys.foreign_key_columns AS c
                  WHERE c.constraint_object_id = fk.object_id
                    AND COL_NAME(c.parent_object_id, c.parent_column_id) = s.KindSpalte
                    AND COL_NAME(c.referenced_object_id, c.referenced_column_id) = s.ElternSpalte));
IF @fkOk <> 5
BEGIN
    ROLLBACK TRANSACTION;
    THROW 50320, N'Abschlusspruefung: nicht alle fuenf FKs vorhanden, aktiviert, vertrauenswuerdig und ohne Kaskade. Zurueckgerollt.', 1;
END;

DECLARE @ixOk int = (SELECT COUNT(*) FROM sys.indexes AS i
    WHERE i.object_id = OBJECT_ID(N'dbo.Quelle')
      AND i.name = N'UX_Quelle_Hauptband_Land_Jahr'
      AND i.type = 2                               -- NONCLUSTERED
      AND i.is_unique = 1
      AND i.is_primary_key = 0 AND i.is_unique_constraint = 0
      AND i.ignore_dup_key = 0
      AND i.is_disabled = 0 AND i.is_hypothetical = 0
      AND i.has_filter = 1
      -- Filter normalisiert vergleichen (SQL Server speichert ihn mit Klammern, [] und ggf. N-Praefix)
      AND REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(i.filter_definition),
              N'[', N''), N']', N''), N'(', N''), N')', N''), N' ', N''), N'N''', N'''')
          = N'EBENETYP=''BAND''ANDPARENTQUELLEIDISNULL'
      AND (SELECT COUNT(*) FROM sys.index_columns AS ic WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id) = 2
      AND EXISTS (SELECT 1 FROM sys.index_columns AS ic WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id
                  AND ic.key_ordinal = 1 AND ic.is_included_column = 0 AND COL_NAME(ic.object_id, ic.column_id) = N'Land')
      AND EXISTS (SELECT 1 FROM sys.index_columns AS ic WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id
                  AND ic.key_ordinal = 2 AND ic.is_included_column = 0 AND COL_NAME(ic.object_id, ic.column_id) = N'Jahr'));
IF @ixOk <> 1
BEGIN
    ROLLBACK TRANSACTION;
    THROW 50321, N'Abschlusspruefung: Hauptbandindex nicht wie vorgesehen (eindeutig, Land/Jahr, Filter, aktiv). Zurueckgerollt.', 1;
END;

IF (SELECT COUNT(*) FROM sys.foreign_keys WHERE delete_referential_action <> 0 OR update_referential_action <> 0) <> @kaskadenVorher
BEGIN
    ROLLBACK TRANSACTION;
    THROW 50322, N'Abschlusspruefung: Anzahl bestehender Kaskaden-FKs veraendert. Zurueckgerollt.', 1;
END;

-- K2: alle sechs Objekte und die Datenbank tragen die Marke dieses Laufs
IF (SELECT COUNT(*) FROM sys.extended_properties AS ep
     WHERE ep.name = N'Ordinata_Migration' AND CAST(ep.value AS nvarchar(60)) = @marke
       AND ((ep.class = 1 AND ep.minor_id = 0 AND ep.major_id IN (SELECT fk.object_id FROM sys.foreign_keys AS fk JOIN @soll AS s ON s.Name = fk.name))
         OR (ep.class = 7 AND ep.major_id = OBJECT_ID(N'dbo.Quelle')
             AND ep.minor_id = (SELECT index_id FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.Quelle') AND name = N'UX_Quelle_Hauptband_Land_Jahr')))) <> 6
   OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class = 0 AND name = N'Ordinata_Migration_ORD-SEC-02c.4'
                  AND CAST(value AS nvarchar(60)) = @marke)
BEGIN
    ROLLBACK TRANSACTION;
    THROW 50323, N'Abschlusspruefung: Herkunftskennzeichnung unvollstaendig. Zurueckgerollt.', 1;
END;

-- K1: genau die eigene Transaktion offen; COMMIT muss sie vollstaendig abschliessen
IF @@TRANCOUNT <> 1
BEGIN
    ROLLBACK TRANSACTION;
    THROW 50324, N'Abschlusspruefung: unerwartete Transaktionstiefe. Zurueckgerollt.', 1;
END;
COMMIT TRANSACTION;
IF @@TRANCOUNT <> 0
    THROW 50325, N'Nach COMMIT ist noch eine Transaktion offen. Zustand pruefen.', 1;

SELECT N'Lauf-ID (fuer Protokoll und Ruecknahme aufbewahren)' AS Teil, @laufId AS LaufId;
SELECT N'Ergebnis' AS Teil, fk.name, OBJECT_NAME(fk.parent_object_id) AS Kind, OBJECT_NAME(fk.referenced_object_id) AS Eltern,
       fk.is_disabled, fk.is_not_trusted, fk.delete_referential_action_desc, fk.update_referential_action_desc
FROM sys.foreign_keys AS fk JOIN @soll AS s ON s.Name = fk.name
UNION ALL
SELECT N'Ergebnis', i.name, N'Quelle', i.filter_definition, i.is_disabled, CAST(1 - i.is_unique AS bit), N'UNIQUE', N'FILTERED'
FROM sys.indexes AS i WHERE i.object_id = OBJECT_ID(N'dbo.Quelle') AND i.name = N'UX_Quelle_Hauptband_Land_Jahr';

/* Ruecknahme: ausschliesslich ueber werkzeuge-manuell/ORD-SEC-02c4_Constraints_Ruecknahme_Admin.sql
   (eigene Freigabe, Zielbindung, Lauf-ID aus dem obigen Ergebnis). */
Ende:
SET NOEXEC OFF;
