package de.kluecki.ocr;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-DATA-01b: eindeutige Zuordnung erwarteter Bilddateien zum Seitenmapping im Download-Pfad. */
class DownloadZuordnungTest {

    private static OcrDownloadService.SeitenMappingInfo m(int index, String datei) {
        return new OcrDownloadService.SeitenMappingInfo(index, datei, String.valueOf(index));
    }

    @Test
    void eindeutigeJpgZuordnung() {
        OcrDownloadService.Zuordnung z = OcrDownloadService.ordneZu(
                List.of(m(1, "6926068.jpg"), m(2, "6926069.jpg"), m(3, "6926070.jpg")), "6926069");
        assertTrue(z.eindeutig());
        assertEquals(2, z.info().bildIndex());
        assertNull(z.problem());
    }

    @Test
    void jpegWirdGefundenAberNichtMitJpgGleichgesetzt() {
        OcrDownloadService.Zuordnung nurJpeg = OcrDownloadService.ordneZu(List.of(m(4, "7484511.jpeg")), "7484511");
        assertTrue(nurJpeg.eindeutig(), "einzige Datei mit Endung .jpeg");
        assertEquals("7484511.jpeg", nurJpeg.info().dateiname());

        OcrDownloadService.Zuordnung beide = OcrDownloadService.ordneZu(
                List.of(m(24, "6926069.jpeg"), m(25, "6926069.jpg")), "6926069");
        assertFalse(beide.eindeutig(), ".jpg und .jpeg sind verschiedene Dateien");
        assertNull(beide.info());
        assertTrue(beide.problem().contains("mehrdeutig"), beide.problem());
    }

    @Test
    void doppelterMappingEintragWirdAbgewiesen() {
        // Band-126-Muster: dieselbe Datei auf BildIndex 24 und 25
        OcrDownloadService.Zuordnung z = OcrDownloadService.ordneZu(
                List.of(m(24, "6926069.jpg"), m(25, "6926069.jpg")), "6926069");
        assertFalse(z.eindeutig());
        assertNull(z.info(), "kein erster Treffer gewinnt");
        assertTrue(z.problem().contains("6926069.jpg@24") && z.problem().contains("6926069.jpg@25"), z.problem());
    }

    @Test
    void fehlendeZuordnungIstKontrolliertOhneNull() {
        OcrDownloadService.Zuordnung z = OcrDownloadService.ordneZu(List.of(m(1, "a.jpg"), m(2, null), m(3, " ")), "7484511");
        assertFalse(z.eindeutig());
        assertNull(z.info());
        assertTrue(z.problem().startsWith("kein Eintrag"), z.problem());
        assertFalse(OcrDownloadService.ordneZu(null, "x").eindeutig());
        assertFalse(OcrDownloadService.ordneZu(List.of(m(1, ".jpg")), " ").eindeutig(), "leerer Stamm");
    }

    @Test
    void identitaetsregelAusSec02_GrossKleinUndRandleerraum() {
        assertTrue(OcrDownloadService.ordneZu(List.of(m(7, " SEITE-007.JPG")), "seite-007").eindeutig());
        assertFalse(OcrDownloadService.ordneZu(List.of(m(7, "seite-0071.jpg")), "seite-007").eindeutig(),
                "kein Praefixtreffer");
        assertFalse(OcrDownloadService.ordneZu(List.of(m(7, "seite-007.png")), "seite-007").eindeutig(),
                "nur .jpg/.jpeg");
        // Gross-/Kleinvariante derselben Datei neben dem Original: mehrdeutig
        assertFalse(OcrDownloadService.ordneZu(List.of(m(1, "x.jpg"), m(2, "X.JPG")), "x").eindeutig());
    }
}
