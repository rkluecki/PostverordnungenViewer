package de.kluecki.db.UI;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-R11: Pfadauflösung der PDF-Handbücher relativ zum Programmordner. */
class HandbuecherTest {

    @TempDir
    Path basis;

    @Test
    void handbuchImProgrammordnerWirdGefunden() throws Exception {
        Path programm = Files.createDirectories(basis.resolve("programm"));
        Path pdf = Files.createDirectories(programm.resolve("Handbuecher")).resolve("Ordinata_Benutzerhandbuch.pdf");
        Files.writeString(pdf, "%PDF");
        assertEquals(Optional.of(pdf.normalize()), Handbuecher.finde(programm, Handbuecher.Handbuch.BENUTZER));
        assertEquals(Optional.empty(), Handbuecher.finde(programm, Handbuecher.Handbuch.TECHNIK));
    }

    @Test
    void handbuchAusserhalbDesProgrammordnersWirdNichtVerwendet() throws Exception {
        Path programm = Files.createDirectories(basis.resolve("programm"));
        Files.writeString(Files.createDirectories(basis.resolve("Handbuecher")).resolve("Ordinata_Technisches_Handbuch.pdf"), "%PDF");
        Files.writeString(Files.createDirectories(basis.resolve("handbuch")).resolve("Ordinata_Technisches_Handbuch.pdf"), "%PDF");
        assertEquals(Optional.empty(), Handbuecher.finde(programm, Handbuecher.Handbuch.TECHNIK));
        assertEquals(1, Handbuecher.suchorte(programm, Handbuecher.Handbuch.TECHNIK).size());
    }

    @Test
    void ordnerStattDateiGiltNichtAlsHandbuch() throws Exception {
        Path programm = Files.createDirectories(basis.resolve("programm"));
        Files.createDirectories(programm.resolve("Handbuecher").resolve("Ordinata_Benutzerhandbuch.pdf"));
        assertEquals(Optional.empty(), Handbuecher.finde(programm, Handbuecher.Handbuch.BENUTZER));
        assertEquals(Optional.empty(), Handbuecher.finde(null, Handbuecher.Handbuch.BENUTZER));
    }

    @Test
    void fehlermeldungNenntDateiUndSuchorte() {
        Path programm = basis.resolve("programm");
        String text = Handbuecher.fehlermeldung(Handbuecher.Handbuch.TECHNIK, Optional.of(programm));
        assertTrue(text.startsWith("Das technische Handbuch wurde nicht gefunden."), text);
        assertTrue(text.contains("„Ordinata_Technisches_Handbuch.pdf“"), text);
        for (Path ort : Handbuecher.suchorte(programm, Handbuecher.Handbuch.TECHNIK)) {
            assertTrue(text.contains(ort.toString()), text);
        }
        assertTrue(Handbuecher.fehlermeldung(Handbuecher.Handbuch.BENUTZER, Optional.empty())
                .contains("Programmordner konnte nicht ermittelt werden"));
    }
}
