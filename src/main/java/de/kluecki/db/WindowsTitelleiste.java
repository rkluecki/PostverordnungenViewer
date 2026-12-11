package de.kluecki.db;

import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinReg;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.event.EventHandler;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

final class WindowsTitelleiste {
    private static final int CAPTION = 35;
    private static final int TEXT = 36;
    private static final int SYSTEMFARBE = -1;
    private static final int SPI_GETHIGHCONTRAST = 0x0042;
    private static final int HCF_HIGHCONTRASTON = 1;

    private static final int DUNKELGRUEN = colorref(Color.web("#104B34"));
    private static final int WEISS = colorref(Color.WHITE);
    private static final int CAPTION_STYLE = 0x00C00000;
    private static final int STIL_INDEX = -16;
    private static WindowsTitelleiste instanz;

    private final Map<Stage, Fensterbindung> fenster = new IdentityHashMap<>();
    private final KontrastApi kontrast = Native.load("user32", KontrastApi.class);
    private final Dwm dwm = Native.load("dwmapi", Dwm.class);

    private WindowsTitelleiste() {
    }

    static void installiere() {
        if (instanz != null || !Platform.isWindows()) return;
        try {
            int build = Integer.parseInt(Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE,
                    "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion", "CurrentBuildNumber"));
            if (build < 22000) return;

            instanz = new WindowsTitelleiste();
            Window.getWindows().forEach(instanz::beobachte);
            Window.getWindows().addListener((ListChangeListener<Window>) wechsel -> {
                while (wechsel.next()) {
                    wechsel.getRemoved().forEach(instanz::loese);
                    wechsel.getAddedSubList().forEach(instanz::beobachte);
                }
            });
        } catch (RuntimeException | LinkageError fehler) {
            melde(fehler);
        }
    }

    static boolean farbenGesetzt(Stage stage) {
        var bindung = instanz == null ? null : instanz.fenster.get(stage);
        return bindung != null && bindung.farbenGesetzt;
    }

    static boolean verfuegbar() {
        return instanz != null;
    }

    static HWND zugeordnetesFenster(Stage stage) {
        var bindung = instanz == null ? null : instanz.fenster.get(stage);
        return bindung == null ? null : bindung.hwnd;
    }

    private void beobachte(Window window) {
        if (!(window instanceof Stage stage) || stage.getStyle() == StageStyle.UNDECORATED
                || stage.getStyle() == StageStyle.TRANSPARENT || fenster.containsKey(stage)) return;
        var bindung = new Fensterbindung(stage, sichtbareProzessfenster(hwnd -> true));
        fenster.put(stage, bindung);
        stage.addEventHandler(WindowEvent.WINDOW_SHOWN, bindung.angezeigt);
        stage.focusedProperty().addListener(bindung.fokuswechsel);
        stage.titleProperty().addListener(bindung.titelwechsel);
        // Bereits offene Fenster und Styles, deren HWND erst nach WINDOW_SHOWN sichtbar wird.
        javafx.application.Platform.runLater(bindung::aktualisiere);
    }

    private void loese(Window window) {
        if (!(window instanceof Stage stage)) return;
        var bindung = fenster.remove(stage);
        if (bindung == null) return;
        stage.removeEventHandler(WindowEvent.WINDOW_SHOWN, bindung.angezeigt);
        stage.focusedProperty().removeListener(bindung.fokuswechsel);
        stage.titleProperty().removeListener(bindung.titelwechsel);
    }

    private final class Fensterbindung {
        private final Stage stage;
        private final List<HWND> vorherSichtbar;
        private HWND hwnd;
        private boolean farbenGesetzt;
        private final EventHandler<WindowEvent> angezeigt = this::angezeigt;

        private void angezeigt(WindowEvent event) {
            // Der Peer ist sichtbar, JavaFX setzt seinen Titel aber gegebenenfalls erst danach.
            if (hwnd == null && vorherSichtbar != null) {
                var neue = sichtbareProzessfenster(griff -> !vorherSichtbar.contains(griff) && !zugeordnet(griff));
                hwnd = eindeutigerTreffer(neue != null, neue == null ? List.of() : neue);
            }
            aktualisiere();
        }

        private final ChangeListener<Boolean> fokuswechsel = (obs, alt, neu) -> aktualisiere();
        private final ChangeListener<String> titelwechsel = (obs, alt, neu) -> {
            if (hwnd == null) javafx.application.Platform.runLater(this::aktualisiere);
        };

        Fensterbindung(Stage stage, List<HWND> vorherSichtbar) {
            this.stage = stage;
            this.vorherSichtbar = vorherSichtbar;
        }

        void aktualisiere() {
            if (fenster.get(stage) != this || !stage.isShowing()) return;
            try {
                if (hwnd == null) {
                    var titel = stage.getTitle();
                    long offeneZuordnungen = fenster.values().stream().filter(b -> b.hwnd == null
                            && b.stage.isShowing() && Objects.equals(titel, b.stage.getTitle())).count();
                    if (offeneZuordnungen != 1) return;
                    if (titel == null || titel.isBlank()) return;
                    var passende = sichtbareProzessfenster(griff -> !zugeordnet(griff) && hatTitel(griff, titel));
                    hwnd = eindeutigerTreffer(passende != null, passende == null ? List.of() : passende);
                    if (hwnd == null) return;
                }
                Farbschnittstelle farbe = (attribut, wert) ->
                        dwm.DwmSetWindowAttribute(hwnd, attribut, new IntByReference(wert), Integer.BYTES);
                HighContrast einstellung = new HighContrast();
                einstellung.cbSize = einstellung.size();
                if (!kontrast.SystemParametersInfoW(SPI_GETHIGHCONTRAST, einstellung.cbSize, einstellung, 0)
                        || (einstellung.dwFlags & HCF_HIGHCONTRASTON) != 0) {
                    systemfarben(farbe);
                    farbenGesetzt = false;
                } else {
                    farbenGesetzt = setzeFarben(farbe, DUNKELGRUEN, WEISS);
                }
            } catch (RuntimeException | LinkageError fehler) {
                farbenGesetzt = false;
                melde(fehler);
            }
        }
    }

    private boolean zugeordnet(HWND griff) {
        return fenster.values().stream().anyMatch(b -> griff.equals(b.hwnd));
    }

    private static boolean hatTitel(HWND griff, String titel) {
        char[] text = new char[titel.length() + 2];
        return User32.INSTANCE.GetWindowText(griff, text, text.length) > 0 && titel.equals(Native.toString(text));
    }

    private static List<HWND> sichtbareProzessfenster(Predicate<HWND> auswahl) {
        try {
            long prozess = ProcessHandle.current().pid();
            User32 user32 = User32.INSTANCE;
            List<HWND> treffer = new ArrayList<>();
            boolean vollstaendig = user32.EnumWindows((hwnd, parameter) -> {
                IntByReference pid = new IntByReference();
                if (user32.GetWindowThreadProcessId(hwnd, pid) != 0
                        && Integer.toUnsignedLong(pid.getValue()) == prozess && user32.IsWindowVisible(hwnd)
                        && (user32.GetWindowLong(hwnd, STIL_INDEX) & CAPTION_STYLE) == CAPTION_STYLE
                        && auswahl.test(hwnd)) {
                    treffer.add(hwnd);
                }
                return true;
            }, null);
            return vollstaendig ? treffer : null;
        } catch (RuntimeException | LinkageError fehler) {
            melde(fehler);
            return null;
        }
    }

    static <T> T eindeutigerTreffer(boolean vollstaendig, List<T> treffer) {
        return vollstaendig && treffer.size() == 1 ? treffer.getFirst() : null;
    }

    static int colorref(Color farbe) {
        return kanal(farbe.getRed()) | kanal(farbe.getGreen()) << 8 | kanal(farbe.getBlue()) << 16;
    }

    private static int kanal(double wert) {
        return (int) Math.round(wert * 255);
    }

    static boolean setzeFarben(Farbschnittstelle schnittstelle, int grund, int schrift) {
        boolean erfolgreich = false;
        try {
            erfolgreich = schnittstelle.setze(CAPTION, grund) >= 0
                    && schnittstelle.setze(TEXT, schrift) >= 0;
            return erfolgreich;
        } finally {
            if (!erfolgreich) systemfarben(schnittstelle);
        }
    }

    private static void systemfarben(Farbschnittstelle schnittstelle) {
        try {
            schnittstelle.setze(CAPTION, SYSTEMFARBE);
        } finally {
            schnittstelle.setze(TEXT, SYSTEMFARBE);
        }
    }

    private static void melde(Throwable fehler) {
        System.err.println("Windows-Titelleiste: Systemdarstellung verfügbar (" + fehler.getClass().getSimpleName() + ").");
    }

    @FunctionalInterface
    interface Farbschnittstelle {
        int setze(int attribut, int wert);
    }

    public interface Dwm extends StdCallLibrary {
        int DwmSetWindowAttribute(HWND fenster, int attribut, IntByReference wert, int groesse);
    }

    public interface KontrastApi extends StdCallLibrary {
        boolean SystemParametersInfoW(int aktion, int groesse, HighContrast ergebnis, int optionen);
    }

    @Structure.FieldOrder({"cbSize", "dwFlags", "lpszDefaultScheme"})
    public static class HighContrast extends Structure {
        public int cbSize;
        public int dwFlags;
        public com.sun.jna.Pointer lpszDefaultScheme;
    }
}