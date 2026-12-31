package de.kluecki.db;

import javafx.geometry.Rectangle2D;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

final class FensterzustandSpeicher {
    record Zustand(Rectangle2D haupt, boolean maximiert, ExplorerFenster.Modus explorer,
                   Rectangle2D explorerLage, boolean explorerMaximiert, double andockhoehe,
                   QuellenAuswahl.Ansicht ansicht, Rectangle2D rechercheLage, boolean rechercheMaximiert,
                   Rectangle2D ocrLage, boolean ocrMaximiert, Rectangle2D hilfeLage, boolean hilfeMaximiert,
                   double hilfeNavigation, List<Suchverlauf.Eintrag> suchverlauf) {
        Zustand mitSuchverlauf(List<Suchverlauf.Eintrag> neu) {
            return new Zustand(haupt, maximiert, explorer, explorerLage, explorerMaximiert, andockhoehe, ansicht,
                    rechercheLage, rechercheMaximiert, ocrLage, ocrMaximiert, hilfeLage, hilfeMaximiert,
                    hilfeNavigation, neu);
        }
    }

    private static final String DATEI = "fensterzustand.properties";
    private static final Set<String> SCHLUESSEL_V1 = Set.of("version", "haupt", "maximiert", "explorer",
            "explorerLage", "explorerMaximiert", "andockhoehe", "ansicht");
    /** ORD-R05.2 (E5): Version 2 ergänzt Lage und Maximierung des Recherchearbeitsplatzes; Version 1 bleibt lesbar. */
    private static final Set<String> SCHLUESSEL_V2 = Set.of("version", "haupt", "maximiert", "explorer",
            "explorerLage", "explorerMaximiert", "andockhoehe", "ansicht", "rechercheLage", "rechercheMaximiert");
    private static final Set<String> SCHLUESSEL_V3 = Set.of("version", "haupt", "maximiert", "explorer",
            "explorerLage", "explorerMaximiert", "andockhoehe", "ansicht", "rechercheLage", "rechercheMaximiert",
            "ocrLage", "ocrMaximiert");
    /** ORD-R10.4.5c: Version 4 ergänzt Lage und Maximierung der Kurzhilfe; Versionen 1–3 bleiben lesbar. */
    private static final Set<String> SCHLUESSEL_V4 = Set.of("version", "haupt", "maximiert", "explorer",
            "explorerLage", "explorerMaximiert", "andockhoehe", "ansicht", "rechercheLage", "rechercheMaximiert",
            "ocrLage", "ocrMaximiert", "hilfeLage", "hilfeMaximiert");
    /** ORD-R10.4.5bc.1: Version 5 ergänzt die Navigationsbreite der Kurzhilfe; Versionen 1–4 bleiben lesbar. */
    private static final Set<String> SCHLUESSEL_V5 = Set.of("version", "haupt", "maximiert", "explorer",
            "explorerLage", "explorerMaximiert", "andockhoehe", "ansicht", "rechercheLage", "rechercheMaximiert",
            "ocrLage", "ocrMaximiert", "hilfeLage", "hilfeMaximiert", "hilfeNavigation");
    /** ORD-172: Version 6 ergänzt den Suchverlauf; Versionen 1–5 bleiben lesbar. */
    private static final Set<String> SCHLUESSEL_V6 = java.util.stream.Stream.concat(SCHLUESSEL_V5.stream(),
            java.util.stream.Stream.of("suchverlauf")).collect(java.util.stream.Collectors.toUnmodifiableSet());
    /** Reicht für 50 Anfragen der größten gemerkten Länge, auch wenn jedes Zeichen maskiert ist. */
    static final int MAX_BYTES = 2 * 1024 * 1024;
    private final Path ordner;

    private FensterzustandSpeicher(Path ordner) {
        this.ordner = ordner;
    }

    static FensterzustandSpeicher lokal() {
        return ausBenutzerprofil(System.getenv("LOCALAPPDATA"));
    }

