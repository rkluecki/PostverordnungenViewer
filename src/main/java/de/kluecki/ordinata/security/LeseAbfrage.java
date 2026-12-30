package de.kluecki.ordinata.security;

import java.util.List;

import static de.kluecki.ordinata.security.RegistrierteAbfrage.ParameterTyp.GANZZAHL;
import static de.kluecki.ordinata.security.RegistrierteAbfrage.ParameterTyp.TEXT;

/**
 * Statische Leseabfragen des zentralen SQL-Abfragekatalogs (ORD-SEC-01a.2, E1).
 *
 * <p>Jede fachliche Leseabfrage der Anwendung steht genau einmal hier, mit stabiler
 * Kennung, vollstaendigem SQL-Text und Parametertypen. Die Repositories verwenden
 * ausschliesslich {@link #sql()} dieser Eintraege. Die Texte wurden unveraendert aus
 * den Repositories uebernommen (fachliches Verhalten unveraendert).</p>
 *
 * <p>Dynamische Abfrageformen stehen nicht hier, sondern in eigenen Formen
 * ({@link OcrGebietssuche}). Schreibende Anweisungen sind nicht registriert; sie
 * bleiben in den Repositories, werden vor jedem Treiberzugriff durch
 * {@code Schreibschutz} gesperrt und von der Schutzhuelle abgewiesen.</p>
 *
 * <p>Pflege: neue Leseabfrage hier eintragen, Kennung niemals wiederverwenden oder
 * umbenennen; {@code SqlAbfrageKatalogTest} prueft Eindeutigkeit, Lesbarkeit,
 * Platzhalterzahl, referenzierte Objekte und die Verwendung in den Repositories.</p>
 */
public enum LeseAbfrage {

    /** HeftEintragRepository#findByHeft */
    HEFTEINTRAG_NACH_HEFT("HEFTEINTRAG.NACH_HEFT", List.of(GANZZAHL), """
            SELECT he.HeftEintragID,
                   he.HeftID,
                   he.HeftEintragTypID,
                   het.Bezeichnung AS TypBezeichnung,
                   he.Nro,
                   he.Titel,
                   he.Datum,
                   he.SeiteVon,
                   he.SeiteBis,
                   he.Sortierung,
                   he.Bemerkung,
                   he.Forschungsnotiz,
                   he.IstAktiv
            FROM dbo.HeftEintrag he
            LEFT JOIN dbo.HeftEintragTyp het
                   ON he.HeftEintragTypID = het.HeftEintragTypID
            WHERE he.HeftID = ?
            ORDER BY het.Sortierung,
                     he.SeiteVon
            """),

    /** HeftEintragRepository#hatEintraegeZuHeft */
    HEFTEINTRAG_ANZAHL_ZU_HEFT("HEFTEINTRAG.ANZAHL_ZU_HEFT", List.of(GANZZAHL), """
        SELECT COUNT(*)
        FROM dbo.HeftEintrag
        WHERE HeftID = ?
    """),

    /** HeftEintragRepository#findByTitelContains */
    HEFTEINTRAG_TITELSUCHE("HEFTEINTRAG.TITELSUCHE", List.of(TEXT, TEXT, TEXT, TEXT), """
            SELECT he.HeftEintragID,
                   he.HeftID,
                   h.BandID,
                   he.HeftEintragTypID,
                   he.Nro,
                   he.Titel,
                   he.Datum,
                   he.SeiteVon,
                   he.SeiteBis,
                   he.Sortierung,
                   he.Bemerkung,
                   he.Forschungsnotiz,
                   he.IstAktiv,
                   q.Jahr AS BandJahr,
                   q.Land AS GebietAnzeige,
                   h.HeftNummer
            FROM dbo.HeftEintrag he
            INNER JOIN dbo.Heft h
                ON he.HeftID = h.HeftID
            INNER JOIN dbo.Quelle q
                ON h.BandID = q.QuelleID
            WHERE (
                LOWER(he.Titel) LIKE LOWER(?)
                OR LOWER(ISNULL(he.Nro,'')) LIKE LOWER(?)
            )
            ORDER BY
            CASE
            WHEN LOWER(ISNULL(he.Nro,'')) = LOWER(?) THEN 0
            WHEN LOWER(ISNULL(he.Nro,'')) LIKE LOWER(?) THEN 1
            ELSE 2
            END,
               q.Land,
               q.Jahr,
               h.Sortierung,
               he.Sortierung,
               he.SeiteVon
            """),

    /** HeftEintragRepository#findByTitelContainsAndBandId */
    HEFTEINTRAG_TITELSUCHE_IM_BAND("HEFTEINTRAG.TITELSUCHE_IM_BAND", List.of(TEXT, TEXT, GANZZAHL), """
            SELECT he.HeftEintragID,
                   he.HeftID,
                   h.BandID,
                   he.HeftEintragTypID,
                   he.Nro,
                   he.Titel,
                   he.Datum,
                   he.SeiteVon,
                   he.SeiteBis,
                   he.Sortierung,
                   he.Bemerkung,
                   he.IstAktiv,
                   q.Jahr AS BandJahr,
                   q.Land AS GebietAnzeige,
                   h.HeftNummer
            FROM dbo.HeftEintrag he
            INNER JOIN dbo.Heft h
                ON he.HeftID = h.HeftID
            INNER JOIN dbo.Quelle q
                ON h.BandID = q.QuelleID
            WHERE (
                LOWER(he.Titel) LIKE LOWER(?)
                OR LOWER(ISNULL(he.Nro,'')) LIKE LOWER(?)
            )
                AND q.QuelleID = ?
            ORDER BY q.Jahr, h.Sortierung, he.Sortierung, he.SeiteVon
            """),

    /** HeftEintragRepository#findByTitelContainsAndGebiet */
    HEFTEINTRAG_TITELSUCHE_IM_GEBIET("HEFTEINTRAG.TITELSUCHE_IM_GEBIET", List.of(TEXT, TEXT, TEXT), """
            SELECT he.HeftEintragID,
                   he.HeftID,
                   h.BandID,
                   he.HeftEintragTypID,
                   he.Nro,
                   he.Titel,
                   he.Datum,
                   he.SeiteVon,
                   he.SeiteBis,
                   he.Sortierung,
                   he.Bemerkung,
                   he.IstAktiv,
                   q.Jahr AS BandJahr,
                   q.Land AS GebietAnzeige,
                   h.HeftNummer        
            FROM dbo.HeftEintrag he
            INNER JOIN dbo.Heft h
                ON he.HeftID = h.HeftID
            INNER JOIN dbo.Quelle q
                ON h.BandID = q.QuelleID
            WHERE (
                LOWER(he.Titel) LIKE LOWER(?)
                OR LOWER(ISNULL(he.Nro,'')) LIKE LOWER(?)
            )
            AND q.EbeneTyp = 'BAND'
            AND q.Land = ?
            ORDER BY q.Jahr, h.Sortierung, he.Sortierung, he.SeiteVon
            """),

