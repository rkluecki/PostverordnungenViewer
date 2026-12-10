package de.kluecki.db;

import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WindowsTitelleisteTest {
    @Test
    void colorrefVerwendetWin32Kanalreihenfolge() {
        assertEquals(0x00344b10, WindowsTitelleiste.colorref(Color.web("#104B34")));
        assertEquals(0x00ffffff, WindowsTitelleiste.colorref(Color.WHITE));
    }

    @Test
    void unvollstaendigeUndMehrdeutigeFensterwahlWirdAbgewiesen() {
        assertEquals(7, WindowsTitelleiste.eindeutigerTreffer(true, List.of(7)));
        assertNull(WindowsTitelleiste.eindeutigerTreffer(true, List.of()));
        assertNull(WindowsTitelleiste.eindeutigerTreffer(false, List.of(7)));
        assertNull(WindowsTitelleiste.eindeutigerTreffer(true, List.of(7, 8)));
    }

    @Test
    void fehlerDerTextfarbeSetztBeideSystemfarbenZurueck() {
        var werte = new ArrayList<String>();
        WindowsTitelleiste.setzeFarben((attribut, wert) -> {
            werte.add(attribut + "=" + wert);
            return attribut == 36 && wert == 2 ? 0x80004005 : 0;
        }, 1, 2);
        assertEquals(List.of("35=1", "36=2", "35=-1", "36=-1"), werte);
    }

    @Test
    void fehlerBeimErstenAufrufVersuchtBeideSystemfarben() {
        var werte = new ArrayList<String>();
        assertThrows(UnsatisfiedLinkError.class, () -> WindowsTitelleiste.setzeFarben((attribut, wert) -> {
            werte.add(attribut + "=" + wert);
            if (wert == 1) throw new UnsatisfiedLinkError();
            return 0;
        }, 1, 2));
        assertEquals(List.of("35=1", "35=-1", "36=-1"), werte);
    }
}