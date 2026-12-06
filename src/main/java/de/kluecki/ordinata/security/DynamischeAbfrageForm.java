package de.kluecki.ordinata.security;

import java.util.List;

/**
 * Registrierte dynamische Abfrageform des SQL-Abfragekatalogs (ORD-SEC-01a.2, E1).
 *
 * <p>Eine Form erzeugt ihre SQL-Texte ausschliesslich aus festen, im Code hinterlegten
 * Bausteinen und kontrollierten Steuergroessen (z. B. einer begrenzten Anzahl). Die Menge
 * ihrer Varianten ist endlich. Der Katalog uebernimmt alle Varianten beim Aufbau in seinen
 * unveraenderlichen Textindex (ORD-SEC-01a.2 K02); eine Form trifft selbst keine Freigabeentscheidung.</p>
 */
public interface DynamischeAbfrageForm {

    /** Alle Varianten (endlich); Grundlage des Textindex des Katalogs. */
    List<RegistrierteAbfrage> alleVarianten();
}
