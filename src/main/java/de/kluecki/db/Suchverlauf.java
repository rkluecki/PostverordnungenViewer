package de.kluecki.db;

import de.kluecki.recherche.Treffer;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * ORD-172: die letzten {@value #MAX_EINTRAEGE} Suchanfragen mit allen Sucheinstellungen, neueste zuerst. Liegt nur
 * im lokalen Fensterzustand des Benutzerprofils (Entscheidung S6), nie in der Datenbank.
 */
final class Suchverlauf {
    static final int MAX_EINTRAEGE = 50;
    /** Längere Eingaben werden gesucht, aber nicht gemerkt; das begrenzt die Zustandsdatei. */
    static final int MAX_LAENGE = 2000;
    static final String NICHT_BEENDET = "nicht abgeschlossen";

    /**
     * Sucheinstellungen, wie sie in der Oberfläche stehen.
     *
     * @param gebiet         nur beim Suchbereich „Gebiet“, sonst leer
     * @param variantendatei Prüfsumme der geladenen Variantendatei oder leer; nur mit ihr gelten die {@code orte}
     */
    record Einstellungen(String eingabe, boolean regulaer, Set<Treffer.Quelle> quellen,
                         Recherchearbeitsplatz.Suchbereich bereich, String gebiet, String von, String bis,
                         boolean ganzesWort, boolean vermutete, boolean notizen, int toleranz, boolean varianten,
                         String variantendatei, Map<String, Integer> orte) {
        Einstellungen {
            quellen = Set.copyOf(quellen);
            orte = Map.copyOf(orte);
        }
    }

    /** @param ergebnis Zustand des letzten Laufs mit diesen Einstellungen, zum Beispiel „14 Treffer“ */
    record Eintrag(LocalDateTime zeit, String ergebnis, Einstellungen einstellungen) {
    }

    private List<Eintrag> eintraege = List.of();
    /** Schreibt den Verlauf sofort weg; {@code false}, wenn das nicht gelang. */
    private Predicate<List<Eintrag>> ablage = liste -> true;

    void verbinde(List<Eintrag> gespeichert, Predicate<List<Eintrag>> ablage) {
        this.eintraege = List.copyOf(gespeichert);
        this.ablage = ablage;
    }

    List<Eintrag> eintraege() {
        return eintraege;
    }

    /** Gleiche Einstellungen stehen nur einmal im Verlauf, an der Stelle des letzten Laufs. */
    void merke(Einstellungen e, String ergebnis) {
        if (e.eingabe().length() > MAX_LAENGE) {
            return;
        }
        List<Eintrag> neu = new ArrayList<>(List.of(
                new Eintrag(LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS), ergebnis, e)));
        eintraege.stream().filter(x -> !x.einstellungen().equals(e)).limit(MAX_EINTRAEGE - 1).forEach(neu::add);
        eintraege = List.copyOf(neu);
        ablage.test(eintraege);
    }

    /** Trägt das Ergebnis nach; nach dem Löschen während eines Laufs entsteht kein neuer Eintrag. */
    void ergaenze(Einstellungen e, String ergebnis) {
        if (eintraege.stream().anyMatch(x -> x.einstellungen().equals(e))) {
            merke(e, ergebnis);
        }
    }

    boolean loesche() {
        eintraege = List.of();
        return ablage.test(eintraege);
    }

    // ---------------------------------------------------------------- Ablageform

    /** Ein Eintrag je Zeile, Felder durch Tabulator getrennt und einzeln maskiert. */
    static String alsText(List<Eintrag> liste) {
        List<String> zeilen = new ArrayList<>();
        for (Eintrag x : liste) {
            Einstellungen e = x.einstellungen();
            List<String> orte = new ArrayList<>();
            new TreeMap<>(e.orte()).forEach((wort, id) -> orte.add(id + "=" + wort));
            zeilen.add(String.join("\t", List.of(x.zeit().toString(), maskiere(x.ergebnis()), maskiere(e.eingabe()),
                    "" + e.regulaer(), String.join(",", e.quellen().stream().map(Enum::name).sorted().toList()),
                    e.bereich().name(), maskiere(e.gebiet()), maskiere(e.von()), maskiere(e.bis()), "" + e.ganzesWort(),
                    "" + e.vermutete(), "" + e.notizen(), "" + e.toleranz(), "" + e.varianten(),
                    maskiere(e.variantendatei()), maskiere(String.join("\n", orte)))));
        }
        return String.join("\n", zeilen);
    }

    /** Unlesbare Zeilen entfallen; sie dürfen den übrigen Fensterzustand nicht unbrauchbar machen. */
    static List<Eintrag> ausText(String text) {
        List<Eintrag> liste = new ArrayList<>();
        for (String zeile : text.split("\n")) {
            String[] f = zeile.split("\t", -1);
            if (f.length != 16 || liste.size() == MAX_EINTRAEGE) {
                continue;
            }
            try {
                Set<Treffer.Quelle> quellen = EnumSet.noneOf(Treffer.Quelle.class);
                for (String q : f[4].split(",")) {
                    quellen.add(Treffer.Quelle.valueOf(q));
                }
                Map<String, Integer> orte = new TreeMap<>();
                for (String ort : lies(f[15]).split("\n")) {
                    if (!ort.isEmpty()) {
                        int gleich = ort.indexOf('=');
                        orte.put(ort.substring(gleich + 1), Integer.valueOf(ort.substring(0, gleich)));
                    }
                }
                int toleranz = Integer.parseInt(f[12]);
                String von = lies(f[7]);
                String bis = lies(f[8]);
                if (toleranz < 0 || toleranz > 3 || !von.matches("(\\d{4})?") || !bis.matches("(\\d{4})?")
                        || lies(f[2]).isBlank()) {
                    continue;
                }
                liste.add(new Eintrag(LocalDateTime.parse(f[0]), lies(f[1]), new Einstellungen(lies(f[2]),
                        Boolean.parseBoolean(f[3]), quellen, Recherchearbeitsplatz.Suchbereich.valueOf(f[5]), lies(f[6]),
                        von, bis, Boolean.parseBoolean(f[9]), Boolean.parseBoolean(f[10]), Boolean.parseBoolean(f[11]),
                        toleranz, Boolean.parseBoolean(f[13]), lies(f[14]), orte)));
            } catch (RuntimeException unlesbar) {
                // Zeile auslassen
            }
        }
        return List.copyOf(liste);
    }

    private static String maskiere(String wert) {
        return URLEncoder.encode(wert, StandardCharsets.UTF_8);
    }

    private static String lies(String wert) {
        return URLDecoder.decode(wert, StandardCharsets.UTF_8);
    }
}
