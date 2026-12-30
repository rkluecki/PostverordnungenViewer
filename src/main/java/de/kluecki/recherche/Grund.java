package de.kluecki.recherche;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** Angewandte Normalisierungsregel einer Fundstelle. */
public enum Grund {
    TRENNUNG("am Zeilenende getrennt"),
    ZEILENUMBRUCH("Zeilenumbruch"),
    LEERRAUM("abweichender Leerraum"),
    LANGES_S("langes ſ"),
    VERMUTETE_TRENNUNG("kein Trennstrich im Text");

    private final String text;

    Grund(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }

    static final Set<Grund> KEINE = Collections.unmodifiableSet(EnumSet.noneOf(Grund.class));

    static Klasse klasse(Set<Grund> gruende) {
        return gruende.isEmpty() ? Klasse.WOERTLICH
                : gruende.contains(VERMUTETE_TRENNUNG) ? Klasse.VERMUTET : Klasse.NORMALISIERT;
    }

    /** Suchgrund eines Treffers, z. B. „normalisiert: am Zeilenende getrennt“. */
    static String suchgrund(Klasse klasse, Set<Grund> gruende) {
        if (gruende.isEmpty()) {
            return klasse.text();
        }
        return klasse.text() + ": " + String.join(", ", gruende.stream().map(Grund::text).toList());
    }
}
