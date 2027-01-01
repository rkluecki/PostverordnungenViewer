package de.kluecki.db.UI;

import java.util.Arrays;
import java.util.Optional;

/**
 * ORD-R10.4.5b: Symbolische F1-Ziele nach Kontextzuordnung V1.1 mit den produktiv vergebenen
 * Themen-IDs (ID-Protokoll ORD-R10.4.5a.3). Die einzige Stelle, an der IDs stehen; keine Titelvergleiche.
 */
public enum Hilfeziel {
    H01(10, Gruppe.GRUNDLAGEN), H02(11, Gruppe.GRUNDLAGEN), H03(12, Gruppe.GRUNDLAGEN),
    /** ORD-189: mit dem Programm ausgeliefertes Thema ohne Datensatz in den Hilfetabellen. */
    H03_1(de.kluecki.db.repository.Programmhilfe.QUELLENSTRUKTUR, Gruppe.GRUNDLAGEN),
    H04(13, Gruppe.GRUNDLAGEN),
    H05(14, Gruppe.OCR), H06(15, Gruppe.OCR), H07(9, Gruppe.OCR), H08_1(16, Gruppe.OCR), H08_2(17, Gruppe.OCR),
    H08_3(18, Gruppe.OCR), H09(19, Gruppe.OCR), H10(20, Gruppe.OCR),
    H11_1(1, Gruppe.ERFASSUNG), H11_2(3, Gruppe.ERFASSUNG), H11_3(5, Gruppe.ERFASSUNG), H11_4(21, Gruppe.ERFASSUNG),
    H11_5(6, Gruppe.ERFASSUNG),
    /** ORD-180: mit dem Programm ausgeliefertes Thema ohne Datensatz in den Hilfetabellen. */
    H11_6(de.kluecki.db.repository.Programmhilfe.ABSCHNITTE, Gruppe.ERFASSUNG),
    H12_1(22, Gruppe.ERFASSUNG), H12_2(23, Gruppe.ERFASSUNG), H12_3(4, Gruppe.ERFASSUNG),
    H12_4(2, Gruppe.ERFASSUNG),
    H13_1(24, Gruppe.AUSGABE), H13_2(25, Gruppe.AUSGABE), H14_1(26, Gruppe.AUSGABE), H14_2(27, Gruppe.AUSGABE),
    H14_3(28, Gruppe.AUSGABE);

    /** Navigationsgruppen nach Hilfekonzept; WEITERE nimmt im Editor ergänzte Themen auf. */
    public enum Gruppe {
        GRUNDLAGEN("Grundlagen und Orientierung"), OCR("OCR und Recherche"),
        ERFASSUNG("Erfassung und Bestandsverwaltung"), AUSGABE("Ausgabe und Betrieb"), WEITERE("Weitere Themen");

        private final String titel;

        Gruppe(String titel) {
            this.titel = titel;
        }

        public String titel() {
            return titel;
        }
    }

    private final int themaId;
    private final Gruppe gruppe;

    Hilfeziel(int themaId, Gruppe gruppe) {
        this.themaId = themaId;
        this.gruppe = gruppe;
    }

    public int themaId() {
        return themaId;
    }

    public Gruppe gruppe() {
        return gruppe;
    }

    /** Redaktioneller Schlüssel, z. B. „H08.1“. */
    public String kennung() {
        return name().replace('_', '.');
    }

    public static Optional<Hilfeziel> zuThema(int themaId) {
        return Arrays.stream(values()).filter(z -> z.themaId == themaId).findFirst();
    }

    public static Gruppe gruppeVon(int themaId) {
        return zuThema(themaId).map(Hilfeziel::gruppe).orElse(Gruppe.WEITERE);
    }
}
