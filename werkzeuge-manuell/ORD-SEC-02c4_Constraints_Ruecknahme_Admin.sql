/*
  ORD-SEC-02c.4d - RUECKNAHME der Integritaets-Constraints (NICHT AUSFUEHREN ohne ausdrueckliche Freigabe)
  ======================================================================================================
  Entfernt ausschliesslich die sechs Objekte, die ORD-SEC-02b_Constraints_Vorschlag_Admin.sql in EINEM
  erfolgreich abgeschlossenen Lauf angelegt hat:
    FK_Heft_Quelle, FK_SeitenMapping_Quelle, FK_SeitenOCR_Quelle, FK_OcrPruefentscheidung_Quelle,
    FK_Inhaltseinheit_HeftEintrag, UX_Quelle_Hauptband_Land_Jahr.

  Herkunftsnachweis: Die Migration kennzeichnet jedes dieser Objekte und die Datenbank in derselben
  Transaktion mit der Extended Property 'Ordinata_Migration' = 'ORD-SEC-02c.4;<Lauf-ID>' und gibt die
  Lauf-ID aus. Diese Ruecknahme verlangt die protokollierte Lauf-ID und bricht vor jedem DROP ab, wenn nicht
  ALLE sechs Objekte UND die Datenbankkennzeichnung genau diese Marke tragen. Objekte gleichen Namens oder
  gleicher Definition ohne diese Marke (z. B. vor der Migration vorhandene) werden nie entfernt; die
  Migration selbst verweigert die Anlage, wenn ein Name schon existiert.
  Bestehende Kaskaden-FKs und alle anderen Objekte bleiben unberuehrt.

  Ablauf: Ordinata beenden - Vollsicherung - Zielwerte und Lauf-ID eintragen - SET NOEXEC ON entfernen -
  als EIN Batch ausfuehren (kein GO; jedes THROW beendet den Lauf, die eigene Transaktion wird zurueckgerollt).
*/
SET NOEXEC ON;   -- Schutz: vor einer freigegebenen Ausfuehrung bewusst entfernen

/* Teil S - Sitzungszustand VOR jeder anderen Anweisung. Abbruch mit RAISERROR + GOTO (nicht THROW), damit
   eine fremde Transaktion auch bei bereits aktivem XACT_ABORT unveraendert bleibt. */
IF @@TRANCOUNT <> 0 OR (@@OPTIONS & 2) <> 0
BEGIN
    RAISERROR(N'Sitzung unzulaessig: offene Transaktion oder IMPLICIT_TRANSACTIONS ON. Keine Aenderung; bestehende Transaktion unberuehrt.', 16, 1);
    GOTO Ende;
END;

SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;

/* Teil 0 - Zielbindung (Werte aus ordinata.properties: db.servername, db.name, db.guid, db.erstelltAm) */
DECLARE @zielServer    sysname          = NULL;   -- z. B. N'RECHNER\INSTANZ'
DECLARE @zielDatenbank sysname          = NULL;   -- z. B. N'QuellenDB'
DECLARE @zielGuid      uniqueidentifier = NULL;   -- db.guid
DECLARE @zielErstellt  datetime         = NULL;   -- db.erstelltAm
DECLARE @laufId        uniqueidentifier = NULL;   -- Lauf-ID aus dem Ergebnis der Migration
IF @zielServer IS NULL OR @zielDatenbank IS NULL OR @zielGuid IS NULL OR @zielErstellt IS NULL
    THROW 50311, N'Zielbindung fehlt: @zielServer, @zielDatenbank, @zielGuid und @zielErstellt eintragen.', 1;
IF @laufId IS NULL
    THROW 50331, N'Lauf-ID der Migration fehlt (@laufId). Keine Aenderung.', 1;
