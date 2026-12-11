package de.kluecki.db;

import de.kluecki.db.model.OcrSeitenstand.Auffaelligkeit;
import de.kluecki.db.model.OcrSeitenstand.Qualitaet;
import de.kluecki.ocr.OcrBereich;
import de.kluecki.ocr.OcrStatus;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OcrStatistikTest {
    @Test void ringHatNurEchteStatussegmenteUndDecktAuchBeiKleinemBestand360GradAb() {
        var leer = new OcrBereich(List.of());
        assertTrue(OcrStatistik.anteile(leer.statistik(), 0).isEmpty());
        var alle = Arrays.stream(OcrStatus.values()).map(s -> new OcrBereich.Seite(s.ordinal(), s.ordinal(),
                "Seite", s.ordinal(), s, Qualitaet.NICHT_BEWERTET, Auffaelligkeit.HANDSCHRIFT)).toList();
        var bestand = new OcrBereich(alle);
        var rest = OcrStatistik.anteile(bestand.statistik(), alle.size());
        assertEquals(7, rest.size());
        assertEquals(360, rest.stream().mapToDouble(OcrStatistik.Anteil::winkel).sum(), 0.0001);
        assertEquals(7, bestand.statistik().auffaellig());
        assertEquals(360, OcrStatistik.anteile(new OcrBereich(alle.subList(0, 1)).statistik(), 1).getFirst().winkel());
        assertEquals(7, bestand.statistik().qualitaet().get(Qualitaet.NICHT_BEWERTET));
    }
}
