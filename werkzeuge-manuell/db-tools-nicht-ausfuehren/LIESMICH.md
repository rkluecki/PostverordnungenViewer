# Archivierte manuelle Hilfsprogramme (ORD-SEC-01)

Diese Programme lagen bis ORD-SEC-01 unter `src/main/java/de/kluecki/db/tools` und wurden
**unverändert hierher verschoben**. Sie werden nicht mehr kompiliert.

| Datei | Wirkung bei Ausführung |
|---|---|
| `OcrTxtImportTest.java` | schreibt OCR-Texte in die Datenbank (`insertOrUpdate`), fester Produktivpfad |
| `OrdinataOcrKontrolleTest.java` | INSERT in `OrdinataOcrKontrolle` (mit Rollback) |
| `OcrDownloadTest.java` | Internetzugriff (BSB/MDZ) und Schreiben, feste `BAND_ID = 38` |

**Nicht ausführen.** Sie würden ohnehin am Security Core scheitern (kein Sicherheitskontext,
keine Schreibrechte im Modus NUR_LESEN). Über Löschen oder Überführung in automatisierte
Tests entscheidet der Auftraggeber (ORD-QUAL-02d V1, Entscheidung 8).
