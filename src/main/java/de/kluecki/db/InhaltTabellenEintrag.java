package de.kluecki.db;

import de.kluecki.db.model.Inhaltstyp;

public class InhaltTabellenEintrag {

    private String nr;
    private String titel;
    private String seite;
    private Inhaltstyp typ;
    private String beschreibung;

    private String gebiet;
    private String bandJahr;
    private Integer seiteVon;
    private Integer seiteBis;

    /** ORD-REST-03: stabile Identitaet aus der Datenbank; null = (noch) nicht aus der Datenbank geladen. */
    private Integer inhaltseinheitId;
    private Integer heftEintragId;
    /** ORD-040.1: InhaltseinheitID der übergeordneten Inhaltseinheit; null = erste Stufe. */
    private Integer elternId;

    public Integer getElternId() {
        return elternId;
    }

    public void setElternId(Integer elternId) {
        this.elternId = elternId;
    }

    public Integer getInhaltseinheitId() {
        return inhaltseinheitId;
    }

    public void setInhaltseinheitId(Integer inhaltseinheitId) {
        this.inhaltseinheitId = inhaltseinheitId;
    }

    /** ORD-REST-03b: Anzeigetext der Nummer; eine fehlende Nummer (SQL NULL) erscheint als Strich, nicht als 0. */
    public String getNrAnzeige() {
        return nr == null || nr.isBlank() ? "–" : nr;
    }

    /** ORD-040.2: hierarchische Anzeige eines Abschnitts, z. B. „3.2“; nur berechnet, nie gespeichert. */
    public String getNrAnzeige(InhaltTabellenEintrag eltern) {
        return eltern == null ? getNrAnzeige() : eltern.getNrAnzeige() + "." + getNrAnzeige();
    }

    /** ORD-REST-03b: Nummer als Zahl; null bei fehlender Nummer (SQL NULL), nie stillschweigend 0. */
    public Integer getLfdNrWert() {
        return nr == null || !nr.matches("\\d+") ? null : Integer.valueOf(nr);
    }

    public Integer getHeftEintragId() {
        return heftEintragId;
    }

    public void setHeftEintragId(Integer heftEintragId) {
        this.heftEintragId = heftEintragId;
    }

    public InhaltTabellenEintrag(String nr, String titel, String seite) {
        this.nr = nr;
        this.titel = titel;
        this.seite = seite;
        this.typ = null;
        this.beschreibung = "";
    }

    public InhaltTabellenEintrag(String nr,
                                 String titel,
                                 String seite,
                                 Inhaltstyp typ,
                                 String beschreibung) {

        this.nr = nr;
        this.titel = titel;
        this.seite = seite;
        this.typ = typ;
        this.beschreibung = beschreibung;
    }

    public InhaltTabellenEintrag(String nr,
                                 String titel,
                                 String seite,
                                 Inhaltstyp typ,
                                 String beschreibung,
                                 String gebiet,
                                 String bandJahr,
                                 Integer seiteVon,
                                 Integer seiteBis) {

        this.nr = nr;
        this.titel = titel;
        this.seite = seite;
        this.typ = typ;
        this.beschreibung = beschreibung;
        this.gebiet = gebiet;
        this.bandJahr = bandJahr;
        this.seiteVon = seiteVon;
        this.seiteBis = seiteBis;
    }

    public String getNr() {
        return nr;
    }

    public void setNr(String nr) {
        this.nr = nr;
    }

    public String getTitel() {
        return titel;
    }

    public void setTitel(String titel) {
        this.titel = titel;
    }

    public String getSeite() {
        return seite;
    }

    public void setSeite(String seite) {
        this.seite = seite;
    }

    public Inhaltstyp getTyp() {
        return typ;
    }

    public void setTyp(Inhaltstyp typ) {
        this.typ = typ;
    }

    public String getBeschreibung() {
        return beschreibung;
    }

    public void setBeschreibung(String beschreibung) {
        this.beschreibung = beschreibung;
    }

    public String getGebiet() {
        return gebiet;
    }

    public void setGebiet(String gebiet) {
        this.gebiet = gebiet;
    }

    public String getBandJahr() {
        return bandJahr;
    }

    public void setBandJahr(String bandJahr) {
        this.bandJahr = bandJahr;
    }

    public Integer getSeiteVon() {
        return seiteVon;
    }

    public void setSeiteVon(Integer seiteVon) {
        this.seiteVon = seiteVon;
    }

    public Integer getSeiteBis() {
        return seiteBis;
    }

    public void setSeiteBis(Integer seiteBis) {
        this.seiteBis = seiteBis;
    }
}