    /** HeftEintragRepository#findAllTypen */
    HEFTEINTRAGTYP_AKTIVE("HEFTEINTRAGTYP.AKTIVE", List.of(), """
            SELECT HeftEintragTypID,
                   Bezeichnung
            FROM HeftEintragTyp
            WHERE IstAktiv = 1
            ORDER BY Sortierung
        """),

    /** HeftRepository#findByBand */
    HEFT_NACH_BAND("HEFT.NACH_BAND", List.of(GANZZAHL), """
        SELECT HeftID, BandID, HeftNummer, Titel, AusgabeDatum,
               SeiteVon, SeiteBis, Ort, Bemerkung, Sortierung, IstAktiv
        FROM dbo.Heft
        WHERE BandID = ?
        ORDER BY Sortierung
        """),

    /** HeftRepository#hatHefteZuBand */
    HEFT_ANZAHL_ZU_BAND("HEFT.ANZAHL_ZU_BAND", List.of(GANZZAHL), """
        SELECT COUNT(*)
        FROM dbo.Heft
        WHERE BandID = ?
        """),

    /** HeftRepository#findById */
    HEFT_NACH_ID("HEFT.NACH_ID", List.of(GANZZAHL), "SELECT * FROM Heft WHERE HeftID = ?"),

    /** InhaltseinheitRepository#findInhaltstypIdByName */
    INHALTSTYP_ID_NACH_BEZEICHNUNG("INHALTSTYP.ID_NACH_BEZEICHNUNG", List.of(TEXT), "SELECT InhaltstypID FROM Inhaltstyp WHERE Bezeichnung = ?"),

    /** InhaltseinheitRepository#findByHeftEintragId */
    INHALTSEINHEIT_NACH_HEFTEINTRAG("INHALTSEINHEIT.NACH_HEFTEINTRAG", List.of(GANZZAHL), """
           SELECT ie.InhaltseinheitID,
                  ie.LfdNr,
                  ie.Ueberschrift,
                  ie.SeiteVon,
                  ie.SeiteBis,
                  ie.InhaltstypID,
                  it.Bezeichnung AS Typ,
                  ie.Bemerkung,
                  qBand.Region AS Gebiet,
                  qBand.Jahr AS BandJahr
         FROM Inhaltseinheit ie
         INNER JOIN HeftEintrag he ON ie.HeftEintragID = he.HeftEintragID
         INNER JOIN Heft h ON he.HeftID = h.HeftID
         INNER JOIN Quelle qBand ON h.BandID = qBand.QuelleID
         LEFT JOIN Inhaltstyp it ON ie.InhaltstypID = it.InhaltstypID
         WHERE ie.HeftEintragID = ? AND ie.ParentInhaltseinheitID IS NULL
         ORDER BY ie.LfdNr, ie.InhaltseinheitID
"""),

    /** InhaltseinheitRepository#findAbschnitte (ORD-040.1): zweite Stufe einer Inhaltseinheit */
    INHALTSEINHEIT_ABSCHNITTE("INHALTSEINHEIT.ABSCHNITTE", List.of(GANZZAHL), """
           SELECT ie.InhaltseinheitID,
                  ie.HeftEintragID,
                  ie.LfdNr,
                  ie.Ueberschrift,
                  ie.SeiteVon,
                  ie.SeiteBis,
                  ie.InhaltstypID,
                  it.Bezeichnung AS Typ,
                  ie.Bemerkung,
                  qBand.Region AS Gebiet,
                  qBand.Jahr AS BandJahr
         FROM Inhaltseinheit ie
         INNER JOIN HeftEintrag he ON ie.HeftEintragID = he.HeftEintragID
         INNER JOIN Heft h ON he.HeftID = h.HeftID
         INNER JOIN Quelle qBand ON h.BandID = qBand.QuelleID
         LEFT JOIN Inhaltstyp it ON ie.InhaltstypID = it.InhaltstypID
         WHERE ie.ParentInhaltseinheitID = ?
         ORDER BY ie.LfdNr, ie.InhaltseinheitID
"""),

    /** InhaltstypRepository#findAllInhaltstypen */
    INHALTSTYP_ALLE("INHALTSTYP.ALLE", List.of(), "SELECT InhaltstypID, Bezeichnung FROM dbo.Inhaltstyp ORDER BY InhaltstypID"),

    /**
     * OcrPruefungRepository#pruefeBand: Mapping-Zeilen mit Pruefentscheidung (Schluessel BandID, BildIndex der
     * Mapping-Zeile). ORD-DATA-01b: die OCR-Zuordnung erfolgt nicht mehr ueber Indexgleichheit, sondern in Java
     * ueber die Dateinamenidentitaet (siehe {@link #OCRPRUEFUNG_OCR_ZU_BAND}); Ansichtsfilter ebenfalls in Java.
     */
    OCRPRUEFUNG_BAND("OCRPRUEFUNG.BAND", List.of(GANZZAHL), """
            SELECT sm.MappingID, sm.BandID, sm.BildIndex, sm.Dateiname, sm.LogischeSeite,
                   pe.OcrPruefentscheidungID, pe.Entscheidungsart, pe.Bemerkung AS PruefBemerkung,
                   pe.GepruefteQuelle, pe.IstErledigt
            FROM dbo.SeitenMapping sm
            LEFT JOIN dbo.OcrPruefentscheidung pe
              ON pe.MappingID = sm.MappingID AND pe.BandID = sm.BandID
            WHERE sm.BandID = ?
            ORDER BY sm.BildIndex;
            """),

