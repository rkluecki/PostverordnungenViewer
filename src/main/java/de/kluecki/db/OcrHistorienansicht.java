package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Bereich;
import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.model.OcrSeitenstand;
import de.kluecki.db.model.OcrSeitenstand.Ereignis;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

final class OcrHistorienansicht extends Bereich {
    private static final DateTimeFormatter ZEITFORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss");
    private final TableView<Ereignis> tabelle = new TableView<>();
    private final TextArea vorher = anzeige();
    private final TextArea nachher = anzeige();
    private final Label ableitung = new Label();
    private final Button wiederherstellen = new Button("Frühere Fassung wiederherstellen");
    private final VBox inhalt;
    private boolean erlaubt;

    OcrHistorienansicht(Consumer<Ereignis> wiederherstellung) {
        super("Korrekturhistorie", null);
        tabelle.getColumns().setAll(List.of(spalte("Zeitpunkt (Ortszeit)", e -> zeit(e.zeitpunkt()), e -> utc(e.zeitpunkt())),
                spalte("SQL-Anmeldung", Ereignis::sqlAnmeldung),
                spalte("Aktion", e -> OcrArbeitsplatz.lesbar(e.aktion().name()).replace("geaendert", "geändert"))));
        tabelle.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tabelle.setPrefHeight(105);
        ableitung.setWrapText(true);
        Symbole.beschrifte(wiederherstellen, Symbole.Linie.REFRESH_CW, wiederherstellen.getText());
        wiederherstellen.setOnAction(e -> {
            var auswahl = tabelle.getSelectionModel().getSelectedItem();
            if (erlaubt && istFassung(auswahl)) wiederherstellung.accept(auswahl);
        });
        var werte = new SplitPane(new VBox(new Label("Vorher"), vorher), new VBox(new Label("Nachher"), nachher));
        var inhaltScroll = new ScrollPane(new VBox(4, ableitung, tabelle, werte));
        inhaltScroll.setFitToWidth(true);
        inhaltScroll.setMinHeight(26);
        inhalt = new VBox(4, inhaltScroll, new ToolBar(wiederherstellen));
        VBox.setVgrow(inhaltScroll, Priority.ALWAYS);
        tabelle.getSelectionModel().selectedItemProperty().addListener((o, a, n) -> {
            vorher.setText(n == null ? "" : wert(n.vorher()));
            nachher.setText(n == null ? "" : wert(n.nachher()));
            aktualisiereTaste();
        });
        setInhalt(inhalt);
        zustand(Listenzustand.keineAuswahl("OCR-Seite auswählen."));
    }

    void zustand(Node platzhalter) {
        tabelle.getItems().clear();
        tabelle.setPlaceholder(platzhalter);
        ableitung.setText("");
        ableitung.setTooltip(null);
        ableitung.setManaged(false);
        erlaubnis(false);
    }

    void zeige(List<Ereignis> ereignisse, OcrSeitenstand stand, boolean kannWiederherstellen) {
        tabelle.getItems().setAll(ereignisse);
        tabelle.setPlaceholder(Listenzustand.leer("Keine protokollierten Vorgänge."));
        boolean abgeleitet = ereignisse.stream().noneMatch(OcrHistorienansicht::istFassung)
                && stand.korrigiertAm() != null;
        ableitung.setText(abgeleitet ? "Abgeleitet aus Korrekturzeitstempel (Ortszeit): " + zeit(stand.korrigiertAm()) : "");
        ableitung.setTooltip(abgeleitet ? new Tooltip(utc(stand.korrigiertAm())) : null);
        ableitung.setManaged(abgeleitet);
        erlaubnis(kannWiederherstellen);
        if (!ereignisse.isEmpty()) tabelle.getSelectionModel().selectFirst();
    }

    private void erlaubnis(boolean neu) {
        erlaubt = neu;
        aktualisiereTaste();
    }

    private void aktualisiereTaste() {
        wiederherstellen.setDisable(!erlaubt || !istFassung(tabelle.getSelectionModel().getSelectedItem()));
    }

    static boolean istFassung(Ereignis e) {
        return e != null && switch (e.aktion()) {
            case KORREKTUR_GESPEICHERT, KORREKTUR_WIEDERHERGESTELLT -> true;
            default -> false;
        };
    }

    static String wert(String text) {
        if (text == null) return "Nicht vorhanden (NULL)";
        return text.isEmpty() ? "Bewusst leer" : text;
    }

    static String zeit(LocalDateTime zeit) {
        return zeit == null ? "–" : zeit.atOffset(ZoneOffset.UTC).atZoneSameInstant(ZoneId.systemDefault())
                .format(ZEITFORMAT);
    }

    static String utc(LocalDateTime zeit) {
        return zeit == null ? null : zeit.format(ZEITFORMAT) + " UTC";
    }

    TableView<Ereignis> tabelle() { return tabelle; }
    Button wiederherstellenTaste() { return wiederherstellen; }

    private static TextArea anzeige() {
        var text = new TextArea();
        text.setEditable(false);
        text.setWrapText(true);
        text.setPrefRowCount(2);
        return text;
    }

    private static TableColumn<Ereignis, String> spalte(String titel, Function<Ereignis, String> wert) {
        return spalte(titel, wert, wert);
    }

    private static TableColumn<Ereignis, String> spalte(String titel, Function<Ereignis, String> wert,
                                                       Function<Ereignis, String> hinweis) {
        var spalte = new TableColumn<Ereignis, String>(titel);
        spalte.setCellValueFactory(e -> new ReadOnlyStringWrapper(wert.apply(e.getValue())));
        spalte.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String text, boolean leer) {
                super.updateItem(text, leer);
                setText(leer ? null : text);
                var zeile = getTableRow() == null ? null : getTableRow().getItem();
                String tooltip = leer || zeile == null ? null : hinweis.apply(zeile);
                setTooltip(tooltip == null ? null : new Tooltip(tooltip));
            }
        });
        return spalte;
    }
}
