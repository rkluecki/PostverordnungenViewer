package de.kluecki.db.repository;

import de.kluecki.db.model.HilfeHinweis;
import de.kluecki.db.model.HilfeSchritt;
import de.kluecki.db.model.HilfeThema;
import de.kluecki.db.repository.HilfeRepository.HilfeInhalt;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * ORD-180, ORD-189: Hilfethemen, die mit dem Programm ausgeliefert werden. Sie stehen nicht in den
 * Hilfetabellen, brauchen deshalb keine Themen-ID der Datenbank und erscheinen nicht im Hilfe-Editor.
 */
public final class Programmhilfe {
    /** Negativ, damit die Kennung nie mit einer Themen-ID der Datenbank zusammenfällt. */
    public static final int ABSCHNITTE = -1;
    public static final int QUELLENSTRUKTUR = -2;

    private Programmhilfe() {
    }

    static List<HilfeThema> themen() {
        return List.of(new HilfeThema(QUELLENSTRUKTUR, "Quellenstruktur anzeigen und exportieren", Integer.MAX_VALUE, true),
                new HilfeThema(ABSCHNITTE, "Abschnitte bearbeiten", Integer.MAX_VALUE, true));
    }

    /** Zeilen „1. …“ sind Schritte, eingerückte Zeilen „- TYP: …“ Hinweise zum Schritt davor. */
    static List<HilfeInhalt> inhalt(int themaId) {
        String datei = switch (themaId) {
            case ABSCHNITTE -> "/hilfe/abschnitte.txt";
            case QUELLENSTRUKTUR -> "/hilfe/quellenstruktur.txt";
            default -> throw new IllegalArgumentException("Kein Programmthema: " + themaId);
        };
        String text;
        try (var eingabe = Programmhilfe.class.getResourceAsStream(datei)) {
            text = new String(Objects.requireNonNull(eingabe, "Programmhilfe fehlt").readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException fehler) {
            throw new UncheckedIOException(fehler);
        }
        List<HilfeInhalt> inhalt = new ArrayList<>();
        for (String zeile : text.lines().filter(z -> !z.isBlank()).toList()) {
            int nr = inhalt.size();
            if (zeile.startsWith("   - ")) {
                String[] teile = zeile.substring(5).split(": ", 2);
                var hinweise = inhalt.getLast().hinweise();
                hinweise.add(new HilfeHinweis(-1, -nr, teile[0], teile[1], true));
            } else {
                inhalt.add(new HilfeInhalt(new HilfeSchritt(-nr - 1, themaId, nr + 1,
                        zeile.substring(zeile.indexOf(' ') + 1), true), new ArrayList<>()));
            }
        }
        return inhalt;
    }
}
