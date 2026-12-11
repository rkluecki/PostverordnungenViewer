package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Bereich;
import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.model.OcrSeitenstand.Qualitaet;
import de.kluecki.ocr.OcrBereich;
import de.kluecki.ocr.OcrStatus;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

final class OcrStatistik extends Bereich {
    private int aktivesRegister;
    OcrStatistik() {
        super("Statistik · gesamter Bereich", Listenzustand.keineAuswahl("Bitte einen Band auswählen."));
    }

    void laden(String text) {
        setInhalt(text == null ? Listenzustand.keineAuswahl("Bitte einen Band auswählen.")
                : Listenzustand.laedt(text));
    }

    void fehler(Runnable erneut) {
        setInhalt(Listenzustand.fehler("Statistik nicht verfügbar.", erneut));
    }

    void zeige(OcrBereich bereich, OcrBereich.Statistik statistik) {
        int gesamt = bereich.seiten().size();
        if (gesamt == 0) {
            setInhalt(Listenzustand.leer("Der gewählte Bereich hat keine Mapping-Seiten."));
            return;
        }
        int fertig = statistik.status().entrySet().stream().filter(e -> e.getKey().abgeschlossen())
                .mapToInt(java.util.Map.Entry::getValue).sum();
        var ocrSeiten = bereich.seiten().stream().filter(s -> s.ocrId() != null).toList();
        long geprueft = ocrSeiten.stream().filter(s -> s.status().abgeschlossen()).count();
        var kopf = new Label(fertig + " von " + gesamt + " abgeschlossen");
        kopf.setWrapText(true);
        var basistext = new Label(ocrSeiten.isEmpty() ? "Keine Seiten mit OCR"
                : "OCR-Prüffortschritt: " + geprueft + " von " + ocrSeiten.size() + " · "
                + prozent((int) geprueft, ocrSeiten.size()));
        basistext.setWrapText(true);
        basistext.getStyleClass().add("ord-ocr-statistik-hinweis");
        kopf.getStyleClass().add("ord-feldtitel");
        var zeilen = new GridPane();
        zeilen.setHgap(10);
        zeilen.setVgap(1);
        int i = 0;
        for (var gruppe : OcrStatus.values()) {
            int anzahl = statistik.status().get(gruppe);
            var name = new Label(switch (gruppe) {
                case ABGESCHLOSSEN_KORRIGIERT -> "Korrigiert";
                case ABGESCHLOSSEN_OHNE_AENDERUNG -> "Ohne Änderung";
                case ABGESCHLOSSEN_KEIN_TEXT -> "Kein Text";
                default -> OcrArbeitsplatz.statustext(gruppe);
            });
            name.setTooltip(new javafx.scene.control.Tooltip(OcrArbeitsplatz.statustext(gruppe)));
            var punkt = new javafx.scene.shape.Circle(4);
            punkt.getStyleClass().add(farbe(gruppe));
            var eintrag = new HBox(6, punkt, name);
            eintrag.setAlignment(Pos.CENTER_LEFT);
            zeilen.addRow(i++, eintrag, zahl(Integer.toString(anzahl)), zahl(prozent(anzahl, gesamt)));
        }
        zeilen.addRow(i, new Label("Auffällige Seiten"), zahl(Integer.toString(statistik.auffaellig())),
                zahl(prozent(statistik.auffaellig(), gesamt)));

        var qualitaet = new VBox(3, new Label("Original-OCR-Qualität"));
        int basis = statistik.qualitaet().values().stream().mapToInt(Integer::intValue).sum();
        qualitaet.getChildren().add(new Label("Bezugsmenge: " + basis + " mit nicht leerem Original"));
        for (var wert : Qualitaet.values()) {
            qualitaet.getChildren().add(new Label(OcrArbeitsplatz.lesbar(wert.name()) + " · " + statistik.qualitaet().get(wert)));
        }
        var legende = new VBox(2, kopf, basistext, zeilen);
        var grafik = ring(statistik, gesamt);
        var inhalt = new HBox(10, legende, grafik);
        inhalt.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(grafik, javafx.scene.layout.Priority.ALWAYS);
        var rollen = new ScrollPane(inhalt);
        grafik.maxHeightProperty().bind(Bindings.createDoubleBinding(() -> Math.max(0,
                rollen.getViewportBounds().getHeight() - inhalt.getInsets().getTop() - inhalt.getInsets().getBottom()),
                rollen.viewportBoundsProperty(), inhalt.insetsProperty()));
        rollen.setFitToWidth(true);
        rollen.setFitToHeight(true);
        var qualitaetswerte = new ScrollPane(qualitaet);
        var register = new javafx.scene.control.TabPane(new javafx.scene.control.Tab("Bearbeitung", rollen),
                new javafx.scene.control.Tab("Original-OCR-Qualität", qualitaetswerte));
        register.setTabClosingPolicy(javafx.scene.control.TabPane.TabClosingPolicy.UNAVAILABLE);
        register.getSelectionModel().select(aktivesRegister);
        register.getSelectionModel().selectedIndexProperty().addListener((o, a, n) -> aktivesRegister = n.intValue());
        inhalt.getStyleClass().add("ord-ocr-statistik");
        qualitaet.getStyleClass().add("ord-ocr-statistik");
        setInhalt(register);
    }

