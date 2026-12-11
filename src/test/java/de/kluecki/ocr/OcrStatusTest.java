package de.kluecki.ocr;

import de.kluecki.db.model.OcrSeitenstand.Auffaelligkeit;
import de.kluecki.db.model.OcrSeitenstand.Bewertung;
import de.kluecki.db.model.OcrSeitenstand.Qualitaet;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.kluecki.ocr.OcrStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class OcrStatusTest {
    @Test
    void prioritaetenUndAlleGruppenSindEindeutig() {
        assertEquals(OHNE_OCR, ermittle(false, null, null, null, false));
        assertEquals(OHNE_OCR, ermittle(true, " \n", null, null, false));
        assertEquals(OFFEN, ermittle(true, "Original", null, null, false));
        for (int i = 1; i <= 6; i++) {
            assertEquals(IN_BEARBEITUNG, ermittle(true, "Original", "Altfassung " + i, "korrigiert", false));
        }
        assertEquals(IN_BEARBEITUNG, ermittle(true, "", "", "leer", false));
        assertEquals(IN_BEARBEITUNG, ermittle(true, "", "Text", "unbekannt", true));
        assertEquals(IN_BEARBEITUNG, ermittle(true, "", null, "leer", true));
        assertEquals(NACHPRUEFEN, ermittle(true, "", "", "pruefen", true));
        assertEquals(ABGESCHLOSSEN_KORRIGIERT, ermittle(true, "", "Text", "korrigiert", true));
        assertEquals(ABGESCHLOSSEN_OHNE_AENDERUNG, ermittle(true, "Original", null, "geprueft", true));
        assertEquals(ABGESCHLOSSEN_OHNE_AENDERUNG, ermittle(true, "Original", "Original", "geprueft", true));
        assertEquals(ABGESCHLOSSEN_KEIN_TEXT, ermittle(true, "", "", "leer", true));
    }

    @Test
    void mappingReihenfolgeHeftgrenzenUndGetrennteStatistiken() {
        var seiten = List.of(
                seite(90, 1, OHNE_OCR, null, Auffaelligkeit.NICHT_BEURTEILT),
                seite(75, 2, OFFEN, Qualitaet.NICHT_BEWERTET, Auffaelligkeit.KEINE),
                seite(3, 3, IN_BEARBEITUNG, Qualitaet.GUT, Auffaelligkeit.HANDSCHRIFT),
                seite(52, 4, NACHPRUEFEN, Qualitaet.SCHLECHT, Auffaelligkeit.SONSTIGES),
                seite(9, 5, ABGESCHLOSSEN_KORRIGIERT, Qualitaet.NICHT_BEWERTET, Auffaelligkeit.KEINE),
                seite(2, 6, ABGESCHLOSSEN_OHNE_AENDERUNG, Qualitaet.MITTEL, Auffaelligkeit.KEINE),
                seite(35, 7, ABGESCHLOSSEN_KEIN_TEXT, null, Auffaelligkeit.NICHT_BEURTEILT));
        var band = new OcrBereich(seiten);
        assertEquals(seiten, band.filter(Filter.ALLE));
        var heft = band.heft(75, 9);
        assertEquals(List.of(75, 3, 52, 9), heft.seiten().stream().map(OcrBereich.Seite::mappingId).toList());
        assertThrows(IllegalArgumentException.class, () -> band.heft(9, 75));
        assertThrows(IllegalArgumentException.class, () -> band.heft(75, 42));
        assertEquals(7, band.statistik().status().values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(2, band.statistik().auffaellig());
        assertEquals(2, band.statistik().qualitaet().get(Qualitaet.NICHT_BEWERTET));
        assertEquals(5, band.statistik().qualitaet().values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(3, band.filter(Filter.OFFEN).size());
        assertEquals(3, band.filter(Filter.ABGESCHLOSSEN).size());
        assertEquals(2, band.filter(Filter.AUFFAELLIG).size());
        assertEquals(1, band.filter(Filter.OHNE_OCR).size());
    }

    @Test
    void sonstigesErfordertBemerkungUndKeineAuffaelligkeitIstEinEigenstaendigerWert() {
        assertNotEquals(Bewertung.LEER, new Bewertung(Qualitaet.NICHT_BEWERTET, Auffaelligkeit.KEINE, null));
        assertThrows(IllegalArgumentException.class,
                () -> new Bewertung(Qualitaet.NICHT_BEWERTET, Auffaelligkeit.SONSTIGES, " \t\n"));
        assertEquals(1000, new Bewertung(Qualitaet.GUT, Auffaelligkeit.SONSTIGES, "ä".repeat(1000)).bemerkung().length());
    }

    private static OcrBereich.Seite seite(int mapping, int position, OcrStatus status,
                                          Qualitaet qualitaet, Auffaelligkeit auffaelligkeit) {
        return new OcrBereich.Seite(mapping, position, position + ".jpg", mapping, status, qualitaet, auffaelligkeit);
    }
}
