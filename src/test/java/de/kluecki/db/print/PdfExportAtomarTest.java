package de.kluecki.db.print;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-SEC-01c: PDF wird erst nach vollstaendigem Speichern zur Zieldatei; Fehler/Abbruch hinterlassen nichts. */
class PdfExportAtomarTest {

    @TempDir
    Path tmp;

    private static BufferedImage bild() {
        return new BufferedImage(40, 60, BufferedImage.TYPE_INT_RGB);
    }

    private static List<String> inhalt(Path ordner) throws IOException {
        try (var s = Files.list(ordner)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void vollstaendigerExportMitFortschrittUndFehlendemBild() throws Exception {
        Path ziel = tmp.resolve("export.pdf");
        List<String> fortschritt = new ArrayList<>();
        PrintPdfService.ExportErgebnis r = PrintPdfService.schreibePdfAtomar(ziel, 3,
                i -> i == 1 ? null : bild(), (e, g) -> fortschritt.add(e + "/" + g), () -> false);
        assertEquals(2, r.seiten());
        assertEquals(1, r.fehlendeBilder());
        assertEquals(List.of("1/3", "2/3", "3/3"), fortschritt);
        assertEquals(List.of("export.pdf"), inhalt(tmp), "keine temporaere Datei");
        try (PDDocument d = Loader.loadPDF(ziel.toFile())) {
            assertEquals(2, d.getNumberOfPages());
        }
    }

    @Test
    void fehlerBeimSeitenbildHinterlaesstKeineDateiUndErhaeltBestehendeZieldatei() throws Exception {
        Path ziel = tmp.resolve("export.pdf");
        byte[] alt = "alter Export".getBytes(StandardCharsets.UTF_8);
        Files.write(ziel, alt);
        assertThrows(IllegalStateException.class, () -> PrintPdfService.schreibePdfAtomar(ziel, 3, i -> {
            if (i == 2) {
                throw new IllegalStateException("Bild nicht lesbar");
            }
            return bild();
        }, (e, g) -> { }, () -> false));
        assertEquals(List.of("export.pdf"), inhalt(tmp));
        assertArrayEquals(alt, Files.readAllBytes(ziel), "bestehende Datei unveraendert");
    }

    @Test
    void abbruchHinterlaesstKeineDatei() throws Exception {
        Path ziel = tmp.resolve("export.pdf");
        int[] aufrufe = {0};
        assertThrows(CancellationException.class, () -> PrintPdfService.schreibePdfAtomar(ziel, 5,
                i -> bild(), (e, g) -> aufrufe[0]++, () -> aufrufe[0] >= 2));
        assertTrue(inhalt(tmp).isEmpty());
    }

    /** Ein abgebrochener Export beruehrt die Teildatei eines parallel laufenden Exports mit gleichem Ziel nicht. */
    @Test
    void abbruchBeruehrtFremdeTeildateiNicht() throws Exception {
        Path ziel = tmp.resolve("export.pdf");
        Path fremd = Files.write(tmp.resolve("export.pdf.teil"), new byte[]{1, 2, 3});
        int[] aufrufe = {0};
        assertThrows(CancellationException.class, () -> PrintPdfService.schreibePdfAtomar(ziel, 5,
                i -> bild(), (e, g) -> aufrufe[0]++, () -> aufrufe[0] >= 2));
        assertEquals(List.of("export.pdf.teil"), inhalt(tmp), "nur die fremde Teildatei bleibt");
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(fremd));
    }

    /**
     * Die Exportsperre wird erst nach tatsaechlicher Beendigung der Arbeit einschliesslich Bereinigung
     * freigegeben - auch nach Abbruch -, so dass kein zweiter Export waehrenddessen starten kann.
     */
    @Test
    void exportsperreGiltBisZumEndeDerBereinigung() throws Exception {
        assertTrue(PrintPdfService.belegeExportFuerTest());
        try {
            Path ziel = tmp.resolve("export.pdf");
            boolean[] waehrendBereinigungGesperrt = {false};
            boolean[] zweiterStartMoeglich = {true};
            int[] aufrufe = {0};
            assertThrows(CancellationException.class, () -> PrintPdfService.fuehreAusUndGibFrei(() -> {
                try {
                    PrintPdfService.schreibePdfAtomar(ziel, 5, i -> bild(), (e, g) -> aufrufe[0]++,
                            () -> aufrufe[0] >= 2);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                } finally {
                    // nach der Bereinigung in schreibePdfAtomar, vor der Freigabe
                    waehrendBereinigungGesperrt[0] = PrintPdfService.exportLaeuft();
                    zweiterStartMoeglich[0] = PrintPdfService.belegeExportFuerTest();
                }
            }));
            assertTrue(waehrendBereinigungGesperrt[0], "Sperre bis zum Ende der Bereinigung");
            assertFalse(zweiterStartMoeglich[0], "kein zweiter Export waehrenddessen");
            assertTrue(inhalt(tmp).isEmpty(), "Teildatei bereinigt");
            assertFalse(PrintPdfService.exportLaeuft(), "danach freigegeben");
        } finally {
            PrintPdfService.fuehreAusUndGibFrei(() -> { });
        }
    }

    @Test
    void ohneSeitenbilderWirdKeinPdfErstellt() {
        Path ziel = tmp.resolve("export.pdf");
        IOException e = assertThrows(IOException.class,
                () -> PrintPdfService.schreibePdfAtomar(ziel, 2, i -> null, (a, b) -> { }, () -> false));
        assertTrue(e.getMessage().contains("Keine Seitenbilder"));
        assertFalse(Files.exists(ziel));
    }
}
