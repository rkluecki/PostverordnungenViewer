package de.kluecki.ocr;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-REST-04 (ORD-008): Trefferzaehlung und Blaettern im OCR-Suchdialog. */
class OcrSuchnavigationTest {

    @Test
    void weiterUndZurueckFuehrenZuDenGemerktenPositionenUndKonsistentenTreffernummern() {
        var erste = OcrSucheDialog.Suchanfrage.erste("könig", "exakt", "aktueller Band", null, null);
        assertEquals("Treffer 1-1000 für: könig | Bereich: aktueller Band | Suchart: exakt", erste.status(1000));
        assertTrue(erste.vorherige().isEmpty());

        var angezeigt1 = erste.mitErgebnis(2741);            // 1000 Treffer reichten bis SQL-Zeile 2741
        var zweite = angezeigt1.weiter(1000);
        assertEquals(2741, zweite.position());
        assertEquals(1000, zweite.offset());
        assertEquals(List.of(0), zweite.vorherige());
        assertEquals("Treffer 1001-1500 für: könig | Bereich: aktueller Band | Suchart: exakt", zweite.status(500));

        var dritte = zweite.mitErgebnis(5100).weiter(1000);
        assertEquals(5100, dritte.position());
        assertEquals(List.of(0, 2741), dritte.vorherige());

        var zurueck = dritte.mitErgebnis(9000).zurueck(1000);
        assertEquals(2741, zurueck.position());
        assertEquals(1000, zurueck.offset());
        assertEquals(List.of(0), zurueck.vorherige());

        var anfang = zurueck.zurueck(1000);
        assertEquals(0, anfang.position());
        assertEquals(0, anfang.offset());
        assertTrue(anfang.vorherige().isEmpty());
    }

    @Test
    void keineTrefferUndKeineWeiterenTrefferWerdenUnterschieden() {
        var erste = OcrSucheDialog.Suchanfrage.erste("x", "enthält", "alle Gebiete", null, null);
        assertTrue(erste.status(0).startsWith("Keine Treffer für: x"));
        assertTrue(erste.mitErgebnis(10).weiter(1000).status(0).startsWith("Keine weiteren Treffer ab Treffer 1001"));
    }
}
