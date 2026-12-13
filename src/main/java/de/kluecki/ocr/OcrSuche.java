package de.kluecki.ocr;

import de.kluecki.db.repository.OcrSuchabbruch;
import de.kluecki.db.repository.SeitenOCRRepository;

import java.util.ArrayList;
import java.util.List;

import static de.kluecki.ordinata.security.OcrGebietssuche.MAX_SUCHWOERTER;

/**
 * ORD-R05.2: Suchablauf der Volltextsuche, unverändert aus dem bisherigen {@code OcrSucheDialog} übernommen
 * (Bereiche, Sucharten, Trefferblöcke nach ORD-REST-04). Neu ist nur E4: Der Jahrbereich gilt auch für
 * „alle Gebiete“; beim „aktuellen Band“ entfällt er ausdrücklich, statt stillschweigend ignoriert zu werden.
 */
public final class OcrSuche {

    public static final int TREFFER_PRO_SEITE = 1000;
    public static final String BAND = "aktueller Band";
    public static final String GEBIET = "aktuelles Gebiet";
    public static final String ALLE_GEBIETE = "alle Gebiete";
    public static final List<String> BEREICHE = List.of(BAND, GEBIET, ALLE_GEBIETE);
    public static final List<String> SUCHARTEN = List.of(
            "enthält", "enthält alle Wörter", "exakt", "beginnt mit", "endet mit", "Wildcard");

    public static final String GRENZHINWEIS = "Die Suche „enthält alle Wörter“ ist auf höchstens "
            + MAX_SUCHWOERTER + " Suchteile begrenzt.";

    public static boolean zuVieleSuchteile(String begriff, String art) {
        return "enthält alle Wörter".equals(art) && begriff.trim().split("\\s+").length > MAX_SUCHWOERTER;
    }

    private OcrSuche() {
    }

    /** Der Jahrbereich wirkt in den Bereichen „aktuelles Gebiet“ und „alle Gebiete“. */
    public static boolean mitJahrbereich(String bereich) {
        return !BAND.equals(bereich);
    }

    public static SeitenOCRRepository.Trefferblock suche(SeitenOCRRepository repository, Anfrage anfrage,
                                                         int bandId, String gebiet, String bandAnzeige,
                                                         OcrSuchabbruch abbruch) {
        if (zuVieleSuchteile(anfrage.begriff(), anfrage.art())) {
            throw new IllegalArgumentException(GRENZHINWEIS);
        }
        return switch (anfrage.bereich()) {
            case GEBIET -> repository.sucheOcrTextImGebietBlock(gebiet, anfrage.begriff(), anfrage.art(),
                    anfrage.jahrVon(), anfrage.jahrBis(), anfrage.position(), TREFFER_PRO_SEITE, abbruch);
            case ALLE_GEBIETE -> repository.sucheOcrTextAlleGebieteBlock(anfrage.begriff(), anfrage.art(),
                    anfrage.jahrVon(), anfrage.jahrBis(), anfrage.position(), TREFFER_PRO_SEITE, abbruch);
            default -> {
                var block = repository.sucheOcrTextBlock(bandId, anfrage.begriff(), anfrage.art(),
                        anfrage.position(), TREFFER_PRO_SEITE, abbruch);
                for (var t : block.treffer()) {
                    t.setGebiet(gebiet);
                    t.setBandAnzeige(bandAnzeige);
                }
                yield block;
            }
        };
    }

    /**
     * ORD-REST-04 (ORD-008): {@code position} ist die SQL-Fortsetzungsposition des angezeigten Blocks,
     * {@code offset} die Zahl der gefilterten Treffer davor (Anzeige "Treffer x-y"), {@code vorherige} die
     * Startpositionen der vorherigen Bloecke; {@code naechste} die Fortsetzung nach dem angezeigten Block.
     */
    public record Anfrage(String begriff, String art, String bereich, Integer jahrVon, Integer jahrBis,
                          int position, int offset, List<Integer> vorherige, int naechste) {

        public static Anfrage erste(String begriff, String art, String bereich, Integer jahrVon, Integer jahrBis) {
            boolean jahre = mitJahrbereich(bereich);
            return new Anfrage(begriff, art, bereich, jahre ? jahrVon : null, jahre ? jahrBis : null,
                    0, 0, List.of(), 0);
        }

        public Anfrage mitErgebnis(int naechstePosition) {
            return new Anfrage(begriff, art, bereich, jahrVon, jahrBis, position, offset, vorherige, naechstePosition);
        }

        public Anfrage weiter(int blockgroesse) {
            List<Integer> v = new ArrayList<>(vorherige);
            v.add(position);
            return new Anfrage(begriff, art, bereich, jahrVon, jahrBis, naechste, offset + blockgroesse,
                    List.copyOf(v), naechste);
        }

        public Anfrage zurueck(int blockgroesse) {
            List<Integer> v = new ArrayList<>(vorherige);
            int start = v.remove(v.size() - 1);
            return new Anfrage(begriff, art, bereich, jahrVon, jahrBis, start, Math.max(0, offset - blockgroesse),
                    List.copyOf(v), start);
        }

        public String status(int anzahl) {
            String zusatz = begriff + " | Bereich: " + bereich + " | Suchart: " + art + jahrbereich();
            if (anzahl == 0) {
                return offset == 0 ? "Keine Treffer für: " + zusatz
                        : "Keine weiteren Treffer ab Treffer " + (offset + 1) + " für: " + zusatz;
            }
            return "Treffer " + (offset + 1) + "-" + (offset + anzahl) + " für: " + zusatz;
        }

        private String jahrbereich() {
            if (jahrVon == null && jahrBis == null) {
                return "";
            }
            return " | Jahre: " + (jahrVon == null ? "…" : jahrVon) + "–" + (jahrBis == null ? "…" : jahrBis);
        }
    }
}
