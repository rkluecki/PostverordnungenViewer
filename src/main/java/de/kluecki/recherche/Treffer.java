package de.kluecki.recherche;

import java.util.Comparator;
import java.util.List;

/**
 * Eine Zeile der gemeinsamen Trefferliste. Für OCR-Treffer ist {@code seite}, sonst {@code eintrag} gesetzt.
 * Der Text selbst wird nicht im Speicher gehalten; Fundstellen ermittelt derselbe {@link Suchkern} beim Anzeigen.
 */
public record Treffer(Herkunft herkunft, Bestand.Band band, Bestand.Eintrag eintrag, Bestand.Seitenort seite,
                      Klasse klasse, int abweichungen, String suchgrund, String ausschnitt) {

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

    /** Klasse, Abweichungen, Gebiet, Jahr, Band, Seite; danach eindeutig nach Herkunft und Kennung. */
    public static final Comparator<Treffer> ORDNUNG = Comparator.comparing(Treffer::klasse)
            .thenComparingInt(Treffer::abweichungen)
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

    /** Auswertung eines erfassten Eintrags für die Anzeige oder {@code null}. */
    public Suchkern.Auswertung eintragsauswertung(Suchkern kern, Suchtext text) {
        try {
            return kern.werteAus(text, eintrag.zeitraum());
        } catch (RegulaererAusdruck.Rechengrenze e) {
            return null;
        }
    }

    static Treffer aus(Bestand.Eintrag e, boolean mitNotiz, Suchkern kern) {
        Suchtext text = e.suchtext(mitNotiz);
        var a = kern.werteAus(text, e.zeitraum());
        if (a == null) {
            return null;
        }
        return new Treffer(switch (e.stufe()) {
            case HEFTEINTRAG -> Herkunft.HEFTEINTRAG;
            case INHALTSEINHEIT -> Herkunft.INHALTSEINHEIT;
            case ABSCHNITT -> Herkunft.ABSCHNITT;
        }, e.band(), e, null, a.klasse(), a.abweichungen(), zusatz(a, text.nurInNotiz(a.stellen()) ? " · nur in der Forschungsnotiz" : ""),
                Suchkern.ausschnitt(text.text(), a));
    }

    static Treffer aus(Bestand.Band band, Bestand.Seite s, Suchkern kern) {
        return aus(band, s, kern.werteSeiteAus(s.original(), s.korrigiert(), band.zeitraum()));
    }

    static Treffer aus(Bestand.Band band, Bestand.Seite s, Suchkern.Seitentext text, Suchkern kern) {
        return aus(band, s, kern.werteSeiteAus(text, band.zeitraum()));
    }

    private static Treffer aus(Bestand.Band band, Bestand.Seite s, Suchkern.Seitentreffer t) {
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
            if (t.beste() != t.korrigiert()) {
                ausschnitt = "Korrigiert: " + ausschnitt + " · Original: "
                        + Suchkern.ausschnitt(Suchtext.einheitlicheZeilenenden(s.original()), t.original());
            }
        }
        return new Treffer(korrigiert ? Herkunft.OCR_KORRIGIERT : Herkunft.OCR_ORIGINAL, band, null, s.ort(),
                t.beste().klasse(), t.beste().abweichungen(), grund, ausschnitt);
    }

    /** Beim Nachladen dieselbe Seitenprüfung wie in der Liste, auch für NICHT in der anderen Fassung. */
    public List<Fundstelle> ocrFundstellen(Suchkern kern, String original, String korrigiert) {
        var anzeige = ocrAuswertung(kern, original, korrigiert);
        return anzeige == null ? List.of() : anzeige.stellen();
    }

    /** Auswertung der angezeigten Fassung oder {@code null}. */
    public Suchkern.Auswertung ocrAuswertung(Suchkern kern, String original, String korrigiert) {
        Suchkern.Seitentreffer t;
        try {
            t = kern.werteSeiteAus(original, korrigiert, band.zeitraum());
        } catch (RegulaererAusdruck.Rechengrenze e) {
            return null;   // Anzeige ohne Markierung
        }
        return t == null ? null : herkunft == Herkunft.OCR_KORRIGIERT ? t.korrigiert() : t.original();
    }

    private static String zusatz(Suchkern.Auswertung a, String zusatz) {
        return a.suchgrund() + zusatz + (a.ausschluss() == null ? ""
                : " · ausgeschlossenes Wort möglicherweise vorhanden (" + switch (a.ausschluss()) {
                    case NAEHERUNG -> "nur ähnliche Schreibung";
                    case VARIANTE -> "Variante zeitlich nicht gesichert oder unsicher getrennt";
                    default -> Klasse.VERMUTET.text();
                } + ")");
    }
}
