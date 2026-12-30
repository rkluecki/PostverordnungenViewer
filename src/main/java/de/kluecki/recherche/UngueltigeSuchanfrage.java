package de.kluecki.recherche;

/** Verständliche Ablehnung einer Eingabe; es wird nie stillschweigend umgedeutet. */
public final class UngueltigeSuchanfrage extends IllegalArgumentException {
    public UngueltigeSuchanfrage(String meldung) {
        super(meldung);
    }
}
