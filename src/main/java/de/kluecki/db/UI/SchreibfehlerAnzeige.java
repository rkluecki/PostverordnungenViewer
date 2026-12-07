package de.kluecki.db.UI;

import de.kluecki.ordinata.security.SchreibFehler;
import de.kluecki.ordinata.security.SicherheitsAusnahme;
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
            return sf.getMessage();
        }
        SicherheitsAusnahme sa = SicherheitsAusnahme.findeIn(fehler);
        if (sa != null) {
            return sa.getMessage();
        }
        StringBuilder sb = new StringBuilder("Die Aenderung wurde nicht gespeichert.");
        Throwable t = fehler;
        for (int i = 0; t != null && i < 5; i++, t = t.getCause()) {
            if (t.getMessage() != null && !t.getMessage().isBlank()) {
                sb.append("\n").append(t.getMessage());
                break;
            }
        }
        return sb.toString();
    }

    /** true, wenn die Aenderung nachweislich gespeichert wurde (nur Journalabschluss fehlte). */
    public static boolean istGespeichert(Throwable fehler) {
        SchreibFehler sf = SchreibFehler.findeIn(fehler);
        return sf != null && sf.istGespeichert();
    }

    /** Zeigt den Fehler modal an. */
    public static void zeige(Window owner, String titel, Throwable fehler) {
        SchreibFehler sf = SchreibFehler.findeIn(fehler);
        Alert alert = new Alert(sf != null && sf.istGespeichert() ? Alert.AlertType.WARNING : Alert.AlertType.ERROR);
        alert.setTitle(titel);
        alert.setHeaderText(sf != null && sf.istGespeichert() ? "Gespeichert, Schreibjournal unvollstaendig"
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
