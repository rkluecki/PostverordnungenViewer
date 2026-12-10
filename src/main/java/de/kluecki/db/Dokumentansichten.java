package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Stilklassen;
import de.kluecki.db.UI.gestaltung.Symbole;
import javafx.scene.Node;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;

/** Ansichtsschalter und verstellbarer Teiler teilen dieselben Dokument- und OCR-Knoten. */
final class Dokumentansichten extends SplitPane {
    private final HBox schalter = new HBox(4);
    private double teilerposition = 0.55;

    Dokumentansichten(Node dokument, Node ocr) {
        getStyleClass().add("ord-dokumentteiler");
        ToggleGroup ansichten = new ToggleGroup();
        for (QuellenAuswahl.Ansicht ansicht : QuellenAuswahl.Ansicht.values()) {
            ToggleButton taste = new ToggleButton();
            var symbol = switch (ansicht) {
                case DOKUMENT -> Symbole.Linie.BOOK_OPEN;
                case BEIDE -> Symbole.Linie.COLUMNS_2;
                case OCR -> Symbole.Linie.ALIGN_LEFT;
            };
            Symbole.beschrifte(taste, symbol, ansicht.text());
            taste.getStyleClass().add(Stilklassen.SEGMENT);
            taste.setToggleGroup(ansichten);
            taste.setUserData(ansicht);
            schalter.getChildren().add(taste);
        }
        ansichten.selectedToggleProperty().addListener((obs, alt, neu) -> {
            if (neu == null) {
                if (alt != null) alt.setSelected(true);
                return;
            }
            if (getItems().size() == 2) teilerposition = getDividerPositions()[0];
            QuellenAuswahl.Ansicht ansicht = (QuellenAuswahl.Ansicht) neu.getUserData();
            getItems().setAll(ansicht.sichtbareBereiche(dokument, ocr));
            if (ansicht == QuellenAuswahl.Ansicht.BEIDE) setDividerPositions(teilerposition);
        });
        ansichten.selectToggle(ansichten.getToggles().get(1));
    }

    QuellenAuswahl.Ansicht ansicht() {
        return schalter.getChildren().stream().map(ToggleButton.class::cast).filter(ToggleButton::isSelected)
                .map(taste -> (QuellenAuswahl.Ansicht) taste.getUserData())
                .findFirst().orElse(QuellenAuswahl.Ansicht.BEIDE);
    }

    void waehle(QuellenAuswahl.Ansicht ansicht) {
        ((ToggleButton) schalter.getChildren().get(ansicht.ordinal())).setSelected(true);
    }

    HBox schalter() {
        return schalter;
    }
}