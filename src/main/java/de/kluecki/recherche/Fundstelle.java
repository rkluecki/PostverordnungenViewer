package de.kluecki.recherche;

import java.util.List;
import java.util.Set;

/**
 * Fundstelle im unveränderten Text: {@code start} einschließlich, {@code ende} ausschließlich. Klasse und
 * Begründung gehören zur Fundstelle und bleiben deshalb bei Sprung und Fundstellenwechsel erhalten.
 *
 * @param abweichungen tatsächliche Zahl abweichender Buchstaben, nur bei {@link Klasse#NAEHERUNG} größer 0
 * @param zusatz       Schreibweise mit Abweichung beziehungsweise Beleg mit Quelle, sonst leer
 */
public record Fundstelle(int start, int ende, Klasse klasse, Set<Grund> gruende, int abweichungen, String zusatz) {
    Fundstelle(int start, int ende, Set<Grund> gruende) {
        this(start, ende, Grund.klasse(gruende), gruende, 0, "");
    }

    Fundstelle als(Klasse neu, int anzahl, String text) {
        return new Fundstelle(start, ende, neu, gruende, anzahl, text);
    }

    /** Kleiner ist besser: erst die Klasse, dann die Zahl der Abweichungen. */
    int rang() {
        return rang(klasse, abweichungen);
    }

    static int rang(Klasse klasse, int abweichungen) {
        return klasse.ordinal() * 1000 + abweichungen;
    }

    public String suchgrund() {
        return Grund.suchgrund(klasse, zusatz.isEmpty() ? List.of() : List.of(zusatz), gruende);
    }
}
