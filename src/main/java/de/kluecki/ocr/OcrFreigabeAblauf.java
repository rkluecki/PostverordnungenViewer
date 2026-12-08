package de.kluecki.ocr;

import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * ORD-DATA-01b.13: gemeinsamer Ablauf fuer OCR-Aktionen (Import, Download, Pruefentscheidung), die durch modale
 * Dialoge, Bestaetigungen oder Dateiauswahlen unterbrochen werden. Die Vorbereitung umfasst alle Unterbrechungen;
 * die gemeinsame Freigabepruefung erfolgt danach, unmittelbar vor der Aktion. Die Einstiegspruefung bleibt davor
 * bestehen; sie allein reicht nicht, weil sich der Freigabezustand waehrend einer Unterbrechung aendern kann.
 */
public final class OcrFreigabeAblauf {

    private OcrFreigabeAblauf() {
    }

    /**
     * Fuehrt die Vorbereitung aus und prueft anschliessend die Freigabe.
     *
     * @return das Vorbereitungsergebnis, wenn die Vorbereitung nicht abgebrochen wurde und die Freigabe nach ihr
     *         (noch) besteht; sonst leer. Der Aufrufer fuehrt die Aktion ohne weitere Unterbrechung aus.
     */
    public static <T> Optional<T> freigegebenNach(Supplier<Optional<T>> vorbereitung, BooleanSupplier freigabe) {
        Optional<T> vorbereitet = vorbereitung.get();
        if (vorbereitet == null || vorbereitet.isEmpty() || !freigabe.getAsBoolean()) {
            return Optional.empty();
        }
        return vorbereitet;
    }
}
