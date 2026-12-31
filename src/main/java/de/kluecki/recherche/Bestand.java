package de.kluecki.recherche;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;

/**
 * Lesender Zugang zum Suchbestand für einen Suchlauf. Methoden melden Lesefehler als Ausnahme mit verständlicher
 * Meldung und einen Abbruch als {@link java.util.concurrent.CancellationException}, nie als leeres Ergebnis.
 */
public interface Bestand extends AutoCloseable {
    /** Alle Bände, geordnet nach Gebiet und Jahr. */
    List<Band> baende();

    List<Eintrag> hefteintraege();

    /** Inhaltseinheiten und Abschnitte. */
    List<Eintrag> inhalte();

    /** Alle Seiten eines Bands in Bildfolge, auch solche ohne OCR-Text. */
    void seiten(int bandId, Consumer<Seite> verarbeite);

    @Override
    void close();

    record Band(int id, String gebiet, Integer jahr, Integer jahrVon, Integer jahrBis, String titel) {
        public String anzeige() {
            if (jahrVon != null && jahrBis != null && (jahr == null || !jahrVon.equals(jahrBis))) {
                return jahrVon + "-" + jahrBis;
            }
            Integer j = jahr != null ? jahr : jahrVon != null ? jahrVon : jahrBis;
            return j == null ? "ohne Jahr" : String.valueOf(j);
        }

        /** Zeitraum des Bands zum Vergleich mit dem Belegzeitraum einer Variante. */
        public Zeitraum zeitraum() {
            // Dieselbe Jahrbereich-Regel wie im Bandfilter (R05). Widerspruechliche
            // Grenzen erlauben keinen gesicherten Ausschluss durch eine Variante.
            Integer von = jahrVon != null ? jahrVon : jahr != null ? jahr : jahrBis;
            Integer bis = jahrBis != null ? jahrBis : jahr != null ? jahr : jahrVon;
            return von == null || von > bis ? Zeitraum.UNBEKANNT : new Zeitraum(von, bis);
        }

        int ordnungsjahr() {
            return jahr != null ? jahr : jahrVon != null ? jahrVon : jahrBis != null ? jahrBis : Integer.MAX_VALUE;
        }
    }

    /** @param ocrId 0, wenn zur Seite kein OCR-Datensatz vorliegt */
    record Seitenort(int ocrId, int bildIndex, String dateiname, String logischeSeite) {
    }

    record Seite(Seitenort ort, String original, String korrigiert) {
    }

    enum Stufe { HEFTEINTRAG, INHALTSEINHEIT, ABSCHNITT }

    /**
     * Erfasster Eintrag mit stabilen Kennungen aller Ebenen. {@code inhaltId} ist bei Inhaltseinheit und Abschnitt
     * gesetzt, {@code abschnittId} nur beim Abschnitt.
     */
    record Eintrag(Stufe stufe, Band band, int heftId, String heftnummer, int heftEintragId, Integer inhaltId,
                   Integer abschnittId, String uebergeordnet, String nummer, String titel, LocalDate datum,
                   String beschreibung, String forschungsnotiz, int seiteVon, Integer seiteBis) {
        private static final DateTimeFormatter DATUM = DateTimeFormatter.ofPattern("dd.MM.yyyy");

        /** Das Datum des Eintrags ist genauer als der Zeitraum des Bands. */
        public Zeitraum zeitraum() {
            return datum == null ? band.zeitraum() : new Zeitraum(datum.getYear(), datum.getYear());
        }

        /**
         * Durchsuchbar sind Titel, Nummer, Datum und Beschreibung (S3). Die laufende Nummer einer Inhaltseinheit
         * vergibt Ordinata selbst; sie wird nur angezeigt.
         */
        public Suchtext suchtext(boolean mitForschungsnotiz) {
            Suchtext t = new Suchtext().feld("Titel", titel);
            if (stufe == Stufe.HEFTEINTRAG) {
                t.feld("Nummer", nummer).feld("Datum", datum == null ? null : DATUM.format(datum));
            } else {
                t.anzeige("Laufende Nummer", nummer).anzeige("Gehört zu", uebergeordnet);
            }
            t.feld("Beschreibung", beschreibung);
            return mitForschungsnotiz ? t.forschungsnotiz(forschungsnotiz) : t;
        }
    }
}
