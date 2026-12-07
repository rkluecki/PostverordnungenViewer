package de.kluecki.db.print;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Vorgeschlagene PDF-Dateinamen: nur vorhandene Angaben, historische Seiten, unzulaessige Zeichen entfernt. */
class PdfDateinameTest {

    @Test
    void seitenangabeNurAusVollstaendigenLogischenSeiten() {
        assertEquals("S. 12", PrintPdfService.seitenangabe("12", "12"));
        assertEquals("S. 12-15", PrintPdfService.seitenangabe("12", " 15 "));
        assertEquals("S. IV-VII", PrintPdfService.seitenangabe("IV", "VII"));
        assertNull(PrintPdfService.seitenangabe("12", null), "kein halber Bereich");
        assertNull(PrintPdfService.seitenangabe(null, "15"));
        assertNull(PrintPdfService.seitenangabe(" ", "15"));
    }

    @Test
    void vorschlagsnameAusVorhandenenAngaben() {
        assertEquals("Bayern - 1842 - S. 12-15 - Heft 3",
                PrintPdfService.vorschlagsname("Bayern", "1842", "S. 12-15", "Heft 3"));
        assertEquals("Bayern - 1842 - Heft 3", PrintPdfService.vorschlagsname("Bayern", "1842", null, "Heft 3"));
        assertEquals("Bayern - 1842 - S. 7", PrintPdfService.vorschlagsname("Bayern", "1842", "S. 7", null));
        assertEquals("Bayern - 1842", PrintPdfService.vorschlagsname("Bayern", "1842", null, "1842"), "keine Dopplung");
        assertEquals("dokument", PrintPdfService.vorschlagsname(null, " ", null, null));
    }

    @Test
    void unzulaessigeZeichenUndNamensendeWerdenBereinigt() {
        String name = PrintPdfService.vorschlagsname("Württemberg", "1850/51", null, "Verordnung: \"Porto\"?\n<neu>.");
        assertEquals("Württemberg - 1850-51 - Verordnung- Porto neu", name);
        assertFalse(PrintPdfService.vorschlagsname("A", "B", null, "x".repeat(400)).length() > 150);
    }
}
