/*
 * Zentrale Datenbankverbindung.
 *
 * Liefert Connection für alle Repository Klassen.
 *
 * Wichtig:
 * Änderungen hier wirken sich auf gesamte DB Schicht aus.
 */

package de.kluecki.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class DatabaseConnection {

    private static final String URL =
            "jdbc:sqlserver://localhost:1433;" +
                    "databaseName=QuellenDB;" +
                    "encrypt=true;" +
                    "trustServerCertificate=true;" +
                    "integratedSecurity=true;" +
                    "authenticationScheme=NativeAuthentication;";

    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(URL);
    }
}

