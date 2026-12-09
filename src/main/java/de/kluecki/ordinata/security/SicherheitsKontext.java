package de.kluecki.ordinata.security;

import java.util.List;

/**
 * Zur Laufzeit unveraenderlicher Sicherheitskontext. Wird genau einmal beim
 * Start gesetzt. Ohne Kontext ist kein Datenbank- oder Schreibzugriff moeglich
 * (fail closed, kein Rueckfall).
 */
public final class SicherheitsKontext {

    private static volatile SicherheitsKontext aktuell;

    private final SicherheitsKonfiguration konfiguration;
    private final DatenbankIdentitaet identitaet;
    private final Sicherheitsprotokoll protokoll;
    private final SchreibSperre schreibSperre;
    private final PfadWaechter pfadWaechter;
    private final NetzWaechter netzWaechter;
    private final VerbindungsFabrik verbindungsFabrik;
    private final List<String> warnungen;
    private final Schreibjournal schreibjournal;
    private final boolean stabilesSeitenschema;

    SicherheitsKontext(SicherheitsKonfiguration konfiguration, DatenbankIdentitaet identitaet,
                       Sicherheitsprotokoll protokoll, SchreibSperre schreibSperre, PfadWaechter pfadWaechter,
                       NetzWaechter netzWaechter, VerbindungsFabrik verbindungsFabrik, List<String> warnungen) {
        this(konfiguration, identitaet, protokoll, schreibSperre, pfadWaechter, netzWaechter, verbindungsFabrik,
                warnungen, null);
    }

    SicherheitsKontext(SicherheitsKonfiguration konfiguration, DatenbankIdentitaet identitaet,
                       Sicherheitsprotokoll protokoll, SchreibSperre schreibSperre, PfadWaechter pfadWaechter,
                       NetzWaechter netzWaechter, VerbindungsFabrik verbindungsFabrik, List<String> warnungen,
                       Schreibjournal schreibjournal) {
        this(konfiguration, identitaet, protokoll, schreibSperre, pfadWaechter, netzWaechter,
                verbindungsFabrik, warnungen, schreibjournal, true);
    }

    SicherheitsKontext(SicherheitsKonfiguration konfiguration, DatenbankIdentitaet identitaet,
                       Sicherheitsprotokoll protokoll, SchreibSperre schreibSperre, PfadWaechter pfadWaechter,
                       NetzWaechter netzWaechter, VerbindungsFabrik verbindungsFabrik, List<String> warnungen,
                       Schreibjournal schreibjournal, boolean stabilesSeitenschema) {
        this.stabilesSeitenschema = stabilesSeitenschema;
        this.schreibjournal = schreibjournal;
        this.konfiguration = konfiguration;
        this.identitaet = identitaet;
        this.protokoll = protokoll;
        this.schreibSperre = schreibSperre;
        this.pfadWaechter = pfadWaechter;
        this.netzWaechter = netzWaechter;
        this.verbindungsFabrik = verbindungsFabrik;
        this.warnungen = List.copyOf(warnungen);
    }

    static synchronized void setze(SicherheitsKontext kontext) {
        if (aktuell != null) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.NICHT_INITIALISIERT,
                    "Der Sicherheitskontext ist bereits gesetzt und kann nicht ersetzt werden.");
        }
        aktuell = kontext;
    }

    /** Nur fuer Tests im selben Paket. */
    static synchronized void zuruecksetzenNurFuerTests() {
        if (aktuell != null && aktuell.schreibjournal != null) {
            aktuell.schreibjournal.freigeben();
        }
        aktuell = null;
    }

    public static boolean istInitialisiert() {
        return aktuell != null;
    }

    public static SicherheitsKontext aktuell() {
        SicherheitsKontext k = aktuell;
        if (k == null) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.NICHT_INITIALISIERT,
                    "Der Ordinata Security Core ist nicht initialisiert. Kein Zugriff ohne geprueften Start.");
        }
        return k;
    }

    public SicherheitsKonfiguration konfiguration() {
        return konfiguration;
    }

    public Betriebsmodus modus() {
        return stabilesSeitenschema ? konfiguration.modus() : Betriebsmodus.NUR_LESEN;
    }

    public boolean hatStabilesSeitenschema() {
        return stabilesSeitenschema;
    }

    public DatenbankIdentitaet identitaet() {
        return identitaet;
    }

    public Sicherheitsprotokoll protokoll() {
        return protokoll;
    }

    public SchreibSperre schreibSperre() {
        return schreibSperre;
    }

    public PfadWaechter pfadWaechter() {
        return pfadWaechter;
    }

    public NetzWaechter netzWaechter() {
        return netzWaechter;
    }

    public VerbindungsFabrik verbindungsFabrik() {
        return verbindungsFabrik;
    }

    /** Schreibjournal (ORD-SEC-02b); null nur, wenn der Protokollordner nicht verwendbar ist. */
    public Schreibjournal schreibjournal() {
        return schreibjournal;
    }

    public List<String> warnungen() {
        return warnungen;
    }

    /** Kurztext fuer Titel und Statusleiste. */
    public String modusAnzeige() {
        return modus().anzeige() + " · " + konfiguration.datenbankName()
                + " @ " + konfiguration.erwarteterServername();
    }
}
