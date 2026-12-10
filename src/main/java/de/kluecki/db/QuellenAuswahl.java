package de.kluecki.db;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.function.Function;
import java.util.List;
import java.util.Objects;

/** Auswahl im JavaFX-Thread. IDs bleiben auch beim Austausch geladener Objekte stabil. */
final class QuellenAuswahl {
    enum Ebene { GEBIET, BAND, HEFT, HEFTEINTRAG, INHALT, SEITE }
    enum Ursprung { KOPF, EXPLORER, DOKUMENT, SUCHE }

    enum Ansicht {
        DOKUMENT("Dokument"), BEIDE("Dokument + OCR"), OCR("OCR");

        private final String text;

        Ansicht(String text) {
            this.text = text;
        }

        String text() {
            return text;
        }

        <T> List<T> sichtbareBereiche(T dokument, T ocr) {
            return switch (this) {
                case DOKUMENT -> List.of(dokument);
                case BEIDE -> List.of(dokument, ocr);
                case OCR -> List.of(ocr);
            };
        }
    }

    private final EnumMap<Ebene, Object> werte = new EnumMap<>(Ebene.class);
    private Ursprung ursprung;
    private Ursprung seitenausloeser;

    boolean waehle(Ebene ebene, Object wert, Ursprung quelle) {
        if (wert != null && switch (ebene) {
            case GEBIET -> false;
            case BAND -> gebiet() == null;
            case HEFT, SEITE -> band() == null;
            case HEFTEINTRAG -> heft() == null;
            case INHALT -> heftEintrag() == null;
        }) return false;
        if (Objects.equals(werte.get(ebene), wert)) return false;

        if (wert == null) werte.remove(ebene);
        else werte.put(ebene, wert);
        for (Ebene abh : Ebene.values()) {
            if (abh.ordinal() > ebene.ordinal() && (abh != Ebene.SEITE || ebene.ordinal() < Ebene.HEFT.ordinal())) {
                werte.remove(abh);
                if (abh == Ebene.SEITE) seitenausloeser = null;
            }
        }
        if (ebene == Ebene.SEITE) seitenausloeser = quelle;
        else ursprung = quelle;
        return true;
    }

    String gebiet() { return (String) werte.get(Ebene.GEBIET); }
    Integer band() { return (Integer) werte.get(Ebene.BAND); }
    Integer heft() { return (Integer) werte.get(Ebene.HEFT); }
    Integer heftEintrag() { return (Integer) werte.get(Ebene.HEFTEINTRAG); }
    Integer inhalt() { return (Integer) werte.get(Ebene.INHALT); }
    Integer seite() { return (Integer) werte.get(Ebene.SEITE); }
    Ursprung ursprung() { return ursprung; }
    Ursprung seitenausloeser() { return seitenausloeser; }

    static int logischesSprungziel(String eingabe, List<Path> bilder, Function<String, String> dateinameZuSeite) {
        if (eingabe == null || eingabe.isBlank() || bilder.isEmpty()) return -1;
        String dateiname = dateinameZuSeite.apply(eingabe.strip());
        if (dateiname == null || dateiname.isBlank()) return -1;
        for (int i = 0; i < bilder.size(); i++) {
            if (bilder.get(i).getFileName().toString().equalsIgnoreCase(dateiname)) return i;
        }
        return -1;
    }

    static int sprungziel(int index, int schritt, int von, int bis, int seitenzahl) {
        int start = Math.max(1, von) - 1;
        int ende = Math.min(seitenzahl, bis) - 1;
        if (index < 0 || start > ende || (schritt < 0 && index < start) || (schritt > 0 && index > ende)) {
            return -1;
        }
        return (int) Math.clamp((long) index + schritt, start, ende);
    }
}