    private static Label zahl(String text) {
        var label = new Label(text);
        javafx.scene.layout.GridPane.setHalignment(label, javafx.geometry.HPos.RIGHT);
        return label;
    }

    static StackPane ring(OcrBereich.Statistik statistik, int gesamt) {
        var grafik = new StackPane();
        double basisgroesse = 104;
        grafik.getStyleClass().add("ord-ocr-ring-flaeche");
        grafik.setMinSize(72, 0);
        grafik.setPrefSize(basisgroesse, basisgroesse);
        if (gesamt <= 0) return grafik;
        var ring = new Group();
        double radius = 42;
        var grundring = new javafx.scene.shape.Circle(radius);
        grundring.getStyleClass().add("ord-ocr-ring-grund");
        ring.getChildren().add(grundring);
        var segmente = anteile(statistik, gesamt);
        double winkel = 90;
        for (var anteil : segmente) {
            double luecke = segmente.size() > 1 ? Math.min(2, anteil.winkel() * 0.18) : 0;
            javafx.scene.shape.Shape segment;
            if (segmente.size() == 1) {
                segment = new javafx.scene.shape.Circle(radius);
            } else {
                var bogen = new Arc(0, 0, radius, radius, winkel - luecke / 2, luecke - anteil.winkel());
                bogen.setType(ArcType.OPEN);
                segment = bogen;
            }
            segment.getStyleClass().addAll("ord-ocr-ring", farbe(anteil.status()));
            ring.getChildren().add(segment);
            javafx.scene.control.Tooltip.install(segment, new javafx.scene.control.Tooltip(
                    OcrArbeitsplatz.statustext(anteil.status()) + " · " + statistik.status().get(anteil.status())
                            + " · " + prozent(statistik.status().get(anteil.status()), gesamt)));
            winkel -= anteil.winkel();
        }
        var anzahl = new Label(NumberFormat.getIntegerInstance(java.util.Locale.GERMANY).format(gesamt));
        anzahl.getStyleClass().add("ord-ocr-ring-anzahl");
        var einheit = new Label(gesamt == 1 ? "Seite" : "Seiten");
        einheit.getStyleClass().add("ord-ocr-statistik-hinweis");
        var mitte = new VBox(0, anzahl, einheit);
        mitte.setAlignment(Pos.CENTER);
        mitte.setMouseTransparent(true);
        var zeichnung = new StackPane(ring, mitte);
        zeichnung.setMinSize(basisgroesse, basisgroesse);
        zeichnung.setPrefSize(basisgroesse, basisgroesse);
        zeichnung.setMaxSize(basisgroesse, basisgroesse);
        var massstab = Bindings.min(grafik.widthProperty(), grafik.heightProperty()).divide(basisgroesse);
        zeichnung.scaleXProperty().bind(massstab);
        zeichnung.scaleYProperty().bind(massstab);
        grafik.getChildren().add(new Group(zeichnung));
        grafik.setAccessibleText(gesamt + " Seiten, Aufteilung siehe Legende.");
        return grafik;
    }

    record Anteil(OcrStatus status, double winkel) {}

    static List<Anteil> anteile(OcrBereich.Statistik statistik, int gesamt) {
        if (gesamt <= 0) return List.of();
        var ergebnis = new ArrayList<Anteil>();
        for (var status : OcrStatus.values()) {
            int anzahl = statistik.status().getOrDefault(status, 0);
            if (anzahl > 0) ergebnis.add(new Anteil(status, anzahl * 360.0 / gesamt));
        }
        return ergebnis;
    }

    private static String prozent(int anzahl, int gesamt) {
        var format = NumberFormat.getPercentInstance(java.util.Locale.GERMANY);
        format.setMaximumFractionDigits(1);
        return format.format((double) anzahl / gesamt);
    }

    private static String farbe(OcrStatus status) {
        return "ord-ocr-status-" + status.ordinal();
    }
}
