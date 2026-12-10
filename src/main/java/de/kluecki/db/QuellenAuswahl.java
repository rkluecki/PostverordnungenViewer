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
    private final EnumMap<Ebene, Bereich> grenzen = new EnumMap<>(Ebene.class);
    private Ursprung ursprung;

    record Bereich(int von, int bis) {
        static Bereich aus(Integer von, Integer bis) {
            return von == null || von <= 0 ? null : new Bereich(von, bis == null ? von : Math.max(von, bis));
        }
    }

    void begrenze(Ebene ebene, Bereich bereich) {
        grenzen.keySet().removeIf(tiefe -> tiefe.ordinal() >= ebene.ordinal());
        if (bereich != null) grenzen.put(ebene, bereich);
    }

    /** Aktualisiert eine Elternposition, ohne eine ausdrücklich gesetzte tiefere Grenze zu löschen. */
    void aktualisiereGrenze(Ebene ebene, Bereich bereich) {
        if (bereich == null) grenzen.remove(ebene);
        else grenzen.put(ebene, bereich);
    }

    Bereich navigationsbereich(int bildzahl) {
        for (Ebene ebene : List.of(Ebene.INHALT, Ebene.HEFTEINTRAG, Ebene.HEFT)) {
            if (grenzen.containsKey(ebene)) return grenzen.get(ebene);
        }
        return new Bereich(1, bildzahl);
    }

    static <T> T eindeutigerSeitentreffer(List<T> liste, int seite,
            Function<T, Integer> von, Function<T, Integer> bis) {
        T treffer = null;
        for (T zeile : liste) {
            Bereich bereich = Bereich.aus(von.apply(zeile), bis.apply(zeile));
            if (bereich == null || seite < bereich.von() || seite > bereich.bis()) continue;
            if (treffer != null) return null;
            treffer = zeile;
        }
        return treffer;
    }

    /**
     * ORD-R04b.4 (F1): Eine geschützte Auswahl bleibt markiert, solange ihr Bereich die Seite enthält.
     * Sonst gilt die eindeutige Zuordnung; mehrdeutige oder fehlende Treffer ergeben keine Markierung.
     */
    static <T> T markierungsziel(List<T> liste, T aktuell, boolean geschuetzt, int seite,
            Function<T, Integer> von, Function<T, Integer> bis) {
        if (geschuetzt && aktuell != null && liste.contains(aktuell)) {
            Bereich bereich = Bereich.aus(von.apply(aktuell), bis.apply(aktuell));
            if (bereich != null && seite >= bereich.von() && seite <= bereich.bis()) return aktuell;
        }
        return eindeutigerSeitentreffer(liste, seite, von, bis);
    }

    private static final List<Ebene> FACHEBENEN = List.of(Ebene.HEFT, Ebene.HEFTEINTRAG, Ebene.INHALT);
    /** Ebenen, die der Nutzer ausdrücklich gewählt hat (Explorer, Suche), im Unterschied zu Dokumentmarkierungen. */
    private final java.util.EnumSet<Ebene> ausdruecklich = java.util.EnumSet.noneOf(Ebene.class);
    private Ursprung seitenausloeser;
    /** ORD-R04b.4 (N2): Steuert die Rückmarkierung aus der Dokumentseite, unabhängig vom fachlichen Ursprung. */
    private boolean seitenabgleich;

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
                if (abh == Ebene.SEITE) {
                    seitenausloeser = null;
                    seitenabgleich = false;
                }
            }
        }
        if (ebene == Ebene.SEITE) {
            seitenausloeser = quelle;
            seitenabgleich = quelle == Ursprung.DOKUMENT;
        } else {
            ursprung = quelle;
            ausdruecklich.removeIf(tiefe -> tiefe.ordinal() >= ebene.ordinal());
            if (wert != null && quelle != Ursprung.DOKUMENT && FACHEBENEN.contains(ebene)) ausdruecklich.add(ebene);
        }
        return true;
    }

    /**
     * ORD-R04b.4 (N3): Nur eine Nutzerauswahl steuert Dokumentseite und Navigationsgrenze, und nur bei
     * eingeschalteter Synchronisierung oder als Suchtreffer. Programmgesteuerte Markierungen steuern nie.
     */
    static boolean steuertDokument(boolean nutzeraktion, boolean synchron, Ursprung ursprung) {
        return nutzeraktion && (synchron || ursprung == Ursprung.SUCHE);
    }

    /** Erneute Nutzerbestätigung einer bereits gewählten Zeile (z. B. Klick auf die markierte Zeile). */
    void bestaetige(Ebene ebene) {
        if (FACHEBENEN.contains(ebene) && werte.containsKey(ebene)) ausdruecklich.add(ebene);
    }

    /** Geschützt ist eine Ebene, wenn sie selbst oder eine tiefere Ebene ausdrücklich gewählt ist. */
    boolean geschuetzt(Ebene ebene) {
        return ausdruecklich.stream().anyMatch(tiefe -> tiefe.ordinal() >= ebene.ordinal());
    }

    void sperreSeitenabgleich() {
        seitenabgleich = false;
    }

    void erlaubeSeitenabgleich() {
        seitenabgleich = werte.containsKey(Ebene.SEITE);
    }

    boolean seitenabgleich() {
        return seitenabgleich;
    }

    void seiteAuswahl(int seite) {
        if (band() == null) return;
        werte.put(Ebene.SEITE, seite);
        seitenausloeser = ursprung;
        seitenabgleich = false;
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