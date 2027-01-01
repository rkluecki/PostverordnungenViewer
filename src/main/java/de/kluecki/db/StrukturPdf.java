package de.kluecki.db;

import de.kluecki.db.Quellenstruktur.Knoten;
import de.kluecki.db.print.PrintPdfService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Grafische Ausgabe des logischen Baums, unabhängig von Bildschirmgröße und Zoom. */
final class StrukturPdf {
    private static final float BREITE = PDRectangle.A3.getHeight(), RAND = 30, LUECKE = 32;
    private static final Color GRUEN = new Color(0x104B34), TEXT = new Color(0x24352D),
            CREME = new Color(0xF6F2E7), PAPIER = new Color(0xFFFDF7), KOPF = new Color(0xE4EDDD);
    private final PDDocument pdf;
    private final PDType0Font normal, fett;
    private final List<PDType0Font> ersatz = new ArrayList<>();
    private boolean ersatzGeladen;
    private final float breite, oben;
    private final List<String> quelle;
    private final String datum, umfang;
    private final BooleanSupplier abbruch;
    private final List<Seite> seiten = new ArrayList<>();

    static PrintPdfService.PdfInhalt inhalt(String quelle, String band, Knoten start, boolean komplett,
                                            Quellenstruktur.Lader lader, LocalDate datum) {
        return (pdf, fortschritt, abbruch) -> {
            boolean gesamt = start.ziel() == null;
            var hefte = gesamt ? start.kinder() : List.of(start);
            int ladeAnteil = komplett ? 70 : 0;
            fortschritt.melde(0, 100);
            if (komplett) {
                // Ein vollständiger Export übernimmt weder die alte Heftliste noch geladene Zweige.
                pruefe(abbruch);
                if (hefte == null || hefte.isEmpty()) throw new IOException("Kein gesicherter Bandbezug.");
                var frisch = lader.frisch();
                var bestand = frisch.hefte(hefte.getFirst().ziel().band());
                hefte = gesamt ? bestand : bestand.stream().filter(h -> h.ziel().equals(start.ziel())).toList();
                if (hefte.isEmpty()) throw new IOException("Heft oder Band ist nicht mehr verfügbar.");
                var alle = new ArrayList<Knoten>();
                for (Knoten heft : hefte) {
                    pruefe(abbruch);
                    try {
                        alle.add(heft.mitKindern(frisch.lese(heft.ziel(), true, abbruch)));
                    } catch (CancellationException ex) {
                        throw ex;
                    } catch (Exception ex) {
                        throw new IOException("Lesen fehlgeschlagen: " + heft.kopf(), ex);
                    }
                    fortschritt.melde(ladeAnteil * alle.size() / hefte.size(), 100);
                }
                hefte = alle;
            }
            pruefe(abbruch);
            String titel = (quelle == null || quelle.isBlank() ? "" : quelle + "   ·   ") + "Band " + band;
            String umfang = (gesamt ? "Gesamter Band" : "Einzelheft") + "   /   "
                    + (komplett ? "Vollständig aufgeklappt" : "Aktuelle Ansicht");
            var ausgabe = new StrukturPdf(pdf, titel, datum, umfang, gesamt ? 5 : 4, abbruch);
            ausgabe.plane(gesamt ? start.mitKindern(hefte) : hefte.getFirst(), new ArrayList<>());
            int anzahl = ausgabe.seiten.size();
            int geplant = ladeAnteil + (100 - ladeAnteil) / 3;
            for (int i = 0; i < anzahl; i++) {
                fortschritt.melde(geplant + (100 - geplant) * i / anzahl, 100);
                ausgabe.zeichne(ausgabe.seiten.get(i), i + 1);
            }
            fortschritt.melde(100, 100);
            return 0;
        };
    }

    private static void pruefe(BooleanSupplier abbruch) {
        if (abbruch.getAsBoolean()) throw new CancellationException();
    }

