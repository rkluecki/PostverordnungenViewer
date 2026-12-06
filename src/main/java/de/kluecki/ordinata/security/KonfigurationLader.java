package de.kluecki.ordinata.security;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Laedt die externe Sicherheitskonfiguration.
 *
 * <p>Grundsaetze (ORD-QUAL-02d V3, 2.3): keine Standardwerte, kein Rueckfall,
 * unbekannte Schluessel werden abgewiesen, Windows-Authentifizierung ist
 * unzulaessig, Zugangsdaten duerfen nicht in der Datei stehen.</p>
 */
public final class KonfigurationLader {

    public static final String SYSTEM_EIGENSCHAFT = "ordinata.konfiguration";
    public static final String UMGEBUNGSVARIABLE = "ORDINATA_KONFIGURATION";

    static final String K_MODUS = "ordinata.modus";
    static final String K_HOST = "db.host";
    static final String K_PORT = "db.port";
    static final String K_SERVERNAME = "db.servername";
    static final String K_NAME = "db.name";
    static final String K_LOGIN = "db.login";
    static final String K_GUID = "db.guid";
    static final String K_ERSTELLT = "db.erstelltAm";
    static final String K_ENCRYPT = "db.verschluesselung";
    static final String K_TRUST = "db.serverzertifikatVertrauen";
    static final String K_ZQ = "zugangsdaten.quelle";
    static final String K_ZZ = "zugangsdaten.ziel";
    static final String K_BILDER = "pfad.bilder";
    static final String K_OCR = "pfad.ocr";
    static final String K_EXPORT = "pfad.export";
    static final String K_PROTOKOLL = "pfad.protokoll";
    static final String K_NETZ = "netz.erlaubt";

    static final Set<String> ERLAUBTE_SCHLUESSEL = Set.of(
            K_MODUS, K_HOST, K_PORT, K_SERVERNAME, K_NAME, K_LOGIN, K_GUID, K_ERSTELLT,
            K_ENCRYPT, K_TRUST, K_ZQ, K_ZZ, K_BILDER, K_OCR, K_EXPORT, K_PROTOKOLL, K_NETZ);

