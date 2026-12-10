package de.kluecki.db;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** ORD-R04b.4 (N1): fehlerhaftes Neuladen hinterlässt keinen veralteten Zwischenspeicher. */
class LadecacheTest {
    @Test
    void fehlgeschlagenesNeuladenVerwirftDenAltenStand() {
        var cache = new Ladecache<String>();
        cache.merke(7, List.of("alt"));
        var fehler = assertThrows(SQLException.class, () -> cache.neuLaden(7, () -> {
            throw new SQLException("weg");
        }));
        assertEquals("weg", fehler.getMessage());
        assertNull(cache.vorhanden(7), "veralteter Stand darf nicht erneut angezeigt werden");
    }

    @Test
    void erfolgreichesNeuladenErsetztUndKopiertDenStand() throws Exception {
        var cache = new Ladecache<String>();
        cache.merke(7, List.of("alt"));
        cache.merke(8, List.of("anderes Heft"));
        var geladen = new ArrayList<>(List.of("neu"));
        assertEquals(List.of("neu"), cache.neuLaden(7, () -> geladen));
        geladen.add("spaeter");
        assertEquals(List.of("neu"), cache.vorhanden(7), "Zwischenspeicher hält eine Kopie");
        assertEquals(List.of("anderes Heft"), cache.vorhanden(8));
        cache.verwerfe(8);
        assertNull(cache.vorhanden(8));
        cache.leere();
        assertNull(cache.vorhanden(7));
    }
}
