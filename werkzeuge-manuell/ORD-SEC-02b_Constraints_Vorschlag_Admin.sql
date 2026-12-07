/*
  ORD-SEC-02b - VORSCHLAG: Integritaets-Constraints (NICHT AUSFUEHREN ohne ausdrueckliche Freigabe)
  ===============================================================================================
  Status: begruendeter Aenderungsvorschlag fuer den Auftraggeber (Abschlussbericht ORD-SEC-02b, Abschnitt 3).
  Die Datei ist durch SET NOEXEC ON gegen versehentliche Ausfuehrung geschuetzt.

  Befund (lesende Erhebung 07.12.2026, Ordinata_Pruefung):
  - Kein FK: Heft.BandID, SeitenMapping.BandID, SeitenOCR.BandID, OcrPruefentscheidung.BandID (-> Quelle),
    Inhaltseinheit.HeftEintragID (-> HeftEintrag).
  - 60 Zeilen SeitenMapping.BandID ohne Quelle (verwaist); alle uebrigen Pruefungen 0.
  - Kein eindeutiger Index fuer Baende (Land, Jahr); derzeit 0 Dubletten.

  Wirkung der Anwendung seit ORD-SEC-02b auch OHNE diese Constraints:
  - Loeschen von Band/Heft nur ueber DELETE ... AND NOT EXISTS (...) mit UPDLOCK/HOLDLOCK (fail closed);
  - Anlegen von Heft/Mapping/OCR sperrt den Band (Quelle) bis Transaktionsende;
  - Band anlegen mit Dublettenpruefung in derselben Anweisung.
  Die Constraints schuetzen zusaetzlich gegen Fehler ausserhalb der Anwendung (SSMS, Fremdwerkzeuge).

  Voraussetzung: Entscheidung ueber die 60 verwaisten SeitenMapping-Zeilen (Teil 1). Ohne diese
  Entscheidung kann FK_SeitenMapping_Quelle nur WITH NOCHECK angelegt werden (nicht vertrauenswuerdig).
  Ausfuehrung nur nach Vollsicherung durch den Auftraggeber (E9), in einer Transaktion.
*/
SET NOEXEC ON;   -- Schutz: vor einer freigegebenen Ausfuehrung bewusst entfernen
SET XACT_ABORT ON;

/* Teil 0 - ORD-SEC-02b.1 (W7): Zielbindung. Vor einer freigegebenen Ausfuehrung die Werte des
   vorgesehenen Ziels eintragen (aus ordinata.properties: db.servername, db.name, db.guid, db.erstelltAm).
   Ohne eingetragene oder bei abweichender Identitaet bricht das Skript vor jeder Aenderung ab; das gilt
   auch fuer eine gleich aufgebaute andere Datenbank. Die Datei enthaelt kein GO: THROW beendet den
   gesamten Lauf. */
DECLARE @zielServer   sysname          = NULL;   -- z. B. N'RECHNER\INSTANZ'
DECLARE @zielDatenbank sysname         = NULL;   -- z. B. N'QuellenDB'
DECLARE @zielGuid     uniqueidentifier = NULL;   -- db.guid
DECLARE @zielErstellt datetime         = NULL;   -- db.erstelltAm
IF @zielServer IS NULL OR @zielDatenbank IS NULL OR @zielGuid IS NULL OR @zielErstellt IS NULL
    THROW 50311, N'Zielbindung fehlt: @zielServer, @zielDatenbank, @zielGuid und @zielErstellt eintragen.', 1;
/* ORD-SEC-02b.2d (W7): Ist-Werte erst lesen; ein fehlender Ist-Wert (NULL, z. B. fehlende Sichtrechte)
   fuehrt ausdruecklich zur Abweisung - ein Vergleich mit NULL waere sonst nie wahr und wuerde durchlassen. */
DECLARE @istServer sysname          = @@SERVERNAME;
DECLARE @istDatenbank sysname       = DB_NAME();
DECLARE @istGuid uniqueidentifier   = (SELECT database_guid FROM sys.database_recovery_status WHERE database_id = DB_ID());
DECLARE @istErstellt datetime       = (SELECT create_date FROM sys.databases WHERE database_id = DB_ID());
IF @istServer IS NULL OR @istDatenbank IS NULL OR @istGuid IS NULL OR @istErstellt IS NULL
    THROW 50313, N'Ist-Identitaet nicht vollstaendig ermittelbar (Server, Datenbank, GUID oder Erstellungszeit). Keine Aenderung.', 1;
IF @istServer <> @zielServer OR @istDatenbank <> @zielDatenbank OR @istGuid <> @zielGuid OR @istErstellt <> @zielErstellt
    THROW 50312, N'Zielidentitaet abweichend (Server, Datenbank, GUID oder Erstellungszeit). Keine Aenderung.', 1;

