/*
 * Zentrale Datenbankverbindung.
 *
 * Liefert Connection für alle Repository Klassen.
 *
 * Seit ORD-SEC-01 delegiert diese Klasse ausschliesslich an die
 * VerbindungsFabrik des Ordinata Security Core. Es gibt keine fest
 * hinterlegte Verbindung und keinen Rueckfall: Ohne geprueften Start
 * (SicherheitsKontext) ist kein Datenbankzugriff moeglich.
 */

package de.kluecki.db;

import de.kluecki.ordinata.security.SicherheitsKontext;

import java.sql.Connection;
import java.sql.SQLException;

public class DatabaseConnection {

    private DatabaseConnection() {
    }

    public static Connection getConnection() throws SQLException {
        return SicherheitsKontext.aktuell().verbindungsFabrik().oeffne();
    }
}
