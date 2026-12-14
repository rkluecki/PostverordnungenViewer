package de.kluecki.db.UI;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-R11/R11.1: Handbuchordner im Produktiv- und Entwicklungsbetrieb. */
class HandbuecherTest {

    @TempDir
    Path basis;

    @Test
    void produktivbetriebNutztHandbuecherNebenOrdinataJar() throws Exception {
        Path programm = Files.createDirectories(basis.resolve("programm"));
        Path jar = Files.writeString(programm.resolve("Ordinata.jar"), "PK");
        Path pdf = Files.writeString(Files.createDirectories(programm.resolve("Handbuecher"))
                .resolve("Ordinata_Benutzerhandbuch.pdf"), "%PDF");
        Optional<Path> ordner = Handbuecher.handbuchordner(jar);
        assertEquals(Optional.of(programm.resolve("Handbuecher")), ordner);
        assertEquals(Optional.of(pdf), ordner.flatMap(o -> Handbuecher.finde(o, Handbuecher.Handbuch.BENUTZER)));
        assertEquals(Optional.empty(), ordner.flatMap(o -> Handbuecher.finde(o, Handbuecher.Handbuch.TECHNIK)));
    }

    @Test
    void entwicklungsbetriebNutztQuellverzeichnisDesMavenProjekts() throws Exception {
        Path projekt = Files.createDirectories(basis.resolve("Postverordnungen"));
        Files.writeString(projekt.resolve("pom.xml"), "<project/>");
        Path klassen = Files.createDirectories(projekt.resolve("target").resolve("classes"));
        Path pdf = Files.writeString(Files.createDirectories(projekt.resolve("handbuch"))
                .resolve("Ordinata_Technisches_Handbuch.pdf"), "%PDF");
        Files.createDirectories(klassen.resolve("Handbuecher"));   // darf nicht verwendet werden
        Optional<Path> ordner = Handbuecher.handbuchordner(klassen);
        assertEquals(Optional.of(projekt.resolve("handbuch")), ordner);
        assertEquals(Optional.of(pdf), ordner.flatMap(o -> Handbuecher.finde(o, Handbuecher.Handbuch.TECHNIK)));
    }

    @Test
    void klassenordnerOhneMavenProjektIstNichtEindeutig() throws Exception {
        Path klassen = Files.createDirectories(basis.resolve("a").resolve("classes"));
        assertEquals(Optional.empty(), Handbuecher.handbuchordner(klassen));
        assertEquals(Optional.empty(), Handbuecher.handbuchordner(null));
        Files.createDirectories(basis.resolve("Handbuecher").resolve("Ordinata_Benutzerhandbuch.pdf"));
        assertEquals(Optional.empty(), Handbuecher.finde(basis.resolve("Handbuecher"), Handbuecher.Handbuch.BENUTZER));
    }

    @Test
    void fehlermeldungNenntDateiUndSuchort() {
        Path ordner = basis.resolve("programm").resolve("Handbuecher");
        String text = Handbuecher.fehlermeldung(Handbuecher.Handbuch.TECHNIK, Optional.of(ordner));
        assertTrue(text.startsWith("Das technische Handbuch wurde nicht gefunden."), text);
        assertTrue(text.contains("„Ordinata_Technisches_Handbuch.pdf“"), text);
        assertTrue(text.contains(ordner.resolve("Ordinata_Technisches_Handbuch.pdf").toString()), text);
        assertTrue(Handbuecher.fehlermeldung(Handbuecher.Handbuch.BENUTZER, Optional.empty())
                .contains("konnte nicht ermittelt werden"));
    }
}
