package de.kluecki.recherche;

/** Trefferklasse; die Reihenfolge ist zugleich die Einordnung der Treffer. */
public enum Klasse {
    /** Die Zeichenfolge steht so im Originaltext; nur Groß- und Kleinschreibung bleibt unbeachtet. */
    WOERTLICH("wörtlich"),
    /** Erst nach festen Regeln gleich (Zeilenumbruch, Leerraum, Trennung mit Strich, langes ſ). */
    NORMALISIERT("normalisiert"),
    /** Zeilenwechsel im Wort ohne Trennstrich (S8); ob es ein Wort ist, bleibt offen. */
    VERMUTET("Trennung vermutet");

    private final String text;

    Klasse(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }

    static Klasse schwaechere(Klasse a, Klasse b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    static Klasse bessere(Klasse a, Klasse b) {
        return a.compareTo(b) <= 0 ? a : b;
    }
}
