package de.kluecki.db;

import java.sql.SQLTimeoutException;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * ORD-REST-04 (ORD-085): zentrale Behandlung technischer Lesefehler, FX-frei.
 *
 * <ul>
 *   <li>{@link #alsAusnahme}: Recherche- und Listenpfade geben einen Lesefehler als {@link Ausnahme} weiter,
 *       statt eine leere Liste zu liefern; die Oberflaeche zeigt dann "fehlgeschlagen" statt "keine Treffer".</li>
 *   <li>{@link #melde}: aeltere Lesemethoden, deren Aufrufer keine Ausnahme erwarten, behalten ihren
 *       Rueckgabewert, melden den Fehler aber sichtbar ueber die registrierte Anzeige.</li>
 * </ul>
 * Technische Details gehen bereinigt (ohne Kennwoerter) in das Fehlerprotokoll (Standardfehlerausgabe).
 */
public final class Lesefehler {

    /** Lesefehler mit verstaendlicher Meldung; die technische Ursache bleibt als cause erhalten. */
    public static final class Ausnahme extends IllegalStateException {
        private final boolean zeitueberschreitung;

        Ausnahme(String meldung, Throwable ursache, boolean zeitueberschreitung) {
            super(meldung, ursache);
            this.zeitueberschreitung = zeitueberschreitung;
        }

        public boolean istZeitueberschreitung() {
            return zeitueberschreitung;
        }
    }

    private static final Pattern GEHEIM = Pattern.compile(
            "(?i)(password|passwort|pwd|kennwort|secret|token)\\s*[=:]\\s*[^;\\s,]*");

    private static volatile Consumer<String> anzeige;

    private Lesefehler() {
    }

    /** Die Anwendung registriert hier ihre (thread-sichere) Fehleranzeige; null schaltet sie ab. */
    public static void setzeAnzeige(Consumer<String> neueAnzeige) {
        anzeige = neueAnzeige;
    }

    /** Protokolliert und liefert die weiterzugebende Ausnahme. Abbrueche bleiben Abbrueche. */
    public static RuntimeException alsAusnahme(String vorgang, Throwable fehler) {
        if (fehler instanceof CancellationException abbruch) {
            return abbruch;
        }
        if (fehler instanceof Ausnahme bereits) {
            return bereits;
        }
        boolean zeit = istZeitueberschreitung(fehler);
        protokolliere(vorgang, fehler);
        return new Ausnahme(meldung(vorgang, zeit), fehler, zeit);
    }

    /** Fuer Lesemethoden mit unveraendertem Rueckgabewert: protokollieren und sichtbar melden. */
    public static void melde(Throwable fehler) {
        String vorgang = StackWalker.getInstance().walk(s -> s.skip(1).findFirst()
                .map(f -> kurzname(f.getClassName()) + "." + f.getMethodName()).orElse("Datenbank"));
        melde(vorgang, fehler);
    }

    public static void melde(String vorgang, Throwable fehler) {
        boolean zeit = istZeitueberschreitung(fehler);
        if (!(fehler instanceof Ausnahme)) {
            protokolliere(vorgang, fehler);
        }
        Consumer<String> a = anzeige;
        if (a != null) {
            a.accept(fehler instanceof Ausnahme aus ? aus.getMessage()
                    : meldung(vorgang, zeit) + " Die Anzeige kann unvollständig sein.");
        }
    }

    /** Verstaendlicher Text fuer die Oberflaeche. */
    public static String meldung(String vorgang, boolean zeitueberschreitung) {
        return zeitueberschreitung
                ? vorgang + ": Zeitüberschreitung der Datenbankabfrage. Bitte später erneut versuchen oder die Suche eingrenzen."
                : vorgang + ": Die Daten konnten wegen eines Datenbankfehlers nicht gelesen werden.";
    }

    public static boolean istZeitueberschreitung(Throwable fehler) {
        for (Throwable t = fehler; t != null; t = t.getCause()) {
            if (t instanceof SQLTimeoutException) {
                return true;
            }
            String m = t.getMessage();
            if (m != null && (m.contains("timed out") || m.contains("Zeitüberschreitung") || m.contains("timeout"))) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    /** Entfernt Kennwoerter und Tokens aus technischen Meldungen. */
    public static String bereinige(String text) {
        return text == null ? null : GEHEIM.matcher(text).replaceAll("$1=***");
    }

    static void protokolliere(String vorgang, Throwable fehler) {
        StringBuilder sb = new StringBuilder("[Lesefehler] ").append(vorgang);
        for (Throwable t = fehler; t != null; t = t.getCause() == t ? null : t.getCause()) {
            sb.append("\n  ").append(t.getClass().getName()).append(": ").append(bereinige(t.getMessage()));
            StackTraceElement[] st = t.getStackTrace();
            for (int i = 0; i < Math.min(st.length, 8); i++) {
                sb.append("\n      at ").append(st[i]);
            }
        }
        System.err.println(sb);
    }

    private static String kurzname(String klasse) {
        int p = klasse.lastIndexOf('.');
        return p < 0 ? klasse : klasse.substring(p + 1);
    }
}
