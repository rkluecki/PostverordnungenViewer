package de.kluecki.recherche;

import java.util.Set;

/** Fundstelle im unveränderten Text: {@code start} einschließlich, {@code ende} ausschließlich. */
public record Fundstelle(int start, int ende, Set<Grund> gruende) {
    public Klasse klasse() {
        return Grund.klasse(gruende);
    }

    public String suchgrund() {
        return Grund.suchgrund(klasse(), gruende);
    }
}