    OCRPRUEFUNG_BAND_ALT("OCRPRUEFUNG.BAND_ALT", List.of(GANZZAHL), """
            SELECT
                sm.BandID,
                sm.BildIndex,
                sm.Dateiname,
                sm.LogischeSeite,
                pe.OcrPruefentscheidungID,
                pe.Entscheidungsart,
                pe.Bemerkung AS PruefBemerkung,
                pe.GepruefteQuelle,
                pe.IstErledigt
            FROM dbo.SeitenMapping sm
            LEFT JOIN dbo.OcrPruefentscheidung pe
                ON pe.BandID = sm.BandID
               AND pe.BildIndex = sm.BildIndex
            WHERE sm.BandID = ?
            ORDER BY sm.BildIndex;
            """),

    /** OcrPruefungRepository#pruefeBand: OCR-Zeilen des Bandes zur Zuordnung ueber den Dateinamen (ORD-DATA-01b). */
    OCRPRUEFUNG_OCR_ZU_BAND("OCRPRUEFUNG.OCR_ZU_BAND", List.of(GANZZAHL), """
            SELECT
                SeitenOCRID,
                Dateiname,
                BildIndex,
                OCRQuelle,
                OCRFormat,
                CASE
                    WHEN OCRText IS NULL OR LTRIM(RTRIM(OCRText)) = '' THEN 1
                    ELSE 0
                END AS OhneText
            FROM dbo.SeitenOCR
            WHERE BandID = ?
            """),

    /** OrdinataOcrKontrolleRepository#findAll */
    OCRKONTROLLE_ALLE("OCRKONTROLLE.ALLE", List.of(), """
            SELECT
                OrdinataOcrKontrolleID,
                QuelleID,
                GebietBezeichnung,
                JahrVon,
                JahrBis,
                BandJahrAnzeige,
                UnterbandTitel,
                QuellenTitel,
                ArchivName,
                QuellenUrl,
                ManifestId,
                QuellenStatus,
                Erschliessbarkeit,
                OcrStatus,
                ImportStatus,
                PruefStatus,
                Prioritaet,
                SeitenGesamt,
                SeitenMitOcr,
                SeitenOhneOcr,
                NaechsterSchritt,
                Bemerkung,
                IstErledigt,
                ErstelltAm,
                GeaendertAm,
                ZuletztGeprueftAm
            FROM dbo.OrdinataOcrKontrolle
            ORDER BY
                IstErledigt,
                CASE Prioritaet
                    WHEN 'SEHR_HOCH' THEN 1
                    WHEN 'HOCH' THEN 2
                    WHEN 'MITTEL' THEN 3
                    WHEN 'NIEDRIG' THEN 4
                    ELSE 5
                END,
                GebietBezeichnung,
                JahrVon,
                JahrBis,
                OrdinataOcrKontrolleID
            """),

    /** QuelleRepository#findAll */
    QUELLE_ALLE("QUELLE.ALLE", List.of(), """
        SELECT QuelleID, ParentQuelleID, QuelleTypID, EbeneTyp, Titel, SeiteVon, SeiteBis
        FROM Quelle
        ORDER BY QuelleID
        """),

    /** QuelleRepository#findBandId */
    BAND_ID_NACH_ZEITRAUM("BAND.ID_NACH_ZEITRAUM", List.of(TEXT, GANZZAHL, GANZZAHL), """
        SELECT TOP 1 QuelleID
        FROM Quelle
        WHERE EbeneTyp = 'BAND'
          AND Land = ?
          AND JahrVon = ?
          AND JahrBis = ?
        ORDER BY QuelleID
        """),

    /** QuelleRepository#findBandId */
    BAND_ID_NACH_JAHR("BAND.ID_NACH_JAHR", List.of(TEXT, GANZZAHL), """
        SELECT TOP 1 QuelleID
        FROM Quelle
        WHERE EbeneTyp = 'BAND'
          AND Land = ?
          AND Jahr = ?
        ORDER BY QuelleID
        """),

    /** QuelleRepository#findHauptbandId */
    HAUPTBAND_ID_NACH_ZEITRAUM("HAUPTBAND.ID_NACH_ZEITRAUM", List.of(TEXT, GANZZAHL, GANZZAHL), """
            SELECT TOP 1 QuelleID
            FROM Quelle
            WHERE EbeneTyp = 'BAND'
              AND ParentQuelleID IS NULL
              AND Land = ?
              AND JahrVon = ?
              AND JahrBis = ?
            ORDER BY QuelleID
            """),

    /** QuelleRepository#findHauptbandId */
    HAUPTBAND_ID_NACH_JAHR("HAUPTBAND.ID_NACH_JAHR", List.of(TEXT, GANZZAHL), """
            SELECT TOP 1 QuelleID
            FROM Quelle
            WHERE EbeneTyp = 'BAND'
              AND ParentQuelleID IS NULL
              AND Land = ?
              AND Jahr = ?
            ORDER BY QuelleID
            """),

    /** QuelleRepository#findBandTitelByGebiet */
    HAUPTBAND_JAHRE_IM_GEBIET("HAUPTBAND.JAHRE_IM_GEBIET", List.of(TEXT), """
            SELECT Jahr, JahrVon, JahrBis
            FROM Quelle
            WHERE EbeneTyp = 'BAND'
              AND ParentQuelleID IS NULL
              AND Land = ?
              AND Jahr IS NOT NULL
            ORDER BY Jahr
            """),

    /** QuelleRepository#findBandNavigationByGebiet */
    BAND_NAVIGATION_IM_GEBIET("BAND.NAVIGATION_IM_GEBIET", List.of(TEXT), """
        SELECT
            QuelleID,
            ParentQuelleID,
            Jahr,
            Titel,
            BandOrdner, JahrVon, JahrBis
        FROM Quelle
        WHERE EbeneTyp = 'BAND'
          AND Land = ?
          AND Jahr IS NOT NULL
        ORDER BY
            Jahr,
            CASE
                WHEN ParentQuelleID IS NULL THEN 0
                ELSE 1
            END,
            Titel,
            QuelleID
        """),

    /** QuelleRepository#findHauptbaendeByGebiet */
    HAUPTBAENDE_IM_GEBIET("HAUPTBAENDE.IM_GEBIET", List.of(TEXT), """
            SELECT
                QuelleID,
                ParentQuelleID,
                Jahr,
                Titel,
                BandOrdner, JahrVon, JahrBis
            FROM Quelle
            WHERE EbeneTyp = 'BAND'
              AND ParentQuelleID IS NULL
              AND Land = ?
              AND Jahr IS NOT NULL
            ORDER BY Jahr, QuelleID
            """),

