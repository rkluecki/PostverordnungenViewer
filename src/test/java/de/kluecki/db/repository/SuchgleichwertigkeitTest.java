package de.kluecki.db.repository;

import de.kluecki.recherche.Suchanfrage;
import de.kluecki.recherche.Suchkern;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-SUCHE.02, P2: Der Suchkern verliert keinen Treffer der bisherigen Sucharten (Nachfilter der alten Suche). */
class SuchgleichwertigkeitTest {
    private static final String[] BAUSTEINE = {"Prinz", "bach", "Prinzbach", "Lahr", "Poſt", "Post", "Postamt", "amt",
            "König", "königliche", "Straße", "100%", "a_b", "5*", "[Lahr]", "der", "in", "1.", "Haupt-", "=", "¬", "é"};
    private static final String[] TRENNER = {" ", " ", " ", "\n", "\r\n", "-\n", "-\r\n", "  ", ", ", "-", "", ". ",
            "\u00A0", "=\n", "\n\n"};
    private static final String[] BEGRIFFE = {"Prinzbach", "bach", "prinz", "Lahr", "Post", "Poſt", "amt", "KÖNIG",
            "Straße", "100%", "a_b", "5*", "[Lahr]", "der", "Haupt-", "1.", "Lahr Post", "der Lahr", "Prinz-", "é", "="};

    @Test
    void keinBisherigerTrefferGehtVerloren() throws Exception {
        Method alt = SeitenOCRRepository.class.getDeclaredMethod("passtSuchbegriff", String.class, String.class,
                String.class);
        alt.setAccessible(true);
        var repository = new SeitenOCRRepository();
        var zufall = new Random(20261230);
        List<String> texte = new ArrayList<>();
        for (int i = 0; i < 1500; i++) {
            var t = new StringBuilder();
            for (int k = 0; k < 2 + zufall.nextInt(9); k++) {
                t.append(BAUSTEINE[zufall.nextInt(BAUSTEINE.length)]).append(TRENNER[zufall.nextInt(TRENNER.length)]);
            }
            texte.add(t.toString());
        }
        int alteTreffer = 0;
        int neueTreffer = 0;
        List<String> verloren = new ArrayList<>();
        for (String begriff : BEGRIFFE) {
            for (String art : List.of("enthält", "enthält alle Wörter", "exakt", "beginnt mit", "endet mit")) {
                var kern = neu(begriff, art);
                for (String text : texte) {
                    boolean a = (boolean) alt.invoke(repository, text, begriff, art);
                    var n = kern.werteSeiteAus(text, null, de.kluecki.recherche.Zeitraum.UNBEKANNT);
                    alteTreffer += a ? 1 : 0;
                    neueTreffer += n != null ? 1 : 0;
                    if (a && n == null) {
                        verloren.add(art + " „" + begriff + "“ in: " + text.replace("\r", "\\r").replace("\n", "\\n"));
                    }
                }
            }
        }
        assertEquals(List.of(), verloren.stream().limit(10).toList(), verloren.size() + " verloren");
        assertTrue(alteTreffer > 10_000 && neueTreffer > alteTreffer, alteTreffer + " / " + neueTreffer);
        System.out.println("Alt/Neu: " + alteTreffer + " bisherige Treffer erhalten, neu " + neueTreffer);
    }

    /** Bisherige Suchart in neuer Schreibweise; Wortfolgen brauchen jetzt Anführungszeichen. */
    private static Suchkern neu(String begriff, String art) {
        String b = begriff.replace("*", "\\*").replace("?", "\\?");
        boolean ganz = art.equals("exakt") || art.endsWith(" mit");
        String anfrage = art.equals("enthält alle Wörter") ? b
                : "\"" + (art.equals("endet mit") ? "*" : "") + b + (art.equals("beginnt mit") ? "*" : "") + "\"";
        return new Suchkern(Suchanfrage.lies(anfrage, new Suchanfrage.Optionen(ganz, false)));
    }
}
