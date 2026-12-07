package de.kluecki.ordinata.security;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Pfadschutz fuer Originalbilder, OCR-Dateien und Ausgaben (ORD-QUAL-02d V3, 2.3).
 *
 * <p>Bild- und OCR-Wurzel sind nur lesbar. Schreibziele muessen nach
 * Aufloesung aller Verknuepfungen (Junctions, Symlinks) unter Export- oder
 * Protokollwurzel liegen. UNC- und relative Pfade werden abgewiesen.</p>
 *
 * <p>Wichtig: Dies ist Anwendungsschutz. Er ersetzt keine NTFS-Rechte und
 * schuetzt nicht vor anderen Programmen.</p>
 */
public final class PfadWaechter {

    private final Path bilder;
    private final Path ocr;
    private final Path export;
    private final Path protokoll;
    private final Sicherheitsprotokoll log;

    public PfadWaechter(SicherheitsKonfiguration k, Sicherheitsprotokoll log) {
        this.bilder = k.bilderWurzel();
        this.ocr = k.ocrWurzel();
        this.export = k.exportWurzel();
        this.protokoll = k.protokollWurzel();
        this.log = log;
    }

    /**
     * Startpruefung der Wurzeln. Liefert nicht blockierende Warnungen; wirft bei
     * sicherheitsrelevanten Fehlern (Bildwurzel fehlt, Ueberschneidungen).
     */
    public List<String> pruefeWurzeln() {
        List<String> warnungen = new ArrayList<>();
        if (!Files.isDirectory(bilder)) {
            throw pfad("Bildwurzel nicht vorhanden: " + bilder);
        }
        if (!Files.isDirectory(ocr)) {
            warnungen.add("OCR-Wurzel nicht vorhanden: " + ocr);
        }
        if (!Files.isDirectory(export)) {
            warnungen.add("Exportordner nicht vorhanden: " + export + " (PDF-Export nicht moeglich)");
        }
        Path bilderReal = real(bilder);
        Path ocrReal = Files.isDirectory(ocr) ? real(ocr) : ocr;
        for (Path schreib : List.of(export, protokoll)) {
            Path s = Files.isDirectory(schreib) ? real(schreib) : schreib.toAbsolutePath().normalize();
            if (ueberschneiden(s, bilderReal) || ueberschneiden(s, ocrReal)) {
                throw pfad("Schreibordner " + schreib + " ueberschneidet sich mit Bild- oder OCR-Wurzel.");
            }
        }
        // ORD-SEC-01b: Export- und Protokollordner getrennt, damit Ausgaben das Protokoll nicht ueberschreiben
        Path exportPfad = Files.isDirectory(export) ? real(export) : export.toAbsolutePath().normalize();
        Path protokollPfad = Files.isDirectory(protokoll) ? real(protokoll) : protokoll.toAbsolutePath().normalize();
        if (ueberschneiden(exportPfad, protokollPfad)) {
            throw pfad("Exportordner " + export + " ueberschneidet sich mit dem Protokollordner " + protokoll + ".");
        }
        return warnungen;
    }

    /** Prueft ein Schreibziel (Datei) und liefert den aufgeloesten Pfad. */
    public Path pruefeSchreibziel(Path ziel) {
        if (ziel == null) {
            throw verletzung("Kein Schreibziel angegeben.");
        }
        String roh = ziel.toString();
        if (roh.startsWith("\\\\") || roh.startsWith("//")) {
            throw verletzung("UNC-Pfade sind als Schreibziel unzulaessig: " + roh);
        }
        if (!ziel.isAbsolute()) {
            throw verletzung("Relative Pfade sind als Schreibziel unzulaessig: " + roh);
        }
        Path eltern = ziel.toAbsolutePath().normalize().getParent();
        if (eltern == null || !Files.isDirectory(eltern)) {
            throw verletzung("Zielordner existiert nicht: " + eltern);
        }
        Path aufgeloest = real(eltern).resolve(ziel.getFileName());
        if (Files.exists(aufgeloest, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(aufgeloest)) {
            throw verletzung("Schreibziel ist eine Verknuepfung: " + roh);
        }
        if (unter(aufgeloest, real(bilder)) || (Files.isDirectory(ocr) && unter(aufgeloest, real(ocr)))) {
            throw verletzung("Schreibziel liegt im geschuetzten Bild- oder OCR-Bestand: " + roh);
        }
        // ORD-SEC-01b: Ausgaben (PDF) nur in den Exportordner; der Protokollordner wird ausschliesslich
        // vom Sicherheitsprotokoll beschrieben und ist kein Ausgabeziel.
        if (Files.isDirectory(protokoll) && unter(aufgeloest, real(protokoll))) {
            throw verletzung("Schreibziel liegt im Protokollordner: " + roh);
        }
        boolean erlaubt = Files.isDirectory(export) && unter(aufgeloest, real(export));
        if (!erlaubt) {
            throw verletzung("Schreibziel liegt ausserhalb des Exportordners (" + export + "): " + roh);
        }
        return aufgeloest;
    }

    public Path exportWurzel() {
        return export;
    }

    private static boolean unter(Path kandidat, Path wurzel) {
        return kandidat.normalize().startsWith(wurzel.normalize());
    }

    private static boolean ueberschneiden(Path a, Path b) {
        return unter(a, b) || unter(b, a);
    }

    private static Path real(Path p) {
        try {
            return p.toRealPath();
        } catch (IOException e) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.PFAD, "Pfad nicht aufloesbar: " + p, e);
        }
    }

    private SicherheitsAusnahme verletzung(String meldung) {
        if (log != null) {
            log.schreibe("PFAD_ABGEWIESEN", meldung);
        }
        return pfad(meldung);
    }

    private static SicherheitsAusnahme pfad(String meldung) {
        return new SicherheitsAusnahme(SicherheitsAusnahme.Art.PFAD, meldung);
    }
}