DECLARE @istServer    sysname          = @@SERVERNAME;
DECLARE @istDatenbank sysname          = DB_NAME();
DECLARE @istGuid      uniqueidentifier = (SELECT database_guid FROM sys.database_recovery_status WHERE database_id = DB_ID());
DECLARE @istErstellt  datetime         = (SELECT create_date FROM sys.databases WHERE database_id = DB_ID());
IF @istServer IS NULL OR @istDatenbank IS NULL OR @istGuid IS NULL OR @istErstellt IS NULL
    THROW 50313, N'Ist-Identitaet nicht vollstaendig ermittelbar (Server, Datenbank, GUID oder Erstellungszeit). Keine Aenderung.', 1;
IF @istServer <> @zielServer OR @istDatenbank <> @zielDatenbank OR @istGuid <> @zielGuid OR @istErstellt <> @zielErstellt
    THROW 50312, N'Zielidentitaet abweichend (Server, Datenbank, GUID oder Erstellungszeit). Keine Aenderung.', 1;

IF SESSIONPROPERTY('ANSI_NULLS') <> 1 OR SESSIONPROPERTY('ANSI_PADDING') <> 1 OR SESSIONPROPERTY('ANSI_WARNINGS') <> 1
   OR SESSIONPROPERTY('ARITHABORT') <> 1 OR SESSIONPROPERTY('CONCAT_NULL_YIELDS_NULL') <> 1
   OR SESSIONPROPERTY('QUOTED_IDENTIFIER') <> 1 OR SESSIONPROPERTY('NUMERIC_ROUNDABORT') <> 0
    THROW 50314, N'SET-Optionen fuer gefilterte Indizes nicht wirksam. Keine Aenderung.', 1;

DECLARE @marke nvarchar(60) = N'ORD-SEC-02c.4;' + CONVERT(nvarchar(36), @laufId);
DECLARE @soll TABLE (Name sysname, Kind sysname, Eltern sysname);
INSERT INTO @soll VALUES
    (N'FK_Heft_Quelle',                 N'Heft',                 N'Quelle'),
    (N'FK_SeitenMapping_Quelle',        N'SeitenMapping',        N'Quelle'),
    (N'FK_SeitenOCR_Quelle',            N'SeitenOCR',            N'Quelle'),
    (N'FK_OcrPruefentscheidung_Quelle', N'OcrPruefentscheidung', N'Quelle'),
    (N'FK_Inhaltseinheit_HeftEintrag',  N'Inhaltseinheit',       N'HeftEintrag');
DECLARE @kaskadenVorher int = (SELECT COUNT(*) FROM sys.foreign_keys
    WHERE delete_referential_action <> 0 OR update_referential_action <> 0);

/* Teil 1 - Aenderung in EINER Transaktion; Nachweis innerhalb der Transaktion unmittelbar vor den DROPs */
IF @@TRANCOUNT <> 0 OR (@@OPTIONS & 2) <> 0
BEGIN
    RAISERROR(N'Sitzung unzulaessig vor BEGIN TRANSACTION. Keine Aenderung.', 16, 1);
    GOTO Ende;
END;
BEGIN TRANSACTION;

-- Nachweis: Datenbankkennzeichnung dieses Laufs
IF NOT EXISTS (SELECT 1 FROM sys.extended_properties
               WHERE class = 0 AND name = N'Ordinata_Migration_ORD-SEC-02c.4' AND CAST(value AS nvarchar(60)) = @marke)
BEGIN
    ROLLBACK TRANSACTION;
    THROW 50332, N'Kein Migrationsnachweis fuer diese Lauf-ID in der Datenbank. Keine Aenderung.', 1;
END;

