package de.kluecki.ordinata.security;

/**
 * Statische Fassade fuer Schreibeinstiege in Repositories und Oberflaeche.
 * Muss als ERSTE Anweisung einer schreibenden Methode stehen, vor jedem
 * try/catch, damit eine Sperre nicht verschluckt wird.
 */
public final class Schreibschutz {

    private Schreibschutz() {
    }

    public static void pruefe(Schreibeinstieg einstieg) {
        SicherheitsKontext.aktuell().schreibSperre().pruefe(einstieg);
    }

    public static boolean istErlaubt(Schreibeinstieg einstieg) {
        return SicherheitsKontext.istInitialisiert()
                && SicherheitsKontext.aktuell().schreibSperre().istErlaubt(einstieg);
    }
}
