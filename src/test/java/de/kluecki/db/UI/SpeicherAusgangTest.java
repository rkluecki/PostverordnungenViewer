package de.kluecki.db.UI;

import de.kluecki.db.model.Heft;
import de.kluecki.ordinata.security.SchreibFehler;
import de.kluecki.ordinata.security.SicherheitsAusnahme;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** ORD-SEC-02b.2e (W9): bestaetigter Erfolg, bestaetigter Fehlschlag, ungeklaerter Ausgang. */
class SpeicherAusgangTest {

    private static SchreibFehler sf(SchreibFehler.Art art) {
        return new SchreibFehler(art, "Test", null);
    }

    @Test
    void ausgangWirdStrengBewertet() {
        assertEquals(SpeicherAusgang.GESPEICHERT, SpeicherAusgang.von(null));
        assertEquals(SpeicherAusgang.GESPEICHERT, SpeicherAusgang.von(sf(SchreibFehler.Art.GESPEICHERT_JOURNAL_UNVOLLSTAENDIG)),
                "Commit bestaetigt, Journal unvollstaendig");
        for (Exception nicht : List.of(sf(SchreibFehler.Art.NICHT_GESPEICHERT), sf(SchreibFehler.Art.ZEILENZAHL),
                sf(SchreibFehler.Art.JOURNAL_VOR_BEGINN),
                new SicherheitsAusnahme(SicherheitsAusnahme.Art.SCHREIBSPERRE, "gesperrt"))) {
            assertEquals(SpeicherAusgang.NICHT_GESPEICHERT, SpeicherAusgang.von(nicht), nicht.toString());
        }
        for (Exception unklar : List.of(sf(SchreibFehler.Art.AUSGANG_UNKLAR), sf(SchreibFehler.Art.ROLLBACK_FEHLGESCHLAGEN),
                sf(SchreibFehler.Art.INKONSISTENZ), new IllegalStateException("unbekannt"),
                new RuntimeException(new SQLException("Verbindung unterbrochen")))) {
            assertEquals(SpeicherAusgang.UNKLAR, SpeicherAusgang.von(unklar), unklar.toString());
        }
    }

    private static Heft heft() {
        Heft h = new Heft();
        h.setHeftNummer("I");
        h.setOrt("Berlin");
        h.setSeiteVon(1);
        h.setSeiteBis(4);
        return h;
    }

    private static SpeicherAusgang.Ergebnis aendere(Heft h, Exception fehler, String[] beimSpeichern) {
        return SpeicherAusgang.aendere(() -> {
            h.setHeftNummer("II");
            h.setOrt("Wien");
        }, () -> {
            h.setHeftNummer("I");
            h.setOrt("Berlin");
        }, () -> {
            beimSpeichern[0] = h.getHeftNummer() + "/" + h.getOrt();   // Repository erhaelt die neuen Werte
            if (fehler != null) {
                throw fehler;
            }
        });
    }

    @Test
    void bestaetigterErfolgUebernimmtDieWerte() {
        Heft h = heft();
        String[] gespeichert = new String[1];
        SpeicherAusgang.Ergebnis e = aendere(h, null, gespeichert);
        assertEquals(SpeicherAusgang.GESPEICHERT, e.ausgang());
        assertNull(e.fehler());
        assertEquals("II/Wien", gespeichert[0]);
        assertEquals("II", h.getHeftNummer());
        assertEquals("Wien", h.getOrt());
    }

    @Test
    void bestaetigterFehlschlagBehaeltDenLetztenBestaetigtenStand() {
        Heft h = heft();
        SchreibFehler fehler = sf(SchreibFehler.Art.NICHT_GESPEICHERT);
        SpeicherAusgang.Ergebnis e = aendere(h, fehler, new String[1]);
        assertEquals(SpeicherAusgang.NICHT_GESPEICHERT, e.ausgang(), "erneutes Speichern zulaessig");
        assertSame(fehler, e.fehler());
        assertEquals("I", h.getHeftNummer());
        assertEquals("Berlin", h.getOrt());
    }

    @Test
    void ungeklaerterAusgangUebernimmtNichtsUndSperrtErneutesSpeichern() {
        Heft h = heft();
        SchreibFehler fehler = sf(SchreibFehler.Art.AUSGANG_UNKLAR);
        SpeicherAusgang.Ergebnis e = aendere(h, fehler, new String[1]);
        assertEquals(SpeicherAusgang.UNKLAR, e.ausgang(), "Dialog: Eingaben sichtbar, Speichern gesperrt");
        assertSame(fehler, e.fehler());
        assertEquals("I", h.getHeftNummer(), "Modell nicht als gespeichert dargestellt");
        assertEquals("Berlin", h.getOrt());
    }

    @Test
    void commitBestaetigtTrotzJournalfehlerUebernimmtDieWerte() {
        Heft h = heft();
        SpeicherAusgang.Ergebnis e = aendere(h, sf(SchreibFehler.Art.GESPEICHERT_JOURNAL_UNVOLLSTAENDIG), new String[1]);
        assertEquals(SpeicherAusgang.GESPEICHERT, e.ausgang());
        assertEquals("II", h.getHeftNummer());
    }
}