/* Teil 1 - Vorabpruefung (lesend): verwaiste Zeilen */
SELECT 'SeitenMapping ohne Quelle' AS Pruefung, COUNT(*) AS Anzahl
FROM dbo.SeitenMapping AS m WHERE NOT EXISTS (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = m.BandID)
UNION ALL SELECT 'Heft ohne Quelle', COUNT(*) FROM dbo.Heft AS h
WHERE NOT EXISTS (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = h.BandID)
UNION ALL SELECT 'SeitenOCR ohne Quelle', COUNT(*) FROM dbo.SeitenOCR AS o
WHERE NOT EXISTS (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = o.BandID)
UNION ALL SELECT 'OcrPruefentscheidung ohne Quelle', COUNT(*) FROM dbo.OcrPruefentscheidung AS p
WHERE NOT EXISTS (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = p.BandID)
UNION ALL SELECT 'Inhaltseinheit ohne HeftEintrag', COUNT(*) FROM dbo.Inhaltseinheit AS i
WHERE i.HeftEintragID IS NOT NULL AND NOT EXISTS (SELECT 1 FROM dbo.HeftEintrag AS e WHERE e.HeftEintragID = i.HeftEintragID);

/* Teil 1b - Entscheidung des Auftraggebers erforderlich (Optionen, keine Voreinstellung):
   a) verwaiste SeitenMapping-Zeilen nach Sicherung loeschen (abgeleitete Daten eines geloeschten Bandes) oder
   b) FK_SeitenMapping_Quelle WITH NOCHECK anlegen (schuetzt nur neue Zeilen) oder
   c) FK fuer SeitenMapping zurueckstellen. */

/* Teil 2 - Constraints (nur wenn Teil 1 jeweils 0 ergibt bzw. Teil 1b entschieden ist) */
BEGIN TRANSACTION;

ALTER TABLE dbo.Heft WITH CHECK
    ADD CONSTRAINT FK_Heft_Quelle FOREIGN KEY (BandID) REFERENCES dbo.Quelle (QuelleID);
ALTER TABLE dbo.SeitenOCR WITH CHECK
    ADD CONSTRAINT FK_SeitenOCR_Quelle FOREIGN KEY (BandID) REFERENCES dbo.Quelle (QuelleID);
ALTER TABLE dbo.OcrPruefentscheidung WITH CHECK
    ADD CONSTRAINT FK_OcrPruefentscheidung_Quelle FOREIGN KEY (BandID) REFERENCES dbo.Quelle (QuelleID);
ALTER TABLE dbo.Inhaltseinheit WITH CHECK
    ADD CONSTRAINT FK_Inhaltseinheit_HeftEintrag FOREIGN KEY (HeftEintragID) REFERENCES dbo.HeftEintrag (HeftEintragID);
-- nach Entscheidung Teil 1b:
-- ALTER TABLE dbo.SeitenMapping WITH CHECK
--     ADD CONSTRAINT FK_SeitenMapping_Quelle FOREIGN KEY (BandID) REFERENCES dbo.Quelle (QuelleID);

-- Dublettenschutz Hauptbaende (Land, Jahr); Unterbaende (ParentQuelleID NOT NULL) ausgenommen
CREATE UNIQUE NONCLUSTERED INDEX UX_Quelle_Hauptband_Land_Jahr
    ON dbo.Quelle (Land, Jahr) WHERE EbeneTyp = 'BAND' AND ParentQuelleID IS NULL;

-- Kontrolle: alle neuen FK vertrauenswuerdig
SELECT name, is_not_trusted, is_disabled FROM sys.foreign_keys
WHERE name IN (N'FK_Heft_Quelle', N'FK_SeitenOCR_Quelle', N'FK_OcrPruefentscheidung_Quelle', N'FK_Inhaltseinheit_HeftEintrag');

COMMIT TRANSACTION;

/* Ruecknahme (falls erforderlich):
   ALTER TABLE dbo.Heft DROP CONSTRAINT FK_Heft_Quelle;
   ALTER TABLE dbo.SeitenOCR DROP CONSTRAINT FK_SeitenOCR_Quelle;
   ALTER TABLE dbo.OcrPruefentscheidung DROP CONSTRAINT FK_OcrPruefentscheidung_Quelle;
   ALTER TABLE dbo.Inhaltseinheit DROP CONSTRAINT FK_Inhaltseinheit_HeftEintrag;
   DROP INDEX UX_Quelle_Hauptband_Land_Jahr ON dbo.Quelle;  */
SET NOEXEC OFF;