    static FensterzustandSpeicher ausBenutzerprofil(String lokal) {
        try {
            if (lokal != null && !lokal.isBlank() && !lokal.startsWith("\\")) {
                Path basis = Path.of(lokal);
                if (basis.isAbsolute() && basis.equals(basis.normalize())) {
                    return new FensterzustandSpeicher(basis.resolve("Ordinata"));
                }
            }
        } catch (IllegalArgumentException | SecurityException fehler) {
            // Ungültige Umgebung: Sitzungszustand bleibt verfügbar.
        }
        return new FensterzustandSpeicher(null);
    }

    Optional<Zustand> lade() {
        if (ordner == null) return Optional.empty();
        try {
            Path datei = pruefeZiel();
            if (!Files.isRegularFile(datei, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
            try (var eingabe = Files.newInputStream(datei, LinkOption.NOFOLLOW_LINKS)) {
                byte[] daten = eingabe.readNBytes(MAX_BYTES + 1);
                if (daten.length > MAX_BYTES) return Optional.empty();
                Properties werte = new Properties() {
                    @Override
                    public synchronized Object put(Object schluessel, Object wert) {
                        if (containsKey(schluessel)) throw new IllegalArgumentException("Doppelter Schlüssel");
                        return super.put(schluessel, wert);
                    }
                };
                werte.load(new java.io.ByteArrayInputStream(daten));
                boolean v1 = "1".equals(werte.getProperty("version"))
                        && werte.stringPropertyNames().equals(SCHLUESSEL_V1);
                boolean v2 = "2".equals(werte.getProperty("version"))
                        && werte.stringPropertyNames().equals(SCHLUESSEL_V2);
                boolean v3 = "3".equals(werte.getProperty("version"))
                        && werte.stringPropertyNames().equals(SCHLUESSEL_V3);
                boolean v4 = "4".equals(werte.getProperty("version"))
                        && werte.stringPropertyNames().equals(SCHLUESSEL_V4);
                boolean v5 = "5".equals(werte.getProperty("version"))
                        && werte.stringPropertyNames().equals(SCHLUESSEL_V5);
                boolean v6 = "6".equals(werte.getProperty("version"))
                        && werte.stringPropertyNames().equals(SCHLUESSEL_V6);
                if (!v1 && !v2 && !v3 && !v4 && !v5 && !v6) return Optional.empty();
                v5 |= v6;
                v4 |= v5;
                v3 |= v4;
                return Optional.of(new Zustand(rechteck(werte.getProperty("haupt")), bool(werte, "maximiert"),
                        ExplorerFenster.Modus.valueOf(werte.getProperty("explorer")),
                        rechteck(werte.getProperty("explorerLage")), bool(werte, "explorerMaximiert"),
                        zahl(werte.getProperty("andockhoehe"), 0, 16384),
                        QuellenAuswahl.Ansicht.valueOf(werte.getProperty("ansicht")),
                        !v1 ? rechteck(werte.getProperty("rechercheLage")) : null,
                        !v1 && bool(werte, "rechercheMaximiert"),
                        v3 ? rechteck(werte.getProperty("ocrLage")) : null,
                        v3 && bool(werte, "ocrMaximiert"),
                        v4 ? rechteck(werte.getProperty("hilfeLage")) : null,
                        v4 && bool(werte, "hilfeMaximiert"),
                        v5 ? zahl(werte.getProperty("hilfeNavigation"), 0, 16384) : 0,
                        v6 ? Suchverlauf.ausText(werte.getProperty("suchverlauf")) : List.of()));
            }
        } catch (IOException | RuntimeException fehler) {
            return Optional.empty();
        }
    }

    /** Ohne Datei wird der Zustand erst beim Beenden angelegt. Eine unlesbare Datei
     * kann noch Anfragen enthalten und darf keine erfolgreiche Loeschung vortaeuschen. */
    boolean speichereSuchverlauf(List<Suchverlauf.Eintrag> verlauf) {
        var zustand = lade();
        if (zustand.isPresent()) {
            return speichere(zustand.get().mitSuchverlauf(verlauf));
        }
        try {
            return ordner == null || Files.notExists(pruefeZiel(), LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | RuntimeException fehler) {
            return false;
        }
    }

    boolean speichere(Zustand zustand) {
        if (ordner == null) {
            System.err.println("Fensterzustand nicht gespeichert: kein gültiger lokaler Profilordner.");
            return false;
        }
        Path temporaer = null;
        try {
            Path datei = pruefeZiel();
            if (!Files.exists(ordner, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(ordner);
            pruefeZiel();
            Properties werte = new Properties();
            werte.setProperty("version", "6");
            werte.setProperty("haupt", text(zustand.haupt()));
            werte.setProperty("maximiert", Boolean.toString(zustand.maximiert()));
            werte.setProperty("explorer", zustand.explorer().name());
            werte.setProperty("explorerLage", text(zustand.explorerLage()));
            werte.setProperty("explorerMaximiert", Boolean.toString(zustand.explorerMaximiert()));
            werte.setProperty("andockhoehe", Double.toString(zahl(Double.toString(zustand.andockhoehe()), 0, 16384)));
            werte.setProperty("ansicht", zustand.ansicht().name());
            werte.setProperty("rechercheLage", text(zustand.rechercheLage()));
            werte.setProperty("rechercheMaximiert", Boolean.toString(zustand.rechercheMaximiert()));
            werte.setProperty("ocrLage", text(zustand.ocrLage()));
            werte.setProperty("ocrMaximiert", Boolean.toString(zustand.ocrMaximiert()));
            werte.setProperty("hilfeLage", text(zustand.hilfeLage()));
            werte.setProperty("hilfeMaximiert", Boolean.toString(zustand.hilfeMaximiert()));
            werte.setProperty("hilfeNavigation", Double.toString(zahl(Double.toString(zustand.hilfeNavigation()), 0, 16384)));
            werte.setProperty("suchverlauf", Suchverlauf.alsText(zustand.suchverlauf()));
            temporaer = Files.createTempFile(ordner, "fensterzustand-", ".tmp");
            var ausgabe = new java.io.ByteArrayOutputStream();
            werte.store(ausgabe, "Ordinata Fensterzustand");
            Files.write(temporaer, ausgabe.toByteArray(), LinkOption.NOFOLLOW_LINKS);
            Files.move(temporaer, datei, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException fehler) {
            System.err.println("Fensterzustand nicht gespeichert: lokales Ziel oder Schreibvorgang fehlgeschlagen.");
            return false;
        } finally {
            if (temporaer != null) {
                try {
                    Files.deleteIfExists(temporaer);
                } catch (IOException | SecurityException fehler) {
                    System.err.println("Temporärer Ordinata-Fensterzustand konnte nicht entfernt werden.");
                }
            }
        }
    }

    private Path pruefeZiel() throws IOException {
        Path basis = ordner.getParent();
        Path datei = ordner.resolve(DATEI);
        if (!Files.isDirectory(basis) || !basis.toRealPath().equals(basis)
                || (Files.exists(ordner, LinkOption.NOFOLLOW_LINKS)
                    && (!Files.isDirectory(ordner, LinkOption.NOFOLLOW_LINKS) || !ordner.toRealPath().equals(ordner)))
                || (Files.exists(datei, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isRegularFile(datei, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Speicherort für Fensterzustand nicht verwendbar.");
        }
        return datei;
    }

    private static boolean bool(Properties werte, String schluessel) {
        return switch (werte.getProperty(schluessel)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException(schluessel);
        };
    }

    private static double zahl(String text, double min, double max) {
        double wert = Double.parseDouble(text);
        if (!Double.isFinite(wert) || wert < min || wert > max) throw new IllegalArgumentException(text);
        return wert;
    }

    private static Rectangle2D rechteck(String wert) {
        if (wert.isEmpty()) return null;
        String[] teile = wert.split(",", -1);
        if (teile.length != 4) throw new IllegalArgumentException(wert);
        return new Rectangle2D(zahl(teile[0], -100000, 100000), zahl(teile[1], -100000, 100000),
                zahl(teile[2], 1, 16384), zahl(teile[3], 1, 16384));
    }

    private static String text(Rectangle2D lage) {
        if (lage == null) return "";
        String wert = lage.getMinX() + "," + lage.getMinY() + "," + lage.getWidth() + "," + lage.getHeight();
        rechteck(wert);
        return wert;
    }
}
