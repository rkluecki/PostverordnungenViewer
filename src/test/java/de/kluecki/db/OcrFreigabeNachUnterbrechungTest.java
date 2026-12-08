package de.kluecki.db;

import de.kluecki.ocr.OcrFreigabeAblauf;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-DATA-01b.13: Verhaltensnachweis, dass eine waehrend einer Unterbrechung (Dateiauswahl, Bestaetigung,
 * Jahreswarnung, Entscheidungsdialog) eintretende Sperre die anschliessende OCR-Aktion verhindert. Der Sperrzustand
 * stammt aus der echten GrundmappingSteuerung (dieselbe Bedingung wie {@code ocrEinstiegFreigegeben}); die
 * Unterbrechung wird durch die Vorbereitung simuliert, in der ein Grundmapping-Auftrag startet.
 */
class OcrFreigabeNachUnterbrechungTest {

    /** Grundmapping mit gezielt im Test ausgefuehrtem Hintergrund- und Oberflaechenteil. */
    private static final class Grundmapping {
        final PostverordnungenApp.GrundmappingSteuerung steuerung = new PostverordnungenApp.GrundmappingSteuerung();
        final List<Runnable> threads = new ArrayList<>();
        final List<Runnable> oberflaeche = new ArrayList<>();

        void starte() {
            assertTrue(steuerung.starte(new PostverordnungenApp.GrundmappingAuftrag(36, List.of("s1.jpg")), a -> { },
                    oberflaeche::add, r -> {
                        threads.add(r);
                        return new Thread(() -> { });
                    }, new PostverordnungenApp.GrundmappingSteuerung.Rueckmeldung() {
                        @Override
                        public void fortschritt(PostverordnungenApp.GrundmappingAuftrag a, String text) {
                        }

                        @Override
                        public void erfolg(PostverordnungenApp.GrundmappingAuftrag a) {
                        }

                        @Override
                        public void fehler(PostverordnungenApp.GrundmappingAuftrag a, Throwable t) {
                        }

                        @Override
                        public void nachbewerten() {
                        }
                    }));
        }

        void beende() {
            threads.forEach(Runnable::run);
            threads.clear();
            while (!oberflaeche.isEmpty()) {
                oberflaeche.remove(0).run();
            }
        }

        BooleanSupplier freigabe() {
            return () -> !steuerung.laeuft();
        }
    }

    /** Ablauf wie in den Einstiegen: Einstiegspruefung, Vorbereitung mit Unterbrechung, Aktion. */
    private static boolean ablauf(Grundmapping gm, Runnable waehrendUnterbrechung, List<String> aktionen, String aktion) {
        if (!gm.freigabe().getAsBoolean()) {
            return false;   // bisherige Einstiegspruefung
        }
        Optional<String> vorbereitet = OcrFreigabeAblauf.freigegebenNach(() -> {
            waehrendUnterbrechung.run();   // modaler Dialog offen
            return Optional.of(aktion);
        }, gm.freigabe());
        vorbereitet.ifPresent(aktionen::add);
        return vorbereitet.isPresent();
    }

    @Test
    void sperreWaehrendDerUnterbrechungVerhindertJedeOcrAktion() {
        for (String aktion : List.of("TXT-Import", "Originalersetzung", "Downloadstart nach Jahreswarnung",
                "Pruefentscheidung speichern")) {
            Grundmapping gm = new Grundmapping();
            List<String> aktionen = new ArrayList<>();
            try {
                assertTrue(gm.freigabe().getAsBoolean(), "beim Einstieg freigegeben");
                assertFalse(ablauf(gm, gm::starte, aktionen, aktion), aktion);
                assertTrue(aktionen.isEmpty(), aktion + " darf nach zwischenzeitlicher Sperre nicht ausgefuehrt werden");
            } finally {
                gm.beende();
            }
            // nach Abschluss des Grundmappings laeuft derselbe Ablauf wieder durch
            assertTrue(ablauf(gm, () -> { }, aktionen, aktion), aktion);
            assertEquals(List.of(aktion), aktionen);
        }
    }

    @Test
    void freigabeWirdErstNachDerVorbereitungGeprueft() {
        List<String> reihenfolge = new ArrayList<>();
        Optional<String> ergebnis = OcrFreigabeAblauf.freigegebenNach(() -> {
            reihenfolge.add("Unterbrechung");
            return Optional.of("x");
        }, () -> reihenfolge.add("Freigabe"));
        assertEquals(Optional.of("x"), ergebnis);
        assertEquals(List.of("Unterbrechung", "Freigabe"), reihenfolge);
    }

    @Test
    void abbruchInDerVorbereitungFuehrtNichtsAus() {
        assertTrue(OcrFreigabeAblauf.freigegebenNach(Optional::empty, () -> true).isEmpty());
        assertTrue(OcrFreigabeAblauf.<String>freigegebenNach(() -> null, () -> true).isEmpty());
    }
}
