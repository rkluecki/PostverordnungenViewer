package de.kluecki.db.repository;

import de.kluecki.ordinata.security.Schreibvorgang;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Vorschau und Vergleich eines bandbezogenen Umordnungsplans. */
public record Seitenbereichsplan(String hash, List<String> aenderungen) {
    public Seitenbereichsplan {
        aenderungen = List.copyOf(aenderungen);
    }

    record Seite(int id, int position, String datei) {}
    record Bereich(String tabelle, int id, Integer von, Integer bis, Integer mappingVon, Integer mappingBis) {}

    static Seitenbereichsplan erstelle(int band, List<Seite> bestand, List<Bereich> bereiche,
                                       List<String> ordner, List<String> loeschungen,
                                       boolean neuIndizieren, boolean einfuegen) throws Schreibvorgang.FachlicheAblehnung {
        Map<String, Seite> vorherNachName = new HashMap<>();
        Map<Integer, Seite> nachId = new HashMap<>();
        Map<Integer, String> vorher = new TreeMap<>();
        Map<Integer, String> nachher = new TreeMap<>();
        Map<Integer, Integer> neuePosition = new HashMap<>();
        StringBuilder bindung = new StringBuilder().append(band).append(':').append(neuIndizieren).append(':').append(einfuegen);
        for (Seite s : bestand.stream().sorted(Comparator.comparingInt(Seite::id)).toList()) {
            if (s.datei() == null || s.datei().isBlank()
                    || vorherNachName.put(SeitenMappingRepository.schluessel(s.datei()), s) != null
                    || vorher.put(s.position(), "M" + s.id() + " " + s.datei()) != null) {
                throw new Schreibvorgang.FachlicheAblehnung("Das bisherige Seitenmapping ist mehrdeutig.");
            }
            nachId.put(s.id(), s);
            feld(bindung, s.id() + ":" + s.position() + ":" + s.datei());
            if (!neuIndizieren && !loeschungen.contains(s.datei())) {
                nachher.put(s.position(), vorher.get(s.position()));
                neuePosition.put(s.id(), s.position());
            }
        }
        loeschungen.stream().sorted().forEach(name -> feld(bindung, "D" + name));
        for (int i = 0; i < ordner.size(); i++) {
            String name = ordner.get(i);
            feld(bindung, name);
            if (!neuIndizieren || name == null || name.isBlank()) {
                continue;
            }
            Seite s = vorherNachName.get(SeitenMappingRepository.schluessel(name));
            if (s != null) {
                if (loeschungen.contains(s.datei()) || neuePosition.put(s.id(), i + 1) != null) {
                    throw new Schreibvorgang.FachlicheAblehnung("Der Neuaufbau enthaelt eine Seite mehrfach oder zur Loeschung.");
                }
                nachher.put(i + 1, vorher.get(s.position()));
            } else if (einfuegen) {
                nachher.put(i + 1, "N " + name);
            }
        }
        List<String> aenderungen = new ArrayList<>();
        for (Bereich b : bereiche.stream().sorted(Comparator.comparing(Bereich::tabelle).thenComparingInt(Bereich::id)).toList()) {
            feld(bindung, b.toString());
            if (b.von() == null && b.bis() == null && b.mappingVon() == null && b.mappingBis() == null) {
                continue;
            }
            if (bestand.isEmpty() && b.mappingVon() == null && b.mappingBis() == null) {
                // In einem bisher ungemappten Band beziehen sich die Positionen auf dieselbe Ordnerliste.
                continue;
            }
            int von = grenze(b, b.von(), b.mappingVon(), nachId, neuePosition);
            int bis = b.bis() == null ? von : grenze(b, b.bis(), b.mappingBis(), nachId, neuePosition);
            if (bis < von || (b.bis() == null && b.mappingBis() != null)) {
                throw new Schreibvorgang.FachlicheAblehnung(b.tabelle() + " " + b.id() + ": ungueltige Bereichsgrenzen.");
            }
            int altBis = b.bis() == null ? b.von() : b.bis();
            if (altBis < b.von()) {
                throw new Schreibvorgang.FachlicheAblehnung(b.tabelle() + " " + b.id() + ": ungueltiger Altbereich.");
            }
            List<String> alt = mitglieder(vorher, b.von(), altBis);
            List<String> neu = mitglieder(nachher, von, bis);
            if (von != b.von() || bis != altBis || !alt.equals(neu)) {
                aenderungen.add(b.tabelle() + " " + b.id() + ": Seiten " + b.von() + "–" + altBis
                        + " → " + von + "–" + bis + "\nBisher: " + String.join(", ", alt)
                        + "\nDanach: " + String.join(", ", neu));
            }
        }
        try {
            return new Seitenbereichsplan(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(bindung.toString().getBytes(StandardCharsets.UTF_8))), aenderungen);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int grenze(Bereich b, Integer alt, Integer id, Map<Integer, Seite> nachId,
                              Map<Integer, Integer> neuePosition) throws Schreibvorgang.FachlicheAblehnung {
        Seite seite = nachId.get(id);
        Integer ziel = neuePosition.get(id);
        if (alt == null || seite == null || seite.position() != alt || ziel == null) {
            throw new Schreibvorgang.FachlicheAblehnung(b.tabelle() + " " + b.id()
                    + ": Bereichsgrenze ist inkonsistent oder wuerde geloescht.");
        }
        return ziel;
    }

    private static List<String> mitglieder(Map<Integer, String> positionen, int von, int bis) {
        return positionen.entrySet().stream().filter(e -> e.getKey() >= von && e.getKey() <= bis)
                .map(Map.Entry::getValue).toList();
    }

    private static void feld(StringBuilder b, String wert) {
        b.append('|').append(wert == null ? -1 : wert.length()).append(':').append(wert);
    }
}
