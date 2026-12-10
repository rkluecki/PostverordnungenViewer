package de.kluecki.ordinata.security;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static de.kluecki.ordinata.security.RegistrierteAbfrage.ParameterTyp.GANZZAHL;
import static de.kluecki.ordinata.security.RegistrierteAbfrage.ParameterTyp.GANZZAHL_ODER_NULL;
import static de.kluecki.ordinata.security.RegistrierteAbfrage.ParameterTyp.TEXT;

/**
 * Registrierte dynamische Abfrageform der OCR-Suche im Gebiet einschliesslich Jahrbereich
 * und Mehrwortsuche (ORD-SEC-01a.2, E1).
 *
 * <p>Der SQL-Text entsteht ausschliesslich aus einer festen Vorlage und einer der beiden
 * registrierten Varianten:</p>
 * <ul>
 *   <li>{@code OCRSUCHE.GEBIET} – ein LIKE-Muster fuer Original- und korrigierten Text;</li>
 *   <li>{@code OCRSUCHE.GEBIET_ALLE_WOERTER[n]} – Mehrwortsuche mit n Woertern
 *       (1 &le; n &le; {@link #MAX_SUCHWOERTER}); je Wort ein Platzhalter fuer den Original- und
 *       einer fuer den korrigierten Text.</li>
 * </ul>
 * <p>Einziger variabler Bestandteil ist die Wortzahl n, eine ganze Zahl in festen Grenzen.
 * Suchwoerter, Gebiet, Jahre, Offset und Limit sind ausschliesslich Parameter.</p>
 *
 * <p>Alle 1 + {@link #MAX_SUCHWOERTER} Varianten werden beim Katalogaufbau in den gemeinsamen
 * Textindex uebernommen (K02); zugelassen wird zur Laufzeit nur, was dort zeichengenau steht.</p>
 */
public final class OcrGebietssuche implements DynamischeAbfrageForm {

    /** Einzige Instanz der Form im Katalog. */
    public static final OcrGebietssuche FORM = new OcrGebietssuche();

    /**
     * Obergrenze der Mehrwortsuche. Vor ORD-SEC-01a.2 war die Wortzahl unbegrenzt (praktisch
     * nur durch das Parameterlimit des Servers, 2100, begrenzt). Die Grenze macht die Form
     * endlich und pruefbar; die OCR-Suchmaske weist laengere Eingaben mit einem Hinweis ab.
     */
    public static final int MAX_SUCHWOERTER = 50;

    static final String KENNUNG_EINZELMUSTER = "OCRSUCHE.GEBIET";
    static final String KENNUNG_ALLE_WOERTER = "OCRSUCHE.GEBIET_ALLE_WOERTER";

    private static final String BEDINGUNG_EINZELMUSTER = "s.OCRText LIKE ? OR s.OCRTextKorrigiert LIKE ?";

    /** Aus SeitenOCRRepository#sucheOcrTextImGebiet; %s = Suchbedingung. ORD-REST-04: SeitenOCRID als eindeutige Folge fuer OFFSET. */
    private static final String VORLAGE = """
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
          AND q.Land = ?
          AND (
                ? IS NULL
                OR COALESCE(q.JahrBis, q.Jahr, q.JahrVon) >= ?
              )
          AND (
                ? IS NULL
                OR COALESCE(q.JahrVon, q.Jahr, q.JahrBis) <= ?
              )
          AND (
                %s
                    )
        ORDER BY
            q.Jahr,
            q.JahrVon,
            s.BildIndex,
            s.SeitenOCRID
        OFFSET ? ROWS
        FETCH NEXT ? ROWS ONLY
        """;

    private static final RegistrierteAbfrage EINZELMUSTER = baue(KENNUNG_EINZELMUSTER, BEDINGUNG_EINZELMUSTER, 1);

    private OcrGebietssuche() {
    }

    /** Variante mit einem LIKE-Muster (alle Sucharten ausser "enthält alle Wörter"). */
    public static RegistrierteAbfrage einzelmuster() {
        return EINZELMUSTER;
    }

    /**
     * Variante der Mehrwortsuche.
     *
     * @throws IllegalArgumentException wenn {@code anzahlWoerter} ausserhalb 1..{@link #MAX_SUCHWOERTER} liegt
     */
    public static RegistrierteAbfrage alleWoerter(int anzahlWoerter) {
        if (anzahlWoerter < 1 || anzahlWoerter > MAX_SUCHWOERTER) {
            throw new IllegalArgumentException("Die Mehrwortsuche ist auf 1 bis " + MAX_SUCHWOERTER
                    + " Suchwoerter begrenzt (angefragt: " + anzahlWoerter + ").");
        }
        return baue(KENNUNG_ALLE_WOERTER + "[" + anzahlWoerter + "]", alleWoerterBedingung(anzahlWoerter),
                anzahlWoerter);
    }

    @Override
    public List<RegistrierteAbfrage> alleVarianten() {
        List<RegistrierteAbfrage> alle = new ArrayList<>();
        alle.add(EINZELMUSTER);
        for (int n = 1; n <= MAX_SUCHWOERTER; n++) {
            alle.add(alleWoerter(n));
        }
        return Collections.unmodifiableList(alle);
    }

    /** Wie bisher SeitenOCRRepository#baueAlleWoerterSqlBedingung (ohne den unerreichbaren Fall 0). */
    private static String alleWoerterBedingung(int anzahlWoerter) {
        StringBuilder original = new StringBuilder();
        StringBuilder korrigiert = new StringBuilder();
        for (int i = 0; i < anzahlWoerter; i++) {
            if (i > 0) {
                original.append(" AND ");
                korrigiert.append(" AND ");
            }
            original.append("s.OCRText LIKE ?");
            korrigiert.append("s.OCRTextKorrigiert LIKE ?");
        }
        return "(" + original + ") OR (" + korrigiert + ")";
    }

    /** Parameter: Gebiet, Jahr von (2x), Jahr bis (2x), Suchmuster, Offset, Limit. */
    private static RegistrierteAbfrage baue(String kennung, String bedingung, int musterJeTextart) {
        List<RegistrierteAbfrage.ParameterTyp> p = new ArrayList<>(List.of(
                TEXT, GANZZAHL_ODER_NULL, GANZZAHL_ODER_NULL, GANZZAHL_ODER_NULL, GANZZAHL_ODER_NULL));
        for (int i = 0; i < 2 * musterJeTextart; i++) {
            p.add(TEXT);
        }
        p.add(GANZZAHL);
        p.add(GANZZAHL);
        return new RegistrierteAbfrage(kennung, VORLAGE.formatted(bedingung), p,
                RegistrierteAbfrage.Zugriffsart.LESEN, RegistrierteAbfrage.Bereich.ANWENDUNG);
    }
}
