package de.kluecki.ordinata.security;

import java.util.Arrays;

/**
 * Anmeldename und Passwort fuer die Datenbankanmeldung.
 * {@link #toString()} gibt das Passwort nie aus; {@link #loeschen()} ueberschreibt es.
 */
public final class Zugangsdaten {

    private final String anmeldung;
    private final char[] passwort;

    public Zugangsdaten(String anmeldung, char[] passwort) {
        if (anmeldung == null || anmeldung.isBlank()) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN, "Anmeldename fehlt.");
        }
        if (passwort == null || passwort.length == 0) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN, "Passwort fehlt.");
        }
        this.anmeldung = anmeldung;
        this.passwort = passwort.clone();
    }

    public String anmeldung() {
        return anmeldung;
    }

    /** Liefert eine Kopie des Passworts; der Aufrufer muss sie nach Gebrauch loeschen. */
    char[] passwortKopie() {
        return passwort.clone();
    }

    public void loeschen() {
        Arrays.fill(passwort, '\0');
    }

    @Override
    public String toString() {
        return "Zugangsdaten[anmeldung=" + anmeldung + ", passwort=***]";
    }
}
