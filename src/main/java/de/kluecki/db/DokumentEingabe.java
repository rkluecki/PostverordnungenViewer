package de.kluecki.db;

import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;

import java.util.function.DoublePredicate;

final class DokumentEingabe {
    private DokumentEingabe() {}

    static void installiereTasten(ScrollPane dokument, Runnable zurueck, Runnable weiter) {
        installiereTasten(dokument, zurueck, weiter, () -> false);
    }

    /**
     * ←/→ blättern; ORD-NAV-04 (R3, NAV-03 7): Esc hebt eine Begrenzung auf. Alle nur bei Fokus auf dem Dokument
     * und ohne Zusatztaste, damit Menüs, Aufklapplisten, Textfelder und Dialoge ihr eigenes Esc behalten.
     *
     * @param escape liefert, ob Esc etwas bewirkt hat; nur dann wird das Ereignis verbraucht
     */
    static void installiereTasten(ScrollPane dokument, Runnable zurueck, Runnable weiter,
                                  java.util.function.BooleanSupplier escape) {
        dokument.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (!dokument.isFocused() || event.getTarget() != dokument || event.isAltDown()
                    || event.isControlDown() || event.isMetaDown() || event.isShiftDown()) return;
            if (event.getCode() == KeyCode.LEFT) zurueck.run();
            else if (event.getCode() == KeyCode.RIGHT) weiter.run();
            else if (event.getCode() != KeyCode.ESCAPE || !escape.getAsBoolean()) return;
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