package de.kluecki.ordinata.security;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * Unveraenderliche, vollstaendig validierte externe Konfiguration.
 * Enthaelt Identitaetsmerkmale des Datenbankziels, aber keine Zugangsdaten.
 *
 * <p>ORD-SEC-02b: {@code anmeldungSchreiben} und {@code zugangsdatenZielSchreiben} sind nur in
 * schreibenden Modi gesetzt (sonst null). {@code freigabeEinstiege} ist nie null;
 * {@code freigabeBis} ist das letzte gueltige Freigabedatum (einschliesslich) oder null.</p>
 */
public record SicherheitsKonfiguration(
        Path quelle,
        String pruefsummeSha256,
        Betriebsmodus modus,
        String dbHost,
        int dbPort,
        String erwarteterServername,
        String datenbankName,
        String anmeldung,
        String datenbankGuid,
        LocalDateTime datenbankErstelltAm,
        boolean verschluesselung,
        boolean serverzertifikatVertrauen,
        String zugangsdatenQuelle,
        String zugangsdatenZiel,
        Path bilderWurzel,
        Path ocrWurzel,
        Path exportWurzel,
        Path protokollWurzel,
        boolean netzErlaubt,
        String anmeldungSchreiben,
        String zugangsdatenZielSchreiben,
        Set<Schreibeinstieg> freigabeEinstiege,
        LocalDate freigabeBis
) {
    public SicherheitsKonfiguration {
        freigabeEinstiege = freigabeEinstiege == null ? Set.of() : Set.copyOf(freigabeEinstiege);
    }
}
