package de.kluecki.db;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static de.kluecki.db.Navigationsbegrenzung.Grund.*;
import static de.kluecki.db.Navigationsbegrenzung.Sprungart.*;
import static de.kluecki.db.QuellenAuswahl.Ebene.*;
import static org.junit.jupiter.api.Assertions.*;

/** ORD-NAV-04 Schritt 1: Modelltest der Navigationsbegrenzung (NAV-03 2.1, 3.1, T1–T5). Ohne Oberfläche. */
class NavigationsbegrenzungTest {

    private final Navigationsbegrenzung begrenzung = new Navigationsbegrenzung();
    private final List<Navigationsbegrenzung.Aenderung> meldungen = new ArrayList<>();

    {
        begrenzung.beobachte(meldungen::add);
    }

    private static QuellenAuswahl.Bereich bereich(int von, int bis) {
        return new QuellenAuswahl.Bereich(von, bis);
    }

    @Test
    void r1OhneBegrenzungGiltDerGanzeBand() {
        assertFalse(begrenzung.aktiv());
        assertEquals(bereich(1, 172), begrenzung.bereich(172));
        assertTrue(begrenzung.enthaelt(150));
        assertTrue(begrenzung.vorSprung(150, SPRUNG_VON_AUSSEN));
        assertTrue(meldungen.isEmpty());
    }

    @Test
    void r2SetzenErsetztDieAlteUndMeldetNichtsImStatus() {
        begrenzung.setze(HEFT, 7, "Heft VII", bereich(42, 45));
        assertEquals("Heft VII · Seiten 42–45", begrenzung.bezug().text());
        begrenzung.setze(HEFTEINTRAG, 3, "Hefteintrag „Nr. 3“", bereich(43, 43));   // AK11
        assertTrue(begrenzung.betrifft(HEFTEINTRAG, 3));
        assertFalse(begrenzung.betrifft(HEFT, 7));
        assertEquals("Hefteintrag „Nr. 3“ · Seite 43", begrenzung.bezug().text());
        assertEquals(2, meldungen.size());
        assertTrue(meldungen.stream().allMatch(m -> m.grund() == NUTZER && m.statusmeldung() == null),
                "T5: nur nicht selbst ausgelöste Änderungen werden gemeldet");
        assertThrows(IllegalArgumentException.class, () -> begrenzung.setze(BAND, 1, "Band", bereich(1, 2)));
    }

    @Test
    void r3UndR13AufhebenOhneMeldung() {
        begrenzung.setze(HEFT, 7, "Heft VII", bereich(42, 45));
        assertTrue(begrenzung.hebeAuf(NUTZER));
        assertFalse(begrenzung.hebeAuf(NUTZER), "zweites Aufheben wirkungslos");
        begrenzung.setze(HEFT, 7, "Heft VII", bereich(42, 45));
        assertTrue(begrenzung.hebeAuf(BANDWECHSEL));
        assertNull(meldungen.getLast().statusmeldung());
        assertFalse(begrenzung.aktiv());
    }

    @Test
    void r6AusdruecklicherSprungNachAussenHebtAufUndMeldet() {
        begrenzung.setze(HEFT, 7, "Heft VII", bereich(42, 45));
        assertTrue(begrenzung.vorSprung(44, SPRUNG_VON_AUSSEN), "innerhalb bleibt die Begrenzung");
        assertTrue(begrenzung.aktiv());
        assertTrue(begrenzung.vorSprung(80, EXPLORERSPRUNG));
        assertFalse(begrenzung.aktiv());
        assertEquals("Begrenzung auf Heft VII aufgehoben – Ziel S. 80 lag außerhalb.", meldungen.getLast().statusmeldung());
    }

    @Test
    void r7FolgesprungNachAussenUnterbleibtUndBlaetternBleibtImBereich() {
        begrenzung.setze(HEFT, 7, "Heft VII", bereich(42, 45));
        assertFalse(begrenzung.vorSprung(46, FOLGESPRUNG));
        assertTrue(begrenzung.vorSprung(45, FOLGESPRUNG));
        assertTrue(begrenzung.vorSprung(46, BLAETTERN), "Blättern berechnet sein Ziel im Bereich selbst");
        assertTrue(begrenzung.aktiv(), "R5: am Rand wird nie aufgehoben");
        assertEquals(1, meldungen.size());
    }

