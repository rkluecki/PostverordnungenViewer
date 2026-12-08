package de.kluecki.db.print;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PdfExportQualitaetTest {
    @TempDir
    Path tmp;

    @ParameterizedTest
    @CsvSource({"ORIGINAL,4000,2001", "RECHERCHE,3200,1601", "KOMPAKT,1800,900"})
    void exportiertInReihenfolgeMitKorrekterAufloesungUndFarbe(
            PdfExportQualitaet qualitaet, int breite, int hoehe) throws Exception {
        BufferedImage quer = farbbild(4000, 2001, new Color(170, 45, 70));
        BufferedImage hoch = farbbild(101, 151, new Color(35, 155, 80));
        Path quelle = tmp.resolve("scan.png");
        ImageIO.write(quer, "png", quelle.toFile());
        byte[] quellbytes = Files.readAllBytes(quelle);
        int[] quellpixel = pixel(quer);
        Path ziel = tmp.resolve("export.pdf");

        PrintPdfService.schreibePdfAtomar(ziel, 2, qualitaet, i -> i == 0 ? quer : hoch,
                (a, b) -> { }, () -> false);

        assertArrayEquals(quellbytes, Files.readAllBytes(quelle));
        assertArrayEquals(quellpixel, pixel(quer));
        try (var pdf = Loader.loadPDF(ziel.toFile())) {
            assertEquals(2, pdf.getNumberOfPages());
            PDImageXObject ersteSeite = pruefeSeite(pdf.getPage(0), quer, breite, hoehe, qualitaet);
            pruefeSeite(pdf.getPage(1), hoch, 101, 151, qualitaet);
            if (qualitaet == PdfExportQualitaet.ORIGINAL) {
                assertArrayEquals(quellpixel, pixel(ersteSeite.getImage()));
            }
        }
    }

    @Test
    void transparenteScansBehaltenIhreAlphamaske() throws Exception {
        BufferedImage quelle = new BufferedImage(81, 103, BufferedImage.TYPE_INT_ARGB);
        quelle.setRGB(40, 51, 0x804080c0);
        for (var qualitaet : PdfExportQualitaet.values()) {
            Path ziel = tmp.resolve(qualitaet.name() + ".pdf");
            PrintPdfService.schreibePdfAtomar(ziel, 1, qualitaet, i -> quelle, (a, b) -> { }, () -> false);
            try (var pdf = Loader.loadPDF(ziel.toFile())) {
                PDImageXObject bild = seitenbild(pdf.getPage(0));
                assertNotNull(bild.getSoftMask());
                assertEquals(0x804080c0, bild.getImage().getRGB(40, 51));
            }
        }
    }

    private static PDImageXObject pruefeSeite(PDPage seite, BufferedImage quelle, int breite, int hoehe,
                                               PdfExportQualitaet qualitaet) throws IOException {
        PDImageXObject bild = seitenbild(seite);
        assertEquals(breite, bild.getWidth());
        assertEquals(hoehe, bild.getHeight());
        assertEquals(qualitaet == PdfExportQualitaet.ORIGINAL ? COSName.FLATE_DECODE : COSName.DCT_DECODE,
                bild.getCOSObject().getDictionaryObject(COSName.FILTER));
        BufferedImage ergebnis = bild.getImage();
        Color erwartet = new Color(quelle.getRGB(quelle.getWidth() / 2, quelle.getHeight() / 2));
        Color tatsaechlich = new Color(ergebnis.getRGB(breite / 2, hoehe / 2));
        assertEquals(erwartet.getRed(), tatsaechlich.getRed(), 5);
        assertEquals(erwartet.getGreen(), tatsaechlich.getGreen(), 5);
        assertEquals(erwartet.getBlue(), tatsaechlich.getBlue(), 5);

        var tokens = new PDFStreamParser(seite).parse();
        int matrix = java.util.stream.IntStream.range(6, tokens.size())
                .filter(i -> tokens.get(i) instanceof Operator op && op.getName().equals("cm"))
                .findFirst().orElseThrow();
        float drawWidth = ((COSNumber) tokens.get(matrix - 6)).floatValue();
        float drawHeight = ((COSNumber) tokens.get(matrix - 3)).floatValue();
        assertEquals((double) quelle.getWidth() / quelle.getHeight(), drawWidth / drawHeight, 0.0001);
        assertEquals(0, ((COSNumber) tokens.get(matrix - 5)).floatValue(), 0.0001);
        assertEquals(0, ((COSNumber) tokens.get(matrix - 4)).floatValue(), 0.0001);
        return bild;
    }

    private static PDImageXObject seitenbild(PDPage seite) throws IOException {
        var bilder = seite.getResources().getXObjectNames().iterator();
        var bild = assertInstanceOf(PDImageXObject.class, seite.getResources().getXObject(bilder.next()));
        assertFalse(bilder.hasNext());
        return bild;
    }

    private static BufferedImage farbbild(int breite, int hoehe, Color farbe) {
        BufferedImage bild = new BufferedImage(breite, hoehe, BufferedImage.TYPE_INT_RGB);
        var grafik = bild.createGraphics();
        try {
            grafik.setColor(farbe);
            grafik.fillRect(0, 0, breite, hoehe);
            grafik.setColor(Color.BLACK);
            grafik.drawString("Post-Verordnung", 3, 18);
        } finally {
            grafik.dispose();
        }
        return bild;
    }

    private static int[] pixel(BufferedImage bild) {
        return bild.getRGB(0, 0, bild.getWidth(), bild.getHeight(), null, 0, bild.getWidth());
    }
}
