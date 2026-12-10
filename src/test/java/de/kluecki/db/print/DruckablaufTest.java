package de.kluecki.db.print;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-REST-02 (ORD-120): Druckablaufsteuerung, Vorpruefung und Sperre ohne physischen Drucker. */
class DruckablaufTest {

    @TempDir
    Path tmp;

    /** Aufzeichnendes Druckziel. */
    private static final class Ziel implements Druckablauf.Druckziel<String> {
        final List<String> gedruckt = new ArrayList<>();
        int beendet;
        int abgebrochen;
        String ablehnen;
        String wirft;
        boolean beendeLiefert = true;
        RuntimeException brecheWirft;

        @Override
        public boolean druckeSeite(String seite) {
            if (seite.equals(wirft)) {
                throw new IllegalStateException("Druckerfehler");
            }
            if (seite.equals(ablehnen)) {
                return false;
            }
            gedruckt.add(seite);
            return true;
        }

        @Override
        public boolean beende() {
            beendet++;
            return beendeLiefert;
        }

        @Override
        public void breche() {
            abgebrochen++;
            if (brecheWirft != null) {
                throw brecheWirft;
            }
        }
    }

    private static Druckablauf.Ergebnis drucke(int gesamt, Druckablauf.Seitenquelle<String> quelle, Ziel ziel) {
        return Druckablauf.fuehreAus(gesamt, quelle, ziel, () -> false, (e, g) -> { });
    }

    // ---------------------------------------------------------------- Ablauf

    @Test
    void vollstaendigerDruckBeendetAuftragUndMeldetFortschritt() {
        Ziel ziel = new Ziel();
        List<String> fortschritt = new ArrayList<>();
        Druckablauf.Ergebnis r = Druckablauf.fuehreAus(3, i -> "S" + i, ziel, () -> false,
                (e, g) -> fortschritt.add(e + "/" + g));
        assertEquals(Druckablauf.Status.ERFOLG, r.status());
        assertEquals(3, r.uebergeben());
        assertEquals(List.of("S0", "S1", "S2"), ziel.gedruckt);
        assertEquals(List.of("1/3", "2/3", "3/3"), fortschritt);
        assertEquals(1, ziel.beendet);
        assertEquals(0, ziel.abgebrochen);
        assertNull(Druckablauf.fehlertext(r));
    }

    @Test
    void fehlendeSeiteBrichtAbOhneAbschlussUndOhneErfolg() {
        Ziel ziel = new Ziel();
        Druckablauf.Ergebnis r = drucke(3, i -> i == 1 ? null : "S" + i, ziel);
        assertEquals(Druckablauf.Status.FEHLER, r.status());
        assertEquals(1, r.uebergeben());
        assertEquals(List.of("S0"), ziel.gedruckt, "keine Seite nach dem Fehler");
        assertEquals(0, ziel.beendet);
        assertEquals(1, ziel.abgebrochen);
        assertTrue(r.meldung().contains("Seite 2 von 3"));
        assertTrue(Druckablauf.fehlertext(r).contains("1 von 3 Seite(n) waren bereits"));
    }

    @Test
    void nichtLesbareSeiteBrichtAbUndNenntUrsache() {
        Ziel ziel = new Ziel();
        Druckablauf.Ergebnis r = drucke(2, i -> {
            if (i == 0) {
                throw new IOException("Bild nicht lesbar: a.jpg");
            }
            return "S" + i;
        }, ziel);
        assertEquals(Druckablauf.Status.FEHLER, r.status());
        assertEquals(0, r.uebergeben());
        assertTrue(r.meldung().contains("a.jpg"));
        assertTrue(Druckablauf.fehlertext(r).contains("keine Seite an das Drucksystem"));
        assertEquals(0, ziel.beendet);
        assertEquals(1, ziel.abgebrochen);
    }

    @Test
    void abgelehnteSeiteBrichtAuftragAb() {
        Ziel ziel = new Ziel();
        ziel.ablehnen = "S1";
        Druckablauf.Ergebnis r = drucke(3, i -> "S" + i, ziel);
        assertEquals(Druckablauf.Status.FEHLER, r.status());
        assertEquals(1, r.uebergeben());
        assertEquals(0, ziel.beendet);
        assertEquals(1, ziel.abgebrochen);
    }

    @Test
    void fehlerWaehrendDesDruckensBrichtAuftragAb() {
        Ziel ziel = new Ziel();
        ziel.wirft = "S2";
        Druckablauf.Ergebnis r = drucke(3, i -> "S" + i, ziel);
        assertEquals(Druckablauf.Status.FEHLER, r.status());
        assertEquals(2, r.uebergeben());
        assertTrue(r.meldung().contains("Druckerfehler"));
        assertEquals(0, ziel.beendet);
        assertEquals(1, ziel.abgebrochen);
    }

    @Test
    void nichtAbgeschlossenerAuftragIstKeinErfolg() {
        Ziel ziel = new Ziel();
        ziel.beendeLiefert = false;
        Druckablauf.Ergebnis r = drucke(2, i -> "S" + i, ziel);
        assertEquals(Druckablauf.Status.FEHLER, r.status());
        assertEquals(2, r.uebergeben());
        assertEquals(1, ziel.beendet);
        assertEquals(1, ziel.abgebrochen, "nicht abgeschlossener Auftrag wird abgebrochen");
    }

    @Test
    void abbruchWunschWirdVorDerNaechstenSeiteBeachtet() {
        Ziel ziel = new Ziel();
        Druckablauf.Ergebnis r = Druckablauf.fuehreAus(5, i -> "S" + i, ziel,
                () -> ziel.gedruckt.size() >= 2, (e, g) -> { });
        assertEquals(Druckablauf.Status.ABGEBROCHEN, r.status());
        assertEquals(2, r.uebergeben());
        assertEquals(0, ziel.beendet);
        assertEquals(1, ziel.abgebrochen);
    }