    @Test
    void r9GeaenderterBezugFolgtUndMeldetDenNeuenBereich() {
        begrenzung.setze(HEFTEINTRAG, 3, "Hefteintrag „Nr. 3“", bereich(5, 6));
        assertFalse(begrenzung.aktualisiere(HEFTEINTRAG, 4, "Hefteintrag „Nr. 4“", bereich(7, 9)), "F5: anderer Datensatz");
        assertFalse(begrenzung.aktualisiere(HEFT, 3, "Heft III", bereich(1, 20)), "gleiche ID, andere Ebene");
        assertEquals(bereich(5, 6), begrenzung.bereich(50));
        assertTrue(begrenzung.aktualisiere(HEFTEINTRAG, 3, "Hefteintrag „Nr. 3“", bereich(5, 8)));
        assertEquals(bereich(5, 8), begrenzung.bereich(50));
        assertEquals("Begrenzung an geänderten Bereich angepasst (S. 5–8).", meldungen.getLast().statusmeldung());
        assertFalse(begrenzung.aktualisiere(HEFTEINTRAG, 3, "Hefteintrag „Nr. 3“", bereich(5, 8)), "unverändert");
        assertTrue(begrenzung.aktualisiere(HEFTEINTRAG, 3, "Hefteintrag „Nr. 3 neu“", bereich(5, 8)));
        assertNull(meldungen.getLast().statusmeldung(), "nur die Bezeichnung geändert: kein Statushinweis");
    }

    // AK25: Auswahl- und Synchronisierungslogik kennt das Begrenzungsobjekt nicht; Änderungen nur über T1–T5
    @Test
    void auswahlUndSynchronisierungAendernDieBegrenzungNicht() throws java.io.IOException {
        String auswahl = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/de/kluecki/db/QuellenAuswahl.java"))
                .replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");   // nur Code, keine Kommentare
        assertFalse(auswahl.contains("Navigationsbegrenzung"), "QuellenAuswahl hält keine Begrenzung");
        assertFalse(auswahl.contains("begrenze("), "alte Grenzkaskade entfernt");
        String steuerung = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/de/kluecki/db/Explorersteuerung.java"));
        var aufruf = java.util.regex.Pattern.compile("begrenzung\\.(setze|hebeAuf|aktualisiere|vorSprung)\\(");
        var methode = java.util.regex.Pattern.compile("^    (?!\\s)(?:[\\w<>,. ]+ )?(\\w+)\\([^;]*\\{\\s*$");
        java.util.Set<String> aendernde = new java.util.TreeSet<>();
        String aktuell = null;
        for (String zeile : steuerung.split("\\R")) {
            var kopf = methode.matcher(zeile);
            if (kopf.find()) aktuell = kopf.group(1);
            if (aufruf.matcher(zeile).find()) aendernde.add(aktuell);
        }
        // T2 (Synchronisierung) und die Auswahlbeobachter fehlen bewusst
        assertEquals(java.util.Set.of("aktualisiereInhaltsbegrenzung", "begrenzeAuf", "hebeBegrenzungAuf", "ladeHefteNeu",
                "ladeNachSpeicherung", "leere", "schalteBegrenzung", "springeZuSeite"), aendernde);
    }

    @Test
    void r10EntfallenerBezugHebtMitMeldungAuf() {
        begrenzung.setze(HEFT, 7, "Heft VII", bereich(42, 45));
        assertTrue(begrenzung.aktualisiere(HEFT, 7, null, null));
        assertFalse(begrenzung.aktiv());
        assertEquals(BEZUG_ENTFALLEN, meldungen.getLast().grund());
        assertTrue(meldungen.getLast().statusmeldung().startsWith("Begrenzung auf Heft VII aufgehoben"));
    }
}