    /** QuelleRepository#findUnterbaendeByParentId */
    UNTERBAENDE_ZU_BAND("UNTERBAENDE.ZU_BAND", List.of(GANZZAHL), """
        SELECT
            QuelleID,
            ParentQuelleID,
            Jahr,
            Titel,
            BandOrdner, JahrVon, JahrBis
        FROM Quelle
        WHERE EbeneTyp = 'BAND'
          AND ParentQuelleID = ?
        ORDER BY Titel, QuelleID
        """),

    /** QuelleRepository#findUnterbandTitelByParentId */
    UNTERBAND_TITEL_ZU_BAND("UNTERBAND.TITEL_ZU_BAND", List.of(GANZZAHL), """
            SELECT Titel
            FROM Quelle
            WHERE EbeneTyp = 'BAND'
              AND ParentQuelleID = ?
            ORDER BY Titel
            """),

    /** QuelleRepository#hatUnterbaende */
    UNTERBAND_ANZAHL_ZU_BAND("UNTERBAND.ANZAHL_ZU_BAND", List.of(GANZZAHL), """
            SELECT COUNT(*)
            FROM Quelle
            WHERE EbeneTyp = 'BAND'
              AND ParentQuelleID = ?
            """),

    /** QuelleRepository#unterbandExistiert */
    UNTERBAND_ANZAHL_NACH_TITEL("UNTERBAND.ANZAHL_NACH_TITEL", List.of(GANZZAHL, TEXT), """
        SELECT COUNT(*)
        FROM Quelle
        WHERE EbeneTyp = 'BAND'
          AND ParentQuelleID = ?
          AND LOWER(Titel) = LOWER(?)
        """),

    /** QuelleRepository#bandExistiert */
    BAND_ANZAHL_NACH_JAHR("BAND.ANZAHL_NACH_JAHR", List.of(TEXT, GANZZAHL), """
            SELECT COUNT(*)
            FROM Quelle
            WHERE EbeneTyp = 'BAND'
            AND Land = ?
            AND Jahr = ?
            """),

    /** QuelleRepository#hatBaenderZuGebiet */
    BAND_ANZAHL_IM_GEBIET("BAND.ANZAHL_IM_GEBIET", List.of(TEXT), """
            SELECT COUNT(*)
            FROM Quelle
            WHERE EbeneTyp = 'BAND'
              AND Land = ?
            """),

    /** HilfeRepository#findAllThemen */
    HILFE_THEMEN_AKTIV("HILFE.THEMEN_AKTIV", List.of(), """
        SELECT HilfeThemaID, Titel, Sortierung, IstAktiv
        FROM dbo.HilfeThema
        WHERE IstAktiv = 1
        ORDER BY Sortierung, Titel
        """),

    /** HilfeRepository#findSchritteByThemaId */
    HILFE_SCHRITTE_ZU_THEMA("HILFE.SCHRITTE_ZU_THEMA", List.of(GANZZAHL), """
        SELECT HilfeSchrittID, HilfeThemaID, Reihenfolge, Text, IstAktiv
        FROM dbo.HilfeSchritt
        WHERE HilfeThemaID = ?
          AND IstAktiv = 1
        ORDER BY Reihenfolge, HilfeSchrittID
        """),

    /** HilfeRepository#findHinweiseBySchrittId */
    HILFE_HINWEISE_ZU_SCHRITT("HILFE.HINWEISE_ZU_SCHRITT", List.of(GANZZAHL), """
        SELECT HilfeHinweisID, HilfeSchrittID, Typ, Text, IstAktiv
        FROM dbo.HilfeHinweis
        WHERE HilfeSchrittID = ?
          AND IstAktiv = 1
        ORDER BY HilfeHinweisID
        """),

    /** HilfeRepository#findAlleThemen */
    HILFE_THEMEN_AKTIV_EDITOR("HILFE.THEMEN_AKTIV_EDITOR", List.of(), """
            SELECT HilfeThemaID, Titel, Sortierung, IstAktiv
            FROM HilfeThema
            WHERE IstAktiv = 1
            ORDER BY Sortierung, Titel
            """),

    /** HilfeRepository#findSchritteZuThema */
    HILFE_SCHRITTE_ZU_THEMA_EDITOR("HILFE.SCHRITTE_ZU_THEMA_EDITOR", List.of(GANZZAHL), """
            SELECT HilfeSchrittID, HilfeThemaID, Reihenfolge, Text, IstAktiv
            FROM HilfeSchritt
            WHERE HilfeThemaID = ?
              AND IstAktiv = 1
            ORDER BY Reihenfolge
            """),

    /** SeitenMappingRepository#findByBandId */
    SEITENMAPPING_NACH_BAND("SEITENMAPPING.NACH_BAND", List.of(GANZZAHL), """
                SELECT MappingID, bandId, BildIndex, Dateiname, LogischeSeite
                FROM SeitenMapping
                WHERE BandID = ?
                ORDER BY BildIndex
                """),

    /** SeitenMappingRepository#findLogischeSeiteByBandIdAndBildIndex */
    SEITENMAPPING_LOGISCHE_SEITE_NACH_BILDINDEX("SEITENMAPPING.LOGISCHE_SEITE_NACH_BILDINDEX", List.of(GANZZAHL, GANZZAHL), """
            SELECT LogischeSeite
            FROM SeitenMapping
            WHERE bandId = ? AND BildIndex = ?
            """),

    /** SeitenMappingRepository#countByBandId */
    SEITENMAPPING_ANZAHL_ZU_BAND("SEITENMAPPING.ANZAHL_ZU_BAND", List.of(GANZZAHL), """
            SELECT COUNT(*)
            FROM SeitenMapping
            WHERE BandID = ?
            """),

    /** SeitenMappingRepository#findLogischeSeiteByBandIdAndDateiname (ORD-SEC-02c.6i: Identitaet in Java) */
    SEITENMAPPING_LOGISCHE_SEITEN_ZU_BAND("SEITENMAPPING.LOGISCHE_SEITEN_ZU_BAND", List.of(GANZZAHL), """
        SELECT MappingID, Dateiname, LogischeSeite
        FROM SeitenMapping
        WHERE BandID = ?
        """),

