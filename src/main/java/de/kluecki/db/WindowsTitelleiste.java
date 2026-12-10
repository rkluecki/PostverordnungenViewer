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
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.List;

final class WindowsTitelleiste {
    private static final int CAPTION = 35;
    private static final int TEXT = 36;
    private static final int SYSTEMFARBE = -1;
    private static final int SPI_GETHIGHCONTRAST = 0x0042;
    private static final int HCF_HIGHCONTRASTON = 1;

    private WindowsTitelleiste() {
    }

    static void installiere(Stage fenster, Region statusleiste, Label statustext) {
        if (!Platform.isWindows()) return;
        try {
            int build = Integer.parseInt(Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE,
                    "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion", "CurrentBuildNumber"));
            if (build < 22000) return;

            HWND ziel = findeHauptfenster(fenster.getTitle());
            if (ziel == null) return;
            KontrastApi kontrast = Native.load("user32", KontrastApi.class);
            Dwm dwm = Native.load("dwmapi", Dwm.class);
            Farbschnittstelle farbe = (attribut, wert) ->
                    dwm.DwmSetWindowAttribute(ziel, attribut, new IntByReference(wert), Integer.BYTES);
            Runnable aktualisieren = () -> {
                try {
                    HighContrast einstellung = new HighContrast();
                    einstellung.cbSize = einstellung.size();
                    boolean ermittelt = kontrast.SystemParametersInfoW(SPI_GETHIGHCONTRAST,
                            einstellung.cbSize, einstellung, 0);
                    if (!ermittelt || (einstellung.dwFlags & HCF_HIGHCONTRASTON) != 0) {
                        systemfarben(farbe);
                        return;
                    }
                    statusleiste.applyCss();
                    var hintergrund = statusleiste.getBackground();
                    if (hintergrund != null && !hintergrund.getFills().isEmpty()
                            && hintergrund.getFills().getLast().getFill() instanceof Color grund
                            && statustext.getTextFill() instanceof Color schrift) {
                        setzeFarben(farbe, colorref(grund), colorref(schrift));
                    }
                } catch (RuntimeException | LinkageError fehler) {
                    melde(fehler);
                }
            };
            aktualisieren.run();
            fenster.focusedProperty().addListener((obs, vorher, fokus) -> aktualisieren.run());
        } catch (RuntimeException | LinkageError fehler) {
            melde(fehler);
        }
    }

    private static HWND findeHauptfenster(String titel) {
        if (titel == null || titel.isBlank()) return null;
        long prozess = ProcessHandle.current().pid();
        User32 user32 = User32.INSTANCE;
        List<HWND> treffer = new ArrayList<>();
        boolean vollstaendig = user32.EnumWindows((hwnd, parameter) -> {
            IntByReference pid = new IntByReference();
            if (user32.GetWindowThreadProcessId(hwnd, pid) != 0
                    && Integer.toUnsignedLong(pid.getValue()) == prozess && user32.IsWindowVisible(hwnd)) {
                char[] text = new char[titel.length() + 2];
                if (user32.GetWindowText(hwnd, text, text.length) > 0 && titel.equals(Native.toString(text))) {
                    treffer.add(hwnd);
                }
            }
            return true;
        }, null);
        return eindeutigerTreffer(vollstaendig, treffer);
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

    static void setzeFarben(Farbschnittstelle schnittstelle, int grund, int schrift) {
        boolean erfolgreich = false;
        try {
            erfolgreich = schnittstelle.setze(CAPTION, grund) >= 0
                    && schnittstelle.setze(TEXT, schrift) >= 0;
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