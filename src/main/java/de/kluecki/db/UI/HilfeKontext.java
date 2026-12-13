package de.kluecki.db.UI;

import javafx.collections.ListChangeListener;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.Dialog;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * ORD-R10.4.5b: Zentrale F1-Kontextsteuerung. Fenster, Dialoge und Bereiche tragen ein symbolisches
 * {@link Hilfeziel} (fest oder als Lieferant, z. B. für das aktive Register). Auflösung nach Konzept:
 * oberstes Fenster (Popup → Besitzer), fokussierter Bereich bis zur Wurzel, Fenster, dann Besitzerkette.
 * Native Systemdialoge erzeugen keine JavaFX-Ereignisse und bleiben damit ausgenommen.
 */
public final class HilfeKontext {
    private static final Object ZIEL = new Object();
    private static final Object AUSGENOMMEN = new Object();
    private static final Map<Window, EventHandler<KeyEvent>> BEOBACHTET = new WeakHashMap<>();
    private static BiConsumer<Window, Optional<Hilfeziel>> oeffnen;
    private static boolean installiert;

    private HilfeKontext() {
    }

    public static void setze(Node bereich, Hilfeziel ziel) {
        bereich.getProperties().put(ZIEL, (Supplier<Hilfeziel>) () -> ziel);
    }

    public static void setze(Node bereich, Supplier<Hilfeziel> ziel) {
        bereich.getProperties().put(ZIEL, ziel);
    }

    public static void setze(Window fenster, Hilfeziel ziel) {
        fenster.getProperties().put(ZIEL, (Supplier<Hilfeziel>) () -> ziel);
    }

    public static void setze(Window fenster, Supplier<Hilfeziel> ziel) {
        fenster.getProperties().put(ZIEL, ziel);
    }

    /** Für JavaFX-Dialoge und Alerts: das Ziel hängt an der DialogPane und gilt im gesamten Dialog. */
    public static void setze(Dialog<?> dialog, Hilfeziel ziel) {
        setze(dialog.getDialogPane(), ziel);
    }

    /** Fenster ohne F1-Aufruf (Kurzhilfe selbst, lokale Suchhilfe): keine Rekursion. */
    public static void ausnehmen(Window fenster) {
        fenster.getProperties().put(AUSGENOMMEN, Boolean.TRUE);
    }

    static boolean ausgenommen(Window fenster) {
        return Boolean.TRUE.equals(oberstes(fenster).getProperties().get(AUSGENOMMEN));
    }

    /** Ermittelt das Ziel für ein Fenster; leer bei unbekanntem Kontext. */
    public static Optional<Hilfeziel> ermittle(Window fenster) {
        for (Window w = oberstes(fenster); w != null; w = besitzer(w)) {
            var szene = w.getScene();
            if (szene != null) {
                for (Node n = szene.getFocusOwner(); n != null; n = n.getParent()) {
                    var ziel = lies(n.getProperties().get(ZIEL));
                    if (ziel.isPresent()) return ziel;
                }
                if (szene.getRoot() != null) {
                    var ziel = lies(szene.getRoot().getProperties().get(ZIEL));
                    if (ziel.isPresent()) return ziel;
                    // Dialog ohne Fokus-Owner: DialogPane liegt unter der Szenenwurzel
                    var pane = szene.getRoot().lookup(".dialog-pane");
                    ziel = pane == null ? Optional.empty() : lies(pane.getProperties().get(ZIEL));
                    if (ziel.isPresent()) return ziel;
                }
            }
            var ziel = lies(w.getProperties().get(ZIEL));
            if (ziel.isPresent()) return ziel;
        }
        return Optional.empty();
    }

    /** Fenster, zu dem ein Popup (Menü, Auswahlliste) gehört. */
    static Window oberstes(Window fenster) {
        Window w = fenster;
        while (w instanceof PopupWindow popup && popup.getOwnerWindow() != null) w = popup.getOwnerWindow();
        return w;
    }

    private static Window besitzer(Window w) {
        if (w instanceof Stage stage) return stage.getOwner();
        if (w instanceof PopupWindow popup) return popup.getOwnerWindow();
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Optional<Hilfeziel> lies(Object wert) {
        if (!(wert instanceof Supplier<?> lieferant)) return Optional.empty();
        return Optional.ofNullable(((Supplier<Hilfeziel>) lieferant).get());
    }

    /**
     * Fängt F1 (ohne Umschalttasten) in allen Anwendungsfenstern vor Menü-Tastenkürzeln ab und meldet
     * das oberste Fenster mit seinem Ziel. Ausgenommene Fenster verbrauchen F1 ohne Aufruf.
     */
    public static synchronized void installiere(BiConsumer<Window, Optional<Hilfeziel>> aufruf) {
        oeffnen = aufruf;
        if (installiert) return;
        installiert = true;
        Window.getWindows().forEach(HilfeKontext::beobachte);
        Window.getWindows().addListener((ListChangeListener<Window>) wechsel -> {
            while (wechsel.next()) wechsel.getAddedSubList().forEach(HilfeKontext::beobachte);
        });
    }

    private static void beobachte(Window fenster) {
        if (BEOBACHTET.containsKey(fenster)) return;
        EventHandler<KeyEvent> filter = event -> {
            if (event.getCode() != KeyCode.F1 || event.isShortcutDown() || event.isAltDown()
                    || event.isShiftDown() || event.isControlDown() || event.isMetaDown()) return;
            var aufruf = oeffnen;
            if (aufruf == null) return;   // nicht (mehr) aktiv: Menü-Tastenkürzel greift
            event.consume();
            var ziel = oberstes(fenster);
            if (!ausgenommen(ziel)) aufruf.accept(ziel, ermittle(ziel));
        };
        BEOBACHTET.put(fenster, filter);
        fenster.addEventFilter(KeyEvent.KEY_PRESSED, filter);
    }
}
