package de.kluecki.db;

import de.kluecki.db.model.BandNavigationEintrag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BildordnerAufloesungTest {
    @TempDir Path wurzel;

    private BandNavigationEintrag band(Integer parent, String ordner, Integer von, Integer bis) {
        return new BandNavigationEintrag(parent == null ? 81 : 82, parent, 1841, "1841", ordner, von, bis);
    }

    private Path ordner(String name, String... dateien) throws IOException {
        Path pfad = Files.createDirectories(wurzel.resolve("Sachsen").resolve(name));
        for (String datei : dateien) {
            Files.createFile(pfad.resolve(datei));
        }
        return pfad.toRealPath();
    }

    @Test
    void jahresbandBehaeltFilterUndSortierung() throws IOException {
        Path erwartet = ordner("1841", "3.gif", "1.JPG", "2.jpeg", "4.png", "Thumbs.db");
        var ergebnis = BildordnerAufloesung.ermittle(wurzel, "Sachsen", band(null, null, null, null), null);
        assertEquals(erwartet, ergebnis.ordner().toRealPath());
        assertEquals(List.of("1.JPG", "2.jpeg", "3.gif", "4.png"), ergebnis.bilder().stream().map(File::getName).toList());
    }

    @Test
    void mehrjahresHintIstOptionalUndUnterbandFolgtSeinemHauptband() throws IOException {
        ordner("1841");
        Path erwartet = ordner("1841-1844", "1.jpg");
        Path kind = ordner("1841-1844/Beiheft_01", "2.jpg");
        var ohneHint = band(null, null, 1841, 1844);
        var mitHint = band(null, "1841-1844", 1841, 1844);
        assertEquals(erwartet, BildordnerAufloesung.ermittle(wurzel, "Sachsen", ohneHint, null).ordner().toRealPath());
        assertEquals(erwartet, BildordnerAufloesung.ermittle(wurzel, "Sachsen", mitHint, null).ordner().toRealPath());
        var unterband = band(81, "Beiheft_01", null, null);
        assertEquals(kind, BildordnerAufloesung.ermittle(wurzel, "Sachsen", unterband, ohneHint).ordner().toRealPath());
        assertThrows(IOException.class, () -> BildordnerAufloesung.ermittle(wurzel, "Sachsen", unterband, null));
    }

    @Test
    void konkurrenzZwischenJahresordnernUndZeitraeumenWirdAbgewiesen() throws IOException {
        ordner("1841", "1.jpg");
        ordner("1841-1844", "2.jpg");
        var mehrjahr = band(null, null, 1841, 1844);
        assertThrows(IOException.class, () -> BildordnerAufloesung.ermittle(wurzel, "Sachsen", mehrjahr, null));
        Files.delete(wurzel.resolve("Sachsen/1841/1.jpg"));
        ordner("1843-1845", "3.jpg");
        assertThrows(IOException.class, () -> BildordnerAufloesung.ermittle(wurzel, "Sachsen", mehrjahr, null));
    }

    @Test
    void falscheMetadatenUndDateiStattOrdnerWerdenAbgewiesen() throws IOException {
        Path gebiet = Files.createDirectory(wurzel.resolve("Sachsen"));
        assertTrue(BildordnerAufloesung.ermittle(wurzel, "Sachsen", band(null, null, null, null), null).bilder().isEmpty());
        assertThrows(IOException.class, () -> BildordnerAufloesung.ermittle(wurzel, "Sachsen", band(null, "../fremd", null, null), null));
        assertThrows(IOException.class, () -> BildordnerAufloesung.ermittle(wurzel, "Sachsen", band(null, null, 1841, null), null));
        Files.createFile(gebiet.resolve("1841"));
        assertThrows(IOException.class, () -> BildordnerAufloesung.ermittle(wurzel, "Sachsen", band(null, null, null, null), null));
    }
}