    /** SeitenMappingRepository#findDateinameByBandIdAndLogischeSeite */
    SEITENMAPPING_DATEINAME_NACH_LOGISCHER_SEITE("SEITENMAPPING.DATEINAME_NACH_LOGISCHER_SEITE", List.of(GANZZAHL, TEXT), """
        SELECT Dateiname
        FROM SeitenMapping
        WHERE BandID = ?
          AND LogischeSeite = ?
        """),

    FACHLICHE_SEITENBEREICHE("MAPPING.FACHLICHE_BEREICHE", List.of(GANZZAHL, GANZZAHL, GANZZAHL), """
            SELECT 'Heft' AS Typ, HeftID AS ID, SeiteVon, SeiteBis, MappingIDVon, MappingIDBis FROM dbo.Heft WHERE BandID = ?
            UNION ALL
            SELECT 'HeftEintrag', HeftEintragID, SeiteVon, SeiteBis, MappingIDVon, MappingIDBis FROM dbo.HeftEintrag WHERE BandID = ?
            UNION ALL
            SELECT 'Inhaltseinheit', InhaltseinheitID, SeiteVon, SeiteBis, MappingIDVon, MappingIDBis FROM dbo.Inhaltseinheit WHERE BandID = ?
            """),

    /** SeitenMappingRepository#erweitereMappingFuerBandFallsNoetig, SeitenMappingRepository#findeVerwaisteDateinamenZuBand, SeitenMappingRepository#findeNichtGemappteDateinamenZuBand */
    SEITENMAPPING_DATEINAMEN_ZU_BAND("SEITENMAPPING.DATEINAMEN_ZU_BAND", List.of(GANZZAHL), """
            SELECT Dateiname
            FROM dbo.SeitenMapping
            WHERE BandID = ?
            """),

    /** SeitenOCRRepository#findByBandIdAndDateiname: Kandidaten, Identitaet in Java (ORD-SEC-02c.6i) */
    SEITENOCR_DATEINAMEN_ZU_BAND("SEITENOCR.DATEINAMEN_ZU_BAND", List.of(GANZZAHL), """
            SELECT SeitenOCRID, Dateiname
            FROM dbo.SeitenOCR
            WHERE BandID = ?
            """),

    /** SeitenOCRRepository#findByBandIdAndDateiname: Datensatz der identischen Zeile (ORD-SEC-02c.6i) */
    SEITENOCR_NACH_ID("SEITENOCR.NACH_ID", List.of(GANZZAHL), """
                SELECT
                    SeitenOCRID,
                    BandID,
                    BildIndex,
                    Dateiname,
                    LogischeSeite,
                    OCRText,
                    OCRTextKorrigiert,
                    OCRKorrekturStatus,
                    OCRQuelle,
                    OCRFormat,
                    ErstelltAm,
                    GeaendertAm,
                    KorrigiertAm,
                    GeprueftAm
                FROM dbo.SeitenOCR
                WHERE SeitenOCRID = ?
                """),

    OCR_ARBEITSSTAND("OCR.ARBEITSSTAND", List.of(GANZZAHL), """
            SELECT s.SeitenOCRID, s.MappingID, s.OCRText, s.OCRTextKorrigiert, s.OCRQuelle, s.OCRFormat,
                   s.OCRKorrekturStatus, s.GeprueftAm, s.KorrigiertAm, s.GeaendertAm,
                   b.Qualitaet, b.Auffaelligkeit, b.Bemerkung, b.GeaendertAm AS BewertetAm,
                   (SELECT MAX(h.HistorieID) FROM dbo.OcrSeitenHistorie h
                    WHERE h.SeitenOCRID = s.SeitenOCRID) AS LetzteHistorieID
            FROM dbo.SeitenOCR s
            LEFT JOIN dbo.OcrSeitenbewertung b ON b.SeitenOCRID = s.SeitenOCRID
            WHERE s.SeitenOCRID = ?
            """),
    OCR_ARBEITSBEREICH("OCR.ARBEITSBEREICH", List.of(GANZZAHL), """
            SELECT m.MappingID, m.BildIndex, m.Dateiname, s.SeitenOCRID, s.OCRText, s.OCRTextKorrigiert,
                   s.OCRKorrekturStatus, s.GeprueftAm, b.Qualitaet, b.Auffaelligkeit, b.Bemerkung,
                   s.GeaendertAm, s.KorrigiertAm, b.GeaendertAm AS BewertetAm
            FROM dbo.SeitenMapping m
            LEFT JOIN dbo.SeitenOCR s ON s.MappingID = m.MappingID
            LEFT JOIN dbo.OcrSeitenbewertung b ON b.SeitenOCRID = s.SeitenOCRID
            WHERE m.BandID = ?
            ORDER BY m.BildIndex, m.MappingID
            """),
    OCR_HEFTGRENZEN("OCR.HEFTGRENZEN", List.of(GANZZAHL, GANZZAHL), """
            SELECT MappingIDVon, MappingIDBis FROM dbo.Heft WHERE BandID = ? AND HeftID = ?
            """),
    OCR_HISTORISCHE_FASSUNG("OCR.HISTORISCHE_FASSUNG", List.of(GANZZAHL, TEXT), """
            SELECT WertVorher FROM dbo.OcrSeitenHistorie
            WHERE SeitenOCRID = ? AND HistorieID = ?
              AND Aktion IN (N'KORREKTUR_GESPEICHERT', N'KORREKTUR_WIEDERHERGESTELLT')
            """),
    OCR_HISTORIE("OCR.HISTORIE", List.of(GANZZAHL), """
            SELECT HistorieID, Zeitpunkt, SqlAnmeldung, Aktion, WertVorher, WertNachher, WiederhergestelltAus
            FROM dbo.OcrSeitenHistorie WHERE SeitenOCRID = ? ORDER BY HistorieID DESC
            """),

    /** SeitenOCRRepository#sucheOcrText */
    OCRSUCHE_BAND("OCRSUCHE.BAND", List.of(GANZZAHL, TEXT, TEXT, GANZZAHL, GANZZAHL), """
            SELECT
                SeitenOCRID,
                BandID,
                BildIndex,
                Dateiname,
                LogischeSeite,
                OCRQuelle,
                OCRFormat,
                OCRText,
                OCRTextKorrigiert
            FROM dbo.SeitenOCR
            WHERE BandID = ?
              AND (
                    OCRText LIKE ?
                    OR OCRTextKorrigiert LIKE ?
                  )
            ORDER BY BildIndex, SeitenOCRID
            OFFSET ? ROWS
            FETCH NEXT ? ROWS ONLY
            """),

