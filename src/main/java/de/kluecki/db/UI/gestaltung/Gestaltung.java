package de.kluecki.db.UI.gestaltung;

import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.scene.Scene;
import javafx.stage.PopupWindow;
import javafx.stage.Window;

import java.net.URL;

/**
 * ORD-R03: Einbindung des zentralen Stylesheets {@code /css/ordinata.css}.
 *
 * <p>Modena bleibt das Benutzer-Agent-Stylesheet. Ein eigenes Benutzer-Agent-Stylesheet mit
 * {@code @import} von Modena ist beim produktiven Start (JavaFX auf dem Modulpfad) nicht
 * zuverlaessig: JavaFX 21 loest den Import ueber den Klassenlader auf, die Modena-Ressource
 * liegt aber gekapselt im Modul {@code javafx.controls} (URLConverter.resolveRuntimeImport).
 * Stattdessen wird {@code ordinata.css} als Autoren-Stylesheet an <b>jede</b> Szene gehaengt:
 * {@link #installiere()} beobachtet {@link Window#getWindows()} (oeffentliche API seit JavaFX 9).
 * Ein Fenster wird dort beim Anzeigen eingetragen, bevor JavaFX seine Groesse berechnet; damit
 * erreicht die Regel auch alle {@code Alert}/{@code Dialog}-Fenster ohne Einzeleingriff.
 * Popups (Kontextmenues, Tooltips) uebernehmen die Stylesheets ihrer Besitzerszene selbst.</p>
 *
 * <p>Das zentrale Stylesheet wird an Position 0 eingefuegt; fensterbezogene Stylesheets
 * (z. B. OCR-Kontrollliste) folgen danach und behalten Vorrang.</p>
 */
public final class Gestaltung {

    /** Klassenpfad-Ressource des zentralen Stylesheets. */
    public static final String STYLESHEET = "/css/ordinata.css";

    private static boolean installiert;

    private static final ChangeListener<Scene> SZENENWECHSEL =
            (obs, alt, neu) -> anwenden(neu);

    private Gestaltung() {
    }

    /** URL des zentralen Stylesheets in externer Form. */
    public static String stylesheetUrl() {
        URL url = Gestaltung.class.getResource(STYLESHEET);
        if (url == null) {
            throw new IllegalStateException("Zentrales Stylesheet fehlt: " + STYLESHEET);
        }
        return url.toExternalForm();
    }

    /**
     * Haengt das zentrale Stylesheet an alle bereits offenen und kuenftig angezeigten Fenster.
     * Einmalig im FX-Thread aufzurufen (Programmstart); weitere Aufrufe sind wirkungslos.
     */
    public static synchronized void installiere() {
        if (installiert) {
            return;
        }
        installiert = true;
        Window.getWindows().forEach(Gestaltung::beobachte);
        Window.getWindows().addListener((ListChangeListener<Window>) aenderung -> {
            while (aenderung.next()) {
                if (aenderung.wasAdded()) {
                    aenderung.getAddedSubList().forEach(Gestaltung::beobachte);
                }
            }
        });
    }

    /** Rueckfallweg und gezielte Nutzung: Stylesheet an eine einzelne Szene haengen. */
    public static void anwenden(Scene scene) {
        if (scene == null) {
            return;
        }
        String url = stylesheetUrl();
        if (!scene.getStylesheets().contains(url)) {
            scene.getStylesheets().add(0, url);
        }
    }

    private static void beobachte(Window fenster) {
        if (fenster instanceof PopupWindow) {
            return;
        }
        anwenden(fenster.getScene());
        fenster.sceneProperty().removeListener(SZENENWECHSEL);
        fenster.sceneProperty().addListener(SZENENWECHSEL);
    }
}
