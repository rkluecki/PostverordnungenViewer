package de.kluecki.db.repository;

import de.kluecki.db.model.SeitenOCRSuchtreffer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-REST-04: Blaettern ueber gefilterte Treffer (ORD-008) und Suchmuster (ORD-007/014). */
class OcrBlaetternTest {

    /** SQL-Vorfilter liefert {@code zeilen} Zeilen; jede {@code jede}-te passt fachlich (Nachfilter). */
    private static SeitenOCRRepository.ZeilenLeser bestand(int zeilen, int jede, List<int[]> abrufe) {
        return (off, lim) -> {
            abrufe.add(new int[]{off, lim});
            List<SeitenOCRSuchtreffer> l = new ArrayList<>();
            for (int i = off; i < Math.min(zeilen, off + lim); i++) {
                if (i % jede == 0) {
                    SeitenOCRSuchtreffer t = new SeitenOCRSuchtreffer();
                    t.setSeitenOCRID(i);
                    l.add(t);
                } else {
                    l.add(null);
                }
            }
            return l;
        };
    }

    @Test
    void bloeckeEnthaltenVolleTrefferzahlTrotzNachfilterUndVerlierenNichts() throws Exception {
        List<int[]> abrufe = new ArrayList<>();
        var leser = bestand(2500, 3, abrufe);   // 834 fachliche Treffer
        Set<Integer> gesehen = new HashSet<>();
        int position = 0;
        int bloecke = 0;
        boolean weitere = true;
        while (weitere) {
            var block = SeitenOCRRepository.blaettere(position, 100, new OcrSuchabbruch(), leser);
            assertTrue(block.treffer().size() == 100 || !block.weitere(), "nur der letzte Block darf kleiner sein");
            for (var t : block.treffer()) {
                assertTrue(gesehen.add(t.getSeitenOCRID()), "kein Treffer doppelt");
            }
            position = block.naechstePosition();
            weitere = block.weitere();
            bloecke++;
        }
        assertEquals(834, gesehen.size(), "kein Treffer verloren");
        assertEquals(9, bloecke);
    }

    @Test
    void vorherWurdeNachDemErstenBlockFaelschlichAbgebrochen() throws Exception {
        // frueher: SQL-Block 0..99 -> 34 Treffer < 100 -> "keine weiteren Treffer"
        var block = SeitenOCRRepository.blaettere(0, 100, new OcrSuchabbruch(), bestand(2500, 3, new ArrayList<>()));
        assertEquals(100, block.treffer().size());
        assertTrue(block.weitere());
        assertEquals(300, block.naechstePosition(), "Fortsetzung beim 101. Treffer (SQL-Zeile 300)");
    }

    @Test
    void genauBlockgrosseTrefferOhneWeitereMeldetKeineWeiteren() throws Exception {
        var block = SeitenOCRRepository.blaettere(0, 100, new OcrSuchabbruch(), bestand(100, 1, new ArrayList<>()));
        assertEquals(100, block.treffer().size());
        assertFalse(block.weitere(), "kein leerer Folgeblock");
    }

    @Test
    void keineTrefferIstEinErfolgreichesLeeresErgebnis() throws Exception {
        var block = SeitenOCRRepository.blaettere(0, 100, new OcrSuchabbruch(), bestand(0, 1, new ArrayList<>()));
        assertTrue(block.treffer().isEmpty());
        assertFalse(block.weitere());
    }

    @Test
    void abbruchZwischenDenBloeckenWirktSofort() {
        var abbruch = new OcrSuchabbruch();
        List<int[]> abrufe = new ArrayList<>();
        var leser = bestand(10_000, 1000, abrufe);
        SeitenOCRRepository.ZeilenLeser mitAbbruch = (off, lim) -> {
            var l = leser.lese(off, lim);
            abbruch.abbrechen();
            return l;
        };
        assertThrows(CancellationException.class, () -> SeitenOCRRepository.blaettere(0, 100, abbruch, mitAbbruch));
        assertEquals(1, abrufe.size(), "nach dem Abbruch kein weiterer SQL-Block");
    }

    @Test
    void sonderzeichenWerdenNurDortMaskiertWoSieTextSind() {
        assertEquals("%[[]Anm. d. Red.]%", SeitenOCRRepository.sqlMuster("[Anm. d. Red.]", "enthält"));
        assertEquals("%50[%] Porto%", SeitenOCRRepository.sqlMuster("50% Porto", "exakt"));
        assertEquals("%Post[_]amt%", SeitenOCRRepository.sqlMuster("Post_amt", "beginnt mit"));
        assertEquals("%Po_t%%", SeitenOCRRepository.sqlMuster("Po_t%", "Wildcard"), "Wildcard behaelt % und _");
        assertEquals("%[[]x%", SeitenOCRRepository.sqlMuster("[x", "Wildcard"));
        assertEquals("%[[]a]%", "%" + LikeMuster.literal("[a]") + "%");   // ] allein ist in LIKE normaler Text
    }

    @Test
    void mehrwortsucheFiltertUeberDasLaengsteWortVorStattUeberDiePhrase() {
        assertEquals("%Amtsblatt%", SeitenOCRRepository.sqlMuster("Post Amtsblatt", "enthält alle Wörter"));
        assertEquals("%[%]-Satz%", SeitenOCRRepository.sqlMuster("a %-Satz", "enthält alle Wörter"));
        assertEquals(List.of("Post", "Amtsblatt"), SeitenOCRRepository.woerter("  Post   Amtsblatt "));
    }
}
