package de.kluecki.ordinata.security;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prueft die native Anbindung an CredReadW mit einem garantiert nicht vorhandenen
 * Eintrag (rein lesender Aufruf, legt nichts an). Bestaetigt Bibliotheksladen,
 * Funktionsabbildung und Fehlercode ERROR_NOT_FOUND.
 */
class WindowsAnmeldeinformationenTest {

    @Test
    void nichtVorhandenerEintragWirdSauberGemeldet() {
        Assumptions.assumeTrue(System.getProperty("os.name", "").toLowerCase().startsWith("windows"));
        String ziel = "Ordinata/SEC-01-Test/nicht-vorhanden-" + UUID.randomUUID();
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class,
                () -> new WindowsAnmeldeinformationen().lese(ziel));
        assertEquals(SicherheitsAusnahme.Art.ZUGANGSDATEN, e.art());
        assertTrue(e.getMessage().startsWith("Kein Eintrag"), e.getMessage());
    }

    @Test
    void zugangsdatenGebenDasPasswortNichtPreis() {
        Zugangsdaten z = new Zugangsdaten("Pruefer", "geheim".toCharArray());
        assertFalse(z.toString().contains("geheim"));
        z.loeschen();
        assertEquals("\0\0\0\0\0\0", new String(z.passwortKopie()));
    }
}
