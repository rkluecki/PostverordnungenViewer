package de.kluecki.db;

import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Ein aktiver Leselauf und höchstens eine wartende Gebiets- oder Bandauswahl. Aufruf und Übergabe erfolgen im FX-Thread. */
final class GebietsLader implements AutoCloseable {
    private final ThreadPoolExecutor hintergrund = new ThreadPoolExecutor(
            1, 1, 0, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(),
            arbeit -> new Thread(arbeit, "Gebiets- und Bandauswahl"));
    private final Executor oberflaeche;
    private volatile long generation;
    private boolean laedt;

    GebietsLader(Executor oberflaeche) {
        this.oberflaeche = oberflaeche;
    }

    @FunctionalInterface
    interface Leselauf<T> {
        T lade(Runnable pruefeAktualitaet) throws Exception;
    }

    <T> void lade(Leselauf<T> leselauf, Consumer<T> erfolg, Consumer<Exception> fehler) {
        verwerfe();
        long auftrag = generation;
        laedt = true;
        hintergrund.execute(() -> {
            Runnable pruefe = () -> {
                if (auftrag != generation) {
                    throw new CancellationException();
                }
            };
            try {
                pruefe.run();
                T ergebnis = leselauf.lade(pruefe);
                uebergib(auftrag, () -> erfolg.accept(ergebnis));
            } catch (CancellationException abgebrochen) {
                // Der nächste Auftrag benötigt keine Rückmeldung über überholte Ergebnisse.
            } catch (Exception e) {
                uebergib(auftrag, () -> fehler.accept(e));
            }
        });
    }

    private void uebergib(long auftrag, Runnable rueckmeldung) {
        if (auftrag == generation) {
            oberflaeche.execute(() -> {
                if (auftrag == generation) {
                    laedt = false;
                    rueckmeldung.run();
                }
            });
        }
    }

    boolean laedt() {
        return laedt;
    }

    void verwerfe() {
        generation++;
        laedt = false;
        hintergrund.getQueue().clear();
    }

    @Override
    public void close() {
        verwerfe();
        // Laufende SQL-Leseoperationen schließen ihre Ressourcen regulär.
        hintergrund.shutdown();
    }
}
