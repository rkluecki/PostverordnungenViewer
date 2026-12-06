package de.kluecki.ordinata.security;

import java.nio.file.Path;
import java.time.LocalDateTime;

/**
 * Unveraenderliche, vollstaendig validierte externe Konfiguration.
 * Enthaelt Identitaetsmerkmale des Datenbankziels, aber keine Zugangsdaten.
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
        boolean netzErlaubt
) {
}