-- Nachweis: alle fuenf FKs (Name, Tabelle, referenzierte Tabelle) mit genau dieser Marke
DECLARE @fkNachweis int = (SELECT COUNT(*) FROM @soll AS s
    JOIN sys.foreign_keys AS fk
      ON fk.name = s.Name
     AND fk.parent_object_id     = OBJECT_ID(N'dbo.' + s.Kind)
     AND fk.referenced_object_id = OBJECT_ID(N'dbo.' + s.Eltern)
    JOIN sys.extended_properties AS ep
      ON ep.class = 1 AND ep.major_id = fk.object_id AND ep.minor_id = 0
     AND ep.name = N'Ordinata_Migration' AND CAST(ep.value AS nvarchar(60)) = @marke);
-- Nachweis: Hauptbandindex mit genau dieser Marke
DECLARE @ixNachweis int = (SELECT COUNT(*) FROM sys.indexes AS i
    JOIN sys.extended_properties AS ep
      ON ep.class = 7 AND ep.major_id = i.object_id AND ep.minor_id = i.index_id
     AND ep.name = N'Ordinata_Migration' AND CAST(ep.value AS nvarchar(60)) = @marke
    WHERE i.object_id = OBJECT_ID(N'dbo.Quelle') AND i.name = N'UX_Quelle_Hauptband_Land_Jahr');
IF @fkNachweis <> 5 OR @ixNachweis <> 1
BEGIN
    ROLLBACK TRANSACTION;
    THROW 50333, N'Herkunftsnachweis nicht eindeutig: nicht alle sechs Objekte tragen die Marke dieses Laufs. Keine Aenderung.', 1;
END;

ALTER TABLE dbo.Heft                 DROP CONSTRAINT FK_Heft_Quelle;
ALTER TABLE dbo.SeitenMapping        DROP CONSTRAINT FK_SeitenMapping_Quelle;
ALTER TABLE dbo.SeitenOCR            DROP CONSTRAINT FK_SeitenOCR_Quelle;
ALTER TABLE dbo.OcrPruefentscheidung DROP CONSTRAINT FK_OcrPruefentscheidung_Quelle;
ALTER TABLE dbo.Inhaltseinheit       DROP CONSTRAINT FK_Inhaltseinheit_HeftEintrag;
DROP INDEX UX_Quelle_Hauptband_Land_Jahr ON dbo.Quelle;
-- Objekt-Kennzeichnungen entfallen mit den Objekten; die Datenbankkennzeichnung ausdruecklich entfernen
EXEC sys.sp_dropextendedproperty @name = N'Ordinata_Migration_ORD-SEC-02c.4';

/* Teil 2 - Abschlusspruefung vor COMMIT */
IF EXISTS (SELECT 1 FROM sys.objects WHERE name IN (SELECT Name FROM @soll))
   OR EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.Quelle') AND name = N'UX_Quelle_Hauptband_Land_Jahr')
   OR EXISTS (SELECT 1 FROM sys.extended_properties WHERE name IN (N'Ordinata_Migration', N'Ordinata_Migration_ORD-SEC-02c.4')
              AND CAST(value AS nvarchar(60)) = @marke)
BEGIN
    ROLLBACK TRANSACTION;
    THROW 50334, N'Ruecknahme unvollstaendig. Zurueckgerollt.', 1;
END;
IF (SELECT COUNT(*) FROM sys.foreign_keys WHERE delete_referential_action <> 0 OR update_referential_action <> 0) <> @kaskadenVorher
BEGIN
    ROLLBACK TRANSACTION;
    THROW 50322, N'Anzahl bestehender Kaskaden-FKs veraendert. Zurueckgerollt.', 1;
END;
IF @@TRANCOUNT <> 1
BEGIN
    ROLLBACK TRANSACTION;
    THROW 50324, N'Unerwartete Transaktionstiefe. Zurueckgerollt.', 1;
END;
COMMIT TRANSACTION;
IF @@TRANCOUNT <> 0
    THROW 50325, N'Nach COMMIT ist noch eine Transaktion offen. Zustand pruefen.', 1;

SELECT N'Ruecknahme abgeschlossen' AS Teil, @laufId AS LaufId;

Ende:
SET NOEXEC OFF;
