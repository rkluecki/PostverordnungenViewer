package de.kluecki.db;

import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;

import java.util.function.DoublePredicate;

final class DokumentEingabe {
    private DokumentEingabe() {}

    static void installiereTasten(ScrollPane dokument, Runnable zurueck, Runnable weiter) {
        dokument.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (!dokument.isFocused() || event.getTarget() != dokument || event.isAltDown()
                    || event.isControlDown() || event.isMetaDown() || event.isShiftDown()) return;
            if (event.getCode() == KeyCode.LEFT) zurueck.run();
            else if (event.getCode() == KeyCode.RIGHT) weiter.run();
            else return;
            event.consume();
        });
    }

    static void installiereZoom(ScrollPane dokument, DoublePredicate zoome) {
        dokument.addEventFilter(ScrollEvent.SCROLL, event -> {
            if (event.isControlDown() && event.getDeltaY() != 0
                    && zoome.test(event.getDeltaY() > 0 ? 1.25 : 0.8)) event.consume();
        });
    }
}