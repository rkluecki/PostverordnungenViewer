package de.kluecki.ocr;

public enum OcrStatus {
    OHNE_OCR, OFFEN, IN_BEARBEITUNG, NACHPRUEFEN,
    ABGESCHLOSSEN_KORRIGIERT, ABGESCHLOSSEN_OHNE_AENDERUNG, ABGESCHLOSSEN_KEIN_TEXT;

    public static OcrStatus ermittle(boolean ocrVorhanden, String original, String korrektur,
                                     String status, boolean geprueft) {
        if (!ocrVorhanden) return OHNE_OCR;
        if ("pruefen".equals(status)) return NACHPRUEFEN;
        if (geprueft) {
            if ("leer".equals(status) && korrektur != null && korrektur.isBlank()) return ABGESCHLOSSEN_KEIN_TEXT;
            if ("korrigiert".equals(status) && korrektur != null && !korrektur.isBlank()
                    && !korrektur.equals(original)) return ABGESCHLOSSEN_KORRIGIERT;
            if ("geprueft".equals(status) && original != null && !original.isBlank()
                    && (korrektur == null || korrektur.equals(original))) return ABGESCHLOSSEN_OHNE_AENDERUNG;
        }
        if (korrektur != null || "in_bearbeitung".equals(status) || status != null && !status.isBlank()) {
            return IN_BEARBEITUNG;
        }
        return original == null || original.isBlank() ? OHNE_OCR : OFFEN;
    }

    public boolean abgeschlossen() {
        return this == ABGESCHLOSSEN_KORRIGIERT || this == ABGESCHLOSSEN_OHNE_AENDERUNG
                || this == ABGESCHLOSSEN_KEIN_TEXT;
    }

    public enum Filter {
        ALLE, OFFEN, ABGESCHLOSSEN, AUFFAELLIG, OHNE_OCR;

        public boolean passt(OcrStatus status, boolean auffaellig) {
            return switch (this) {
                case ALLE -> true;
                case OFFEN -> status == OcrStatus.OFFEN || status == IN_BEARBEITUNG || status == NACHPRUEFEN;
                case ABGESCHLOSSEN -> status.abgeschlossen();
                case AUFFAELLIG -> auffaellig;
                case OHNE_OCR -> status == OcrStatus.OHNE_OCR;
            };
        }
    }
}
