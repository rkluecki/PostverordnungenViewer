package de.kluecki.db.UI;

import de.kluecki.db.UI.gestaltung.Meldungsdialoge;
import de.kluecki.ordinata.security.SchreibFehler;
import de.kluecki.ordinata.security.SicherheitsAusnahme;
import de.kluecki.ordinata.security.SicherheitsKontext;
import de.kluecki.ordinata.security.Schreibvorgang;
import java.util.List;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.stage.Window;

/**
 * Einheitliche Anzeige von Schreibfehlern (ORD-SEC-02b, ORD-005/021). Unterscheidet zwischen
 * "nicht gespeichert", "Ausgang unklar" und "gespeichert, Journal unvollstaendig"; zeigt nie eine
 * Erfolgsmeldung.
 */
public final class SchreibfehlerAnzeige {

    private SchreibfehlerAnzeige() {
    }

    /** Benutzertext zu einem Fehler aus einem Schreibvorgang. */
    public static String text(Throwable fehler) {
        SchreibFehler sf = SchreibFehler.findeIn(fehler);
        if (sf != null) {
            return switch (sf.art()) {
                case AUSGANG_UNKLAR, GESPEICHERT_JOURNAL_UNVOLLSTAENDIG, ROLLBACK_FEHLGESCHLAGEN, INKONSISTENZ ->
                        VORHERIGER_VORGANG;
                case JOURNAL_VOR_BEGINN -> {
                    var ursache = sf.getCause();
                    yield sperrtext(ursache == null ? null : ursache.getMessage());
                }
                default -> sf.getMessage();
            };
        }
        SicherheitsAusnahme sa = SicherheitsAusnahme.findeIn(fehler);
        if (sa != null) {
            return sa.art() == SicherheitsAusnahme.Art.SCHREIBSPERRE
                    ? sperrtext(sa.getMessage()) : sa.getMessage();
        }
        StringBuilder sb = new StringBuilder("Die Änderung wurde nicht gespeichert.");
        Throwable t = fehler;
        for (int i = 0; t != null && i < 5; i++, t = t.getCause()) {
            if (t.getMessage() != null && !t.getMessage().isBlank()) {
                sb.append("\n").append(t.getMessage());
                break;
            }
        }
        return sb.toString();
    }

    private static final String AKTIV = "Ein Schreibvorgang wird bereits ausgeführt.";
    private static final String VORHERIGER_VORGANG =
            "Der Zustand eines vorherigen Schreibvorgangs muss geprüft werden.";
    private static final String UNBESTIMMT =
            "Der Schreibvorgang kann derzeit nicht freigegeben werden. Die Ursache konnte nicht eindeutig ermittelt werden.";

    public static String sperrtext(String ablehnung) {
        if (!SicherheitsKontext.istInitialisiert()) {
            return UNBESTIMMT;
        }
        var journal = SicherheitsKontext.aktuell().schreibjournal();
        if (journal == null) {
            return UNBESTIMMT;
        }
        synchronized (journal) {
            return sperrtext(ablehnung, journal.sperrgrund(), journal.sperrendeVorgaenge(),
                    Schreibvorgang.aktiveVorgaenge());
        }
    }

    static String sperrtext(String ablehnung, String journalgrund, List<String> offeneIds, int aktiveVorgaenge) {
        // Nur den mit dieser Ablehnung übereinstimmenden Journalbefund auswerten.
        if (journalgrund == null || ablehnung == null || offeneIds.isEmpty()
                || !(ablehnung.equals(journalgrund) || ablehnung.endsWith(" ist gesperrt: " + journalgrund))) {
            return UNBESTIMMT;
        }
        String offeneEintraege = "Schreibjournal enthaelt " + offeneIds.size()
                + " nicht abgeschlossene(n) Vorgang/Vorgaenge: ";
        if (!journalgrund.startsWith(offeneEintraege)) {
            return UNBESTIMMT; // Ein allgemeiner Journalausfall beweist keinen offenen Vorgang.
        }
        // Der Core kennzeichnet einen gerade geschriebenen BEGINN ohne Datei-Verweis.
        boolean laufenderBeginn = offeneIds.stream().anyMatch(id ->
                journalgrund.contains(id + " – BEGINN ohne Abschluss.")
                        || journalgrund.contains(id + " – BEGINN ohne Abschluss;"));
        if (laufenderBeginn) {
            return aktiveVorgaenge == 1 && offeneIds.size() == 1 ? AKTIV : UNBESTIMMT;
        }
        boolean nachweislichOffen = offeneIds.stream().anyMatch(id ->
                journalgrund.contains(id + " – BEGINN ohne Abschluss (")
                        || journalgrund.contains(id + " – Transaktionsausgang unklar (")
                        || journalgrund.contains(id + " – unvollstaendige Ausgleichsoperation ("));
        return aktiveVorgaenge == 0 && nachweislichOffen ? VORHERIGER_VORGANG : UNBESTIMMT;
    }

    /** true, wenn die Aenderung nachweislich gespeichert wurde (nur Journalabschluss fehlte). */
    public static boolean istGespeichert(Throwable fehler) {
        SchreibFehler sf = SchreibFehler.findeIn(fehler);
        return sf != null && sf.istGespeichert();
    }

    /** Zeigt den Fehler modal an. */
    public static void zeige(Window owner, String titel, Throwable fehler) {
        SchreibFehler sf = SchreibFehler.findeIn(fehler);
        Alert alert = Meldungsdialoge.alert(sf != null && sf.istGespeichert() ? Alert.AlertType.WARNING : Alert.AlertType.ERROR);
        alert.setTitle(titel);
        alert.setHeaderText(sf != null && sf.istGespeichert() ? "Gespeichert, Schreibjournal unvollständig"
                : sf != null && sf.art() == SchreibFehler.Art.AUSGANG_UNKLAR ? "Speicherergebnis unklar"
                : "Nicht gespeichert");
        Label inhalt = new Label(text(fehler));
        inhalt.setWrapText(true);
        inhalt.setMaxWidth(560);
        alert.getDialogPane().setContent(inhalt);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.showAndWait();
    }
}
