package de.kluecki.db;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static de.kluecki.db.QuellenAuswahl.Ebene.*;
import static de.kluecki.db.QuellenAuswahl.Ursprung.*;
import static org.junit.jupiter.api.Assertions.*;

class QuellenAuswahlTest {
    private static QuellenAuswahl ausgefuellt() {
        var auswahl = new QuellenAuswahl();
        auswahl.waehle(GEBIET, "Baden", KOPF);
        auswahl.waehle(BAND, 19, KOPF);
        auswahl.waehle(HEFT, 7, EXPLORER);
        auswahl.waehle(HEFTEINTRAG, 42, SUCHE);
        auswahl.waehle(INHALT, 71, EXPLORER);
        auswahl.waehle(SEITE, 12, EXPLORER);
        return auswahl;
    }

    @Test
    void bandwechselVerwirftAbhaengigeAuswahlUndSeite() {
        var auswahl = ausgefuellt();
        assertTrue(auswahl.waehle(BAND, 20, KOPF));
        assertEquals("Baden", auswahl.gebiet());
        assertEquals(20, auswahl.band());
        assertNull(auswahl.heft());
        assertNull(auswahl.heftEintrag());
        assertNull(auswahl.inhalt());
        assertNull(auswahl.seite());
        assertNull(auswahl.seitenausloeser());
        assertFalse(auswahl.waehle(INHALT, 71, EXPLORER));
    }

    @Test
    void heftwechselVerwirftFachlicheKinderUndBehaeltSeiteBisZumSprung() {
        var auswahl = ausgefuellt();
        assertTrue(auswahl.waehle(HEFT, 8, EXPLORER));
        assertNull(auswahl.heftEintrag());
        assertNull(auswahl.inhalt());
        assertEquals(12, auswahl.seite());
        assertTrue(auswahl.waehle(HEFTEINTRAG, 92, SUCHE));
        assertEquals(SUCHE, auswahl.ursprung());
    }

    @Test
    void erneuteMeldungDerselbenIdUndFolgeloeschungenSindWirkungslos() {
        var auswahl = ausgefuellt();
        assertFalse(auswahl.waehle(HEFT, 7, SUCHE));
        assertEquals(42, auswahl.heftEintrag());
        assertEquals(71, auswahl.inhalt());
        assertTrue(auswahl.waehle(HEFT, null, DOKUMENT));
        assertFalse(auswahl.waehle(HEFTEINTRAG, null, EXPLORER));
        assertFalse(auswahl.waehle(INHALT, null, EXPLORER));
        assertEquals(DOKUMENT, auswahl.ursprung());
    }

    @Test
    void seitenwechselWaehltKeineFachlichenEintraegeNeu() {
        var auswahl = ausgefuellt();
        assertTrue(auswahl.waehle(SEITE, 13, DOKUMENT));
        assertEquals(7, auswahl.heft());
        assertEquals(42, auswahl.heftEintrag());
        assertEquals(71, auswahl.inhalt());
        assertEquals(EXPLORER, auswahl.ursprung());
        assertEquals(DOKUMENT, auswahl.seitenausloeser());
    }

    @Test
    void spruengeWerdenAufDenAktivenBereichBegrenzt() {
        assertEquals(10, QuellenAuswahl.sprungziel(15, -5, 11, 20, 33));
        assertEquals(10, QuellenAuswahl.sprungziel(12, -10, 11, 20, 33));
        assertEquals(18, QuellenAuswahl.sprungziel(13, 5, 11, 20, 33));
        assertEquals(19, QuellenAuswahl.sprungziel(15, 10, 11, 20, 33));
        assertEquals(10, QuellenAuswahl.sprungziel(15, Integer.MIN_VALUE, 11, 20, 33));
        assertEquals(19, QuellenAuswahl.sprungziel(15, Integer.MAX_VALUE, 11, 20, 33));
        assertEquals(19, QuellenAuswahl.sprungziel(19, 1, 11, 20, 33));
        assertEquals(-1, QuellenAuswahl.sprungziel(0, 10, 1, 0, 0));
        assertEquals(-1, QuellenAuswahl.sprungziel(0, 10, 40, 50, 33));
        assertEquals(-1, QuellenAuswahl.sprungziel(32, 1, 11, 20, 33));
        assertEquals(32, QuellenAuswahl.sprungziel(30, 10, 11, 34, 33));
    }

    @Test
    void logischeSeiteBenutztMappingUndKeinenNumerischenIndex() {
        List<Path> bilder = List.of(Path.of("A.jpg"), Path.of("B.jpg"));
        assertEquals(1, QuellenAuswahl.logischesSprungziel(" XLII ", bilder, seite -> {
            assertEquals("XLII", seite);
            return "b.jpg";
        }));
        assertEquals(-1, QuellenAuswahl.logischesSprungziel("1", bilder, seite -> null));
        assertEquals(-1, QuellenAuswahl.logischesSprungziel("XLII", bilder, seite -> "C.jpg"));
        assertEquals(-1, QuellenAuswahl.logischesSprungziel(" ", bilder, seite -> fail("Keine Abfrage erwartet")));
    }

