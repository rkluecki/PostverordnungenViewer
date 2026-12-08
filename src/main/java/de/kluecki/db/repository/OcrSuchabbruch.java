package de.kluecki.db.repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.concurrent.CancellationException;

/** Abbruchsignal für genau eine OCR-Suche mit ihrer geprüften JDBC-Anweisung. */
public final class OcrSuchabbruch {
    private volatile boolean abgebrochen;
    private PreparedStatement anweisung;

    public void abbrechen() {
        PreparedStatement laufend;
        synchronized (this) {
            if (abgebrochen) {
                return;
            }
            abgebrochen = true;
            laufend = anweisung;
        }
        if (laufend != null) {
            // Der JDBC-Treiber darf den JavaFX-Thread beim Senden des Abbruchs nicht blockieren.
            Thread.ofVirtual().name("OCR-Suchabbruch").start(() -> {
                try {
                    laufend.cancel();
                } catch (SQLException e) {
                    // Die Anweisung kann inzwischen regulär geschlossen worden sein.
                }
            });
        }
    }

    void pruefe() {
        if (abgebrochen) {
            throw new CancellationException();
        }
    }

    synchronized Registrierung registriere(PreparedStatement anweisung) {
        pruefe();
        this.anweisung = anweisung;
        return this::loeseAnweisung;
    }

    private synchronized void loeseAnweisung() {
        anweisung = null;
    }

    @FunctionalInterface
    interface Registrierung extends AutoCloseable {
        @Override
        void close();
    }
}
