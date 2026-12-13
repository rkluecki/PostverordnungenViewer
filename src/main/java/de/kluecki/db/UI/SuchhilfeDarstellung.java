package de.kluecki.db.UI;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * ORD-R10.4.5bc.2: Strukturierte Darstellung der lokalen Suchhilfe aus der unveränderten Textressource.
 * Nur Darstellung: Trennlinien (=== / ---) entfallen, alle übrigen Inhalte bleiben in ihrer Reihenfolge.
 * <ul>
 * <li>Zeile über „====“ → Abschnittsüberschrift; Zeile über „----“ → Karte (z. B. Suchart) mit Nummer und Bezeichnung.</li>
 * <li>Zusammenhängende Zeilen ohne Einzug → umbrechender Absatz; eine Einzelzeile mit „:“ am Ende → Beschriftung.</li>
 * <li>„•“ → Aufzählungspunkt (eingerückte Fortsetzungszeilen werden angehängt).</li>
 * <li>Eingerückte Zeilen → Beispielkasten; „Hinweis:“ mit eingerücktem Text → Hinweiskarte (Info).</li>
 * <li>Aufzählungen im Abschnitt „WICHTIGE HINWEISE“ → Hinweiskarten (Wichtig).</li>
 * </ul>
 */
public final class SuchhilfeDarstellung {
    private static final Pattern NUMMERIERT = Pattern.compile("(\\d+)\\)\\s+(.*)");

    private SuchhilfeDarstellung() {
    }

    public static VBox inhalt(String text) {
        var zeilen = text.replace("\r\n", "\n").split("\n", -1);
        var wurzel = new VBox(14);
        wurzel.getStyleClass().add("ord-suchhilfe-inhalt");
        VBox ziel = wurzel;
        boolean wichtig = false;
        int i = 0;
        while (i < zeilen.length) {
            String z = zeilen[i];
            String naechste = i + 1 < zeilen.length ? zeilen[i + 1] : "";
            if (z.isBlank()) {
                i++;
            } else if (linie(naechste, '=')) {
                var titel = HilfeDarstellung.umbrechend(z.strip(), "ord-suchhilfe-abschnitt");
                wurzel.getChildren().add(titel);
                ziel = wurzel;
                wichtig = z.strip().startsWith("WICHTIGE HINWEISE");
                i += 2;
            } else if (linie(naechste, '-')) {
                var karte = new VBox(10);
                karte.getStyleClass().add("ord-suchhilfe-karte");
                karte.getChildren().add(kartenkopf(z.strip()));
                wurzel.getChildren().add(karte);
                ziel = karte;
                i += 2;
            } else if (z.strip().startsWith("•")) {
                var punkt = new StringBuilder(z.strip().substring(1).strip());
                i++;
                while (i < zeilen.length && eingerueckt(zeilen[i]) && !zeilen[i].strip().startsWith("•")) {
                    punkt.append(' ').append(zeilen[i++].strip());
                }
                ziel.getChildren().add(wichtig ? HilfeDarstellung.hinweis("WICHTIG", punkt.toString())
                        : aufzaehlung(punkt.toString()));
            } else if (eingerueckt(z)) {
                var block = new ArrayList<String>();
                while (i < zeilen.length && eingerueckt(zeilen[i]) && !zeilen[i].strip().startsWith("•")) {
                    block.add(zeilen[i++].strip());
                }
                ziel.getChildren().add(beispiel(block));
            } else if (z.strip().equals("Hinweis:") && i + 1 < zeilen.length && eingerueckt(naechste)) {
                var hinweis = new StringBuilder();
                i++;
                while (i < zeilen.length && eingerueckt(zeilen[i])) {
                    hinweis.append(hinweis.isEmpty() ? "" : " ").append(zeilen[i++].strip());
                }
                ziel.getChildren().add(HilfeDarstellung.hinweis("INFO", hinweis.toString()));
            } else {
                var absatz = new StringBuilder(z.strip());
                i++;
                while (i < zeilen.length && !zeilen[i].isBlank() && !eingerueckt(zeilen[i])
                        && !zeilen[i].strip().startsWith("•") && !linie(i + 1 < zeilen.length ? zeilen[i + 1] : "", '=')
                        && !linie(i + 1 < zeilen.length ? zeilen[i + 1] : "", '-')) {
                    absatz.append(' ').append(zeilen[i++].strip());
                }
                String s = absatz.toString();
                boolean beschriftung = s.endsWith(":") && s.length() < 70;
                ziel.getChildren().add(HilfeDarstellung.umbrechend(s,
                        beschriftung ? "ord-suchhilfe-beschriftung" : "ord-suchhilfe-absatz"));
            }
        }
        return wurzel;
    }

    private static Node kartenkopf(String text) {
        var m = NUMMERIERT.matcher(text);
        var name = HilfeDarstellung.umbrechend(m.matches() ? m.group(2) : text, "ord-suchhilfe-kartentitel");
        if (!m.matches()) return name;
        var nummer = new Label(m.group(1));
        nummer.getStyleClass().add("ord-hilfe-schrittnummer");
        var kopf = new HBox(10, nummer, name);
        kopf.getStyleClass().add("ord-suchhilfe-kartenkopf");
        HBox.setHgrow(name, Priority.ALWAYS);
        return kopf;
    }

    private static Node aufzaehlung(String text) {
        var marke = new Label("•");
        marke.getStyleClass().add("ord-suchhilfe-marke");
        var inhalt = HilfeDarstellung.umbrechend(text, "ord-suchhilfe-absatz");
        var zeile = new HBox(8, marke, inhalt);
        zeile.getStyleClass().add("ord-suchhilfe-punkt");
        HBox.setHgrow(inhalt, Priority.ALWAYS);
        return zeile;
    }

    /** Beispielzeilen bleiben einzeln; umbrochene Satzfortsetzungen werden wieder verbunden. */
    private static Node beispiel(List<String> block) {
        var zeilen = new ArrayList<String>();
        for (String z : block) {
            if (!zeilen.isEmpty()) {
                String vorher = zeilen.getLast();
                boolean fortsetzung = Character.isLowerCase(z.charAt(0)) && vorher.contains(" ")
                        && !vorher.endsWith(":") && !vorher.endsWith(".");
                if (fortsetzung) {
                    zeilen.set(zeilen.size() - 1, vorher + " " + z);
                    continue;
                }
            }
            zeilen.add(z);
        }
        var kasten = new VBox(3);
        kasten.getStyleClass().add("ord-suchhilfe-beispiel");
        zeilen.forEach(z -> kasten.getChildren().add(HilfeDarstellung.umbrechend(z, "ord-suchhilfe-beispielzeile")));
        return kasten;
    }

    private static boolean linie(String zeile, char zeichen) {
        String s = zeile.strip();
        return s.length() >= 10 && s.chars().allMatch(c -> c == zeichen);
    }

    private static boolean eingerueckt(String zeile) {
        return !zeile.isBlank() && zeile.startsWith("  ");
    }
}
