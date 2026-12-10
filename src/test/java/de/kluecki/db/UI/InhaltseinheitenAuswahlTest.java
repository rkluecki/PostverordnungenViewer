package de.kluecki.db.UI;

import de.kluecki.db.InhaltTabellenEintrag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-REST-03: Auswahl im Inhaltsfenster bleibt nach Umsortierung am selben Datensatz; ohne ID kein Schreiben. */
class InhaltseinheitenAuswahlTest {

    private static InhaltTabellenEintrag eintrag(String nr, Integer id) {
        InhaltTabellenEintrag e = new InhaltTabellenEintrag(nr, "T" + nr, "1");
        e.setInhaltseinheitId(id);
        return e;
    }

    @Test
    void reihenfolgeNachNummerUndBeiGleichstandNachId() {
        InhaltTabellenEintrag a = eintrag("2", 30);
        InhaltTabellenEintrag b = eintrag("1", 20);
        InhaltTabellenEintrag c = eintrag("1", 10);
        List<InhaltTabellenEintrag> l = new ArrayList<>(List.of(a, b, c));
        l.sort(InhaltseinheitenWindow.REIHENFOLGE);
        assertEquals(List.of(c, b, a), l);
    }

    @Test
    void umnummerierterEintragBleibtDasselbeObjekt() {
        InhaltTabellenEintrag a = eintrag("1", 10);
        InhaltTabellenEintrag b = eintrag("2", 20);
        List<InhaltTabellenEintrag> l = new ArrayList<>(List.of(a, b));
        a.setNr("3");
        l.sort(InhaltseinheitenWindow.REIHENFOLGE);
        assertSame(a, l.get(1));
        assertEquals(10, l.get(1).getInhaltseinheitId());
    }

    @Test
    void nurEintraegeMitIdSindBearbeitbar() {
        assertTrue(InhaltseinheitenWindow.hatIdentitaet(eintrag("1", 10)));
        assertTrue(InhaltseinheitenWindow.hatIdentitaet(eintrag("0", 10)), "0 ist eine Nummer");
        assertTrue(InhaltseinheitenWindow.hatIdentitaet(eintrag(null, 10)), "ORD-REST-03b: ohne Nr. bearbeitbar");
        assertFalse(InhaltseinheitenWindow.hatIdentitaet(eintrag("1", null)));
        assertFalse(InhaltseinheitenWindow.hatIdentitaet(eintrag("1", 0)));
        assertFalse(InhaltseinheitenWindow.hatIdentitaet(eintrag("x", 10)));
        assertFalse(InhaltseinheitenWindow.hatIdentitaet(null));
    }

    @Test
    void fehlendeNummerWirdWederAls0AngezeigtNochAls0Weitergegeben() {
        InhaltTabellenEintrag ohne = eintrag(null, 10);
        assertEquals("–", ohne.getNrAnzeige());
        assertEquals(null, ohne.getLfdNrWert());
        InhaltTabellenEintrag null0 = eintrag("0", 11);
        assertEquals("0", null0.getNrAnzeige());
        assertEquals(0, null0.getLfdNrWert());
    }

    @Test
    void fehlgeschlagenesNeuladenLeertDieListeStattVeralteteEintraegeZuZeigen() {
        var daten = javafx.collections.FXCollections.observableArrayList(eintrag("1", 10), eintrag("2", 11));
        RuntimeException fehler = InhaltseinheitenWindow.ersetze(daten, () -> {
            throw new IllegalStateException(new java.sql.SQLException("Verbindung unterbrochen"));
        });
        assertTrue(fehler instanceof de.kluecki.db.Lesefehler.Ausnahme);
        assertTrue(daten.isEmpty(), "keine veralteten Eintraege nach fehlgeschlagenem Neuladen");

        InhaltTabellenEintrag neu = eintrag("3", 12);
        assertEquals(null, InhaltseinheitenWindow.ersetze(daten, () -> List.of(neu)));
        assertEquals(List.of(neu), daten);
    }

    @Test
    void eintraegeOhneNummerStehenAmEnde() {
        InhaltTabellenEintrag ohne = eintrag(null, 5);
        InhaltTabellenEintrag eins = eintrag("1", 9);
        List<InhaltTabellenEintrag> l = new ArrayList<>(List.of(ohne, eins));
        l.sort(InhaltseinheitenWindow.REIHENFOLGE);
        assertEquals(List.of(eins, ohne), l);
    }
}
