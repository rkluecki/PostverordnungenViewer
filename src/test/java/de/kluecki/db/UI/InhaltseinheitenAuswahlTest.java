package de.kluecki.db.UI;

import de.kluecki.db.InhaltTabellenEintrag;
import de.kluecki.db.repository.Seitenbereich;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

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

    @Test
    void seitenUndPflichtnummer() {
        var eltern = new Seitenbereich(10, 20);
        for (String von : List.of("", "x", "12x", "-1", "0", "9", "21", "2147483648")) {
            assertThrows(IllegalArgumentException.class,
                    () -> InhaltseinheitenWindow.eingabebereich(von, "", eltern), von);
        }
        for (String bis : List.of("x", "0", "11", "21", "2147483648")) {
            assertThrows(IllegalArgumentException.class,
                    () -> InhaltseinheitenWindow.eingabebereich("12", bis, eltern), bis);
        }
        assertThrows(IllegalArgumentException.class,
                () -> InhaltseinheitenWindow.eingabebereich("", "15", eltern));
        assertEquals(20, InhaltseinheitenWindow.eingabebereich("20", "", eltern).ende());
        assertEquals(10, InhaltseinheitenWindow.eingabebereich("10", "10",
                new Seitenbereich(10, null)).ende());
        for (String nr : List.of("", " ", "12x", "2147483648")) {
            assertThrows(IllegalArgumentException.class,
                    () -> InhaltseinheitenWindow.ordnungsnummer(nr));
        }
    }

    @Test
    void gemeinsameGrenzeAberKeineUeberschneidungOderDoppelteNummer() {
        var e = eintrag("2", 7);
        e.setSeiteVon(10);
        e.setSeiteBis(15);
        var grenze = new Seitenbereich(15, 20);
        InhaltseinheitenWindow.pruefeListe(List.of(e), null, 3, grenze);
        InhaltseinheitenWindow.pruefeListe(List.of(e), e, 2, grenze);
        assertThrows(IllegalArgumentException.class,
                () -> InhaltseinheitenWindow.pruefeListe(List.of(e), null, 2, grenze));
        assertThrows(IllegalArgumentException.class,
                () -> InhaltseinheitenWindow.pruefeListe(List.of(e), null, 3,
                        new Seitenbereich(14, 20)));
    }

    @Test
    void ueberschneidungOhneOrdnungsnummerZeigtAnzeigestrich() {
        var alt = eintrag(null, 7);
        alt.setSeiteVon(3);
        alt.setSeiteBis(5);
        alt.setSeite("3-5");
        var fehler = assertThrows(IllegalArgumentException.class, () ->
                InhaltseinheitenWindow.pruefeListe(List.of(alt), null, 2, new Seitenbereich(4, 9)));
        assertEquals("Überschneidung mit Inhalt Nr. – (3-5)", fehler.getMessage());
    }
}
