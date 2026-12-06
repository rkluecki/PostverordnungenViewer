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
           SELECT ie.LfdNr,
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
         WHERE ie.HeftEintragID = ?
         ORDER BY ie.LfdNr
"""),

    /** InhaltstypRepository#findAllInhaltstypen */
    INHALTSTYP_ALLE("INHALTSTYP.ALLE", List.of(), "SELECT InhaltstypID, Bezeichnung FROM dbo.Inhaltstyp ORDER BY InhaltstypID"),

    /** OcrPruefungRepository#pruefeBand */
    OCRPRUEFUNG_BAND("OCRPRUEFUNG.BAND", List.of(GANZZAHL, TEXT, TEXT, TEXT), """
            SELECT
                sm.BandID,
                sm.BildIndex,
                sm.Dateiname,
                sm.LogischeSeite,

                so.SeitenOCRID,
                so.OCRQuelle,
                so.OCRFormat,

                CASE
                    WHEN so.SeitenOCRID IS NULL
                        THEN 'Kein OCR-Datensatz'
                    WHEN so.OCRText IS NULL
                         OR LTRIM(RTRIM(so.OCRText)) = ''
                        THEN 'OCR leer'
                    ELSE 'OCR vorhanden'
                END AS OCRStatus,

                pe.Entscheidungsart,
                pe.Bemerkung AS PruefBemerkung,
                pe.GepruefteQuelle,
                pe.IstErledigt

            FROM dbo.SeitenMapping sm

            LEFT JOIN dbo.SeitenOCR so
                ON so.BandID = sm.BandID
               AND so.BildIndex = sm.BildIndex

            LEFT JOIN dbo.OcrPruefentscheidung pe
                ON pe.BandID = sm.BandID
               AND pe.BildIndex = sm.BildIndex

            WHERE sm.BandID = ?

              AND (
                    so.SeitenOCRID IS NULL
                    OR so.OCRText IS NULL
                    OR LTRIM(RTRIM(so.OCRText)) = ''
                  )

              AND (
                    ? = 'ALLE'

                    OR (
                        ? = 'OFFEN'
                        AND (
                            pe.OcrPruefentscheidungID IS NULL
                            OR pe.IstErledigt = 0
                        )
                    )

                    OR (
                        ? = 'GEKLAERT'
                        AND pe.IstErledigt = 1
                    )
                  )

            ORDER BY sm.BildIndex;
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
            BandOrdner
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
                BandOrdner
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
            BandOrdner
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

    /** SeitenMappingRepository#findLogischeSeiteByBandIdAndDateiname */
    SEITENMAPPING_LOGISCHE_SEITE_NACH_DATEINAME("SEITENMAPPING.LOGISCHE_SEITE_NACH_DATEINAME", List.of(GANZZAHL, TEXT), """
        SELECT LogischeSeite
        FROM SeitenMapping
        WHERE BandID = ?
          AND Dateiname = ?
        """),

    /** SeitenMappingRepository#findDateinameByBandIdAndLogischeSeite */
    SEITENMAPPING_DATEINAME_NACH_LOGISCHER_SEITE("SEITENMAPPING.DATEINAME_NACH_LOGISCHER_SEITE", List.of(GANZZAHL, TEXT), """
        SELECT Dateiname
        FROM SeitenMapping
        WHERE BandID = ?
          AND LogischeSeite = ?
        """),

    /** SeitenMappingRepository#erweitereMappingFuerBandFallsNoetig, SeitenMappingRepository#findeVerwaisteDateinamenZuBand, SeitenMappingRepository#findeNichtGemappteDateinamenZuBand, SeitenMappingRepository#synchronisiereMappingMitDateiliste */
    SEITENMAPPING_DATEINAMEN_ZU_BAND("SEITENMAPPING.DATEINAMEN_ZU_BAND", List.of(GANZZAHL), """
            SELECT Dateiname
            FROM dbo.SeitenMapping
            WHERE BandID = ?
            """),

    /** SeitenMappingRepository#synchronisiereMappingMitDateiliste */
    SEITENMAPPING_MAX_BILDINDEX("SEITENMAPPING.MAX_BILDINDEX", List.of(GANZZAHL), """
        SELECT COALESCE(MAX(BildIndex), 0)
        FROM dbo.SeitenMapping
        WHERE BandID = ?
        """),

    /** SeitenOCRRepository#findByBandIdAndDateiname */
    SEITENOCR_NACH_DATEINAME("SEITENOCR.NACH_DATEINAME", List.of(GANZZAHL, TEXT), """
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
                WHERE BandID = ?
                  AND Dateiname = ?
                """),

    /** SeitenOCRRepository#existsByBandIdAndDateiname */
    SEITENOCR_VORHANDEN("SEITENOCR.VORHANDEN", List.of(GANZZAHL, TEXT), """
            SELECT 1
            FROM dbo.SeitenOCR
            WHERE BandID = ?
              AND Dateiname = ?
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
            ORDER BY BildIndex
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
                s.BildIndex
            OFFSET ? ROWS
            FETCH NEXT ? ROWS ONLY
            """),

    /** OcrDownloadService#ladeSeitenMappings */
    OCRDOWNLOAD_SEITENMAPPING_ZU_BAND("OCRDOWNLOAD.SEITENMAPPING_ZU_BAND", List.of(GANZZAHL), """
                SELECT
                    BildIndex,
                    Dateiname,
                    LogischeSeite
                FROM dbo.SeitenMapping
                WHERE BandID = ?
                ORDER BY BildIndex
                """),
    /** VerbindungsFabrik#oeffneGeprueft (DatenbankIdentitaet#lese), nur auf der Treiberverbindung vor der Freigabe */
    SICHERHEIT_IDENTITAET("SICHERHEIT.IDENTITAET", DatenbankIdentitaet.ABFRAGE),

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
