package de.kluecki.db.repository;

import de.kluecki.db.repository.Heftueberschneidung.Art;
import de.kluecki.db.repository.Heftueberschneidung.Heftbereich;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-NAV-04 Schritt 7 – AK56 und AK64: Einordnungsregel für überschneidende Heftbereiche (NAV-03, 5.3; D1a–D1d).
 * Testband nach Abschnitt J: Heft I (S. 1–6) und Heft III (S. 13–20). Synthetische Daten, keine Datenbank.
 */
class HeftueberschneidungTest {

    private static final Heftbereich HEFT_I = Heftbereich.aus(1, "I", 1, 6);
    private static final Heftbereich HEFT_III = Heftbereich.aus(3, "III", 13, 20);
    private static final List<Heftbereich> BAND = List.of(HEFT_I, HEFT_III);

    private static Heftueberschneidung.Ergebnis pruefe(int von, int bis) {
        return Heftueberschneidung.pruefe(von, bis, BAND);
    }

    private static List<Art> arten(Heftueberschneidung.Ergebnis e) {
        return e.konflikte().stream().map(Heftueberschneidung.Konflikt::art).toList();
    }

    @Test
    void ak46KeineUeberschneidungIstFrei() {
        var e = pruefe(7, 12);
        assertTrue(e.frei());
        assertFalse(e.gesperrt());
        assertFalse(e.brauchtBestaetigung());
    }

    @Test
    void ak47UndAk48UebergangsseitenVerlangenEineGemeinsameBestaetigung() {
        var vorgaenger = pruefe(6, 12);
        assertEquals(List.of(Art.UEBERGANGSSEITE), arten(vorgaenger));
        assertTrue(vorgaenger.brauchtBestaetigung());
        assertEquals("S. 6 ist zugleich die letzte Seite von Heft I (S. 1–6).\nAls gemeinsame Übergangsseite speichern?",
                vorgaenger.bestaetigungsfrage());

        var beide = pruefe(6, 13);   // D1b: Vorgänger und Nachfolger zugleich
        assertEquals(List.of(Art.UEBERGANGSSEITE, Art.UEBERGANGSSEITE), arten(beide));
        assertTrue(beide.brauchtBestaetigung());
        String frage = beide.bestaetigungsfrage();
        assertTrue(frage.contains("S. 6 ist zugleich die letzte Seite von Heft I (S. 1–6)."), frage);
        assertTrue(frage.contains("S. 13 ist zugleich die erste Seite von Heft III (S. 13–20)."), frage);
        assertTrue(frage.endsWith("Als gemeinsame Übergangsseiten speichern?"), frage);
    }

    @Test
    void ak49MehrseitigeUeberschneidungSperrtUndNenntDieGemeinsamenSeiten() {
        var e = pruefe(5, 12);
        assertEquals(List.of(Art.MEHRSEITIG), arten(e));
        assertTrue(e.gesperrt());
        assertEquals("Speichern nicht möglich. Der Bereich S. 5–12 überschneidet sich mit Heft I (S. 1–6) in 2 Seiten "
                + "(S. 5–6).\n\nZulässig ist höchstens eine gemeinsame Übergangsseite zwischen zwei aufeinanderfolgenden "
                + "Heften.", e.sperrmeldung());
    }

    @Test
    void ak50AufnahmeInBeideRichtungenSperrt() {
        var innen = pruefe(14, 16);
        assertEquals(List.of(Art.AUFNAHME), arten(innen));
        assertTrue(innen.sperrmeldung().contains("liegt vollständig in Heft III (S. 13–20)"), innen.sperrmeldung());
        var aussen = pruefe(10, 22);
        assertEquals(List.of(Art.AUFNAHME), arten(aussen));
        assertTrue(aussen.sperrmeldung().contains("umschließt Heft III (S. 13–20)"), aussen.sperrmeldung());
    }

    @Test
    void ak51IdentischerBereichSperrt() {
        var e = pruefe(13, 20);
        assertEquals(List.of(Art.IDENTISCH), arten(e));
        assertTrue(e.sperrmeldung().contains("hat denselben Bereich wie Heft III (S. 13–20)"));
    }

    @Test
    void ak52UndD1aEinseitigesHeftAufDerSeiteEinesAnderenIstAufnahme() {
        var e = pruefe(6, 6);
        assertEquals(List.of(Art.AUFNAHME), arten(e), "D1a: Aufnahme vor Übergangsseite");
        assertTrue(e.gesperrt());
        assertTrue(e.sperrmeldung().startsWith("Speichern nicht möglich. Der Bereich S. 6 liegt vollständig in Heft I"));
    }

    @Test
    void ak54MeldungNenntAlleKonflikte() {
        var e = pruefe(4, 15);
        assertEquals(List.of(Art.MEHRSEITIG, Art.MEHRSEITIG), arten(e));
        String text = e.sperrmeldung();
        assertTrue(text.contains("– überschneidet sich mit Heft I (S. 1–6) in 3 Seiten (S. 4–6)"), text);
        assertTrue(text.contains("– überschneidet sich mit Heft III (S. 13–20) in 3 Seiten (S. 13–15)"), text);
    }