    /** SeitenOCRRepository#sucheOcrTextAlleGebiete */
    OCRSUCHE_ALLE_GEBIETE("OCRSUCHE.ALLE_GEBIETE", List.of(TEXT, TEXT, GANZZAHL, GANZZAHL), """
            SELECT
                s.SeitenOCRID,
                s.BandID,
                s.BildIndex,
                s.Dateiname,
                s.LogischeSeite,
                s.OCRQuelle,
                s.OCRFormat,
                s.OCRText,
                s.OCRTextKorrigiert,
                q.Land,
                q.Jahr,
                q.JahrVon,
                q.JahrBis
            FROM dbo.SeitenOCR s
            INNER JOIN dbo.Quelle q
                ON q.QuelleID = s.BandID
            WHERE q.EbeneTyp = 'BAND'
              AND (
                    s.OCRText LIKE ?
                    OR s.OCRTextKorrigiert LIKE ?
                  )
            ORDER BY
                q.Land,
                q.Jahr,
                q.JahrVon,
                s.BildIndex,
                s.SeitenOCRID
            OFFSET ? ROWS
            FETCH NEXT ? ROWS ONLY
            """),

    /** RechercheRepository#baende (ORD-SUCHE.02): Baende in Suchreihenfolge */
    OCRSUCHE_BAENDE("OCRSUCHE.BAENDE", List.of(), """
            SELECT q.QuelleID AS BandID, q.Land, q.Jahr, q.JahrVon, q.JahrBis, q.Titel AS BandTitel
            FROM dbo.Quelle q
            WHERE q.EbeneTyp = 'BAND'
            ORDER BY q.Land, q.Jahr, q.JahrVon, q.QuelleID
            """),

    /** RechercheRepository#seiten (ORD-SUCHE.02): alle Seiten eines Bands ohne Vorfilter; ohne OCR-Text mit NULL */
    OCRSUCHE_BANDSEITEN("OCRSUCHE.BANDSEITEN", List.of(GANZZAHL), """
            SELECT s.SeitenOCRID, m.BildIndex, m.Dateiname, m.LogischeSeite, s.OCRText, s.OCRTextKorrigiert
            FROM dbo.SeitenMapping m
            LEFT JOIN dbo.SeitenOCR s ON s.MappingID = m.MappingID
            WHERE m.BandID = ?
            ORDER BY m.BildIndex, m.MappingID
            """),

    /** RechercheRepository#hefteintraege (ORD-SUCHE.02) */
    HEFTEINTRAG_SUCHBESTAND("HEFTEINTRAG.SUCHBESTAND", List.of(), """
            SELECT he.HeftEintragID, he.HeftID, h.HeftNummer, he.Nro, he.Titel, he.Datum, he.SeiteVon, he.SeiteBis,
                   he.Bemerkung, he.Forschungsnotiz,
                   h.BandID, q.Land, q.Jahr, q.JahrVon, q.JahrBis, q.Titel AS BandTitel
            FROM dbo.HeftEintrag he
            INNER JOIN dbo.Heft h ON h.HeftID = he.HeftID
            INNER JOIN dbo.Quelle q ON q.QuelleID = h.BandID
            ORDER BY q.Land, q.Jahr, h.BandID, he.SeiteVon, he.HeftEintragID
            """),

    /** RechercheRepository#inhalte (ORD-SUCHE.02): Inhaltseinheiten und Abschnitte */
    INHALTSEINHEIT_SUCHBESTAND("INHALTSEINHEIT.SUCHBESTAND", List.of(), """
            SELECT ie.InhaltseinheitID, ie.ParentInhaltseinheitID, ie.LfdNr, ie.Ueberschrift, ie.Bemerkung,
                   ie.SeiteVon, ie.SeiteBis, p.Ueberschrift AS ElternUeberschrift,
                   he.HeftEintragID, he.HeftID, h.HeftNummer, he.Titel,
                   h.BandID, q.Land, q.Jahr, q.JahrVon, q.JahrBis, q.Titel AS BandTitel
            FROM dbo.Inhaltseinheit ie
            INNER JOIN dbo.HeftEintrag he ON he.HeftEintragID = ie.HeftEintragID
            INNER JOIN dbo.Heft h ON h.HeftID = he.HeftID
            INNER JOIN dbo.Quelle q ON q.QuelleID = h.BandID
            LEFT JOIN dbo.Inhaltseinheit p ON p.InhaltseinheitID = ie.ParentInhaltseinheitID
            ORDER BY q.Land, q.Jahr, h.BandID, ie.SeiteVon, ie.InhaltseinheitID
            """),

    /** OcrDownloadService#ladeSeitenMappings */
    OCRDOWNLOAD_SEITENMAPPING_ZU_BAND("OCRDOWNLOAD.SEITENMAPPING_ZU_BAND", List.of(GANZZAHL), """
                SELECT
                    MappingID,
                    BildIndex,
                    Dateiname,
                    LogischeSeite
                FROM dbo.SeitenMapping
                WHERE BandID = ?
                ORDER BY BildIndex
                """),
    /** VerbindungsFabrik#oeffneGeprueft (DatenbankIdentitaet#lese), nur auf der Treiberverbindung vor der Freigabe */
    SICHERHEIT_IDENTITAET("SICHERHEIT.IDENTITAET", DatenbankIdentitaet.ABFRAGE),

