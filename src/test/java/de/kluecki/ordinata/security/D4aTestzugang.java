package de.kluecki.ordinata.security;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;

/**
 * ORD-DATA-01d.4a (C1-C5): reiner Testzugang zu paketinternen Start- und Verbindungsfunktionen fuer
 * {@code de.kluecki.db.D4aMigriertSqlServerTest}. Keine Produktcodeaenderung; nur Testquellen.
 */
public final class D4aTestzugang {

    private D4aTestzugang() {
    }

    public static SicherheitsKonfiguration lade(Path pfad) {
        return KonfigurationLader.lade(pfad);
    }

    public static SicherheitsKontext starte(Path pfad) {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        return SicherheitsStart.starte(pfad, new WindowsAnmeldeinformationen(), VerbindungsFabrik.TREIBER,
                Clock.systemDefaultZone());
    }

    public static void beende() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    /** Schreibende Verbindung der Testanmeldung (nur Testdatenbank; Zielbindung im Aufrufer geprueft). */
    public static Connection schreibend(SicherheitsKontext k) throws SQLException {
        return k.verbindungsFabrik().oeffneSchreibend();
    }
}