    private StrukturPdf(PDDocument pdf, String titel, LocalDate datum, String umfang, int spalten,
                        BooleanSupplier abbruch) throws IOException {
        this.pdf = pdf;
        this.abbruch = abbruch;
        this.umfang = umfang;
        this.datum = DateTimeFormatter.ofPattern("dd.MM.yyyy").format(datum);
        pdf.getDocumentInformation().setTitle("Quellenstruktur · " + titel);
        pdf.getDocumentInformation().setCreator("Ordinata");
        normal = schrift(pdf, "segoeui.ttf", "DejaVuSans.ttf");
        fett = schrift(pdf, "segoeuib.ttf", "DejaVuSans-Bold.ttf");
        breite = (BREITE - 2 * RAND - (spalten - 1) * LUECKE) / spalten;
        quelle = umbrechen(titel, normal, 12, BREITE - 2 * RAND, "Quellenbezeichnung " + titel);
        oben = 65 + quelle.size() * 16;
    }

    /** Schriftdatei aus dem Windows-Ordner der Umgebung; null, wenn Ordner oder Datei fehlt. */
    private static Path windowsSchrift(String name) {
        String windows = System.getenv("SystemRoot");
        if (windows == null || windows.isBlank()) return null;
        Path datei = Path.of(windows, "Fonts", name);
        return Files.isRegularFile(datei) ? datei : null;
    }

    private static PDType0Font schrift(PDDocument pdf, String windows, String linux) throws IOException {
        Path datei = windowsSchrift(windows);
        if (datei == null) datei = Path.of("/usr/share/fonts/truetype/dejavu", linux);
        if (!Files.isRegularFile(datei)) throw new IOException("PDF-Schrift fehlt: " + windows);
        return PDType0Font.load(pdf, datei.toFile());
    }

    private PDType0Font schriftFuer(PDType0Font font, int code, String karte) throws IOException {
        String zeichen = Character.toString(code);
        if (!Character.isISOControl(code)) {
            try {
                font.encode(zeichen);
                return font;
            } catch (IllegalArgumentException fehlt) {
                if (!ersatzGeladen) {
                    ersatzGeladen = true;
                    for (String name : List.of("seguisym.ttf", "arial.ttf", "l_10646.ttf")) {
                        Path pfad = windowsSchrift(name);
                        if (pfad != null) ersatz.add(PDType0Font.load(pdf, pfad.toFile()));
                    }
                }
                for (var alternative : ersatz) {
                    try {
                        alternative.encode(zeichen);
                        return alternative;
                    } catch (IllegalArgumentException nichtVorhanden) {
                        // Nächste Schrift versuchen, nie durch ein anderes Zeichen ersetzen.
                    }
                }
            }
        }
        throw new IOException("Zeichen U+%04X ist nicht darstellbar. Betroffen: %s".formatted(code, karte));
    }

    private List<String> umbrechen(String text, PDType0Font font, float groesse, float platz, String karte) throws IOException {
        List<String> zeilen = new ArrayList<>();
        if (text == null || text.isEmpty()) return zeilen;
        for (String absatz : text.split("\\r\\n|\\r|\\n", -1)) {
            int start = 0;
            do {
                int ende = start, leer = -1;
                float belegt = 0;
                while (ende < absatz.length()) {
                    int naechstes = ende + Character.charCount(absatz.codePointAt(ende));
                    var schrift = schriftFuer(font, absatz.codePointAt(ende), karte);
                    belegt += schrift.getStringWidth(absatz.substring(ende, naechstes)) * groesse / 1000;
                    if (belegt > platz && ende > start) break;
                    if (absatz.charAt(ende) == ' ') leer = naechstes;
                    ende = naechstes;
                }
                if (ende < absatz.length() && leer > start) ende = leer;
                zeilen.add(absatz.substring(start, ende));
                start = ende;
            } while (start < absatz.length());
        }
        return zeilen;
    }

