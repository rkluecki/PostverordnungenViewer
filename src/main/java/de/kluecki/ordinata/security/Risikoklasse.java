package de.kluecki.ordinata.security;

/**
 * Risikoklassen von Operationen (ORD-QUAL-02d V3, Abschnitt 2.2).
 * Freigabepflichten richten sich nach dem Risiko, nicht nach der Projektphase.
 */
public enum Risikoklasse {

    /** Lesen, Anzeigen, Suchen, Druck/PDF in den Exportordner. */
    R0_LESEN,

    /** Normale Erfassung und Bearbeitung einzelner Datensaetze. */
    R1_ERFASSUNG,

    /** Massen- und Strukturoperationen (Mapping, OCR-Import, Band/Gebiet anlegen). */
    R2_MASSENOPERATION,

    /** Destruktive bzw. schwer umkehrbare Operationen (Loeschen, Umbenennen, Original-OCR ersetzen). */
    R3_DESTRUKTIV
}
