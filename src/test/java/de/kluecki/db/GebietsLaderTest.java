package de.kluecki.db;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class GebietsLaderTest {
    private final LinkedBlockingQueue<Runnable> oberflaeche = new LinkedBlockingQueue<>();

    @Test
    void schnelleWechselVerwerfenWartendeUndLaufendeAuswahl() throws Exception {
        var begonnen = new CountDownLatch(1);
        var weiter = new CountDownLatch(1);
        var zwischengebietGelesen = new AtomicBoolean();
        var angezeigt = new ArrayList<String>();
        try (var lader = new Leseauftraege(oberflaeche::add, "Test-Leseauftrag")) {
            lader.lade(pruefe -> {
                begonnen.countDown();
                assertTrue(weiter.await(5, TimeUnit.SECONDS));
                pruefe.run();
                return "alt";
            }, angezeigt::add, e -> fail(e));
            try {
                assertTrue(begonnen.await(5, TimeUnit.SECONDS));
                lader.lade(pruefe -> {
                    zwischengebietGelesen.set(true);
                    return "zwischendurch";
                }, angezeigt::add, e -> fail(e));
                lader.lade(pruefe -> "neu", angezeigt::add, e -> fail(e));
                assertTrue(lader.laedt());
            } finally {
                weiter.countDown();
            }
            rueckmeldung().run();
            assertEquals(List.of("neu"), angezeigt);
            assertFalse(zwischengebietGelesen.get());
            assertFalse(lader.laedt());
            assertTrue(oberflaeche.isEmpty());
        }
    }

    @Test
    void bereitsEingereihteRueckmeldungWirdBeimAbwaehlenVerworfen() throws Exception {
        try (var lader = new Leseauftraege(oberflaeche::add, "Test-Leseauftrag")) {
            lader.lade(pruefe -> "alt", wert -> fail("Überholte Anzeige"), e -> fail(e));
            Runnable alt = rueckmeldung();
            lader.verwerfe();
            alt.run();
            assertFalse(lader.laedt());
        }
    }

    @Test
    void fehlerUndLeeresErgebnisGebenDieAuswahlWiederFrei() throws Exception {
        var ursache = new IOException("Lesefehler");
        try (var lader = new Leseauftraege(oberflaeche::add, "Test-Leseauftrag")) {
            var fehler = new ArrayList<Exception>();
            lader.lade(pruefe -> { throw ursache; }, wert -> fail("Kein Ergebnis erwartet"), fehler::add);
            rueckmeldung().run();
            assertEquals(List.of(ursache), fehler);
            assertFalse(lader.laedt());

            var leer = new ArrayList<List<String>>();
            lader.lade(pruefe -> List.<String>of(), leer::add, e -> fail(e));
            rueckmeldung().run();
            assertEquals(List.of(List.of()), leer);
            assertFalse(lader.laedt());
        }
    }

    @Test
    void schliessenLaesstLaufendeRessourceAufraeumenUndVerwirftRueckmeldung() throws Exception {
        var begonnen = new CountDownLatch(1);
        var weiter = new CountDownLatch(1);
        var resourceGeschlossen = new CountDownLatch(1);
        var lader = new Leseauftraege(oberflaeche::add, "Test-Leseauftrag");
        lader.lade(pruefe -> {
            try {
                begonnen.countDown();
                assertTrue(weiter.await(5, TimeUnit.SECONDS));
                return "alt";
            } finally {
                resourceGeschlossen.countDown();
            }
        }, wert -> fail("Fenster geschlossen"), e -> fail(e));
        try {
            assertTrue(begonnen.await(5, TimeUnit.SECONDS));
        } finally {
            lader.close();
            weiter.countDown();
        }
        assertTrue(resourceGeschlossen.await(5, TimeUnit.SECONDS));
        assertFalse(lader.laedt());
        assertTrue(oberflaeche.isEmpty());
    }

    @Test
    void jahreswahlErsetztGebietsergebnisUndAltenJahresfehler() throws Exception {
        var angezeigt = new ArrayList<String>();
        try (var lader = new Leseauftraege(oberflaeche::add, "Test-Leseauftrag")) {
            lader.lade(pruefe -> "Gebiet Baden", angezeigt::add, e -> fail(e));
            Runnable altesGebiet = rueckmeldung();

            lader.lade(pruefe -> { throw new IOException("1837 nicht lesbar"); },
                    wert -> fail("Fehler erwartet"), e -> fail("Veralteter Jahresfehler", e));
            Runnable alterBandfehler = rueckmeldung();

            lader.lade(pruefe -> "Baden 1838", angezeigt::add, e -> fail(e));
            altesGebiet.run();
            alterBandfehler.run();
            assertTrue(lader.laedt());
            assertTrue(angezeigt.isEmpty());

            rueckmeldung().run();
            assertEquals(List.of("Baden 1838"), angezeigt);
            assertFalse(lader.laedt());
        }
    }

    @Test
    void gebietswechselSchliesstLaufendenBandleserUndZeigtNurDasNeueGebiet() throws Exception {
        var bandBegonnen = new CountDownLatch(1);
        var bandWeiter = new CountDownLatch(1);
        var bandGeschlossen = new AtomicBoolean();
        var angezeigt = new ArrayList<String>();
        try (var lader = new Leseauftraege(oberflaeche::add, "Test-Leseauftrag")) {
            lader.lade(pruefe -> {
                try {
                    bandBegonnen.countDown();
                    assertTrue(bandWeiter.await(5, TimeUnit.SECONDS));
                    pruefe.run();
                    return "Baden 1837";
                } finally {
                    bandGeschlossen.set(true);
                }
            }, angezeigt::add, e -> fail(e));

            try {
                assertTrue(bandBegonnen.await(5, TimeUnit.SECONDS));
                lader.lade(pruefe -> {
                    assertTrue(bandGeschlossen.get());
                    return "Gebiet Bayern";
                }, angezeigt::add, e -> fail(e));
            } finally {
                bandWeiter.countDown();
            }
            rueckmeldung().run();
            assertEquals(List.of("Gebiet Bayern"), angezeigt);
            assertFalse(lader.laedt());
        }
    }

    private Runnable rueckmeldung() throws InterruptedException {
        return assertNotNullRueckmeldung(oberflaeche.poll(5, TimeUnit.SECONDS));
    }

    private static Runnable assertNotNullRueckmeldung(Runnable rueckmeldung) {
        assertNotNull(rueckmeldung, "Rückmeldung fehlt");
        return rueckmeldung;
    }
}