    private record Karte(List<String> kopf, List<String> titel, List<String> meta) {
        float leiste() { return 14 + 14 * kopf.size(); }
        float hoehe() { return leiste() + 12 + titel.size() * 15 + (meta.isEmpty() ? 0 : 5 + meta.size() * 13); }
    }

    private record Position(Karte karte, int spalte, float y, Position eltern) {}

    private void plane(Knoten k, List<Karte> pfad) throws IOException {
        pruefe(abbruch);
        var ziel = k.ziel();
        String bezug = k.kopf() + (ziel == null ? "" : " (Band-ID " + ziel.band() + ", Heft-ID " + ziel.heft()
                + (ziel.eintrag() == null ? "" : ", Eintrag-ID " + ziel.eintrag())
                + (ziel.inhalt() == null ? "" : ", Inhalts-ID " + ziel.inhalt())
                + (ziel.abschnitt() == null ? "" : ", Abschnitt-ID " + ziel.abschnitt()) + ")");
        pfad.add(new Karte(umbrechen(k.kopf(), fett, 11, breite - 38, bezug),
                umbrechen(k.titel(), normal, 11, breite - 20, bezug), umbrechen(k.angaben(), normal, 10, breite - 20, bezug)));
        if (k.kinder().isEmpty()) {
            if (seiten.isEmpty() || !seiten.getLast().platziere(pfad)) {
                Seite neu = new Seite();
                neu.platziere(pfad);
                seiten.add(neu);
            }
        } else {
            for (var kind : k.kinder()) plane(kind, pfad);
        }
        pfad.removeLast();
    }

    /** Gemeinsame Vorfahren stehen einmal pro Seite. Ein neuer Teilbaum beginnt
     * unterhalb aller Karten des vorherigen Teilbaums ab der ersten neuen Spalte. */
    private final class Seite {
        final List<Position> karten = new ArrayList<>();
        final Position[] letzte = new Position[5];
        float hoehe = PDRectangle.A3.getWidth();

        boolean platziere(List<Karte> pfad) throws IOException {
            int ab = 0;
            while (ab < pfad.size() && letzte[ab] != null && letzte[ab].karte == pfad.get(ab)) ab++;
            float y = oben;
            for (int i = ab; i < letzte.length; i++) {
                Position p = letzte[i];
                if (p != null) y = Math.max(y, p.y + p.karte.hoehe() + 14);
            }
            float ende = y;
            for (int i = ab; i < pfad.size(); i++) ende = Math.max(ende, y + pfad.get(i).hoehe());
            if (ende > hoehe - 44 && !karten.isEmpty()) return false;
            hoehe = Math.max(hoehe, ende + 44);
            if (hoehe > 14400) throw new IOException("Eine Karte überschreitet die maximale PDF-Seitenhöhe.");
            for (int i = ab; i < pfad.size(); i++) {
                letzte[i] = new Position(pfad.get(i), i, y, i == 0 ? null : letzte[i - 1]);
                karten.add(letzte[i]);
            }
            return true;
        }
    }

    private void zeichne(Seite seite, int nummer) throws IOException {
        pruefe(abbruch);
        float h = seite.hoehe;
        var blatt = new PDPage(new PDRectangle(BREITE, h));
        pdf.addPage(blatt);
        try (var stift = new PDPageContentStream(pdf, blatt)) {
            stift.setNonStrokingColor(CREME);
            stift.addRect(0, 0, BREITE, h);
            stift.fill();
            stift.setNonStrokingColor(GRUEN);
            stift.addRect(0, h - oben + 18, BREITE, oben - 18);
            stift.fill();
            text(stift, fett, 18, PAPIER, RAND, h - 28, "Quellenstruktur");
            rechts(stift, umfang, h - 27, PAPIER);
            float baseline = h - 48;
            for (String zeile : quelle) {
                text(stift, normal, 12, PAPIER, RAND, baseline, zeile);
                baseline -= 16;
            }
            text(stift, normal, 10, GRUEN, RAND, 18, "Ordinata   ·   Export vom " + datum);
            rechts(stift, "Seite " + nummer + " von " + seiten.size(), 18, GRUEN);
            stift.setStrokingColor(GRUEN);
            stift.setLineWidth(1.4f);
            for (Position p : seite.karten) {
                pruefe(abbruch);
                float x = RAND + p.spalte * (breite + LUECKE);
                float y = h - p.y;
                if (p.eltern != null) {
                    float von = h - p.eltern.y - 14;
                    stift.moveTo(x - LUECKE, von);
                    stift.lineTo(x - LUECKE / 2, von);
                    stift.lineTo(x - LUECKE / 2, y - 14);
                    stift.lineTo(x, y - 14);
                    stift.stroke();
                }
                zeichneKarte(stift, p.karte, x, y);
            }
        }
    }

