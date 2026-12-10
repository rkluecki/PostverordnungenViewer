package de.kluecki.db.repository;

/**
 * ORD-REST-04 (ORD-014): Maskierung von Suchbegriffen fuer SQL-Server-LIKE-Parameter.
 * Maskiert wird ueber Klammerausdruecke ({@code [[]}, {@code [%]}, {@code [_]}); der registrierte SQL-Text
 * bleibt unveraendert (keine ESCAPE-Klausel noetig). Die Muster sind ausschliesslich Parameterwerte.
 */
public final class LikeMuster {

    private LikeMuster() {
    }

    /** %, _ und [ gelten als normaler Text. */
    public static String literal(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 8);
        for (char c : text.toCharArray()) {
            switch (c) {
                case '[' -> sb.append("[[]");
                case '%' -> sb.append("[%]");
                case '_' -> sb.append("[_]");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    /** % und _ bleiben Platzhalter (nur Wildcard-Suche der OCR); nur [ gilt als normaler Text. */
    public static String mitPlatzhaltern(String text) {
        return text.replace("[", "[[]");
    }

    /** {@code %text%} mit %, _ und [ als normalem Text. */
    public static String enthaeltLiteral(String text) {
        return "%" + literal(text) + "%";
    }
}