    @Test
    void sperreUndUebergangZugleichSperrtUndMeldetNurDieSperre() {
        var e = pruefe(6, 14);
        assertEquals(List.of(Art.UEBERGANGSSEITE, Art.MEHRSEITIG), arten(e));
        assertTrue(e.gesperrt());
        assertFalse(e.brauchtBestaetigung());
        assertFalse(e.sperrmeldung().contains("Heft I "), e.sperrmeldung());
    }

    @Test
    void ak56FehlendeEndseiteUndHeftOhneAnfangsseite() {
        Heftbereich ohneEnde = Heftbereich.aus(5, "V", 30, null);
        assertEquals(new Heftbereich(5, "V", 30, 30), ohneEnde, "fehlende Endseite = einzelne Seite");
        assertEquals(new Heftbereich(6, "VI", 40, 40), Heftbereich.aus(6, "VI", 40, 0), "0 = fehlend wie im Modell");
        assertNull(Heftbereich.aus(7, "VII", null, 50), "ohne Anfangsseite kein Bereich");
        assertNull(Heftbereich.aus(8, "VIII", 0, 50));
        var e = Heftueberschneidung.pruefe(25, 30, Arrays.asList(ohneEnde, null));
        assertEquals(List.of(Art.AUFNAHME), arten(e), "einseitiges Heft am Rand ist umschlossen; ohne Anfangsseite übergangen");
        assertTrue(Heftueberschneidung.pruefe(31, 35, Arrays.asList(ohneEnde, null)).frei());
        assertEquals(List.of(Art.IDENTISCH), arten(Heftueberschneidung.pruefe(30, 30, List.of(ohneEnde))));
        assertThrows(IllegalArgumentException.class, () -> Heftueberschneidung.pruefe(0, 3, BAND));
        assertThrows(IllegalArgumentException.class, () -> Heftueberschneidung.pruefe(5, 4, BAND));
    }

    @Test
    void ak64HeftnummerSpieltKeineRolleUndEinseitigesHeftAufUebergangsseiteIstGesperrt() {
        // Heft „III“ liegt in der Seitenfolge vor Heft „II“ (D1c)
        var band = List.of(Heftbereich.aus(30, "III", 1, 6), Heftbereich.aus(20, "II", 6, 12));
        var uebergang = Heftueberschneidung.pruefe(12, 18, band);
        assertEquals(List.of(Art.UEBERGANGSSEITE), arten(uebergang));
        assertTrue(uebergang.brauchtBestaetigung());
        var einseitig = Heftueberschneidung.pruefe(6, 6, band);
        assertEquals(List.of(Art.AUFNAHME, Art.AUFNAHME), arten(einseitig), "D1a auf der gemeinsamen Seite");
        assertTrue(einseitig.gesperrt());
    }

    @Test
    void ak63WirksamerBereichEntscheidetUeberUnveraendert() {
        assertTrue(Heftueberschneidung.unveraendert(5, null, 5, 5), "Endseite leer → gleich Anfangsseite");
        assertTrue(Heftueberschneidung.unveraendert(5, 5, 5, null));
        assertTrue(Heftueberschneidung.unveraendert(5, 9, 5, 9));
        assertFalse(Heftueberschneidung.unveraendert(5, 9, 5, 10));
        assertFalse(Heftueberschneidung.unveraendert(5, null, 5, 6));
        assertFalse(Heftueberschneidung.unveraendert(null, null, 5, 5));
        assertTrue(Heftueberschneidung.unveraendert(null, null, null, null));
    }

    @Test
    void altkonflikthinweisNenntBeteiligteHefteUndBereich() {
        var e = Heftueberschneidung.pruefe(4, 9, BAND);
        String hinweis = e.altkonflikthinweis();
        assertTrue(hinweis.contains("S. 4–9"), hinweis);
        assertTrue(hinweis.contains("Heft I (S. 1–6) in 3 Seiten (S. 4–6)"), hinweis);
        assertTrue(hinweis.contains("Änderungen ohne Einfluss auf den Seitenbereich bleiben möglich"), hinweis);
    }

    // ORD-NAV-04.4 (R1): Die Bestätigung ist an die angezeigten Konflikte gebunden
    @Test
    void r1BestaetigungIstAnDieAngezeigtenKonflikteGebunden() {
        var einseitig = pruefe(6, 12);
        assertEquals("UEBERGANGSSEITE HeftID 1 S. 6-6", einseitig.bestaetigung());
        assertTrue(einseitig.bestaetigtDurch(einseitig.bestaetigung()));
        assertFalse(einseitig.bestaetigtDurch(null));
        assertFalse(einseitig.bestaetigtDurch("UEBERGANGSSEITE HeftID 3 S. 6-6"), "anderes Heft");
        var beide = pruefe(6, 13);
        assertFalse(beide.bestaetigtDurch(einseitig.bestaetigung()), "zusätzliche Übergangsseite");
        assertTrue(beide.geaenderteBestaetigung().contains("Heft III (S. 13–20)"), beide.geaenderteBestaetigung());
        var frei = pruefe(7, 12);
        assertNull(frei.bestaetigung());
        assertTrue(frei.bestaetigtDurch(null) && frei.bestaetigtDurch("veraltet"), "nichts mehr zu bestätigen");
    }
}
