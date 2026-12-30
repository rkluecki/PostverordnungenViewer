package de.kluecki.recherche;

import java.util.Comparator;
import java.util.List;

/**
 * Eine Zeile der gemeinsamen Trefferliste. Für OCR-Treffer ist {@code seite}, sonst {@code eintrag} gesetzt.
 * Der Text selbst wird nicht im Speicher gehalten; Fundstellen ermittelt derselbe {@link Suchkern} beim Anzeigen.
 */
public record Treffer(Herkunft herkunft, Bestand.Band band, Bestand.Eintrag eintrag, Bestand.Seitenort seite,
                      Klasse klasse, String suchgrund, String ausschnitt) {

    /** Auswählbare Suchquelle. */
    public enum Quelle {
        HEFTEINTRAEGE("Hefteinträge"), INHALTE("Inhaltseinheiten"), ABSCHNITTE("Abschnitte"), OCR("OCR-Text");

        private final String text;

        Quelle(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }
    }

    public enum Herkunft {
        HEFTEINTRAG("Hefteintrag", Quelle.HEFTEINTRAEGE),
        INHALTSEINHEIT("Inhaltseinheit", Quelle.INHALTE),
        ABSCHNITT("Abschnitt", Quelle.ABSCHNITTE),
        OCR_ORIGINAL("OCR-Original", Quelle.OCR),
        OCR_KORRIGIERT("OCR-korrigiert", Quelle.OCR);

        private final String text;
        private final Quelle quelle;

        Herkunft(String text, Quelle quelle) {
            this.text = text;
            this.quelle = quelle;
        }

        public String text() {
            return text;
        }

        public Quelle quelle() {
            return quelle;
        }
    }

    /** Klasse, Gebiet, Jahr, Band, Seite; danach eindeutig nach Herkunft und Kennung. */
    public static final Comparator<Treffer> ORDNUNG = Comparator.comparing(Treffer::klasse)
            .thenComparing(t -> t.band().gebiet(), Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
            .thenComparingInt(t -> t.band().ordnungsjahr())
            .thenComparingInt(t -> t.band().id())
            .thenComparingInt(Treffer::seitenzahl)
            .thenComparing(Treffer::herkunft)
            .thenComparingInt(Treffer::kennung);

    /** Datenbankkennung des Trefferziels; mit der Quelle zusammen eindeutig. */
    public int kennung() {
        return seite != null ? seite.ocrId() : eintrag.abschnittId() != null ? eintrag.abschnittId()
                : eintrag.inhaltId() != null ? eintrag.inhaltId() : eintrag.heftEintragId();
    }

    public int seitenzahl() {
        return seite != null ? seite.bildIndex() : eintrag.seiteVon();
    }

    public String fundort() {
        String ort = band.gebiet() + " " + band.anzeige();
        if (seite != null) {
            return ort + ", Bild " + seite.bildIndex() + (seite.logischeSeite() == null
                    || seite.logischeSeite().isBlank() ? "" : " (S. " + seite.logischeSeite() + ")");
        }
        String heft = eintrag.heftnummer() == null || eintrag.heftnummer().isBlank() ? ""
                : ", Heft " + eintrag.heftnummer();
        if (eintrag.seiteVon() <= 0) {
            return ort + heft + ", ohne Seite";
        }
        Integer bis = eintrag.seiteBis();
        return ort + heft + ", Bild " + eintrag.seiteVon()
                + (bis == null || bis <= eintrag.seiteVon() ? "" : "–" + bis);
    }

    static Treffer aus(Bestand.Eintrag e, boolean mitNotiz, Suchkern kern) {
        Suchtext text = e.suchtext(mitNotiz);
        var a = kern.werteAus(text);
        if (a == null) {
            return null;
        }
        return new Treffer(switch (e.stufe()) {
            case HEFTEINTRAG -> Herkunft.HEFTEINTRAG;
            case INHALTSEINHEIT -> Herkunft.INHALTSEINHEIT;
            case ABSCHNITT -> Herkunft.ABSCHNITT;
        }, e.band(), e, null, a.klasse(), zusatz(a, text.nurInNotiz(a.stellen()) ? " · nur in der Forschungsnotiz" : ""),
                Suchkern.ausschnitt(text.text(), a));
    }

    static Treffer aus(Bestand.Band band, Bestand.Seite s, Suchkern kern) {
        var t = kern.werteSeiteAus(s.original(), s.korrigiert());
        if (t == null) {
            return null;
        }
        boolean korrigiert = t.fassung() == Suchkern.Fassung.KORRIGIERT;
        String zusatz = t.beide() ? " · Original + korrigiert"
                : korrigiert || Suchkern.leer(s.korrigiert()) ? "" : " · nur im unkorrigierten Original";
        String grund = zusatz(t.auswertung(), zusatz);
        String ausschnitt = Suchkern.ausschnitt(Suchtext.einheitlicheZeilenenden(
                korrigiert ? s.korrigiert() : s.original()), t.auswertung());
        if (t.beide() && !t.original().suchgrund().equals(t.korrigiert().suchgrund())) {
            grund = "Korrigiert: " + zusatz(t.korrigiert(), "") + " · Original: " + zusatz(t.original(), "");
            if (t.besteKlasse() != t.korrigiert().klasse()) {
                ausschnitt = "Korrigiert: " + ausschnitt + " · Original: "
                        + Suchkern.ausschnitt(Suchtext.einheitlicheZeilenenden(s.original()), t.original());
            }
        }
        return new Treffer(korrigiert ? Herkunft.OCR_KORRIGIERT : Herkunft.OCR_ORIGINAL, band, null, s.ort(),
                t.besteKlasse(), grund, ausschnitt);
    }

    /** Beim Nachladen dieselbe Seitenprüfung wie in der Liste, auch für NICHT in der anderen Fassung. */
    public List<Fundstelle> ocrFundstellen(Suchkern kern, String original, String korrigiert) {
        var t = kern.werteSeiteAus(original, korrigiert);
        if (t == null) return List.of();
        var anzeige = herkunft == Herkunft.OCR_KORRIGIERT ? t.korrigiert() : t.original();
        return anzeige == null ? List.of() : anzeige.stellen();
    }

    private static String zusatz(Suchkern.Auswertung a, String zusatz) {
        return a.suchgrund() + zusatz + (a.ausschlussVermutet()
                ? " · ausgeschlossenes Wort möglicherweise vorhanden (Trennung vermutet)" : "");
    }
}
