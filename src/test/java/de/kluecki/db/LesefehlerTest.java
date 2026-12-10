package de.kluecki.db;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-REST-04 (ORD-085): zentrale Lesefehlerbehandlung. */
class LesefehlerTest {

    @AfterEach
    void aufraeumen() {
        Lesefehler.setzeAnzeige(null);
    }

    private static String fehlerausgabe(Runnable r) {
        PrintStream alt = System.err;
        ByteArrayOutputStream puffer = new ByteArrayOutputStream();
        System.setErr(new PrintStream(puffer, true, StandardCharsets.UTF_8));
        try {
            r.run();
        } finally {
            System.setErr(alt);
        }
        return puffer.toString(StandardCharsets.UTF_8);
    }

    @Test
    void datenbankfehlerWirdVerstaendlichUndOhneKennwortProtokolliert() {
        RuntimeException[] r = new RuntimeException[1];
        String protokoll = fehlerausgabe(() -> r[0] = Lesefehler.alsAusnahme("OCR-Suche",
                new SQLException("Login failed; password=Geheim123;user=x")));
        var a = (Lesefehler.Ausnahme) r[0];
        assertFalse(a.istZeitueberschreitung());
        assertEquals("OCR-Suche: Die Daten konnten wegen eines Datenbankfehlers nicht gelesen werden.", a.getMessage());
        assertTrue(protokoll.contains("[Lesefehler] OCR-Suche"), protokoll);
        assertTrue(protokoll.contains("password=***"), protokoll);
        assertFalse(protokoll.contains("Geheim123"), protokoll);
        assertFalse(a.getMessage().contains("Geheim123"));
    }

    @Test
    void zeitueberschreitungWirdErkannt() {
        var a = (Lesefehler.Ausnahme) Lesefehler.alsAusnahme("OCR-Suche",
                new IllegalStateException(new SQLTimeoutException("The query has timed out.")));
        assertTrue(a.istZeitueberschreitung());
        assertTrue(a.getMessage().contains("Zeitüberschreitung"));
    }

    @Test
    void abbruchBleibtAbbruchUndWirdNichtAlsFehlerGemeldet() {
        var abbruch = new CancellationException();
        assertSame(abbruch, Lesefehler.alsAusnahme("OCR-Suche", abbruch));
    }

    @Test
    void bereitsBehandelterFehlerWirdNichtDoppeltVerpackt() {
        RuntimeException a = Lesefehler.alsAusnahme("X", new SQLException("y"));
        assertSame(a, Lesefehler.alsAusnahme("Z", a));
    }

    @Test
    void meldungErreichtDieRegistrierteAnzeigeMitAufrufer() {
        List<String> angezeigt = new ArrayList<>();
        Lesefehler.setzeAnzeige(angezeigt::add);
        String protokoll = fehlerausgabe(() -> Lesefehler.melde(new SQLException("Verbindung getrennt")));
        assertEquals(1, angezeigt.size());
        assertTrue(angezeigt.get(0).contains("LesefehlerTest.lambda"), angezeigt.get(0));
        assertTrue(angezeigt.get(0).endsWith("Die Anzeige kann unvollständig sein."));
        assertTrue(protokoll.contains("Verbindung getrennt"));
    }
}
