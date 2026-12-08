package de.kluecki.db;

import de.kluecki.ordinata.security.Schreibvorgang;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-DATA-01b.14: gegenseitiger Ausschluss von Grundmapping und OCR-Hintergrundimport ueber die gemeinsame
 * Auftragsfreigabe der GrundmappingSteuerung. Zustaende: FREI, GM (Grundmapping belegt), OCR (OCR-Import belegt).
 * Hintergrund- und Oberflaechenteil werden gezielt im Test ausgefuehrt.
 */
class GemeinsameAuftragsfreigabeTest {

    private static final class Umgebung implements PostverordnungenApp.GrundmappingSteuerung.Rueckmeldung {
        final PostverordnungenApp.GrundmappingSteuerung steuerung = new PostverordnungenApp.GrundmappingSteuerung();
        final List<Runnable> threads = new ArrayList<>();
        final List<Runnable> oberflaeche = new ArrayList<>();
        final List<String> ereignisse = new ArrayList<>();

        Thread fabrik(Runnable r) {
            threads.add(r);
            return new Thread(() -> { });
        }

        boolean grundmapping(Runnable arbeit) {
            return steuerung.starte(new PostverordnungenApp.GrundmappingAuftrag(36, List.of("s1.jpg")),
                    a -> arbeit.run(), oberflaeche::add, this::fabrik, this);
        }

        boolean ocr(Runnable arbeit) {
            return steuerung.starteOcrImport(arbeit, oberflaeche::add, this::fabrik,
                    () -> ereignisse.add("nachbewerten"));
        }

        /** Hintergrundarbeit des aeltesten Auftrags beenden (Arbeit + Abmeldung), Oberflaeche noch nicht. */
        void arbeitEnde() {
            threads.remove(0).run();
        }

        void oberflaecheAbarbeiten() {
            while (!oberflaeche.isEmpty()) {
                oberflaeche.remove(0).run();
            }
        }

        String zustand() {
            return !steuerung.belegt() ? "FREI" : steuerung.laeuft() ? "GM" : "OCR";
        }

        @Override
        public void fortschritt(PostverordnungenApp.GrundmappingAuftrag a, String text) {
        }

        @Override
        public void erfolg(PostverordnungenApp.GrundmappingAuftrag a) {
            ereignisse.add("gm-erfolg");
        }

        @Override
        public void fehler(PostverordnungenApp.GrundmappingAuftrag a, Throwable t) {
            ereignisse.add("gm-fehler");
        }

        @Override
        public void nachbewerten() {
            ereignisse.add("nachbewerten");
        }
    }

    private static long registriert(String name) {
        return Schreibvorgang.laufendeArbeiten().stream().filter(name::equals).count();
    }

    @Test
    void grundmappingZuerstSperrtOcrImport() {
        Umgebung u = new Umgebung();
        List<String> ausgefuehrt = new ArrayList<>();
        assertTrue(u.grundmapping(() -> ausgefuehrt.add("gm")));
        assertEquals("GM", u.zustand());
        assertFalse(u.ocr(() -> ausgefuehrt.add("ocr")), "GM -> OCR-Start abgewiesen");
        assertEquals(1, u.threads.size(), "kein zweiter Thread");
        u.arbeitEnde();
        u.oberflaecheAbarbeiten();
        assertEquals(List.of("gm"), ausgefuehrt);
        assertEquals(List.of("gm-erfolg"), u.ereignisse, "abgewiesener OCR-Start merkt keine Nachbewertung vor");
        assertEquals("FREI", u.zustand());
        assertTrue(u.ocr(() -> ausgefuehrt.add("ocr")), "nach Freigabe startbar");
        u.arbeitEnde();
        u.oberflaecheAbarbeiten();
        assertEquals(List.of("gm", "ocr"), ausgefuehrt);
    }

