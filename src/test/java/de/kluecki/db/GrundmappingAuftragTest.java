package de.kluecki.db;

import de.kluecki.db.repository.SeitenMappingRepository;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-DATA-01b.3: Der automatische Grundmapping-Auftrag erfasst Band und Dateiliste beim Ausloesen gemeinsam und
 * bleibt bei einem Bandwechsel vor der Ausfuehrung unveraendert. Ohne Datenbank (aufzeichnendes Repository).
 */
class GrundmappingAuftragTest {

    /** Zeichnet den Aufruf auf, statt zu schreiben. */
    private static final class Aufzeichnung extends SeitenMappingRepository {
        final List<Object[]> aufrufe = new ArrayList<>();

        @Override
        public void initialisiereGrundmappingFuerBand(int bandId, List<String> dateinamen) {
            aufrufe.add(new Object[]{bandId, List.copyOf(dateinamen)});
        }
    }

    @Test
    void bandwechselZwischenErstellungUndAusfuehrungAendertDenAuftragNicht() {
        // Auswahlzustand der Oberflaeche: Band 36 geladen
        List<Path> aktuelleBildliste = new ArrayList<>(List.of(
                Path.of("C:/bilder/band36/7484511.jpg"), Path.of("C:/bilder/band36/7484512.jpg")));
        PostverordnungenApp.GrundmappingAuftrag auftrag = PostverordnungenApp.GrundmappingAuftrag.erfasse(36, aktuelleBildliste);

        // simulierter Bandwechsel vor der Ausfuehrung: die Oberflaeche ersetzt die Bildliste (wie bei der Bandauswahl)
        aktuelleBildliste.clear();
        aktuelleBildliste.add(Path.of("C:/bilder/band126/6926069.jpg"));

        Aufzeichnung repo = new Aufzeichnung();
        auftrag.ausfuehren(repo);

        assertEquals(1, repo.aufrufe.size());
        assertEquals(36, repo.aufrufe.get(0)[0], "Band aus dem Ausloesezeitpunkt");
        assertEquals(List.of("7484511.jpg", "7484512.jpg"), repo.aufrufe.get(0)[1], "Dateiliste aus dem Ausloesezeitpunkt");
    }

    @Test
    void dateilisteDesAuftragsIstUnveraenderlich() {
        List<String> quelle = new ArrayList<>(List.of("a.jpg"));
        PostverordnungenApp.GrundmappingAuftrag auftrag = new PostverordnungenApp.GrundmappingAuftrag(7, quelle);
        quelle.add("b.jpg");
        assertEquals(List.of("a.jpg"), auftrag.dateinamen(), "Kopie, nicht die Quellliste");
        assertThrows(UnsupportedOperationException.class, () -> auftrag.dateinamen().add("c.jpg"));
    }

    @Test
    void rueckmeldungGehoertNurZumNochAusgewaehltenBand() {
        PostverordnungenApp.GrundmappingAuftrag auftrag =
                PostverordnungenApp.GrundmappingAuftrag.erfasse(36, List.of(Path.of("x.jpg")));
        assertTrue(auftrag.betrifft(36));
        assertFalse(auftrag.betrifft(126), "nach Bandwechsel keine Zuordnung zum neuen Band");
        assertFalse(auftrag.betrifft(0), "ohne Auswahl keine Zuordnung");
    }

    @Test
    void hintergrundauftragGreiftNichtAufVeraenderlicheAuswahlzustaendeZu() throws Exception {
        String app = Files.readString(Path.of("src/main/java/de/kluecki/db/PostverordnungenApp.java"));
        int start = app.indexOf("private boolean starteInitialMappingImHintergrund(GrundmappingAuftrag auftrag");
        int ende = app.indexOf("private void bewerteGrundmappingNeu()", start);
        assertTrue(start > 0 && ende > start, "Methode gefunden");
        String rumpf = app.substring(start, ende);
        for (String zustand : List.of("aktuelleBildliste", "aktuellesBand", "aktuellesGebiet", "aktuellerBildIndex")) {
            assertFalse(rumpf.contains(zustand), "Hintergrundauftrag liest " + zustand);
        }
        assertTrue(rumpf.split("a\\.betrifft\\(ausgewaehlteBandId\\(\\)\\)", -1).length - 1 >= 3,
                "Fortschritt, Erfolg und Fehlerstatus gegen Bandwechsel geprueft");
        assertFalse(app.contains("grundmappingLaeuft"), "kein vorzeitig zurueckgesetztes Flag mehr");
        assertTrue(app.contains("if (grundmappingSteuerung.laeuft()) {"), "OCR-Import/-Pruefung an die Steuerung gebunden");
        assertTrue(app.contains("GrundmappingAuftrag.erfasse(bandId, aktuelleBildliste)"), "gemeinsame Erfassung beim Ausloesen");
    }

