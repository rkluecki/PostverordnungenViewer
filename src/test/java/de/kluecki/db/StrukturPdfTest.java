package de.kluecki.db;

import de.kluecki.db.Explorersteuerung.Strukturziel;
import de.kluecki.db.Quellenstruktur.Knoten;
import de.kluecki.db.UI.gestaltung.Symbole.Linie;
import de.kluecki.db.model.HeftEintrag;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class StrukturPdfTest {
    private static final String QUELLE = "Musterbestand · Postverordnungsblatt (synthetische Beispieldaten)";
    private static final LocalDate DATUM = LocalDate.now();
    private static final String LANG = "Verordnung über die Annahme, Beförderung und Zustellung der Briefe, "
            + "Zeitungen und Fahrpostsendungen auf den neu eingerichteten Postkursen";
    private final AtomicInteger zugriffe = new AtomicInteger();

    private final Quellenstruktur.Lader lader = new Quellenstruktur.Lader(new Explorersteuerung.Quellen() {
        public List<de.kluecki.db.model.Heft> hefte(int band) {
            return IntStream.rangeClosed(1, 40).mapToObj(StrukturPdfTest::modell).toList();
        }
        public List<HeftEintrag> hefteintraege(int heft) {
            zugriffe.incrementAndGet();
            return IntStream.of(1, 2).mapToObj(n -> {
                int seite = heft * 8 - 7 + (n - 1) * 4;
                HeftEintrag e = new HeftEintrag();
                e.setHeftEintragID(heft * 10 + n);
                e.setNro("" + (heft * 2 - 2 + n));
                e.setTitel(n == 1 ? LANG : "Bekanntmachung über neue Gebühren für eingeschriebene Sendungen");
                e.setDatum(LocalDate.of(1843, 1, 1).plusWeeks(heft - 1));
                e.setSeiteVon(seite);
                e.setSeiteBis(seite + 3);
                return e;
            }).toList();
        }

        public List<InhaltTabellenEintrag> inhalte(int id) {
            boolean kurs = id % 10 == 1;
            int seite = (id / 10) * 8 - 7 + (kurs ? 0 : 4);
            return List.of(zeile(id, 1, kurs ? "Annahme der Briefpost" : "Erhebung der Gebühr", seite, 2),
                    zeile(id, 2, kurs ? "Abgang und Ankunft der Fahrpost" : "Ausnahmen", seite + 2, 2));
        }

        public List<InhaltTabellenEintrag> abschnitte(int id) {
            int seite = (id / 100) * 8 - 7 + (id / 10 % 10 - 1) * 4 + (id % 10 - 1) * 2;
            boolean kurs = id / 10 % 10 == 1;
            return List.of(zeile(id, 1, kurs ? "Werktage" : "Inländische Sendungen", seite, 1),
                    zeile(id, 2, kurs ? "Sonn- und Feiertage" : "Sendungen ins Ausland", seite + 1, 1));
        }
    });

    private static InhaltTabellenEintrag zeile(int id, int nr, String titel, int von, int laenge) {
        var wert = new InhaltTabellenEintrag("" + nr, titel, null);
        wert.setInhaltseinheitId(id * 10 + nr);
        wert.setSeiteVon(von);
        wert.setSeiteBis(von + laenge - 1);
        return wert;
    }

    private static de.kluecki.db.model.Heft modell(int nr) {
        var h = new de.kluecki.db.model.Heft();
        h.setHeftID(nr);
        h.setBandID(7);
        h.setHeftNummer("" + nr);
        h.setTitel("Postverordnungsblatt");
        h.setAusgabeDatum(LocalDate.of(1843, 1, 3).plusWeeks(nr - 1));
        h.setSeiteVon(nr * 8 - 7);
        h.setSeiteBis(nr * 8);
        return h;
    }

    private static Knoten heft(int nr) {
        return new Knoten("Heft", Linie.BOOK_OPEN, "" + nr, "Postverordnungsblatt",
                LocalDate.of(1843, 1, 3).plusWeeks(nr - 1), nr * 8 - 7, nr * 8,
                List.of(), new Strukturziel(7, nr, null, null, null));
    }

    private static Knoten band(List<Knoten> hefte) {
        return new Knoten("Band", Linie.BOOK_TEXT, null, "1843", null, null, null, hefte, null);
    }

    private String beispiel(String name, Knoten start, boolean komplett) throws Exception {
        var ziel = Path.of("target", "Quellenstruktur-" + name + ".pdf");
        try (var pdf = new PDDocument()) {
            double[] anteil = {0};
            StrukturPdf.inhalt(QUELLE, "1843", start, komplett, lader, DATUM).zeichne(pdf, (i, n) -> {
                assertTrue(i / (double)n >= anteil[0]);
                anteil[0] = i / (double)n;
            }, () -> false);
            assertEquals(1, anteil[0]);
            pdf.save(ziel.toFile());
        }
        try (var pdf = Loader.loadPDF(ziel.toFile())) {
            if (name.equals("Band")) assertTrue(pdf.getNumberOfPages() > 10);
            var stripper = new PDFTextStripper();
            StringBuilder inhalt = new StringBuilder();
            for (int i = 1; i <= pdf.getNumberOfPages(); i++) {
                stripper.setStartPage(i);
                stripper.setEndPage(i);
                String text = stripper.getText(pdf);
                assertTrue(text.contains("Musterbestand") && text.contains("1843"));
                assertTrue(text.contains("Seite " + i + " von " + pdf.getNumberOfPages()));
                assertTrue(text.contains("Heft "));
                assertFalse(pdf.getPage(i - 1).getResources().getXObjectNames().iterator().hasNext());
                inhalt.append(text);
            }
            ImageIO.write(new PDFRenderer(pdf).renderImage(0), "png", Path.of("target", "PDF-" + name + ".png").toFile());
            return inhalt.toString().replaceAll("\\s+", " ");
        }
    }

    @Test void heftMitOriginaltitel() throws Exception {
        String text = beispiel("Heft", heft(1), true);
        assertTrue(text.contains(LANG));
        assertTrue(text.contains("03.01.1843") && text.contains("S. 1–8"));
        assertTrue(text.contains("Abschnitt 2"));
    }

    private static String export(Knoten start, boolean komplett, Quellenstruktur.Lader bestand) throws Exception {
        try (var pdf = new PDDocument()) {
            StrukturPdf.inhalt(QUELLE, "1843", start, komplett, bestand, DATUM)
                    .zeichne(pdf, (i, n) -> {}, () -> false);
            var bytes = new java.io.ByteArrayOutputStream();
            pdf.save(bytes);
            try (var gelesen = Loader.loadPDF(bytes.toByteArray())) {
                return new PDFTextStripper().getText(gelesen);
            }
        }
    }

    @Test void b1NeuerEintragUndNeuesHeftTrotzVorgefuelltemCache() throws Exception {
        class Bestand implements Explorersteuerung.Quellen {
            int stand = 1;
            public List<de.kluecki.db.model.Heft> hefte(int id) {
                if (stand == 4) throw new IllegalStateException("Heftliste fehlt");
                return IntStream.rangeClosed(1, stand).mapToObj(StrukturPdfTest::modell).toList();
            }
            public List<HeftEintrag> hefteintraege(int id) {
                if (stand == 3) throw new IllegalStateException("Einträge fehlen");
                return IntStream.rangeClosed(1, stand).mapToObj(n -> {
                    var e = new HeftEintrag();
                    e.setHeftEintragID(id * 10 + n);
                    e.setTitel(n == 1 ? "Erster Eintrag" : "Später ergänzt");
                    return e;
                }).toList();
            }
            public List<InhaltTabellenEintrag> inhalte(int id) { return List.of(); }
            public List<InhaltTabellenEintrag> abschnitte(int id) { return List.of(); }
        }
        var db = new Bestand();
        var cache = new Quellenstruktur.Lader(db);
        Knoten alt = heft(1).mitKindern(cache.lese(heft(1).ziel(), true, () -> false));
        assertEquals(1, alt.kinder().size());
        db.stand = 2;
        assertTrue(export(alt, true, cache).contains("Später ergänzt"));
        String text = export(band(List.of(alt)), true, cache);
        assertTrue(text.contains("Heft 2") && text.contains("Später ergänzt"));
        db.stand = 3;
        assertThrows(java.io.IOException.class, () -> export(alt, true, cache));
        db.stand = 4;
        assertThrows(java.io.IOException.class, () -> export(alt, true, cache));
    }

    @Test void zeichenvorratUndFehlermeldungMitKartenbezug() throws Exception {
        // Vereinigung der in Quelle, Heft, HeftEintrag und Inhaltseinheit gelesenen Zeichen.
        String bestand = " (),-./0123456789:ABCDEFGHIJKLMNOPRSTUVWXZ_abcdefghijklmnoprstuvwxyz§ÄÜßäöü";
        String extra = "ſ ½ ✓ ℔";
        var ziel = heft(1).ziel().kind(11).kind(111).kind(1112);
        var karte = new Knoten("Abschnitt", Linie.ALIGN_LEFT, "2", bestand + " " + extra, null, 2, 2, List.of(), ziel);
        String text = export(karte, false, lader).replaceAll("\\s+", "");
        assertTrue(text.contains((bestand + extra).replace(" ", "")), text);
        var fehler = assertThrows(java.io.IOException.class, () -> export(new Knoten("Abschnitt", Linie.ALIGN_LEFT,
                "2", "Titel" + (char)1, null, 2, 2, List.of(), ziel), false, lader));
        assertTrue(fehler.getMessage().contains("U+0001") && fehler.getMessage().contains("Abschnitt-ID 1112"));
    }

    @Test void nurSichtbareZweigeOhneNachladen() throws Exception {
        var eintraege = lader.lese(heft(1).ziel(), true, () -> false);
        var offen = heft(1).mitKindern(List.of(eintraege.getFirst(), eintraege.getLast().mitKindern(List.of())));
        String text = beispiel("Ansicht", band(List.of(offen, heft(2), heft(3), heft(4))), false);
        assertTrue(text.contains("Heft 4") && text.contains("Werktage"));
        assertFalse(text.contains("Erhebung der Gebühr"));
        assertEquals(1, zugriffe.get());
    }

    @Test void kompletterBand() throws Exception {
        String text = beispiel("Band", band(IntStream.rangeClosed(1, 40).mapToObj(StrukturPdfTest::heft).toList()), true);
        assertEquals(40, zugriffe.get());
        assertTrue(text.contains("Heft 40") && text.contains("Hefteintrag 80") && text.contains("S. 320"));
        assertEquals(160, text.split("Abschnitt 2 ", -1).length - 1);
    }

    @Test void abbruchVorZweitemHeft() throws Exception {
        try (var pdf = new PDDocument()) {
            var job = StrukturPdf.inhalt(QUELLE, "1843", band(List.of(heft(1), heft(2))), true, lader, DATUM);
            var schritt = new AtomicInteger();
            assertThrows(CancellationException.class, () -> job.zeichne(pdf,
                    (i, n) -> schritt.set(i), () -> schritt.get() > 0));
            assertEquals(1, zugriffe.get());
            assertEquals(0, pdf.getNumberOfPages());
        }
    }

    @Test void umbruchWiederholtElternUndVergroessertSeiteNurFuerUeberlangeKarte() throws Exception {
        var abschnitte = IntStream.rangeClosed(1, 28).mapToObj(i ->
                new Knoten("Abschnitt", Linie.ALIGN_LEFT, "" + i, i == 17 ? LANG.repeat(30) + " Schlusswort" : "Inhalt",
                        null, i, i, List.of(), null)).toList();
        var eltern = new Knoten("Inhaltseinheit", Linie.LIST, "1", "Bezug", null, 1, 28, abschnitte, null);
        var eintrag = new Knoten("Hefteintrag", Linie.FILE_TEXT, "2", "Verfügung", null, 1, 28, List.of(eltern), null);
        try (var pdf = new PDDocument()) {
            StrukturPdf.inhalt(QUELLE, "1843", heft(1).mitKindern(List.of(eintrag)), false, lader, DATUM)
                    .zeichne(pdf, (i, n) -> {}, () -> false);
            var bytes = new java.io.ByteArrayOutputStream();
            pdf.save(bytes);
            try (var ausgabe = Loader.loadPDF(bytes.toByteArray())) {
                assertTrue(ausgabe.getNumberOfPages() >= 4);
                int gross = 0;
                for (int i = 0; i < ausgabe.getNumberOfPages(); i++) {
                    var leser = new PDFTextStripper();
                    leser.setStartPage(i + 1);
                    leser.setEndPage(i + 1);
                    String text = leser.getText(ausgabe);
                    assertTrue(text.contains("Heft 1") && text.contains("Hefteintrag 2") && text.contains("Bezug"));
                    if (ausgabe.getPage(i).getMediaBox().getHeight() > 843) {
                        assertTrue(text.contains("Abschnitt 17") && text.contains("Schlusswort"));
                        gross++;
                    }
                }
                assertEquals(1, gross);
            }
        }
    }
}