    public static final String ZUGANGSDATEN_WINDOWS = "WINDOWS_ANMELDEINFORMATIONEN";

    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9._-]{1,253}");
    private static final Pattern SERVERNAME = Pattern.compile("[A-Za-z0-9._-]{1,128}(\\\\[A-Za-z0-9_$-]{1,128})?");
    private static final Pattern DB_NAME = Pattern.compile("[A-Za-z0-9_]{1,128}");
    private static final Pattern LOGIN = Pattern.compile("[A-Za-z0-9_.-]{1,128}");
    private static final Pattern GUID = Pattern.compile(
            "[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}");
    private static final Pattern ZIEL = Pattern.compile("[A-Za-z0-9_./:-]{1,256}");

    private KonfigurationLader() {
    }

    /** Ermittelt den Konfigurationspfad ausschliesslich aus Systemeigenschaft oder Umgebungsvariable. */
    public static Path ermittlePfad(String systemEigenschaft, String umgebungsvariable) {
        String wert = systemEigenschaft != null && !systemEigenschaft.isBlank()
                ? systemEigenschaft
                : umgebungsvariable;
        if (wert == null || wert.isBlank()) {
            throw fehler("Keine Sicherheitskonfiguration angegeben. Erwartet: Systemeigenschaft -D"
                    + SYSTEM_EIGENSCHAFT + " oder Umgebungsvariable " + UMGEBUNGSVARIABLE
                    + ". Ein Start ohne Konfiguration ist nicht zulaessig.");
        }
        Path pfad = Path.of(wert.trim());
        if (!pfad.isAbsolute()) {
            throw fehler("Der Konfigurationspfad muss absolut sein: " + wert);
        }
        return pfad;
    }

    public static SicherheitsKonfiguration lade(Path datei) {
        byte[] inhalt;
        try {
            if (!Files.isRegularFile(datei)) {
                throw fehler("Konfigurationsdatei nicht gefunden: " + datei);
            }
            inhalt = Files.readAllBytes(datei);
        } catch (IOException e) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.KONFIGURATION,
                    "Konfigurationsdatei nicht lesbar: " + datei, e);
        }
        return ausText(datei, new String(inhalt, StandardCharsets.UTF_8), sha256(inhalt));
    }

    static SicherheitsKonfiguration ausText(Path quelle, String text, String pruefsumme) {
        Properties p = new Properties();
        try (Reader r = new StringReader(text)) {
            p.load(r);
        } catch (IOException | IllegalArgumentException e) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.KONFIGURATION,
                    "Konfigurationsdatei ist syntaktisch fehlerhaft.", e);
        }

        Set<String> unbekannt = new LinkedHashSet<>();
        for (String schluessel : p.stringPropertyNames()) {
            String klein = schluessel.toLowerCase(Locale.ROOT);
            if (klein.contains("password") || klein.contains("passwort") || klein.contains("kennwort")) {
                throw fehler("Die Konfiguration darf keine Zugangsdaten enthalten (Schluessel '" + schluessel + "').");
            }
            if (klein.contains("integratedsecurity") || klein.contains("authenticationscheme")) {
                throw fehler("Windows-Authentifizierung ist fuer die Anwendung unzulaessig (Schluessel '" + schluessel + "').");
            }
            if (!ERLAUBTE_SCHLUESSEL.contains(schluessel)) {
                unbekannt.add(schluessel);
            }
        }
        if (!unbekannt.isEmpty()) {
            throw fehler("Unbekannte Konfigurationsschluessel: " + unbekannt);
        }

        Betriebsmodus modus = modus(pflicht(p, K_MODUS));
        String host = muster(p, K_HOST, HOST);
        int port = port(pflicht(p, K_PORT));
        String servername = muster(p, K_SERVERNAME, SERVERNAME);
        String dbName = muster(p, K_NAME, DB_NAME);
        String login = muster(p, K_LOGIN, LOGIN);
        String guid = muster(p, K_GUID, GUID).toUpperCase(Locale.ROOT);
        LocalDateTime erstellt = zeitpunkt(pflicht(p, K_ERSTELLT));
        boolean encrypt = wahrheitswert(p, K_ENCRYPT);
        boolean trust = wahrheitswert(p, K_TRUST);
        String zq = pflicht(p, K_ZQ);
        if (!ZUGANGSDATEN_WINDOWS.equals(zq)) {
            throw fehler("Nicht unterstuetzte Zugangsdatenquelle '" + zq + "'. Zulaessig: " + ZUGANGSDATEN_WINDOWS);
        }
        String zz = muster(p, K_ZZ, ZIEL);
        Path bilder = absoluterPfad(p, K_BILDER);
        Path ocr = absoluterPfad(p, K_OCR);
        Path export = absoluterPfad(p, K_EXPORT);
        Path protokoll = absoluterPfad(p, K_PROTOKOLL);
        boolean netz = wahrheitswert(p, K_NETZ);

        if (modus == Betriebsmodus.NUR_LESEN && netz) {
            throw fehler("Im Modus NUR_LESEN muss " + K_NETZ + "=false gesetzt sein.");
        }

        return new SicherheitsKonfiguration(quelle, pruefsumme, modus, host, port, servername, dbName,
                login, guid, erstellt, encrypt, trust, zq, zz, bilder, ocr, export, protokoll, netz);
    }

    private static Betriebsmodus modus(String wert) {
        Betriebsmodus modus;
        try {
            modus = Betriebsmodus.valueOf(wert);
        } catch (IllegalArgumentException e) {
            throw fehler("Unbekannter Betriebsmodus '" + wert + "'.");
        }
        if (!modus.istInAktuellerPhaseAktivierbar()) {
            throw fehler("Betriebsmodus " + modus + " ist in der aktuellen Entwicklungsphase nicht aktivierbar "
                    + "(ORD-SEC-01: nur NUR_LESEN).");
        }
        return modus;
    }

    private static String pflicht(Properties p, String schluessel) {
        String wert = p.getProperty(schluessel);
        if (wert == null || wert.isBlank()) {
            throw fehler("Pflichtwert fehlt: " + schluessel);
        }
        return wert.trim();
    }

    private static String muster(Properties p, String schluessel, Pattern muster) {
        String wert = pflicht(p, schluessel);
        if (!muster.matcher(wert).matches()) {
            throw fehler("Ungueltiger Wert fuer " + schluessel + ": '" + wert + "'.");
        }
        return wert;
    }

    private static int port(String wert) {
        try {
            int port = Integer.parseInt(wert);
            if (port < 1 || port > 65535) {
                throw fehler("Ungueltiger Port: " + wert);
            }
            return port;
        } catch (NumberFormatException e) {
            throw fehler("Ungueltiger Port: " + wert);
        }
    }

    private static boolean wahrheitswert(Properties p, String schluessel) {
        String wert = pflicht(p, schluessel);
        if ("true".equals(wert)) {
            return true;
        }
        if ("false".equals(wert)) {
            return false;
        }
        throw fehler(schluessel + " muss true oder false sein, nicht '" + wert + "'.");
    }

    private static LocalDateTime zeitpunkt(String wert) {
        try {
            return LocalDateTime.parse(wert.replace(' ', 'T'));
        } catch (DateTimeParseException e) {
            throw fehler("Ungueltiges Datum fuer " + K_ERSTELLT + ": '" + wert
                    + "'. Erwartet z. B. 2020-01-01T12:00:00.000");
        }
    }

    private static Path absoluterPfad(Properties p, String schluessel) {
        String wert = pflicht(p, schluessel);
        if (wert.startsWith("\\\\") || wert.startsWith("//")) {
            throw fehler("UNC-Pfade sind unzulaessig (" + schluessel + "): " + wert);
        }
        Path pfad;
        try {
            pfad = Path.of(wert);
        } catch (RuntimeException e) {
            throw fehler("Ungueltiger Pfad fuer " + schluessel + ": " + wert);
        }
        if (!pfad.isAbsolute()) {
            throw fehler("Pfad muss absolut sein (" + schluessel + "): '" + wert
                    + "'. Hinweis: In .properties-Dateien Schraegstriche (/) oder doppelte Backslashes verwenden.");
        }
        return pfad.normalize();
    }

    static String sha256(byte[] daten) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(daten));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static SicherheitsAusnahme fehler(String meldung) {
        return new SicherheitsAusnahme(SicherheitsAusnahme.Art.KONFIGURATION, meldung);
    }
}
