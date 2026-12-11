package de.kluecki.db;

import de.kluecki.db.model.BandNavigationEintrag;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class BildordnerAufloesung {
    private static final Pattern ZEITRAUM = Pattern.compile("([0-9]{4})-([0-9]{4})");

    record Ergebnis(Path ordner, List<File> bilder) {}

    private BildordnerAufloesung() {}

    /**
     * ORD-R05.2: Bildordner eines Bandes über seine Kennung, mit derselben Hauptbandregel wie das Hauptfenster
     * ({@code PostverordnungenApp.bildordner}); {@code baende} ist die Bandnavigation des Gebiets.
     */
    static Ergebnis fuerBand(Path wurzel, String gebiet, int bandId, List<BandNavigationEintrag> baende)
            throws IOException {
        BandNavigationEintrag band = baende.stream().filter(e -> e.getQuelleId() == bandId).findFirst()
                .orElseThrow(() -> new IOException("Der Band ist im Gebiet nicht vorhanden."));
        BandNavigationEintrag hauptband = band.istUnterband()
                ? baende.stream().filter(e -> e.getQuelleId() == band.getParentQuelleId()).findFirst().orElse(null)
                : null;
        return ermittle(wurzel, gebiet, band, hauptband);
    }

    static Ergebnis ermittle(Path wurzel, String gebiet, BandNavigationEintrag band,
                             BandNavigationEintrag hauptband) throws IOException {
        Path basis = wurzel.toRealPath();
        Path gebietsordner = basis.resolve(segment(gebiet));
        pruefeOrdner(basis, gebietsordner);
        if (!band.istUnterband()) {
            return hauptordner(basis, gebietsordner, band);
        }
        if (hauptband == null || hauptband.istUnterband()
                || hauptband.getQuelleId() != band.getParentQuelleId()
                || hauptband.getJahr() != band.getJahr()) {
            throw new IOException("Der Unterband hat keinen eindeutigen Hauptband.");
        }
        Path unterband = hauptordner(basis, gebietsordner, hauptband).ordner().resolve(segment(band.getBandOrdner()));
        return new Ergebnis(unterband, bilder(basis, unterband));
    }

    private static Ergebnis hauptordner(Path basis, Path gebiet, BandNavigationEintrag band) throws IOException {
        int jahr = band.getJahr();
        Integer von = band.getJahrVon();
        Integer bis = band.getJahrBis();
        if (jahr <= 0 || (von == null) != (bis == null)
                || (von != null && (von <= 0 || bis < von || jahr < von || jahr > bis))) {
            throw new IOException("Widerspruechlicher Zeitraum fuer Band " + band.getQuelleId() + ".");
        }
        boolean mehrjaehrig = von != null && !von.equals(bis);
        String erwartet = mehrjaehrig ? von + "-" + bis : String.valueOf(jahr);
        String hinterlegt = band.getBandOrdner();
        if (hinterlegt != null && !hinterlegt.isBlank() && !erwartet.equals(hinterlegt)) {
            throw new IOException("BandOrdner passt nicht zum Zeitraum von Band " + band.getQuelleId() + ".");
        }
        Path ziel = gebiet.resolve(erwartet);
        List<File> dateien = bilder(basis, ziel);
        if (mehrjaehrig && !bilder(basis, gebiet.resolve(Integer.toString(jahr))).isEmpty()) {
            throw new IOException("Jahresordner und Mehrjahreszuordnung stehen im Konflikt: " + ziel);
        }

        try (var kinder = Files.newDirectoryStream(gebiet)) {
            for (Path kandidat : kinder) {
                var m = ZEITRAUM.matcher(kandidat.getFileName().toString());
                if (kandidat.equals(ziel) || !m.matches()) {
                    continue;
                }
                int anfang = Integer.parseInt(m.group(1)), ende = Integer.parseInt(m.group(2));
                if (anfang <= (bis == null ? jahr : bis) && ende >= (von == null ? jahr : von)
                        && Files.readAttributes(kandidat, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isDirectory()
                        && !bilder(basis, kandidat).isEmpty()) {
                    throw new IOException("Ueberlappender Bildordner: " + kandidat + " (erwartet: " + ziel + ")");
                }
            }
        }
        return new Ergebnis(ziel, dateien);
    }

    private static String segment(String name) throws IOException {
        if (name == null || name.isBlank() || name.equals(".") || name.equals("..")
                || name.indexOf('/') >= 0 || name.indexOf(92) >= 0 || name.indexOf(':') >= 0) {
            throw new IOException("Ungueltiger Bildordnername.");
        }
        return name;
    }

    private static void pruefeOrdner(Path basis, Path pfad) throws IOException {
        if (!Files.readAttributes(pfad, BasicFileAttributes.class).isDirectory() || !pfad.toRealPath().startsWith(basis)) {
            throw new IOException("Kein zulaessiger Bildordner: " + pfad);
        }
    }

    private static List<File> bilder(Path basis, Path pfad) throws IOException {
        try {
            pruefeOrdner(basis, pfad);
        } catch (NoSuchFileException e) {
            if (Files.exists(pfad, LinkOption.NOFOLLOW_LINKS)) {
                throw e;
            }
            return List.of();
        }
        List<File> dateien = new ArrayList<>();
        try (var ordner = Files.newDirectoryStream(pfad)) {
            for (Path datei : ordner) {
                String name = datei.getFileName().toString().toLowerCase(Locale.ROOT);
                if (name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") || name.endsWith(".gif")) {
                    if (Files.readAttributes(datei, BasicFileAttributes.class).isRegularFile()) {
                        if (!datei.toRealPath().startsWith(basis)) {
                            throw new IOException("Bilddatei ausserhalb des Bildverzeichnisses: " + datei);
                        }
                        dateien.add(datei.toFile());
                    }
                }
            }
        }
        return dateien.stream().sorted(Comparator.comparing(File::getName)).toList();
    }
}
