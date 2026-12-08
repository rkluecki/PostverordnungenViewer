package de.kluecki.db.repository;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.PreparedStatement;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OcrSuchabbruchTest {
    @Test
    void brichtRegistrierteJDBCAnweisungEinmalImHintergrundAb() throws Exception {
        var abbruch = new OcrSuchabbruch();
        var aufrufe = new AtomicInteger();
        var aufgerufen = new CountDownLatch(1);
        Thread aufrufer = Thread.currentThread();
        var stmt = anweisung(() -> {
            if (Thread.currentThread() != aufrufer) {
                aufrufe.incrementAndGet();
            }
            aufgerufen.countDown();
        });

        try (var registrierung = abbruch.registriere(stmt)) {
            abbruch.abbrechen();
            abbruch.abbrechen();
            assertTrue(aufgerufen.await(5, TimeUnit.SECONDS));
            assertEquals(1, aufrufe.get());
            assertThrows(CancellationException.class, abbruch::pruefe);
        }
    }

    @Test
    void vorDemStartAbgebrocheneSucheRegistriertKeineAnweisung() {
        var abbruch = new OcrSuchabbruch();
        abbruch.abbrechen();
        assertThrows(CancellationException.class, () -> abbruch.registriere(anweisung(() -> fail())));
    }

    @Test
    void nachEndeDerRegistrierungBleibtDieGeschlosseneAnweisungUnberuehrt() throws Exception {
        var abbruch = new OcrSuchabbruch();
        var aufgerufen = new CountDownLatch(1);
        try (var registrierung = abbruch.registriere(anweisung(aufgerufen::countDown))) {
            abbruch.pruefe();
        }
        abbruch.abbrechen();
        assertFalse(aufgerufen.await(100, TimeUnit.MILLISECONDS));
    }

    private static PreparedStatement anweisung(Runnable cancel) {
        return (PreparedStatement) Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class}, (proxy, methode, args) -> {
                    assertEquals("cancel", methode.getName());
                    cancel.run();
                    return null;
                });
    }
}
