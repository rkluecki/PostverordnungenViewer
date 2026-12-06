package de.kluecki.ordinata.security;

/**
 * Netzschutz: Ausgehende Netzzugriffe (OCR-Download) sind nur erlaubt, wenn
 * die Konfiguration sie ausdruecklich zulaesst. Im Modus NUR_LESEN ist das
 * ausgeschlossen (Konfigurationsvalidierung).
 */
public final class NetzWaechter {

    private final boolean erlaubt;
    private final Sicherheitsprotokoll log;

    public NetzWaechter(boolean erlaubt, Sicherheitsprotokoll log) {
        this.erlaubt = erlaubt;
        this.log = log;
    }

    public void pruefe(String zweck, String adresse) {
        if (!erlaubt) {
            if (log != null) {
                log.schreibe("NETZ_ABGEWIESEN", zweck + " -> " + adresse);
            }
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.NETZ,
                    "Netzzugriff ist im aktuellen Betriebsmodus gesperrt (" + zweck + ").");
        }
    }

    public boolean istErlaubt() {
        return erlaubt;
    }
}