    /**
     * Schemastand, den diese Programmversion zum Schreiben verlangt (sonst nur lesender Start), zusammen mit
     * {@link #ABSCHNITT_SCHEMA}.
     *
     * <p><b>Versionsvertrag (ORD-040.1/.1a):</b> Der Name der Pruefregel fuer die Seitengrenzen kennzeichnet den Stand.
     * {@code CK_Inhaltseinheit_Seitenbereich} = ohne Abschnitte, schreibend fuer 1.0.0 und 1.0.1;
     * {@code CK_Inhaltseinheit_Seitenbereich_Stufen} = mit Abschnitten, schreibend erst ab dieser Version. Die Regel
     * nicht umbenennen und nicht zusaetzlich unter dem alten Namen anlegen, sonst schreiben 1.0.0 und 1.0.1 wieder.</p>
     */
    STABILE_SEITENIDENTITAET_SCHEMA("SICHERHEIT.STABILE_SEITENIDENTITAET", List.of(), """
            SELECT CASE WHEN
                11 = (SELECT COUNT(*) FROM sys.columns c JOIN sys.tables t ON t.object_id = c.object_id
                    JOIN sys.schemas s ON s.schema_id = t.schema_id
                    WHERE s.name = 'dbo' AND (
                        (t.name = 'SeitenOCR' AND c.name = 'MappingID' AND c.max_length = 4 AND c.is_nullable = 0)
                        OR (t.name = 'OcrPruefentscheidung' AND c.name = 'MappingID' AND c.max_length = 4 AND c.is_nullable = 0)
                        OR (t.name = 'SeitenMapping' AND c.name = 'Dateiname' AND c.is_nullable = 0)
                        OR (t.name IN ('Heft', 'HeftEintrag', 'Inhaltseinheit')
                            AND c.name IN ('MappingIDVon', 'MappingIDBis') AND c.max_length = 4)
                        OR (t.name = 'HeftEintrag' AND c.name = 'BandID' AND c.max_length = 4 AND c.is_nullable = 0)
                        OR (t.name = 'Inhaltseinheit' AND c.name = 'BandID' AND c.max_length = 4)))
                AND 6 = (SELECT COUNT(*) FROM sys.key_constraints k JOIN sys.schemas s ON s.schema_id = k.schema_id
                    WHERE s.name = 'dbo' AND k.type = 'UQ' AND k.name IN (
                        'UQ_SeitenMapping_Band_Dateiname', 'UQ_SeitenMapping_MappingID_BandID', 'UQ_SeitenOCR_MappingID',
                        'UQ_OcrPruefentscheidung_MappingID', 'UQ_Heft_HeftID_BandID', 'UQ_HeftEintrag_ID_BandID'))
                AND NOT EXISTS (SELECT 1 FROM sys.key_constraints k JOIN sys.schemas s ON s.schema_id = k.schema_id
                    WHERE s.name = 'dbo' AND k.name = 'UQ_OcrPruefentscheidung_Band_Bild')
                AND 10 = (SELECT COUNT(*) FROM sys.foreign_keys f JOIN sys.schemas s ON s.schema_id = f.schema_id
                    WHERE s.name = 'dbo' AND f.is_disabled = 0 AND f.is_not_trusted = 0 AND f.name IN (
                        'FK_SeitenOCR_Mapping', 'FK_OcrPruefentscheidung_Mapping', 'FK_Heft_MappingVon', 'FK_Heft_MappingBis',
                        'FK_HeftEintrag_HeftBand', 'FK_HeftEintrag_MappingVon', 'FK_HeftEintrag_MappingBis',
                        'FK_Inhaltseinheit_HeftEintragBand', 'FK_Inhaltseinheit_MappingVon', 'FK_Inhaltseinheit_MappingBis'))
                AND 9 = (SELECT COUNT(*) FROM sys.check_constraints k JOIN sys.schemas s ON s.schema_id = k.schema_id
                    WHERE s.name = 'dbo' AND k.is_disabled = 0 AND k.is_not_trusted = 0 AND k.name IN (
                        'CK_SeitenMapping_LogischeSeite_BildIndex', 'CK_SeitenMapping_BildIndex_positiv',
                        'CK_Heft_Seitenbereich', 'CK_Heft_MappingSeite', 'CK_HeftEintrag_Seitenbereich',
                        'CK_HeftEintrag_MappingSeite', 'CK_Inhaltseinheit_Band',
                        'CK_Inhaltseinheit_Seitenbereich_Stufen', 'CK_Inhaltseinheit_MappingSeite'))
                THEN 1 ELSE 0 END AS SchemaVorhanden
            """),

