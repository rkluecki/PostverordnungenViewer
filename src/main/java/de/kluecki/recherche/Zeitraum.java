package de.kluecki.recherche;

/** Jahre einer Quelle; {@code null}, wenn unbekannt. */
public record Zeitraum(Integer von, Integer bis) {
    public static final Zeitraum UNBEKANNT = new Zeitraum(null, null);

    boolean bekannt() {
        return von != null && bis != null;
    }

    String text() {
        return von.equals(bis) ? "Jahr " + von : "Jahre " + von + "–" + bis;
    }
}
