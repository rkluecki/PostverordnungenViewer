package de.kluecki.ocr;

import de.kluecki.db.model.OcrSeitenstand.Auffaelligkeit;
import de.kluecki.db.model.OcrSeitenstand.Qualitaet;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public record OcrBereich(List<Seite> seiten) {
    public OcrBereich {
        seiten = List.copyOf(seiten);
    }

    public record Seite(int mappingId, int bildIndex, String dateiname, Integer ocrId, OcrStatus status,
                        Qualitaet qualitaet, Auffaelligkeit auffaelligkeit, String bemerkung,
                        LocalDateTime bearbeitetAm, LocalDateTime geprueftAm) {
        public Seite(int mappingId, int bildIndex, String dateiname, Integer ocrId, OcrStatus status,
                     Qualitaet qualitaet, Auffaelligkeit auffaelligkeit) {
            this(mappingId, bildIndex, dateiname, ocrId, status, qualitaet, auffaelligkeit, null, null, null);
        }
    }

    public static LocalDateTime letzteAenderung(LocalDateTime ocr, LocalDateTime bewertung) {
        return ocr == null || bewertung != null && bewertung.isAfter(ocr) ? bewertung : ocr;
    }

    public record Statistik(Map<OcrStatus, Integer> status, Map<Qualitaet, Integer> qualitaet, int auffaellig) {}

    /** Qualität bezieht sich auf Seiten im Bereich mit nicht leerem Original-OCR. */
    public Statistik statistik() {
        var status = new EnumMap<OcrStatus, Integer>(OcrStatus.class);
        var qualitaet = new EnumMap<Qualitaet, Integer>(Qualitaet.class);
        for (var gruppe : OcrStatus.values()) status.put(gruppe, 0);
        for (var wert : Qualitaet.values()) qualitaet.put(wert, 0);
        int auffaellig = 0;
        for (Seite seite : seiten) {
            status.merge(seite.status(), 1, Integer::sum);
            if (seite.qualitaet() != null) qualitaet.merge(seite.qualitaet(), 1, Integer::sum);
            if (seite.auffaelligkeit().auffaellig()) auffaellig++;
        }
        return new Statistik(Map.copyOf(status), Map.copyOf(qualitaet), auffaellig);
    }

    public List<Seite> filter(OcrStatus.Filter filter) {
        return seiten.stream().filter(s -> filter.passt(s.status(), s.auffaelligkeit().auffaellig())).toList();
    }

    /** Grenzen sind Identitäten. Die Liste liegt in der tatsächlichen Seitenreihenfolge vor. */
    public OcrBereich heft(int von, int bis) {
        int start = position(von);
        int ende = position(bis);
        if (start < 0 || ende < start) {
            throw new IllegalArgumentException("Die Heftgrenzen sind im Band nicht eindeutig auflösbar.");
        }
        return new OcrBereich(seiten.subList(start, ende + 1));
    }

    private int position(int mappingId) {
        for (int i = 0; i < seiten.size(); i++) {
            if (seiten.get(i).mappingId() == mappingId) return i;
        }
        return -1;
    }
}
