package de.kluecki.ordinata.security;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Set;

/**
 * Zentrale Schreibsperre (ORD-SEC-01, erweitert in ORD-SEC-02b).
 *
 * <p>Regeln je Modus:</p>
 * <ul>
 *   <li>NUR_LESEN: nur R0, also keine Schreibeinstiege.</li>
 *   <li>KORREKTUR: nur Einstiege aus {@code freigabe.einstiege}, nur bis einschliesslich {@code freigabe.bis}.</li>
 *   <li>REGELBETRIEB: R1 und R2; R3 nur, wenn in {@code freigabe.einstiege} genannt. Ist {@code freigabe.bis}
 *       gesetzt (Erprobung), gilt es fuer alle Einstiege.</li>
 *   <li>TEMPTEST: alles (Modus ist beim Laden nicht aktivierbar).</li>
 * </ul>
 * Unabhaengig vom Modus gesperrt: Einstiege mit Entwicklungsphasen-Sperre, jeder Schreibeinstieg
 * bei gesperrtem Schreibjournal (offener/unklarer Vorgang, Journalausfall) und bei einem beim Start
 * festgestellten Sperrgrund (z. B. Schreibanmeldung abgewiesen, Protokoll nicht verfuegbar).
 */
public final class SchreibSperre {

    private final Betriebsmodus modus;
    private final Sicherheitsprotokoll log;
    private final Set<Schreibeinstieg> freigabe;
    private final LocalDate freigabeBis;
    private final Clock uhr;
    private final Schreibjournal journal;
    private final String startSperrgrund;

    /** Ohne Freigaben (NUR_LESEN, Tests). */
    public SchreibSperre(Betriebsmodus modus, Sicherheitsprotokoll log) {
        this(modus, log, Set.of(), null, Clock.systemDefaultZone(), null, null);
    }

    public SchreibSperre(Betriebsmodus modus, Sicherheitsprotokoll log, Set<Schreibeinstieg> freigabe,
                         LocalDate freigabeBis, Clock uhr, Schreibjournal journal, String startSperrgrund) {
        this.modus = modus;
        this.log = log;
        this.freigabe = freigabe == null ? Set.of() : Set.copyOf(freigabe);
        this.freigabeBis = freigabeBis;
        this.uhr = uhr;
        this.journal = journal;
        this.startSperrgrund = startSperrgrund;
    }

    public boolean istErlaubt(Schreibeinstieg einstieg) {
        return grund(einstieg) == null;
    }

    /** Sperrgrund oder null, wenn der Einstieg erlaubt ist. */
    String grund(Schreibeinstieg einstieg) {
        if (einstieg.istInEntwicklungsphaseDeaktiviert()) {
            return "\"" + einstieg.beschreibung() + "\" ist waehrend der Entwicklungsphase deaktiviert.";
        }
        if (einstieg.risikoklasse() == Risikoklasse.R0_LESEN) {
            return null;
        }
        String gesperrt = "\"" + einstieg.beschreibung() + "\" ist im Betriebsmodus " + modus.anzeige() + " gesperrt";
        switch (modus) {
            case NUR_LESEN -> {
                return gesperrt + ". Es werden keine Daten veraendert.";
            }
            case KORREKTUR -> {
                if (!freigabe.contains(einstieg)) {
                    return gesperrt + " (nicht in freigabe.einstiege). Es werden keine Daten veraendert.";
                }
            }
            case REGELBETRIEB -> {
                if (einstieg.risikoklasse() == Risikoklasse.R3_DESTRUKTIV && !freigabe.contains(einstieg)) {
                    return gesperrt + " (R3 ohne Freigabe in freigabe.einstiege). Es werden keine Daten veraendert.";
                }
            }
            case TEMPTEST -> {
                return null;
            }
        }
        if (freigabeBis != null && LocalDate.now(uhr).isAfter(freigabeBis)) {
            return gesperrt + ": Die Freigabe ist am " + freigabeBis + " abgelaufen. Es werden keine Daten veraendert.";
        }
        if (startSperrgrund != null) {
            return "\"" + einstieg.beschreibung() + "\" ist gesperrt: " + startSperrgrund;
        }
        if (journal != null && journal.istGesperrt()) {
            return "\"" + einstieg.beschreibung() + "\" ist gesperrt: " + journal.sperrgrund();
        }
        if (journal == null) {
            return "\"" + einstieg.beschreibung() + "\" ist gesperrt: kein Schreibjournal verfuegbar.";
        }
        return null;
    }

    /** Wirft eine SicherheitsAusnahme (SCHREIBSPERRE) und protokolliert, wenn der Einstieg gesperrt ist. */
    public void pruefe(Schreibeinstieg einstieg) {
        String grund = grund(einstieg);
        if (grund != null) {
            protokolliereAbweisung(einstieg);
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.SCHREIBSPERRE, grund);
        }
    }

    public void protokolliereAbweisung(Schreibeinstieg einstieg) {
        if (log != null) {
            log.schreibe("SCHREIBSPERRE", einstieg.name() + " (" + einstieg.risikoklasse() + ") im Modus " + modus);
        }
    }

    public String meldung(Schreibeinstieg einstieg) {
        String grund = grund(einstieg);
        return grund != null ? grund : "\"" + einstieg.beschreibung() + "\" ist erlaubt.";
    }

    public Betriebsmodus modus() {
        return modus;
    }
}