    /**
     * ORD-040.1a (R2): Struktur der Schutzobjekte der Abschnittsebene, nicht nur ihre Namen. Jeder Fehler der Abfrage
     * (fehlende Spalte, fehlender Index, unpassender Filter) gilt als "Schema passt nicht".
     * <ul>
     *   <li>Spalten, Schluesselspalten, Fremdschluesselpaare, Eindeutigkeit und Vertrauensstatus: aus dem Katalog.</li>
     *   <li>Indexfilter: Der Text ist fuer die Leseanmeldung nicht sichtbar. Mit INDEX-Hinweis kann SQL Server die
     *       Abfrage nur ausfuehren, wenn der Filter alle verlangten Zeilen abdeckt (sonst Fehler 8622). Zusaetzlich
     *       tragen beide Indizes die Kennung (siehe unten).</li>
     *   <li>Berechnete Spalten und Pruefregeln: Auch dieser Text ist nicht sichtbar. Die Migration vergleicht ihn
     *       vollstaendig und setzt erst danach die Kennung OrdinataAbschnitt. Beides laesst sich nur durch Loeschen und
     *       Neuanlegen aendern; dabei geht die Kennung verloren.</li>
     * </ul>
     */
    ABSCHNITT_SCHEMA("SICHERHEIT.ABSCHNITT_SCHEMA", List.of(), """
            WITH tab AS (SELECT t.object_id FROM sys.tables t JOIN sys.schemas s ON s.schema_id = t.schema_id
                WHERE s.name = 'dbo' AND t.name = 'Inhaltseinheit'),
            regeln AS (SELECT k.object_id, k.name FROM sys.check_constraints k JOIN tab ON tab.object_id = k.parent_object_id
                WHERE k.is_disabled = 0 AND k.is_not_trusted = 0
                AND k.name IN ('CK_Inhaltseinheit_Abschnitt', 'CK_Inhaltseinheit_Seitenbereich_Stufen')),
            stufen AS (SELECT c.object_id, c.column_id, c.name FROM sys.computed_columns c JOIN tab ON tab.object_id = c.object_id
                WHERE c.is_persisted = 1 AND c.system_type_id = 48
                AND ((c.name = 'Stufe' AND c.is_nullable = 0) OR (c.name = 'ElternStufe' AND c.is_nullable = 1))),
            indexspalten AS (SELECT CONCAT(i.name, '/', i.is_unique, i.is_disabled, i.is_hypothetical, i.ignore_dup_key,
                    '/', i.has_filter, '/', x.key_ordinal, '/', c.name) AS ist
                FROM sys.indexes i JOIN tab ON tab.object_id = i.object_id
                JOIN sys.index_columns x ON x.object_id = i.object_id AND x.index_id = i.index_id AND x.key_ordinal > 0
                JOIN sys.columns c ON c.object_id = x.object_id AND c.column_id = x.column_id
                WHERE i.name IN ('UQ_Inhaltseinheit_ID_HeftEintrag_Stufe', 'UX_Inhaltseinheit_HeftEintrag_LfdNr',
                    'UX_Inhaltseinheit_Parent_LfdNr')),
            bezug AS (SELECT CONCAT(f.is_disabled, f.is_not_trusted, f.delete_referential_action, f.update_referential_action,
                    '/', x.constraint_column_id, '/', a.name, '/', b.name) AS ist
                FROM sys.foreign_keys f JOIN tab ON tab.object_id = f.parent_object_id AND tab.object_id = f.referenced_object_id
                JOIN sys.foreign_key_columns x ON x.constraint_object_id = f.object_id
                JOIN sys.columns a ON a.object_id = x.parent_object_id AND a.column_id = x.parent_column_id
                JOIN sys.columns b ON b.object_id = x.referenced_object_id AND b.column_id = x.referenced_column_id
                WHERE f.name = 'FK_Inhaltseinheit_Abschnitt')
            SELECT CASE WHEN
                2 = (SELECT COUNT(*) FROM stufen JOIN sys.extended_properties p ON p.class = 1 AND p.major_id = stufen.object_id
                    AND p.minor_id = stufen.column_id AND p.name = 'OrdinataAbschnitt'
                    AND CONVERT(nvarchar(200), p.value) = CONCAT('ORD-040.1a:', stufen.name))
                AND 2 = (SELECT COUNT(*) FROM regeln JOIN sys.extended_properties p ON p.class = 1 AND p.major_id = regeln.object_id
                    AND p.minor_id = 0 AND p.name = 'OrdinataAbschnitt'
                    AND CONVERT(nvarchar(200), p.value) = CONCAT('ORD-040.1a:', regeln.name))
                AND 2 = (SELECT COUNT(*) FROM sys.indexes i JOIN tab ON tab.object_id = i.object_id
                    JOIN sys.extended_properties p ON p.class = 7 AND p.major_id = i.object_id AND p.minor_id = i.index_id
                    AND p.name = 'OrdinataAbschnitt' AND CONVERT(nvarchar(200), p.value) = CONCAT('ORD-040.1a:', i.name)
                    WHERE i.name IN ('UX_Inhaltseinheit_HeftEintrag_LfdNr', 'UX_Inhaltseinheit_Parent_LfdNr'))
                AND 7 = (SELECT COUNT(*) FROM indexspalten)
                AND 7 = (SELECT COUNT(*) FROM indexspalten WHERE ist IN (
                    'UQ_Inhaltseinheit_ID_HeftEintrag_Stufe/1000/0/1/InhaltseinheitID',
                    'UQ_Inhaltseinheit_ID_HeftEintrag_Stufe/1000/0/2/HeftEintragID',
                    'UQ_Inhaltseinheit_ID_HeftEintrag_Stufe/1000/0/3/Stufe',
                    'UX_Inhaltseinheit_HeftEintrag_LfdNr/1000/1/1/HeftEintragID',
                    'UX_Inhaltseinheit_HeftEintrag_LfdNr/1000/1/2/LfdNr',
                    'UX_Inhaltseinheit_Parent_LfdNr/1000/1/1/ParentInhaltseinheitID',
                    'UX_Inhaltseinheit_Parent_LfdNr/1000/1/2/LfdNr'))
                AND 3 = (SELECT COUNT(*) FROM bezug)
                AND 3 = (SELECT COUNT(*) FROM bezug WHERE ist IN ('0000/1/ParentInhaltseinheitID/InhaltseinheitID',
                    '0000/2/HeftEintragID/HeftEintragID', '0000/3/ElternStufe/Stufe'))
                AND NOT EXISTS (SELECT 1 FROM dbo.Inhaltseinheit ie
                    WHERE ie.Stufe <> CASE WHEN ie.ParentInhaltseinheitID IS NULL THEN 1 ELSE 2 END
                    OR ISNULL(ie.ElternStufe, 0) <> CASE WHEN ie.ParentInhaltseinheitID IS NULL THEN 0 ELSE 1 END)
                AND (SELECT COUNT(*) FROM dbo.Inhaltseinheit WITH (INDEX = UX_Inhaltseinheit_Parent_LfdNr)
                        WHERE ParentInhaltseinheitID IS NOT NULL) >= 0
                AND (SELECT COUNT(*) FROM dbo.Inhaltseinheit WITH (INDEX = UX_Inhaltseinheit_HeftEintrag_LfdNr)
                        WHERE ParentInhaltseinheitID IS NULL AND HeftEintragID IS NOT NULL AND LfdNr IS NOT NULL) >= 0
                THEN 1 ELSE 0 END AS SchemaVorhanden
            """),

    /** VerbindungsFabrik#oeffneGeprueft (EffektiveRechte#lese), nur auf der Treiberverbindung vor der Freigabe */
    SICHERHEIT_RECHTE("SICHERHEIT.RECHTE", EffektiveRechte.ABFRAGE);

    private final RegistrierteAbfrage abfrage;

    LeseAbfrage(String kennung, List<RegistrierteAbfrage.ParameterTyp> parameter, String sql) {
        this.abfrage = new RegistrierteAbfrage(kennung, sql, parameter, RegistrierteAbfrage.Zugriffsart.LESEN,
                RegistrierteAbfrage.Bereich.ANWENDUNG);
    }

    /** Pruefabfrage des Security Core (ohne Parameter, nicht ueber die Schutzhuelle). */
    LeseAbfrage(String kennung, String sql) {
        this.abfrage = new RegistrierteAbfrage(kennung, sql, List.of(), RegistrierteAbfrage.Zugriffsart.LESEN,
                RegistrierteAbfrage.Bereich.VERBINDUNGSPRUEFUNG);
    }

    public String kennung() {
        return abfrage.kennung();
    }

    /** Der registrierte SQL-Text; nur dieser Text wird von der Schutzhuelle zugelassen. */
    public String sql() {
        return abfrage.sql();
    }

    public RegistrierteAbfrage abfrage() {
        return abfrage;
    }
}
