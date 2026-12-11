package de.kluecki.ordinata.security;

/**
 * Vollstaendige Liste der bekannten schreibenden Einstiege in Ordinata
 * (Datenbank, Dateisystem, Netz, Einstellungen). Grundlage: ORD-QUAL-01/02a
 * und Abgleich aller executeUpdate/executeBatch/execute-, mkdir-, renameTo-,
 * delete- und Preferences-Aufrufe (ORD-SEC-01).
 *
 * <p>Neue Schreibfunktionen muessen hier eingetragen und ueber
 * {@link Schreibschutz#pruefe(Schreibeinstieg)} abgesichert werden; der
 * Architekturtest prueft das fuer die Repository-Schicht.</p>
 */
public enum Schreibeinstieg {

    // Hefte und Hefteintraege
    HEFT_ANLEGEN("Heft anlegen", Risikoklasse.R1_ERFASSUNG),
    HEFT_AENDERN("Heft aendern", Risikoklasse.R1_ERFASSUNG),
    HEFT_LOESCHEN("Heft loeschen", Risikoklasse.R3_DESTRUKTIV),
    HEFTEINTRAG_ANLEGEN("HeftEintrag anlegen", Risikoklasse.R1_ERFASSUNG),
    HEFTEINTRAG_AENDERN("HeftEintrag aendern", Risikoklasse.R1_ERFASSUNG),

    // Inhaltseinheiten
    INHALT_ANLEGEN("Inhaltseintrag anlegen", Risikoklasse.R1_ERFASSUNG),
    INHALT_AENDERN("Inhaltseintrag aendern", Risikoklasse.R1_ERFASSUNG),
    INHALT_LOESCHEN("Inhaltseintrag loeschen", Risikoklasse.R3_DESTRUKTIV),

    // Baende und Gebiete (Datenbank und Ordner)
    BAND_ANLEGEN("Band/Jahr anlegen (DB und Ordner)", Risikoklasse.R2_MASSENOPERATION),
    UNTERBAND_ANLEGEN("Unterband anlegen (DB und Ordner)", Risikoklasse.R2_MASSENOPERATION),
    BAND_LOESCHEN("Band/Jahr loeschen (DB und Ordner)", Risikoklasse.R3_DESTRUKTIV),
    GEBIET_ANLEGEN("Gebiet anlegen (Ordner)", Risikoklasse.R2_MASSENOPERATION),
    // ORD-SEC-02b E6: vorlaeufig gesperrt, weil nur der Ordner umbenannt wuerde (Quelle.Land bliebe unveraendert)
    GEBIET_UMBENENNEN("Gebiet umbenennen (Ordner)", Risikoklasse.R3_DESTRUKTIV, true),
    GEBIET_LOESCHEN("Gebiet loeschen (Ordner)", Risikoklasse.R3_DESTRUKTIV),

    // Seitenmapping
    GRUNDMAPPING("Grundmapping erstellen", Risikoklasse.R2_MASSENOPERATION),
    MAPPING_EINTRAG_ANLEGEN("Mapping-Eintrag anlegen", Risikoklasse.R2_MASSENOPERATION),
    MAPPING_ERWEITERN("Mapping erweitern", Risikoklasse.R2_MASSENOPERATION),
    MAPPING_SYNCHRONISIEREN("Mapping mit Dateiliste synchronisieren", Risikoklasse.R2_MASSENOPERATION),
    BILDINDEX_NEUAUFBAU("BildIndex neu aufbauen", Risikoklasse.R2_MASSENOPERATION),
    // ORD-DATA-01d.2 (E-D1): LogischeSeite ist reine Positionskopie (= BildIndex); freie Bearbeitung dauerhaft
    // deaktiviert. Der Eintrag bleibt fuer bestehende Konfigurationen (freigabe.einstiege) lesbar.
    LOGISCHE_SEITE_AENDERN("Logische Seite aendern", Risikoklasse.R1_ERFASSUNG, true),
    MAPPING_EINTRAG_LOESCHEN("Mapping-Eintrag loeschen / Mapping bereinigen", Risikoklasse.R3_DESTRUKTIV),
    SEITENMAPPING_BEARBEITEN("Fenster Seitenmapping bearbeiten", Risikoklasse.R2_MASSENOPERATION),

    // OCR
    OCR_IMPORT("OCR importieren (Download, ALTO, TXT)", Risikoklasse.R2_MASSENOPERATION),
    OCR_DOWNLOAD("OCR aus Archiv herunterladen (Netz)", Risikoklasse.R2_MASSENOPERATION),
    OCR_ORIGINAL_ERSETZEN("Original-OCR ersetzen", Risikoklasse.R3_DESTRUKTIV),
    OCR_KORREKTUR_SPEICHERN("Korrigierte OCR-Fassung speichern", Risikoklasse.R1_ERFASSUNG),
    OCR_PRUEFUNG_ABSCHLIESSEN("OCR-Seite fachlich abschließen", Risikoklasse.R1_ERFASSUNG),
    OCR_BEWERTUNG_SPEICHERN("OCR-Seitenbewertung speichern", Risikoklasse.R1_ERFASSUNG),
    OCR_FASSUNG_WIEDERHERSTELLEN("Frühere OCR-Korrekturfassung wiederherstellen", Risikoklasse.R1_ERFASSUNG),
    OCR_PRUEFENTSCHEIDUNG("OCR-Pruefentscheidung speichern", Risikoklasse.R1_ERFASSUNG),
    KONTROLLLISTE_BEARBEITEN("OCR-Kontrollliste anlegen/aendern", Risikoklasse.R1_ERFASSUNG),
    KONTROLLLISTE_LOESCHEN("OCR-Kontrollliste loeschen", Risikoklasse.R3_DESTRUKTIV),

    // Hilfe
    HILFE_BEARBEITEN("Hilfe anlegen/aendern", Risikoklasse.R1_ERFASSUNG),
    HILFE_LOESCHEN("Hilfe loeschen", Risikoklasse.R3_DESTRUKTIV),

    // Betrieb (in der Entwicklungsphase unabhaengig vom Modus deaktiviert)
    DATENBANK_SICHERUNG("Datenbanksicherung aus der Anwendung", Risikoklasse.R3_DESTRUKTIV, true),
    EINSTELLUNGEN_SPEICHERN("Einstellungen speichern (Java Preferences)", Risikoklasse.R1_ERFASSUNG, true);

    private final String beschreibung;
    private final Risikoklasse risikoklasse;
    private final boolean inEntwicklungsphaseDeaktiviert;

    Schreibeinstieg(String beschreibung, Risikoklasse risikoklasse) {
        this(beschreibung, risikoklasse, false);
    }

    Schreibeinstieg(String beschreibung, Risikoklasse risikoklasse, boolean inEntwicklungsphaseDeaktiviert) {
        this.beschreibung = beschreibung;
        this.risikoklasse = risikoklasse;
        this.inEntwicklungsphaseDeaktiviert = inEntwicklungsphaseDeaktiviert;
    }

    public String beschreibung() {
        return beschreibung;
    }

    public Risikoklasse risikoklasse() {
        return risikoklasse;
    }

    public boolean istInEntwicklungsphaseDeaktiviert() {
        return inEntwicklungsphaseDeaktiviert;
    }
}