    @Test
    void ocrImportZuerstSperrtGrundmappingUndBewertetDanachNeu() {
        Umgebung u = new Umgebung();
        List<String> ausgefuehrt = new ArrayList<>();
        assertTrue(u.ocr(() -> ausgefuehrt.add("ocr")));
        assertEquals("OCR", u.zustand());
        assertFalse(u.steuerung.laeuft(), "OCR-Import ist kein Grundmapping (Einstiegsbedingung unveraendert)");
        assertFalse(u.grundmapping(() -> ausgefuehrt.add("gm")), "OCR -> Grundmapping abgewiesen");
        assertEquals(1, u.threads.size());
        u.arbeitEnde();
        u.oberflaecheAbarbeiten();
        assertEquals(List.of("ocr"), ausgefuehrt);
        assertEquals(List.of("nachbewerten"), u.ereignisse, "angefordertes Grundmapping wird danach neu bewertet");
        assertEquals("FREI", u.zustand());
    }

    @Test
    void zweiterOcrImportNachSchliessenDesDialogsWirdAbgewiesen() {
        Umgebung u = new Umgebung();
        assertTrue(u.ocr(() -> { }));
        // Dialog geschlossen und neu geoeffnet: der laufende Auftrag haelt die Freigabe weiter
        assertFalse(u.ocr(() -> { }), "OCR -> OCR abgewiesen");
        assertEquals("OCR", u.zustand());
        u.arbeitEnde();
        u.oberflaecheAbarbeiten();
        assertEquals("FREI", u.zustand());
    }

    @Test
    void freigabeErstNachArbeitsendeUndAbmeldungAufAllenAbschlusswegen() {
        List<Runnable> abschluesse = List.of(
                () -> { },                                                    // Erfolg
                () -> { throw new IllegalStateException("Fehler"); },         // Fehler
                () -> { throw new CancellationException("Abbruch"); },        // Abbruch
                () -> { throw new AssertionError("Error"); });                // Error
        for (boolean ocr : List.of(true, false)) {
            String name = ocr ? "OCR-Import" : "Grundmapping";
            for (Runnable arbeit : abschluesse) {
                Umgebung u = new Umgebung();
                long vorher = registriert(name);
                List<Long> waehrend = new ArrayList<>();
                Runnable messend = () -> {
                    waehrend.add(registriert(name));
                    arbeit.run();
                };
                assertTrue(ocr ? u.ocr(messend) : u.grundmapping(messend));
                u.arbeitEnde();
                assertEquals(List.of(vorher + 1), waehrend, name + ": waehrend der Arbeit registriert");
                assertEquals(vorher, registriert(name), name + ": vor der Freigabe abgemeldet");
                assertTrue(u.steuerung.belegt(), name + ": keine Freigabe vor dem Abschluss auf der Oberflaeche");
                assertFalse(u.ocr(() -> { }) || u.grundmapping(() -> { }), name + ": weiterhin exklusiv");
                u.oberflaecheAbarbeiten();
                assertEquals("FREI", u.zustand(), name + ": nach Abschluss frei");
            }
        }
    }

    @Test
    void gescheiterterThreadstartGibtSofortFrei() {
        for (boolean ocr : List.of(true, false)) {
            String name = ocr ? "OCR-Import" : "Grundmapping";
            PostverordnungenApp.GrundmappingSteuerung s = new PostverordnungenApp.GrundmappingSteuerung();
            long vorher = registriert(name);
            java.util.function.Function<Runnable, Thread> kaputt = r -> {
                throw new IllegalStateException("kein Thread");
            };
            Umgebung rueck = new Umgebung();
            assertThrows(IllegalStateException.class, () -> {
                if (ocr) {
                    s.starteOcrImport(() -> { }, Runnable::run, kaputt, () -> { });
                } else {
                    s.starte(new PostverordnungenApp.GrundmappingAuftrag(36, List.of("a.jpg")), a -> { },
                            Runnable::run, kaputt, rueck);
                }
            });
            assertFalse(s.belegt(), name + ": sofort frei");
            assertEquals(vorher, registriert(name), name + ": abgemeldet");
            List<Runnable> gestartet = new ArrayList<>();
            assertTrue(s.starteOcrImport(() -> { }, Runnable::run, r -> {
                gestartet.add(r);
                return new Thread(() -> { });
            }, () -> { }), name + ": danach startbar");
            gestartet.forEach(Runnable::run);
            assertFalse(s.belegt());
            assertEquals(vorher, registriert(name));
        }
    }
}
