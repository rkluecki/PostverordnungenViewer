package de.kluecki.ordinata.security;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Transaktionsrahmen fuer genau einen fachlichen Schreibvorgang (ORD-SEC-02b).
 *
 * <p>Ablauf: Schreibsperre pruefen &rarr; {@code BEGINN} persistent ins Journal &rarr;
 * Schreibverbindung (eigene Anmeldung, Identitaet geprueft) &rarr; {@code autoCommit=false}
 * &rarr; Arbeit &rarr; {@code commit} &rarr; {@code COMMIT} ins Journal. Unterschieden werden:</p>
 * <ul>
 *   <li>Fehler vor dem Commit: Rollback, Journal {@code ROLLBACK}, {@link SchreibFehler.Art#NICHT_GESPEICHERT};
 *       scheitert der Rollback: {@link SchreibFehler.Art#ROLLBACK_FEHLGESCHLAGEN} (kein Commit gesendet,
 *       die Sitzung wird geschlossen und damit serverseitig verworfen).</li>
 *   <li>Commit-Fehler: Ausgang unbekannt, Journal {@code UNKLAR}, Sperre aller weiteren Schreibvorgaenge,
 *       keine Wiederholung ({@link SchreibFehler.Art#AUSGANG_UNKLAR}).</li>
 *   <li>Journalausfall nach erfolgreichem Commit: gespeichert, Sperre
 *       ({@link SchreibFehler.Art#GESPEICHERT_JOURNAL_UNVOLLSTAENDIG}).</li>
 * </ul>
 * Es gibt keine automatische Wiederholung. Dateisystemoperationen sind nie Teil der Transaktion.
 */
public final class Schreibvorgang {

    /** Fachliche Arbeit innerhalb der Transaktion. */
    @FunctionalInterface
    public interface Arbeit<T> {
        T ausfuehren(Schreibvorgang vorgang) throws SQLException;
    }

    /** Quelle der Schreibverbindung (austauschbar fuer Tests). */
    @FunctionalInterface
    interface Verbindungsquelle {
        Connection oeffne() throws SQLException;
    }

    /** Laufzeitumgebung eines Schreibvorgangs. */
    record Umgebung(SchreibSperre sperre, Schreibjournal journal, Sicherheitsprotokoll protokoll,
                    Verbindungsquelle verbindungen, String zielGuid) {
    }

    /** Tabellen, deren Vorher-Werte protokolliert werden duerfen (Schreibbedarf von Ordinata). */
    static final Set<String> TABELLEN = Set.of(
            "dbo.Heft", "dbo.HeftEintrag", "dbo.Inhaltseinheit", "dbo.Quelle", "dbo.SeitenMapping",
            "dbo.SeitenOCR", "dbo.OcrSeitenbewertung", "dbo.OcrPruefentscheidung", "dbo.OrdinataOcrKontrolle",
            "dbo.HilfeThema", "dbo.HilfeSchritt", "dbo.HilfeHinweis");

    /** Hoechstzahl protokollierter Vorher-Zeilen je Aufruf (Massenoperationen protokollieren Zusammenfassungen). */
    static final int MAX_VORHER_ZEILEN = 50;

    private static final AtomicInteger AKTIV = new AtomicInteger();

    private final Connection verbindung;
    private final String id;
    private final Schreibjournal journal;

    private Schreibvorgang(Connection verbindung, String id, Schreibjournal journal) {
        this.verbindung = verbindung;
        this.id = id;
        this.journal = journal;
    }

    public Connection verbindung() {
        return verbindung;
    }

    public String id() {
        return id;
    }

    /** Abmeldung einer Hintergrundarbeit (ohne geprueften Ausnahmetyp). */
    @FunctionalInterface
    public interface Abmeldung extends AutoCloseable {
        @Override
        void close();
    }

    private static final java.util.Map<Long, String> HINTERGRUND = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicLong HINTERGRUND_ID = new java.util.concurrent.atomic.AtomicLong();

    /**
     * ORD-032/W10: meldet eine schreibende Hintergrundarbeit (z. B. OCR-Import, Grundmapping) an, damit
     * das Programmende sie erkennt. Aufruf <em>vor</em> {@code Thread.start()}; abmelden erst, wenn die
     * Arbeit einschliesslich Aufraeumen tatsaechlich beendet ist oder der Start fehlschlug
     * ({@link #starteHintergrund}). Mehrfaches Abmelden ist wirkungslos.
     */
    public static Abmeldung hintergrundarbeit(String name) {
        long id = HINTERGRUND_ID.incrementAndGet();
        HINTERGRUND.put(id, name);
        return () -> HINTERGRUND.remove(id);
    }

    /**
     * W10: registriert die Hintergrundarbeit vor dem Threadstart, fuehrt {@code arbeit} im Thread aus
     * und meldet sie erst nach deren vollstaendigem Ende (auch bei Fehler) ab. Scheitert der Start,
     * wird sofort abgemeldet und der Fehler weitergegeben.
     */
    public static Thread starteHintergrund(String name, Runnable arbeit) {
        return starteHintergrund(name, arbeit, r -> new Thread(r, name));
    }

    static Thread starteHintergrund(String name, Runnable arbeit, java.util.function.Function<Runnable, Thread> fabrik) {
        Abmeldung abmeldung = hintergrundarbeit(name);
        try {
            Thread t = fabrik.apply(() -> {
                try {
                    arbeit.run();
                } finally {
                    abmeldung.close();
                }
            });
            t.setDaemon(true);
            t.start();
            return t;
        } catch (RuntimeException | Error e) {
            abmeldung.close();
            throw e;
        }
    }

    /**
     * Uebergeordneter Vorgang ueber Datenbank- und Dateisystemschritte (ORD-SEC-02b.1, K1/W1).
     *
     * <p>Wird vor der ersten Aenderung mit persistentem {@code BEGINN} eroeffnet. Abschluss nur mit
     * {@link #fertig} (bestaetigte Fertigstellung) oder {@link #zurueckgenommen} (bestaetigte Ruecknahme
     * bzw. nachweislich keine Aenderung). Endet er ohne Abschluss ({@link #close}) oder wird er als
     * {@link #inkonsistent} vermerkt, sperrt er alle Schreibvorgaenge bis zur Aufhebung - auch nach
     * Neustart, weil der persistente BEGINN offen bleibt. Datenbank und Dateisystem werden dabei nicht
     * als gemeinsam atomar behandelt: jeder Schritt wird einzeln vermerkt.</p>
     */
    public static final class Gesamtvorgang implements AutoCloseable {
        static final ThreadLocal<Gesamtvorgang> AKTUELL = new ThreadLocal<>();

        private final Schreibjournal journal;
        private final Sicherheitsprotokoll protokoll;
        private final Schreibeinstieg einstieg;
        private final String id;
        private final Set<Integer> angelegt = new java.util.HashSet<>();
        private boolean beendet;

        private Gesamtvorgang(Schreibjournal journal, Sicherheitsprotokoll protokoll, Schreibeinstieg einstieg,
                              String id) {
            this.journal = journal;
            this.protokoll = protokoll;
            this.einstieg = einstieg;
            this.id = id;
        }

        /** Eroeffnet den Vorgang im aktuellen Sicherheitskontext. */
        public static Gesamtvorgang eroeffne(Schreibeinstieg einstieg, String beschreibung) {
            SicherheitsKontext k = SicherheitsKontext.aktuell();
            return eroeffne(k.schreibSperre(), k.schreibjournal(), k.protokoll(), einstieg, beschreibung);
        }

        static Gesamtvorgang eroeffne(SchreibSperre sperre, Schreibjournal journal, Sicherheitsprotokoll protokoll,
                                      Schreibeinstieg einstieg, String beschreibung) {
            sperre.pruefe(einstieg);
            if (journal == null) {
                throw new SchreibFehler(SchreibFehler.Art.JOURNAL_VOR_BEGINN,
                        "Kein Schreibjournal verfuegbar. Es wurden keine Daten veraendert.", null);
            }
            if (AKTUELL.get() != null) {
                throw new IllegalStateException("Uebergeordnete Vorgaenge duerfen nicht verschachtelt werden.");
            }
            String id = journal.neueId();
            try {
                journal.beginneGesamt(id, "GESAMT " + einstieg.name() + " (" + einstieg.risikoklasse() + "); "
                        + beschreibung);
            } catch (Schreibjournal.JournalAusfall e) {
                throw new SchreibFehler(SchreibFehler.Art.JOURNAL_VOR_BEGINN,
                        "Das Schreibjournal ist nicht verfuegbar. Es wurden keine Daten veraendert.\n"
                                + e.getMessage(), e);
            }
            Gesamtvorgang g = new Gesamtvorgang(journal, protokoll, einstieg, id);
            AKTUELL.set(g);
            AKTIV.incrementAndGet();
            return g;
        }

        /** Aktiver uebergeordneter Vorgang des aktuellen Threads oder null. */
        public static Gesamtvorgang aktuell() {
            return AKTUELL.get();
        }

        public String id() {
            return id;
        }

        public Schreibeinstieg einstieg() {
            return einstieg;
        }

        /**
         * Vermerkt den naechsten Schritt <em>vor</em> seiner Ausfuehrung. Scheitert der Eintrag, darf
         * der Schritt nicht ausgefuehrt werden (SchreibFehler).
         */
        public void schritt(String text) {
            pruefeOffen();
            try {
                journal.notiere(Schreibjournal.DETAIL, id, text);
            } catch (Schreibjournal.JournalAusfall e) {
                throw new SchreibFehler(SchreibFehler.Art.INKONSISTENZ, "Das Schreibjournal ist ausgefallen; der "
                        + "naechste Schritt (" + text + ") wurde nicht ausgefuehrt. Vorgang " + id
                        + " bleibt offen, weitere Schreibvorgaenge sind gesperrt.\n" + e.getMessage(), e);
            }
        }

        /** Merkt einen in diesem Vorgang nachweislich angelegten Datensatz (eng begrenzter Ausgleich). */
        public void merkeAngelegt(int datensatzId) {
            pruefeOffen();
            angelegt.add(datensatzId);
        }

        /** true, wenn der Datensatz in diesem Vorgang angelegt wurde. */
        public boolean istAngelegt(int datensatzId) {
            return angelegt.contains(datensatzId);
        }

        /** Bestaetigte Fertigstellung aller Schritte. */
        public void fertig(String text) {
            abschluss(Schreibjournal.COMMIT, "fertig: " + text);
        }

        /** Bestaetigte Ruecknahme aller Aenderungen bzw. nachweislich keine Aenderung. */
        public void zurueckgenommen(String text) {
            abschluss(Schreibjournal.ROLLBACK, "zurueckgenommen: " + text);
        }

        private void abschluss(String typ, String text) {
            pruefeOffen();
            beendet = true;
            freigebenThread();
            try {
                journal.schliesseGesamt(typ, id, text);
            } catch (Schreibjournal.JournalAusfall e) {
                protokolliere("GESAMTVORGANG_OFFEN", id + " " + einstieg + ": Abschluss nicht geschrieben: "
                        + e.getMessage());
                throw new SchreibFehler(SchreibFehler.Art.INKONSISTENZ, "Der Vorgang " + id + " wurde ausgefuehrt ("
                        + text + "), das Schreibjournal konnte ihn aber nicht abschliessen. Weitere "
                        + "Schreibvorgaenge sind gesperrt.\n" + e.getMessage(), e);
            }
        }

        /** Unvollstaendiger Zustand zwischen Datenbank und Dateisystem: sperrt bis zur Aufhebung. */
        public void inkonsistent(String text) {
            pruefeOffen();
            beendet = true;
            freigebenThread();
            journal.gesamtInkonsistent(id, einstieg.name() + ": " + text);
            protokolliere("INKONSISTENZ", id + " " + einstieg.name() + ": " + text);
        }

        /**
         * Abschluss nach einem Fehler eines Teilschritts: Nur wenn der Fehler nachweislich keine
         * Aenderung hinterliess und noch keine frueheren Schritte wirksam sind, wird zurueckgenommen;
         * sonst bleibt der Vorgang offen (sperrend).
         *
         * @return true, wenn der Vorgang als zurueckgenommen abgeschlossen wurde
         */
        public boolean nachFehlerOhneAenderung(Throwable fehler, boolean fruehereSchritteWirksam) {
            if (beendet || fruehereSchritteWirksam || !istNachweislichOhneAenderung(fehler)) {
                return false;
            }
            zurueckgenommen("keine Aenderung: " + fehler.getMessage());
            return true;
        }

        /** Fehler, nach denen sicher keine Datenbankaenderung bestehen bleibt. */
        static boolean istNachweislichOhneAenderung(Throwable fehler) {
            return SchreibFehler.istNachweislichNichtGespeichert(fehler);
        }

        private void pruefeOffen() {
            if (beendet) {
                throw new IllegalStateException("Vorgang " + id + " ist bereits beendet.");
            }
        }

        private void freigebenThread() {
            if (AKTUELL.get() == this) {
                AKTUELL.remove();
                AKTIV.decrementAndGet();
            }
        }

        private void protokolliere(String ereignis, String text) {
            if (protokoll != null) {
                protokoll.schreibe(ereignis, text);
            }
        }

        /** Ohne bestaetigten Abschluss: Vorgang bleibt sperrend (im Speicher und persistent). */
        @Override
        public void close() {
            if (beendet) {
                return;
            }
            beendet = true;
            freigebenThread();
            journal.gesamtUnterbrochen(id, "ohne bestaetigte Fertigstellung oder Ruecknahme beendet");
            protokolliere("GESAMTVORGANG_OFFEN", id + " " + einstieg.name()
                    + ": ohne bestaetigten Abschluss beendet; Schreibvorgaenge gesperrt bis zur Aufhebung");
        }
    }

    /** Laufende schreibende Arbeiten (Hintergrundarbeiten und offene Transaktionen). */
    public static java.util.List<String> laufendeArbeiten() {
        java.util.List<String> liste = new java.util.ArrayList<>(HINTERGRUND.values());
        int aktiv = AKTIV.get();
        if (aktiv > 0) {
            liste.add(aktiv + " offene(r) Schreibvorgang/Schreibvorgaenge");
        }
        return liste;
    }

    /** Anzahl gerade laufender Schreibvorgaenge (geordnetes Programmende, ORD-032). */
    public static int aktiveVorgaenge() {
        return AKTIV.get();
    }

    /**
     * Liest die betroffenen Zeilen mit Aktualisierungssperre bis Transaktionsende und schreibt sie
     * als VORHER-Eintrag ins Journal, bevor die Aenderung erfolgt. {@code bedingung} ist eine
     * Konstante des Aufrufers mit Platzhaltern, nie Benutzereingabe.
     *
     * @return Anzahl gefundener Zeilen
     */
    public int vorher(String tabelle, String bedingung, Object... parameter) throws SQLException {
        if (!TABELLEN.contains(tabelle)) {
            throw new IllegalArgumentException("Tabelle nicht fuer Vorher-Werte freigegeben: " + tabelle);
        }
        String sql = "SELECT * FROM " + tabelle + " WITH (UPDLOCK, HOLDLOCK) WHERE " + bedingung;
        StringBuilder sb = new StringBuilder(tabelle).append(" WHERE ").append(bedingung).append(" ");
        for (Object p : parameter) {
            sb.append('[').append(p).append(']');
        }
        int zeilen = 0;
        try (PreparedStatement ps = verbindung.prepareStatement(sql)) {
            for (int i = 0; i < parameter.length; i++) {
                ps.setObject(i + 1, parameter[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                ResultSetMetaData md = rs.getMetaData();
                while (rs.next()) {
                    zeilen++;
                    if (zeilen > MAX_VORHER_ZEILEN) {
                        continue;
                    }
                    sb.append("\n{");
                    for (int i = 1; i <= md.getColumnCount(); i++) {
                        sb.append(i > 1 ? ", " : "").append(md.getColumnLabel(i)).append('=').append(rs.getString(i));
                    }
                    sb.append('}');
                }
            }
        }
        sb.append("\nZeilen: ").append(zeilen);
        journal(Schreibjournal.VORHER, sb.toString());
        return zeilen;
    }

    /**
     * Sperrt die passenden Zeilen bis Transaktionsende (UPDLOCK, HOLDLOCK) ohne Journaleintrag und
     * liefert ihre Anzahl. Dient z. B. dem Schutz gegen gleichzeitiges Loeschen des Bandes bei
     * Tabellen ohne Fremdschluessel (Heft, SeitenMapping, SeitenOCR, OcrPruefentscheidung).
     */
    public int sperreUndZaehle(String tabelle, String bedingung, Object... parameter) throws SQLException {
        if (!TABELLEN.contains(tabelle)) {
            throw new IllegalArgumentException("Tabelle nicht freigegeben: " + tabelle);
        }
        try (PreparedStatement ps = verbindung.prepareStatement(
                "SELECT COUNT(*) FROM " + tabelle + " WITH (UPDLOCK, HOLDLOCK) WHERE " + bedingung)) {
            for (int i = 0; i < parameter.length; i++) {
                ps.setObject(i + 1, parameter[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Zaehlung lieferte keine Zeile: " + tabelle);
                }
                return rs.getInt(1);
            }
        }
    }

    /** Ergebnis von {@link #leseGesperrt}: Zeile vorhanden und Wert der Spalte. */
    public record Gelesen(boolean vorhanden, String wert) {
    }

    /**
     * Liest eine Spalte der (hoechstens einen) passenden Zeile mit Aktualisierungssperre bis
     * Transaktionsende, ohne Journaleintrag. {@code spalte} und {@code bedingung} sind Konstanten.
     */
    public Gelesen leseGesperrt(String tabelle, String spalte, String bedingung, Object... parameter) throws SQLException {
        if (!TABELLEN.contains(tabelle) || !spalte.matches("[A-Za-z][A-Za-z0-9_]{0,127}")) {
            throw new IllegalArgumentException("Tabelle/Spalte nicht freigegeben: " + tabelle + "." + spalte);
        }
        try (PreparedStatement ps = verbindung.prepareStatement(
                "SELECT " + spalte + " FROM " + tabelle + " WITH (UPDLOCK, HOLDLOCK) WHERE " + bedingung)) {
            for (int i = 0; i < parameter.length; i++) {
                ps.setObject(i + 1, parameter[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new Gelesen(false, null);
                }
                Gelesen g = new Gelesen(true, rs.getString(1));
                if (rs.next()) {
                    throw new SQLException("Mehr als eine Zeile in " + tabelle + " fuer " + bedingung);
                }
                return g;
            }
        }
    }

    /**
     * Liest die angegebenen Spalten aller passenden Zeilen mit Aktualisierungssperre bis
     * Transaktionsende, ohne Journaleintrag (Werte als Text, {@code null} bleibt {@code null}).
     * {@code spalten} und {@code bedingung} sind Konstanten des Aufrufers.
     */
    public java.util.List<String[]> leseAlleGesperrt(String tabelle, java.util.List<String> spalten, String bedingung,
                                                    Object... parameter) throws SQLException {
        if (!TABELLEN.contains(tabelle) || spalten.isEmpty()
                || !spalten.stream().allMatch(s -> s.matches("[A-Za-z][A-Za-z0-9_]{0,127}"))) {
            throw new IllegalArgumentException("Tabelle/Spalten nicht freigegeben: " + tabelle + " " + spalten);
        }
        java.util.List<String[]> zeilen = new java.util.ArrayList<>();
        try (PreparedStatement ps = verbindung.prepareStatement("SELECT " + String.join(", ", spalten) + " FROM "
                + tabelle + " WITH (UPDLOCK, HOLDLOCK) WHERE " + bedingung)) {
            for (int i = 0; i < parameter.length; i++) {
                ps.setObject(i + 1, parameter[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String[] z = new String[spalten.size()];
                    for (int i = 0; i < z.length; i++) {
                        z[i] = rs.getString(i + 1);
                    }
                    zeilen.add(z);
                }
            }
        }
        return zeilen;
    }

    /** Stellt sicher, dass der Band (Quelle) existiert, und sperrt ihn gegen gleichzeitiges Loeschen. */
    public void sichereBand(int bandId) throws SQLException {
        if (sperreUndZaehle("dbo.Quelle", "QuelleID = ?", bandId) != 1) {
            throw new FachlicheAblehnung("Der Band (QuelleID " + bandId + ") ist nicht vorhanden.");
        }
    }

    /** Zusaetzlicher Nachweis (z. B. neue Werte, Zusammenfassung einer Massenoperation). */
    public void detail(String text) throws SQLException {
        journal(Schreibjournal.DETAIL, text);
    }

    private void journal(String typ, String text) throws SQLException {
        try {
            journal.notiere(typ, id, text);
        } catch (Schreibjournal.JournalAusfall e) {
            // Vor dem Commit: fuehrt zum Rollback
            throw new SQLException("Schreibjournal nicht schreibbar: " + e.getMessage(), e);
        }
    }

    /** Prueft die tatsaechlich betroffene Zeilenzahl; Abweichung fuehrt zum Rollback. */
    public static int erwarte(int ist, int soll, String was) throws SQLException {
        if (ist != soll) {
            throw new ZeilenzahlAbweichung(was, ist, soll);
        }
        return ist;
    }

    /** Abweichende Zeilenzahl (fuehrt zu {@link SchreibFehler.Art#ZEILENZAHL}). */
    public static final class ZeilenzahlAbweichung extends SQLException {
        ZeilenzahlAbweichung(String was, int ist, int soll) {
            super(was + ": " + ist + " Zeile(n) betroffen, erwartet " + soll + ".");
        }
    }

    /** Fachlich begruendete Ablehnung innerhalb der Transaktion (z. B. abhaengige Datensaetze). */
    public static final class FachlicheAblehnung extends SQLException {
        public FachlicheAblehnung(String meldung) {
            super(meldung);
        }
    }

    /** Fuehrt einen Schreibvorgang im aktuellen Sicherheitskontext aus. */
    public static <T> T ausfuehren(Schreibeinstieg einstieg, String beschreibung, Arbeit<T> arbeit) {
        SicherheitsKontext k = SicherheitsKontext.aktuell();
        return ausfuehren(new Umgebung(k.schreibSperre(), k.schreibjournal(), k.protokoll(),
                () -> k.verbindungsFabrik().oeffneSchreibend(), k.konfiguration().datenbankGuid()),
                einstieg, beschreibung, arbeit);
    }

    static <T> T ausfuehren(Umgebung u, Schreibeinstieg einstieg, String beschreibung, Arbeit<T> arbeit) {
        u.sperre().pruefe(einstieg);
        Schreibjournal journal = u.journal();
        if (journal == null) {
            throw new SchreibFehler(SchreibFehler.Art.JOURNAL_VOR_BEGINN,
                    "Kein Schreibjournal verfuegbar. Es wurden keine Daten veraendert.", null);
        }
        String id = journal.neueId();
        Gesamtvorgang gesamt = Gesamtvorgang.AKTUELL.get();
        String kopf = einstieg.name() + " (" + einstieg.risikoklasse() + "); Ziel-GUID " + u.zielGuid()
                + (gesamt == null ? "" : "; Teil von " + gesamt.id()) + "; " + beschreibung;
        try {
            journal.beginne(id, kopf);
        } catch (Schreibjournal.JournalAusfall e) {
            protokolliere(u, "SCHREIBFEHLER", id + " " + einstieg + " JOURNAL_VOR_BEGINN: " + e.getMessage());
            throw new SchreibFehler(SchreibFehler.Art.JOURNAL_VOR_BEGINN,
                    "Das Schreibjournal ist nicht verfuegbar. Es wurden keine Daten veraendert.\n" + e.getMessage(), e);
        }
        AKTIV.incrementAndGet();
        try {
            return durchfuehren(u, einstieg, id, journal, arbeit);
        } finally {
            AKTIV.decrementAndGet();
        }
    }

    private static <T> T durchfuehren(Umgebung u, Schreibeinstieg einstieg, String id, Schreibjournal journal,
                                      Arbeit<T> arbeit) {
        Connection c;
        try {
            c = u.verbindungen().oeffne();
        } catch (SQLException | RuntimeException e) {
            throw abbruchOhneAenderung(u, einstieg, id, journal, e, "Schreibverbindung nicht hergestellt");
        }
        try {
            T ergebnis;
            try {
                c.setAutoCommit(false);
                ergebnis = arbeit.ausfuehren(new Schreibvorgang(c, id, journal));
            } catch (SQLException | RuntimeException | Error e) {
                SQLException rollbackFehler = null;
                try {
                    c.rollback();
                } catch (SQLException | RuntimeException rb) {
                    rollbackFehler = rb instanceof SQLException s ? s : new SQLException(rb);
                    e.addSuppressed(rb);
                }
                if (rollbackFehler != null) {
                    // W4: Ruecknahme unbestaetigt - kein ROLLBACK-Abschluss, Vorgang bleibt sperrend
                    String schliessen;
                    try {
                        c.close();
                        schliessen = "Verbindung geschlossen";
                    } catch (SQLException | RuntimeException cl) {
                        e.addSuppressed(cl);
                        schliessen = "auch das Schliessen der Verbindung ist fehlgeschlagen ("
                                + cl.getMessage() + ")";
                    }
                    SchreibFehler sf = rollbackUnbestaetigt(u, einstieg, id, journal, e, rollbackFehler, schliessen);
                    if (e instanceof Error err) {
                        throw err;
                    }
                    throw sf;
                }
                if (e instanceof Error err) {
                    abbruchOhneAenderung(u, einstieg, id, journal, err, "schwerer Fehler");
                    throw err;
                }
                throw abbruchOhneAenderung(u, einstieg, id, journal, e, "Fehler vor dem Commit");
            }
            try {
                c.commit();
            } catch (SQLException | RuntimeException e) {
                journal.sperre(Schreibjournal.UNKLAR, id, "Commit-Fehler: " + e.getClass().getSimpleName()
                        + ": " + e.getMessage());
                protokolliere(u, "SCHREIBFEHLER", id + " " + einstieg + " AUSGANG_UNKLAR: " + e.getMessage());
                throw new SchreibFehler(SchreibFehler.Art.AUSGANG_UNKLAR,
                        "Beim Abschluss der Speicherung ist ein Fehler aufgetreten. Ob die Aenderung gespeichert "
                                + "wurde, ist nicht feststellbar. Der Vorgang wird nicht wiederholt; weitere "
                                + "Schreibvorgaenge sind gesperrt (Vorgang " + id + ").\n" + e.getMessage(), e);
            }
            try {
                journal.schliesse(Schreibjournal.COMMIT, id, "gespeichert");
            } catch (Schreibjournal.JournalAusfall e) {
                protokolliere(u, "SCHREIBFEHLER", id + " " + einstieg
                        + " GESPEICHERT_JOURNAL_UNVOLLSTAENDIG: " + e.getMessage());
                throw new SchreibFehler(SchreibFehler.Art.GESPEICHERT_JOURNAL_UNVOLLSTAENDIG,
                        "Die Aenderung wurde gespeichert, das Schreibjournal konnte aber nicht abgeschlossen "
                                + "werden. Weitere Schreibvorgaenge sind gesperrt (Vorgang " + id + ").\n"
                                + e.getMessage(), e);
            }
            return ergebnis;
        } finally {
            try {
                c.close();
            } catch (SQLException | RuntimeException e) {
                protokolliere(u, "VERBINDUNG_SCHLIESSEN_FEHLGESCHLAGEN", id + " " + e.getClass().getSimpleName()
                        + ": " + e.getMessage());
            }
        }
    }

    /**
     * W4: Das Zuruecksetzen ist fehlgeschlagen. Es wurde kein Commit gesendet, die Beendigung der
     * Sitzung und die Freigabe ihrer Sperren sind aber nicht bestaetigt. Daher kein ROLLBACK-Abschluss,
     * sondern UNKLAR (sperrt bis zur Aufhebung).
     */
    private static SchreibFehler rollbackUnbestaetigt(Umgebung u, Schreibeinstieg einstieg, String id,
                                                      Schreibjournal journal, Throwable ursache,
                                                      SQLException rollbackFehler, String schliessen) {
        String text = "Fehler vor dem Commit: " + ursache.getClass().getSimpleName() + ": " + ursache.getMessage()
                + "; Rollback-Fehler: " + rollbackFehler.getMessage() + "; kein Commit gesendet; " + schliessen;
        journal.sperre(Schreibjournal.UNKLAR, id, text);
        protokolliere(u, "SCHREIBFEHLER", id + " " + einstieg + " ROLLBACK_FEHLGESCHLAGEN: " + text);
        return new SchreibFehler(SchreibFehler.Art.ROLLBACK_FEHLGESCHLAGEN,
                "Die Aenderung wurde nicht bestaetigt (es wurde kein Commit gesendet). Das Zuruecksetzen ist "
                        + "fehlgeschlagen; ob die Datenbanksitzung beendet und ihre Sperren freigegeben wurden, ist "
                        + "nicht bestaetigt (" + schliessen + "). Weitere Schreibvorgaenge sind gesperrt, bis der "
                        + "Vorgang " + id + " geprueft und aufgehoben ist.\n" + ursache.getMessage(), ursache);
    }

    private static SchreibFehler abbruchOhneAenderung(Umgebung u, Schreibeinstieg einstieg, String id, Schreibjournal journal,
                                              Throwable ursache, String phase) {
        String text = phase + ": " + ursache.getClass().getSimpleName() + ": " + ursache.getMessage();
        String journalHinweis = "";
        try {
            journal.schliesse(Schreibjournal.ROLLBACK, id, text);
        } catch (Schreibjournal.JournalAusfall ja) {
            journalHinweis = "\nDas Schreibjournal konnte nicht abgeschlossen werden; weitere Schreibvorgaenge "
                    + "sind gesperrt.";
        }
        SchreibFehler.Art art = ursache instanceof ZeilenzahlAbweichung || ursache instanceof FachlicheAblehnung
                ? SchreibFehler.Art.ZEILENZAHL : SchreibFehler.Art.NICHT_GESPEICHERT;
        protokolliere(u, "SCHREIBFEHLER", id + " " + einstieg + " " + art + ": " + text);
        if (ursache instanceof SicherheitsAusnahme sa && journalHinweis.isEmpty()) {
            return new SchreibFehler(art, "Nicht gespeichert: " + sa.getMessage(), sa);
        }
        String meldung = art == SchreibFehler.Art.ZEILENZAHL
                ? "Die Aenderung wurde nicht gespeichert: " + ursache.getMessage()
                : "Die Aenderung wurde nicht gespeichert.";
        if (art != SchreibFehler.Art.ZEILENZAHL) {
            meldung += "\n" + ursache.getMessage();
        }
        return new SchreibFehler(art, meldung + journalHinweis, ursache);
    }

    private static void protokolliere(Umgebung u, String ereignis, String text) {
        if (u.protokoll() != null) {
            u.protokoll().schreibe(ereignis, text);
        }
    }
}