    // ---------------------------------------------------------------- ORD-DATA-01b.4: zentrale Auftragssteuerung

    /** Protokolliert Rueckmeldungen; Oberflaechen-Aufgaben werden gesammelt und gezielt ausgefuehrt. */
    private static class Ablauf implements PostverordnungenApp.GrundmappingSteuerung.Rueckmeldung {
        final List<String> ereignisse = new ArrayList<>();
        final List<Runnable> oberflaeche = new ArrayList<>();
        final List<Runnable> threads = new ArrayList<>();
        final PostverordnungenApp.GrundmappingSteuerung steuerung = new PostverordnungenApp.GrundmappingSteuerung();

        boolean starte(int band, java.util.function.Consumer<PostverordnungenApp.GrundmappingAuftrag> arbeit) {
            return steuerung.starte(new PostverordnungenApp.GrundmappingAuftrag(band, List.of("s1.jpg")), arbeit,
                    oberflaeche::add, r -> {
                        threads.add(r);
                        return new Thread(() -> { });   // Ausfuehrung gezielt im Test
                    }, this);
        }

        void oberflaecheAbarbeiten() {
            while (!oberflaeche.isEmpty()) {
                oberflaeche.remove(0).run();
            }
        }

        @Override
        public void fortschritt(PostverordnungenApp.GrundmappingAuftrag a, String text) {
            ereignisse.add("fortschritt:" + a.bandId());
        }

        @Override
        public void erfolg(PostverordnungenApp.GrundmappingAuftrag a) {
            ereignisse.add("erfolg:" + a.bandId() + (steuerung.laeuft() ? ":belegt" : ":frei"));
        }

        @Override
        public void fehler(PostverordnungenApp.GrundmappingAuftrag a, Throwable t) {
            ereignisse.add("fehler:" + a.bandId() + ":" + t.getMessage() + (steuerung.laeuft() ? ":belegt" : ":frei"));
        }

        @Override
        public void nachbewerten() {
            ereignisse.add("nachbewerten");
        }
    }

    private static long grundmappingRegistriert() {
        return de.kluecki.ordinata.security.Schreibvorgang.laufendeArbeiten().stream()
                .filter("Grundmapping"::equals).count();
    }

    @Test
    void konkurrierendeAnforderungStartetKeinenZweitenAuftragUndWirdNachAbschlussNeuBewertet() {
        Ablauf ablauf = new Ablauf();
        List<Integer> ausgefuehrt = new ArrayList<>();
        assertTrue(ablauf.starte(36, a -> ausgefuehrt.add(a.bandId())));
        // Bandwechsel waehrend des Laufs: Anforderung fuer Band 126 (und erneut 19)
        assertFalse(ablauf.starte(126, a -> ausgefuehrt.add(a.bandId())));
        assertFalse(ablauf.starte(19, a -> ausgefuehrt.add(a.bandId())));
        assertEquals(1, ablauf.threads.size(), "hoechstens ein Auftrag");
        ablauf.threads.get(0).run();
        ablauf.oberflaecheAbarbeiten();
        assertEquals(List.of(36), ausgefuehrt, "nur der ausloesende Auftrag arbeitet");
        assertEquals(List.of("fortschritt:36", "erfolg:36:frei", "nachbewerten"), ablauf.ereignisse,
                "Rueckmeldungen tragen den ausloesenden Auftrag; einmalige Nachbewertung statt Warteschlange");
        assertFalse(ablauf.steuerung.laeuft());
        assertTrue(ablauf.starte(126, a -> { }), "nach Freigabe wieder startbar");
    }