    @Test
    void ansichtenVerwendenDieselbenDokumentUndOcrKnoten() {
        Object dokument = new Object();
        Object ocr = new Object();
        assertEquals(List.of(dokument), QuellenAuswahl.Ansicht.DOKUMENT.sichtbareBereiche(dokument, ocr));
        assertEquals(List.of(dokument, ocr), QuellenAuswahl.Ansicht.BEIDE.sichtbareBereiche(dokument, ocr));
        assertEquals(List.of(ocr), QuellenAuswahl.Ansicht.OCR.sichtbareBereiche(dokument, ocr));
    }
    // ORD-NAV-04 (E7): umgeschrieben. Früher setzte die Auswahl eine Grenzkaskade; heute ist die Begrenzung ein
    // eigener Zustand (T1, AK25). Eine Dokumentmarkierung oder erneute Heftwahl verändert sie nicht.
    @Test
    void dokumentmarkierungUndErneuteHeftwahlLassenDieBegrenzungUnveraendert() {
        var auswahl = ausgefuellt();
        var begrenzung = new Navigationsbegrenzung();
        begrenzung.setze(HEFTEINTRAG, 42, "Hefteintrag „A“", QuellenAuswahl.Bereich.aus(8, 20));
        assertTrue(auswahl.waehle(HEFTEINTRAG, 99, DOKUMENT));
        assertEquals(new QuellenAuswahl.Bereich(8, 20), begrenzung.bereich(50));
        assertTrue(auswahl.waehle(HEFT, 8, EXPLORER));
        assertEquals(new QuellenAuswahl.Bereich(8, 20), begrenzung.bereich(50), "Auswahl ändert keine Begrenzung");
        assertTrue(begrenzung.betrifft(HEFTEINTRAG, 42), "Bezug bleibt der Datensatz, nicht die Auswahl");
    }

    @Test
    void mehrdeutigeOderFehlendeSeitentrefferWerdenNichtErzwungen() {
        var a = new QuellenAuswahl.Bereich(1, 5);
        var b = new QuellenAuswahl.Bereich(5, 9);
        assertSame(a, QuellenAuswahl.eindeutigerSeitentreffer(List.of(a, b), 2,
                QuellenAuswahl.Bereich::von, QuellenAuswahl.Bereich::bis));
        assertNull(QuellenAuswahl.eindeutigerSeitentreffer(List.of(a, b), 5,
                QuellenAuswahl.Bereich::von, QuellenAuswahl.Bereich::bis));
        assertNull(QuellenAuswahl.eindeutigerSeitentreffer(List.of(a, b), 10,
                QuellenAuswahl.Bereich::von, QuellenAuswahl.Bereich::bis));
    }

    // ORD-R04b.4 (F1): Überlappung mit ausdrücklicher Auswahl
    @Test
    void ausdruecklicheAuswahlBleibtBeiUeberlappenderSeiteErhalten() {
        var i1 = new QuellenAuswahl.Bereich(1, 3);
        var i2 = new QuellenAuswahl.Bereich(3, 5);
        var zeilen = List.of(i1, i2);
        assertSame(i1, ziel(zeilen, i1, true, 3), "Seite 3 liegt in I1: Auswahl bleibt");
        assertSame(i1, ziel(zeilen, i1, true, 2));
        assertSame(i2, ziel(zeilen, i1, true, 4), "außerhalb von I1 gilt der eindeutige Treffer");
        assertNull(ziel(zeilen, new QuellenAuswahl.Bereich(9, 9), true, 3), "fremde Zeile wird nicht geschützt");
    }

    // ORD-R04b.4 (F1): Überlappung ohne ausdrückliche Auswahl
    @Test
    void ohneAusdruecklicheAuswahlBleibtMehrdeutigeSeiteUnmarkiert() {
        var i1 = new QuellenAuswahl.Bereich(1, 3);
        var i2 = new QuellenAuswahl.Bereich(3, 5);
        assertNull(ziel(List.of(i1, i2), i1, false, 3));
        assertNull(ziel(List.of(i1, i2), null, true, 3));
        assertSame(i2, ziel(List.of(i1, i2), i1, false, 4));
    }

    private static QuellenAuswahl.Bereich ziel(List<QuellenAuswahl.Bereich> zeilen, QuellenAuswahl.Bereich aktuell,
                                               boolean geschuetzt, int seite) {
        return QuellenAuswahl.markierungsziel(zeilen, aktuell, geschuetzt, seite,
                QuellenAuswahl.Bereich::von, QuellenAuswahl.Bereich::bis);
    }

