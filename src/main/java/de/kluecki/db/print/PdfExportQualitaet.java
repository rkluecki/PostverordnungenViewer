package de.kluecki.db.print;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;

enum PdfExportQualitaet {
    ORIGINAL("Original – verlustfrei, volle Auflösung", 0, 0),
    RECHERCHE("Recherche – gut lesbar, kleinere Datei", 3200, 0.88f),
    KOMPAKT("Kompakt – für Weitergabe und Versand", 1800, 0.72f);

    private final String beschriftung;
    private final int maximaleKante;
    private final float jpegQualitaet;

    PdfExportQualitaet(String beschriftung, int maximaleKante, float jpegQualitaet) {
        this.beschriftung = beschriftung;
        this.maximaleKante = maximaleKante;
        this.jpegQualitaet = jpegQualitaet;
    }

    @Override
    public String toString() {
        return beschriftung;
    }

    PDImageXObject kodiere(PDDocument dokument, BufferedImage original) throws IOException {
        if (this == ORIGINAL) {
            return LosslessFactory.createFromImage(dokument, original);
        }

        boolean transparent = original.getColorModel().hasAlpha();
        double faktor = Math.min(1.0, (double) maximaleKante / Math.max(original.getWidth(), original.getHeight()));
        int breite = Math.max(1, (int) Math.round(original.getWidth() * faktor));
        int hoehe = Math.max(1, (int) Math.round(original.getHeight() * faktor));
        // JPEG braucht ein kompatibles RGB-Bild. Für Transparenz bleibt die Alphamaske erhalten.
        int typ = transparent ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        if (faktor == 1.0 && original.getType() == typ) {
            return transparent ? LosslessFactory.createFromImage(dokument, original)
                    : JPEGFactory.createFromImage(dokument, original, jpegQualitaet);
        }

        BufferedImage kopie = new BufferedImage(breite, hoehe, typ);
        var grafik = kopie.createGraphics();
        try {
            grafik.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            grafik.drawImage(original, 0, 0, breite, hoehe, null);
        } finally {
            grafik.dispose();
        }
        try {
            return transparent ? LosslessFactory.createFromImage(dokument, kopie)
                    : JPEGFactory.createFromImage(dokument, kopie, jpegQualitaet);
        } finally {
            kopie.flush();
        }
    }
}