    @Test
    void freigabeErstNachTatsaechlichemAbschlussEinschliesslichAbmeldung() {
        long vorher = grundmappingRegistriert();
        Ablauf ablauf = new Ablauf();
        ablauf.starte(36, a -> assertEquals(vorher + 1, grundmappingRegistriert(), "waehrend der Arbeit registriert"));
        assertTrue(ablauf.steuerung.laeuft(), "belegt ab Start (OCR-Import/-Pruefung gesperrt)");
        ablauf.threads.get(0).run();   // Arbeit beendet, Abschluss noch nicht auf der Oberflaeche verarbeitet
        assertEquals(vorher, grundmappingRegistriert(), "Hintergrundarbeit abgemeldet");
        assertTrue(ablauf.steuerung.laeuft(), "keine vorzeitige Freigabe vor dem Abschluss");
        ablauf.oberflaecheAbarbeiten();
        assertFalse(ablauf.steuerung.laeuft());
        assertEquals(List.of("fortschritt:36", "erfolg:36:frei"), ablauf.ereignisse, "keine Nachbewertung ohne Anforderung");
    }

    @Test
    void fehlerabschlussGibtFreiUndMeldetDenAusloesendenAuftrag() {
        long vorher = grundmappingRegistriert();
        for (RuntimeException ausnahme : List.of(new IllegalStateException("Seitenidentitaet unklar"))) {
            Ablauf ablauf = new Ablauf();
            ablauf.starte(36, a -> {
                throw ausnahme;
            });
            assertFalse(ablauf.starte(126, a -> { }));
            ablauf.threads.get(0).run();
            ablauf.oberflaecheAbarbeiten();
            assertEquals(List.of("fortschritt:36", "fehler:36:Seitenidentitaet unklar:frei", "nachbewerten"), ablauf.ereignisse);
            assertFalse(ablauf.steuerung.laeuft());
        }
        // auch ein Error (z. B. Speicherfehler) fuehrt zu Abschluss und Freigabe
        Ablauf ablauf = new Ablauf();
        ablauf.starte(36, a -> {
            throw new AssertionError("Error im Hintergrund");
        });
        ablauf.threads.get(0).run();
        ablauf.oberflaecheAbarbeiten();
        assertEquals(List.of("fortschritt:36", "fehler:36:Error im Hintergrund:frei"), ablauf.ereignisse);
        assertEquals(vorher, grundmappingRegistriert());
    }

    @Test
    void scheiternderThreadstartGibtSofortFreiUndMeldetAb() {
        long vorher = grundmappingRegistriert();
        PostverordnungenApp.GrundmappingSteuerung steuerung = new PostverordnungenApp.GrundmappingSteuerung();
        Ablauf ablauf = new Ablauf();
        assertThrows(IllegalStateException.class, () -> steuerung.starte(
                new PostverordnungenApp.GrundmappingAuftrag(36, List.of("a.jpg")), a -> { }, Runnable::run,
                r -> {
                    throw new IllegalStateException("kein Thread");
                }, ablauf));
        assertFalse(steuerung.laeuft());
        assertEquals(vorher, grundmappingRegistriert());
        assertTrue(ablauf.ereignisse.isEmpty());
    }

    @Test
    void fehlerInEinerRueckmeldungVerhindertWederFreigabeNochNachbewertung() {
        Ablauf ablauf = new Ablauf() {
            @Override
            public void erfolg(PostverordnungenApp.GrundmappingAuftrag a) {
                throw new IllegalStateException("Anzeige fehlgeschlagen");
            }
        };
        ablauf.starte(36, a -> { });
        ablauf.starte(126, a -> { });
        ablauf.threads.get(0).run();
        assertThrows(IllegalStateException.class, ablauf::oberflaecheAbarbeiten);
        assertFalse(ablauf.steuerung.laeuft());
        assertTrue(ablauf.ereignisse.contains("nachbewerten"));
    }
}