    @Test
    void abbruchNachLetzterSeiteVerhindertAbschluss() {
        Ziel ziel = new Ziel();
        Druckablauf.Ergebnis r = Druckablauf.fuehreAus(2, i -> "S" + i, ziel,
                () -> ziel.gedruckt.size() == 2, (e, g) -> { });
        assertEquals(Druckablauf.Status.ABGEBROCHEN, r.status());
        assertEquals(0, ziel.beendet);
        assertEquals(1, ziel.abgebrochen);
    }

    @Test
    void unerwarteterFehlerLaesstAuftragNichtOffen() {
        Ziel ziel = new Ziel();
        assertThrows(OutOfMemoryError.class, () -> drucke(2, i -> {
            throw new OutOfMemoryError("Test");
        }, ziel));
        assertEquals(0, ziel.beendet);
        assertEquals(1, ziel.abgebrochen);
    }

    @Test
    void fehlerBeimAbbrechenVerdecktDenEigentlichenFehlerNicht() {
        Ziel ziel = new Ziel();
        ziel.ablehnen = "S0";
        ziel.brecheWirft = new IllegalStateException("cancel");
        Druckablauf.Ergebnis r = drucke(1, i -> "S" + i, ziel);
        assertEquals(Druckablauf.Status.FEHLER, r.status());
        assertTrue(r.meldung().contains("nicht angenommen"));
    }

    @Test
    void leererBereichIstFehler() {
        Ziel ziel = new Ziel();
        Druckablauf.Ergebnis r = drucke(0, i -> "S" + i, ziel);
        assertEquals(Druckablauf.Status.FEHLER, r.status());
        assertEquals(0, ziel.beendet);
        assertEquals(1, ziel.abgebrochen);
    }

    // ---------------------------------------------------------------- Vorpruefung

    private Path bild(String name, String format) throws IOException {
        Path p = tmp.resolve(name);
        assertTrue(ImageIO.write(new BufferedImage(20, 30, BufferedImage.TYPE_INT_RGB), format, p.toFile()));
        return p;
    }

    @Test
    void vorpruefungAkzeptiertLesbareBilder() throws IOException {
        List<Path> seiten = List.of(bild("1.jpg", "jpg"), bild("2.png", "png"), bild("3.gif", "gif"));
        assertEquals(List.of(), Druckablauf.pruefeVerfuegbarkeit(seiten, 1, 3));
    }

    @Test
    void vorpruefungMeldetFehlendeKaputteUndAusserhalbLiegendeSeiten() throws IOException {
        Path kaputt = tmp.resolve("2.jpg");
        Files.writeString(kaputt, "kein Bild", StandardCharsets.UTF_8);
        List<Path> seiten = List.of(bild("1.jpg", "jpg"), kaputt, tmp.resolve("3.jpg"));
        List<String> befunde = Druckablauf.pruefeVerfuegbarkeit(seiten, 1, 4);
        assertEquals(3, befunde.size(), befunde.toString());
        assertTrue(befunde.get(0).startsWith("Bildposition 2 (2.jpg)"), befunde.get(0));
        assertTrue(befunde.get(1).contains("Bildposition 3 (3.jpg): Datei fehlt"), befunde.get(1));
        assertTrue(befunde.get(2).contains("Bildposition 4: nicht im Bildordner"), befunde.get(2));
    }

    @Test
    void vorpruefungPrueftNurDenGewaehltenBereich() throws IOException {
        List<Path> seiten = List.of(tmp.resolve("fehlt.jpg"), bild("2.jpg", "jpg"));
        assertEquals(List.of(), Druckablauf.pruefeVerfuegbarkeit(seiten, 2, 2));
    }

    @Test
    void vorpruefungLehntUngueltigeAngabenAb() {
        assertEquals(1, Druckablauf.pruefeVerfuegbarkeit(null, 1, 1).size());
        assertEquals(1, Druckablauf.pruefeVerfuegbarkeit(List.of(), 0, 1).size());
        assertEquals(1, Druckablauf.pruefeVerfuegbarkeit(List.of(), 3, 2).size());
    }

    @Test
    void vorpruefungBegrenztDieBefundliste() {
        List<String> befunde = Druckablauf.pruefeVerfuegbarkeit(List.of(), 1, 15);
        assertEquals(Druckablauf.MAX_BEFUNDE + 1, befunde.size());
        assertTrue(befunde.getLast().contains("5 weitere"), befunde.getLast());
    }

    // ---------------------------------------------------------------- Sperre

    @Test
    void sperreLaesstKeinenZweitenDruckZu() {
        assertFalse(Druckablauf.laeuft());
        assertTrue(Druckablauf.belege());
        try {
            assertTrue(Druckablauf.laeuft());
            assertFalse(Druckablauf.belege(), "zweiter Druck abgewiesen");
        } finally {
            Druckablauf.gibFrei();
        }
        assertFalse(Druckablauf.laeuft());
        assertTrue(Druckablauf.belege());
        Druckablauf.gibFrei();
    }

    @Test
    void parallelerBelegungsversuchErhaeltGenauEineSperre() throws Exception {
        AtomicInteger erfolgreich = new AtomicInteger();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            threads.add(Thread.ofPlatform().start(() -> {
                if (Druckablauf.belege()) {
                    erfolgreich.incrementAndGet();
                }
            }));
        }
        for (Thread t : threads) {
            t.join();
        }
        try {
            assertEquals(1, erfolgreich.get());
        } finally {
            Druckablauf.gibFrei();
        }
    }
}