    // ORD-R04b.4 (F1): Schutz folgt der Nutzerauswahl, Dokumentmarkierungen sind nie geschützt
    @Test
    void schutzUnterscheidetNutzerauswahlVonDokumentmarkierung() {
        var auswahl = ausgefuellt(); // Heft EXPLORER, Hefteintrag SUCHE, Inhalt EXPLORER
        assertTrue(auswahl.geschuetzt(HEFT));
        assertTrue(auswahl.geschuetzt(INHALT));

        assertTrue(auswahl.waehle(INHALT, 72, DOKUMENT));
        assertFalse(auswahl.geschuetzt(INHALT), "Dokumentmarkierung ist keine Nutzerauswahl");
        assertTrue(auswahl.geschuetzt(HEFTEINTRAG), "darüberliegende Nutzerauswahl bleibt");
        assertEquals(42, auswahl.heftEintrag(), "abhängiger Kontext bleibt");

        auswahl.bestaetige(INHALT);
        assertTrue(auswahl.geschuetzt(INHALT), "Klick auf markierte Zeile macht sie ausdrücklich");

        assertTrue(auswahl.waehle(HEFT, 8, DOKUMENT));
        assertFalse(auswahl.geschuetzt(HEFT), "Heftwechsel aus dem Dokument verwirft tieferen Schutz");
        auswahl.bestaetige(HEFTEINTRAG);
        assertFalse(auswahl.geschuetzt(HEFTEINTRAG), "nicht gewählte Ebene kann nicht bestätigt werden");
    }

    // ORD-R04b.4 (N2): Rückmarkierung unabhängig vom fachlichen Ursprung gesteuert
    @Test
    void seitenabgleichIstVomFachlichenUrsprungGetrennt() {
        var auswahl = ausgefuellt();
        assertFalse(auswahl.seitenabgleich(), "Seite aus dem Explorer");
        assertTrue(auswahl.waehle(SEITE, 13, DOKUMENT));
        assertTrue(auswahl.seitenabgleich());
        auswahl.sperreSeitenabgleich();
        assertFalse(auswahl.seitenabgleich());
        assertEquals(DOKUMENT, auswahl.seitenausloeser(), "Sperre verändert den Auslöser nicht");
        assertEquals(EXPLORER, auswahl.ursprung(), "Sperre verändert den Ursprung nicht");
        auswahl.erlaubeSeitenabgleich();
        assertTrue(auswahl.seitenabgleich());
        auswahl.seiteAuswahl(20);
        assertFalse(auswahl.seitenabgleich(), "Sprung aus dem Explorer löst keine Rückmarkierung aus");
        assertTrue(auswahl.waehle(BAND, 21, KOPF));
        auswahl.erlaubeSeitenabgleich();
        assertFalse(auswahl.seitenabgleich(), "ohne Seite kein Abgleich");
    }

    // ORD-R04b.4 (N3): ausgeschaltete und wieder eingeschaltete Synchronisierung
    @Test
    void ausgeschalteteSynchronisierungEntkoppeltExplorerUndDokumentbereich() {
        assertTrue(QuellenAuswahl.steuertDokument(true, true, EXPLORER));
        assertFalse(QuellenAuswahl.steuertDokument(true, false, EXPLORER), "Explorerwahl steuert nicht");
        assertTrue(QuellenAuswahl.steuertDokument(true, false, SUCHE), "Suchtreffer steuert weiterhin");
        assertFalse(QuellenAuswahl.steuertDokument(false, true, DOKUMENT));
        assertFalse(QuellenAuswahl.steuertDokument(false, true, EXPLORER), "programmgesteuerte Änderung steuert nicht");

        // ORD-NAV-04 (E7): umgeschrieben. Die Synchronisierung ist gegenüber der Begrenzung neutral (R8, T2);
        // „Zur Dokumentansicht“ übernimmt keinen Bereich mehr (S5).
        var auswahl = ausgefuellt();
        var begrenzung = new Navigationsbegrenzung();
        begrenzung.setze(HEFT, 7, "Heft VII", QuellenAuswahl.Bereich.aus(3, 25));
        // Synchronisierung aus: Wahl von Heft 8 (Seiten 30–40) ohne Sprung; die Begrenzung bleibt auf Heft VII
        assertTrue(auswahl.waehle(HEFT, 8, EXPLORER));
        assertEquals(new QuellenAuswahl.Bereich(3, 25), begrenzung.bereich(50), "Begrenzung bleibt");
        assertEquals(12, auswahl.seite(), "Seite bleibt");
        // Wieder einschalten: Rückmarkierung erlaubt, ausdrückliche Wahl bleibt nur innerhalb ihres Bereichs
        auswahl.erlaubeSeitenabgleich();
        assertTrue(auswahl.seitenabgleich());
        assertTrue(auswahl.geschuetzt(HEFT));
    }
}