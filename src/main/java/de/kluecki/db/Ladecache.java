package de.kluecki.db;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/** Bandbezogener Zwischenspeicher geladener Listen im FX-Thread (ORD-R04b.2, N1 aus ORD-R04b.4). */
final class Ladecache<T> {
    private final Map<Integer, List<T>> listen = new HashMap<>();

    List<T> vorhanden(int id) {
        return listen.get(id);
    }

    void merke(int id, List<T> liste) {
        listen.put(id, List.copyOf(liste));
    }

    void verwerfe(int id) {
        listen.remove(id);
    }

    void leere() {
        listen.clear();
    }

    /** Verwirft den Eintrag vor dem Laden; schlägt das Laden fehl, bleibt kein veralteter Stand zurück. */
    List<T> neuLaden(int id, Callable<List<T>> laden) throws Exception {
        listen.remove(id);
        List<T> liste = laden.call();
        merke(id, liste);
        return liste;
    }
}
