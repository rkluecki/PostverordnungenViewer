package de.kluecki.ordinata.security;

/** Quelle fuer Datenbank-Zugangsdaten. Es gibt keinen Rueckfall auf eine andere Quelle. */
@FunctionalInterface
public interface ZugangsdatenQuelle {

    /**
     * @param ziel Name des Eintrags (z. B. Zielname in der Windows-Anmeldeinformationsverwaltung)
     * @throws SicherheitsAusnahme (Art ZUGANGSDATEN), wenn der Eintrag fehlt oder unlesbar ist
     */
    Zugangsdaten lese(String ziel);
}
