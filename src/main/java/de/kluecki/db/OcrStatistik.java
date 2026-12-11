package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Bereich;
import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.model.OcrSeitenstand.Qualitaet;
import de.kluecki.ocr.OcrBereich;
import de.kluecki.ocr.OcrStatus;
import javafx.geometry.Pos;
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

    void zeige(OcrBereich bereich) {
        int gesamt = bereich.seiten().size();
        if (gesamt == 0) {
            setInhalt(Listenzustand.leer("Der gewählte Bereich hat keine Mapping-Seiten."));
            return;
        }
        var statistik = bereich.statistik();
        int fertig = statistik.status().entrySet().stream().filter(e -> e.getKey().abgeschlossen())
                .mapToInt(java.util.Map.Entry::getValue).sum();
        var kopf = new Label(fertig + " von " + gesamt + " abgeschlossen · " + prozent(fertig, gesamt));
        kopf.getStyleClass().add("ord-feldtitel");
        var zeilen = new GridPane();
        zeilen.setHgap(10);
        zeilen.setVgap(3);
        int i = 0;
        for (var gruppe : OcrStatus.values()) {
            int anzahl = statistik.status().get(gruppe);
            var name = new Label(OcrArbeitsplatz.statustext(gruppe));
            var punkt = new javafx.scene.shape.Circle(4);
            punkt.getStyleClass().add(farbe(gruppe));
            zeilen.addRow(i++, new HBox(6, punkt, name), new Label(Integer.toString(anzahl)),
                    new Label(prozent(anzahl, gesamt)));
        }
        zeilen.addRow(i, new Label("Auffällige Seiten"), new Label(Integer.toString(statistik.auffaellig())),
                new Label(prozent(statistik.auffaellig(), gesamt)));

        var qualitaet = new VBox(3, new Label("Original-OCR-Qualität"));
        int basis = statistik.qualitaet().values().stream().mapToInt(Integer::intValue).sum();
        qualitaet.getChildren().add(new Label("Bezugsmenge: " + basis + " mit nicht leerem Original"));
        for (var wert : Qualitaet.values()) {
            qualitaet.getChildren().add(new Label(OcrArbeitsplatz.lesbar(wert.name()) + " · " + statistik.qualitaet().get(wert)));
        }
        var inhalt = new HBox(10, ring(statistik, gesamt), new VBox(5, kopf, zeilen));
        var rollen = new ScrollPane(inhalt);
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

    static StackPane ring(OcrBereich.Statistik statistik, int gesamt) {
        var grafik = new StackPane();
        grafik.setMinSize(106, 106);
        grafik.setPrefSize(112, 112);
        grafik.setMaxSize(112, 112);
        if (gesamt <= 0) return grafik;
        var ring = new javafx.scene.Group();
        double winkel = 90;
        for (var anteil : anteile(statistik, gesamt)) {
            var bogen = new Arc(0, 0, 44, 44, winkel, -anteil.winkel());
            bogen.setType(ArcType.OPEN);
            bogen.getStyleClass().addAll("ord-ocr-ring", farbe(anteil.status()));
            ring.getChildren().add(bogen);
            winkel -= anteil.winkel();
        }
        // Feste Zeichenfläche hält den Ring auch dann zentriert, wenn ein Segment sehr klein ist.
        var rahmen = new javafx.scene.shape.Rectangle(-52, -52, 104, 104);
        rahmen.setFill(javafx.scene.paint.Color.TRANSPARENT);
        ring.getChildren().addFirst(rahmen);
        var mitte = new Label(gesamt + "\nSeiten");
        mitte.setAlignment(Pos.CENTER);
        grafik.getChildren().addAll(ring, mitte);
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
