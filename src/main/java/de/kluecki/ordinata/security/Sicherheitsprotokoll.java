package de.kluecki.ordinata.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Anhaengendes Sicherheitsprotokoll (Grundfunktion ORD-SEC-01).
 *
 * <p>Eine Datei je Tag im konfigurierten Protokollordner. Eintraege werden nur
 * angehaengt, nie geaendert. Zugangsdaten werden nie uebergeben; Zeilenumbrueche
 * in Texten werden entschaerft. Ist das Protokoll nicht schreibbar, bleibt
 * NUR_LESEN mit Warnung moeglich (S20); schreibende Modi verlangen spaeter ein
 * verfuegbares Protokoll (SEC-02, inklusive persistenter Schreibsperre bei
 * unvollstaendigem Journal).</p>
 */
public final class Sicherheitsprotokoll {

    private static final DateTimeFormatter DATEI = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final Path ordner;
    private final Clock uhr;
    private volatile boolean verfuegbar;
    private volatile String grundNichtVerfuegbar;

    public Sicherheitsprotokoll(Path ordner, Clock uhr) {
        this.ordner = ordner;
        this.uhr = uhr;
        pruefeVerfuegbarkeit();
    }

    private void pruefeVerfuegbarkeit() {
        if (ordner == null || !Files.isDirectory(ordner)) {
            verfuegbar = false;
            grundNichtVerfuegbar = "Protokollordner nicht vorhanden: " + ordner;
            return;
        }
        if (!Files.isWritable(ordner)) {
            verfuegbar = false;
            grundNichtVerfuegbar = "Protokollordner nicht beschreibbar: " + ordner;
            return;
        }
        verfuegbar = true;
        grundNichtVerfuegbar = null;
    }

    public boolean istVerfuegbar() {
        return verfuegbar;
    }

    public String grundNichtVerfuegbar() {
        return grundNichtVerfuegbar;
    }

    public Path aktuelleDatei() {
        return ordner.resolve("sicherheitsprotokoll-" + OffsetDateTime.now(uhr).format(DATEI) + ".log");
    }

    /** Schreibt einen Eintrag. Liefert false, wenn das Protokoll nicht verfuegbar ist. */
    public synchronized boolean schreibe(String ereignis, String text) {
        if (!verfuegbar) {
            return false;
        }
        String zeile = OffsetDateTime.now(uhr) + " | " + entschaerfe(ereignis) + " | " + entschaerfe(text)
                + System.lineSeparator();
        try {
            Files.writeString(aktuelleDatei(), zeile, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.WRITE,
                    StandardOpenOption.SYNC);
            return true;
        } catch (IOException | RuntimeException e) {
            verfuegbar = false;
            grundNichtVerfuegbar = "Schreibfehler im Protokoll: " + e.getMessage();
            return false;
        }
    }

    static String entschaerfe(String text) {
        if (text == null) {
            return "";
        }
        return text.replace('\r', ' ').replace('\n', ' ').replace('|', '/');
    }
}
