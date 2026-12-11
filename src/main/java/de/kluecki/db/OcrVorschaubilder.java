package de.kluecki.db;

import javafx.application.Platform;
import javafx.scene.image.Image;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

/** Nur aktuell angeforderte Zellen warten. Cache, Queue und Zustellung gehören dem FX-Thread. */
final class OcrVorschaubilder implements AutoCloseable {
    private static final int PARALLEL = 2;
    private static final int CACHE_GROESSE = 300;
    private final Map<File, Image> cache = new LinkedHashMap<>(32, 0.75f, true);
    private final ArrayDeque<Anfrage> wartend = new ArrayDeque<>();
    private final java.util.Set<Anfrage> aktiv = new java.util.HashSet<>();
    private final java.util.concurrent.ExecutorService pool = Executors.newFixedThreadPool(PARALLEL,
            Thread.ofPlatform().daemon().name("OCR-Vorschaubild-", 0).factory());
    private final Function<File, Image> decoder;
    private boolean geschlossen;

    OcrVorschaubilder() {
        this(datei -> {
            try (var eingabe = Files.newInputStream(datei.toPath())) {
                Image bild = new Image(eingabe, 72, 72, true, true);
                return bild.isError() ? null : bild;
            } catch (IOException | RuntimeException e) {
                return null;
            }
        });
    }

    OcrVorschaubilder(Function<File, Image> decoder) { this.decoder = decoder; }

    Runnable lade(File datei, Consumer<Image> fertig) {
        if (geschlossen) return () -> {};
        if (cache.containsKey(datei)) {
            fertig.accept(cache.get(datei));
            return () -> {};
        }
        var anfrage = new Anfrage(datei, fertig);
        wartend.addLast(anfrage);
        starte();
        return () -> {
            wartend.remove(anfrage);
            anfrage.gueltig = false;
        };
    }

    private void starte() {
        while (!geschlossen && aktiv.size() < PARALLEL && !wartend.isEmpty()) {
            var anfrage = wartend.removeFirst();
            aktiv.add(anfrage);
            pool.execute(() -> {
                Image bild;
                try { bild = decoder.apply(anfrage.datei); }
                catch (RuntimeException fehler) { bild = null; }
                Image ergebnis = bild;
                Platform.runLater(() -> uebernimm(anfrage, ergebnis));
            });
        }
    }

    private void uebernimm(Anfrage anfrage, Image bild) {
        aktiv.remove(anfrage);
        if (!geschlossen && anfrage.gueltig) {
            cache.put(anfrage.datei, bild);
            if (cache.size() > CACHE_GROESSE) cache.remove(cache.keySet().iterator().next());
            anfrage.fertig.accept(bild);
        }
        starte();
    }

    void verwerfe() {
        wartend.clear();
        aktiv.forEach(anfrage -> anfrage.gueltig = false);
    }

    int cacheGroesse() { return cache.size(); }

    @Override public void close() {
        geschlossen = true;
        verwerfe();
        cache.clear();
        pool.shutdownNow();
    }

    private static final class Anfrage {
        final File datei;
        final Consumer<Image> fertig;
        boolean gueltig = true;

        Anfrage(File datei, Consumer<Image> fertig) { this.datei = datei; this.fertig = fertig; }
    }
}
