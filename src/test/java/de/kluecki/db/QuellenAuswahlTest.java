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
}