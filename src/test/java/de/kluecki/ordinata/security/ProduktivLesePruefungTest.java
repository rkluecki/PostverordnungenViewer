package de.kluecki.ordinata.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lesende Integrationspruefung gegen die echte, in der externen Konfiguration
 * genannte Datenbank (Ordinata_Pruefung). Laeuft NUR auf ausdruecklichen Aufruf:
 * {@code mvnw.cmd test -Dordinata.test.ausgeschlossen= -Dgroups=produktivLesend}
 * und nur, wenn ORDINATA_KONFIGURATION bzw. -Dordinata.konfiguration gesetzt ist.
 *
 * <p>Es werden ausschliesslich SELECT-Abfragen gesendet. Schreibsperren werden hier
 * bewusst NICHT geprueft, auch nicht clientseitig: Dieser Test richtet keinerlei
 * Schreibanweisung an die produktive Verbindung. Die Schreibsperre ist mit Attrappen
 * in {@code SchreibgeschuetzteVerbindungTest} und {@code VerbindungsFabrikUndStartTest}
 * nachgewiesen.</p>
 */
@Tag("produktivLesend")
class ProduktivLesePruefungTest {

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    @Test
    void startIdentitaetRechteUndSchreibsperreAmEchtenZiel() throws SQLException {
        String eigenschaft = System.getProperty(KonfigurationLader.SYSTEM_EIGENSCHAFT);
        String umgebung = System.getenv(KonfigurationLader.UMGEBUNGSVARIABLE);
        Assumptions.assumeTrue((eigenschaft != null && !eigenschaft.isBlank()) || (umgebung != null && !umgebung.isBlank()),
                "Keine externe Konfiguration gesetzt - lesende Produktivpruefung uebersprungen");

        SicherheitsKontext k = SicherheitsStart.starteStandard();
        assertEquals(Betriebsmodus.NUR_LESEN, k.modus());
        assertEquals(k.konfiguration().datenbankGuid().toUpperCase(), k.identitaet().datenbankGuid().toUpperCase());

        // Nachweis des tatsaechlich wirksamen Nur-Lese-Schutzes (ORD-SEC-01a.1). Connection.isReadOnly()
        // ist dafuer ungeeignet: mssql-jdbc 12.8.1 ignoriert setReadOnly(true) und meldet stets false.
        String url = k.verbindungsFabrik().urlOhneGeheimnisse();
        assertTrue(url.contains(";applicationIntent=ReadOnly;"), url);
        assertTrue(url.contains(";connectRetryCount=0;"), "keine transparente Wiederverbindung: " + url);

        VerbindungsFabrik.GepruefteVerbindung g = k.verbindungsFabrik().oeffneGeprueft();
        // Ebene 1 (Server): effektive Rechte dieser Sitzung entsprechen dem Minimalprofil, nichts unbestimmt
        assertEquals(0, g.rechte().verstoesse(), g.rechte().befunde());
        assertEquals(0, g.rechte().unbestimmt(), g.rechte().befunde());
        assertEquals(0, g.rechte().istSysadmin());
        assertTrue(g.rechte().geprueftObjekte() > 0);
        // Identitaet dieser Sitzung (nicht nur des Starts)
        assertEquals(k.konfiguration().datenbankGuid().toUpperCase(), g.identitaet().datenbankGuid().toUpperCase());
        try (Connection c = g.verbindung();
             PreparedStatement ps = c.prepareStatement(LeseAbfrage.INHALTSTYP_ALLE.sql());
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next());
            assertTrue(rs.getInt("InhaltstypID") > 0);
            // ORD-SEC-01a.2: nicht registrierte Abfragen erreichen den Server nicht
            assertThrows(SQLException.class, () -> c.prepareStatement("SELECT COUNT(*) AS Anzahl FROM sys.tables"));
            // Ebene 2 (Client): Die Anwendung erhaelt nur die Schutzhuelle, nie die Treiberverbindung.
            // unwrap/isWrapperFor werden in der Huelle beantwortet und erreichen den Server nicht.
            assertFalse(c.isWrapperFor(com.microsoft.sqlserver.jdbc.ISQLServerConnection.class));
            assertThrows(SQLException.class, () -> c.unwrap(com.microsoft.sqlserver.jdbc.ISQLServerConnection.class));
            assertTrue(c.toString().startsWith("Schreibgeschuetzt["), c.toString());
            assertSame(c, ps.getConnection());
            assertSame(ps, rs.getStatement());
        }
        for (Schreibeinstieg e : Schreibeinstieg.values()) {
            assertFalse(Schreibschutz.istErlaubt(e), e.name());
        }
    }
}
