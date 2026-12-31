package de.kluecki.recherche;

/** Trefferklasse; die Reihenfolge ist zugleich die Einordnung der Treffer. */
public enum Klasse {
    /** Die Zeichenfolge steht so im Originaltext; nur Groß- und Kleinschreibung bleibt unbeachtet. */
    WOERTLICH("wörtlich"),
    /** Erst nach festen Regeln gleich (Zeilenumbruch, Leerraum, Trennung mit Strich, langes ſ). */
    NORMALISIERT("normalisiert"),
    /** Zeilenwechsel im Wort ohne Trennstrich (S8); ob es ein Wort ist, bleibt offen. */
    VERMUTET("Trennung vermutet"),
    /** Andere Schreibweise desselben Orts mit Quellenangabe aus der Variantendatei (ORD-167). */
    VARIANTE("belegte Variante"),
    /** Nur rechnerisch ähnlich, kein Beleg (ORD-166). */
    NAEHERUNG("Näherung"),
    /** Trifft auf einen regulären Ausdruck zu (ORD-171); steht nie neben anderen Klassen. */
    MUSTER("regulärer Ausdruck");

    private final String text;

    Klasse(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }
}