    private void zeichneKarte(PDPageContentStream s, Karte k, float x, float y) throws IOException {
        float unten = y - k.hoehe(), rechts = x + breite;
        s.saveGraphicsState();
        s.moveTo(x + 8, y);
        s.lineTo(rechts - 8, y);
        s.curveTo(rechts - 3, y, rechts, y - 3, rechts, y - 8);
        s.lineTo(rechts, unten + 8);
        s.curveTo(rechts, unten + 3, rechts - 3, unten, rechts - 8, unten);
        s.lineTo(x + 8, unten);
        s.curveTo(x + 3, unten, x, unten + 3, x, unten + 8);
        s.lineTo(x, y - 8);
        s.curveTo(x, y - 3, x + 3, y, x + 8, y);
        s.closePath();
        s.clip();
        s.setNonStrokingColor(PAPIER);
        s.addRect(x, unten, breite, k.hoehe());
        s.fill();
        s.setNonStrokingColor(KOPF);
        s.addRect(x, y - k.leiste(), breite, k.leiste());
        s.fill();
        s.restoreGraphicsState();
        // Kleines Dokumentzeichen in der Kopfleiste.
        s.setLineWidth(1);
        s.addRect(x + 10, y - 20, 10, 12);
        for (int i = 0; i < 3; i++) {
            s.moveTo(x + 12, y - 11 - 3 * i);
            s.lineTo(x + 18 - i, y - 11 - 3 * i);
        }
        s.stroke();
        s.setLineWidth(1.4f);
        float basis = y - 18;
        for (var z : k.kopf) {
            text(s, fett, 11, GRUEN, x + 27, basis, z);
            basis -= 14;
        }
        basis = y - k.leiste() - 16;
        for (var z : k.titel) {
            text(s, normal, 11, TEXT, x + 10, basis, z);
            basis -= 15;
        }
        for (var z : k.meta) {
            text(s, normal, 10, GRUEN, x + 10, basis - 3, z);
            basis -= 13;
        }
    }

    private void rechts(PDPageContentStream s, String wert, float y, Color farbe) throws IOException {
        text(s, normal, 10, farbe, BREITE - RAND - normal.getStringWidth(wert) / 100, y, wert);
    }

    private void text(PDPageContentStream s, PDType0Font font, float groesse, Color farbe,
                             float x, float y, String wert) throws IOException {
        s.beginText();
        s.setNonStrokingColor(farbe);
        s.setFont(font, groesse);
        s.newLineAtOffset(x, y);
        int start = 0;
        var aktiv = font;
        for (int i = 0; i < wert.length();) {
            int code = wert.codePointAt(i);
            var schrift = schriftFuer(font, code, "Seitenbeschriftung");
            if (schrift != aktiv) {
                if (start < i) s.showText(wert.substring(start, i));
                s.setFont(schrift, groesse);
                aktiv = schrift;
                start = i;
            }
            i += Character.charCount(code);
        }
        if (start < wert.length()) s.showText(wert.substring(start));
        s.endText();
    }
}
