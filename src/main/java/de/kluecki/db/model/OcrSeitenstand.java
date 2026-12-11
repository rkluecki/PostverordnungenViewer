package de.kluecki.db.model;

import de.kluecki.ocr.OcrStatus;

import java.time.LocalDateTime;
import java.util.Objects;

/** Unveränderliche Arbeitsgrundlage für den vollständigen Konfliktvergleich. Zeitangaben sind UTC. */
public record OcrSeitenstand(int id, int mappingId, String original, String korrektur, String quelle, String format,
                             String status, LocalDateTime geprueftAm, LocalDateTime korrigiertAm,
                             LocalDateTime geaendertAm, Bewertung bewertung, long letzteHistorieId,
                             LocalDateTime bewertetAm) {
    public OcrSeitenstand(int id, int mappingId, String original, String korrektur, String quelle, String format,
                         String status, LocalDateTime geprueftAm, LocalDateTime korrigiertAm, LocalDateTime geaendertAm,
                         Bewertung bewertung, long letzteHistorieId) {
        this(id, mappingId, original, korrektur, quelle, format, status, geprueftAm, korrigiertAm, geaendertAm,
                bewertung, letzteHistorieId, null);
    }
    public OcrStatus gruppe() {
        return OcrStatus.ermittle(true, original, korrektur, status, geprueftAm != null);
    }

    public enum Qualitaet { NICHT_BEWERTET, GUT, MITTEL, SCHLECHT, UNBRAUCHBAR }

    public enum Auffaelligkeit {
        NICHT_BEURTEILT, KEINE, TABELLE_SPALTEN, HANDSCHRIFT, SCHRIFTWECHSEL_FREMDSPRACHE,
        ABBILDUNG, BESCHAEDIGT_UNLESERLICH, SEITENZUORDNUNG_ZWEIFELHAFT, SONSTIGES;

        public boolean auffaellig() {
            return this != NICHT_BEURTEILT && this != KEINE;
        }
    }

    public record Bewertung(Qualitaet qualitaet, Auffaelligkeit auffaelligkeit, String bemerkung) {
        public static final Bewertung LEER = new Bewertung(Qualitaet.NICHT_BEWERTET,
                Auffaelligkeit.NICHT_BEURTEILT, null);

        public Bewertung {
            Objects.requireNonNull(qualitaet);
            Objects.requireNonNull(auffaelligkeit);
            if (bemerkung != null && bemerkung.length() > 1000) {
                throw new IllegalArgumentException("Die Bemerkung darf höchstens 1000 Zeichen enthalten.");
            }
            if (auffaelligkeit == Auffaelligkeit.SONSTIGES && (bemerkung == null || bemerkung.isBlank())) {
                throw new IllegalArgumentException("Für „Sonstiges“ ist eine Bemerkung erforderlich.");
            }
        }
    }

    public enum Aktion {
        OCR_IMPORTIERT, ORIGINAL_ERSETZT, KORREKTUR_GESPEICHERT, KORREKTUR_WIEDERHERGESTELLT,
        STATUS_GEAENDERT, PRUEFUNG_ABGESCHLOSSEN, PRUEFUNG_ZURUECKGESETZT,
        QUALITAET_GEAENDERT, AUFFAELLIGKEIT_GEAENDERT, BEMERKUNG_GEAENDERT
    }

    /** Login ist die SQL-Anmeldung, keine persönliche Benutzeridentität. */
    public record Ereignis(long id, LocalDateTime zeitpunkt, String sqlAnmeldung, Aktion aktion,
                           String vorher, String nachher, Long wiederhergestelltAus) {}
}
