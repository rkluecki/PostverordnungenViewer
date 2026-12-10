@echo off
setlocal EnableExtensions
rem Ordinata Desktop - Programmstart ohne Maven und ohne Internet (ORD-REST-05)
rem - liegt im Programmordner <Ordinata>\programm (erzeugt von Ordinata_bereitstellen.ps1)
rem - Java-Erkennung nur fuer diesen Prozess (keine globale Aenderung):
rem     1. Datei jdk-pfad.lokal.txt neben dieser Datei (erste Zeile = Java-Ordner, ab Version 21)
rem     2. sonst Umgebungsvariable JAVA_HOME
rem   Ungueltige Quelle = Abbruch, kein stiller Rueckfall auf eine andere Java-Installation.
rem - externe Sicherheitskonfiguration zwingend; ORDINATA_KONFIGURATION hat Vorrang,
rem   sonst <Ordinata>\betrieb\config\ordinata.properties (wie der Entwicklungsstart).
rem - Aufruf:  Ordinata_starten.bat            startet Ordinata
rem            Ordinata_starten.bat /pruefen   prueft Java, Konfigurationspfad, Programmdateien und
rem                                            Modulaufloesung (java --dry-run), ohne Ordinata zu starten
rem - ORDINATA_OHNE_PAUSE=1 unterdrueckt die Pause bei Fehlern (Aufruf durch den Suite-Launcher).

set "MIN_JAVA=21"
set "PROG_DIR=%~dp0"
set "JDK_DATEI=%PROG_DIR%jdk-pfad.lokal.txt"
set "JDK_KANDIDAT="
set "JDK_QUELLE="

cd /d "%PROG_DIR%" || goto fehler_verzeichnis

if not exist "%JDK_DATEI%" goto jdk_aus_umgebung
set /p JDK_KANDIDAT=<"%JDK_DATEI%"
set "JDK_QUELLE=Datei jdk-pfad.lokal.txt"
goto jdk_pruefen

:jdk_aus_umgebung
if not defined JAVA_HOME goto fehler_kein_jdk
set "JDK_KANDIDAT=%JAVA_HOME%"
set "JDK_QUELLE=Umgebungsvariable JAVA_HOME"

:jdk_pruefen
set "JDK_KANDIDAT=%JDK_KANDIDAT:"=%"
if "%JDK_KANDIDAT%"=="" goto fehler_jdk_leer
if "%JDK_KANDIDAT:~-1%"=="\" set "JDK_KANDIDAT=%JDK_KANDIDAT:~0,-1%"
if not exist "%JDK_KANDIDAT%\bin\java.exe" goto fehler_jdk_ungueltig
if not exist "%JDK_KANDIDAT%\release" goto fehler_jdk_ungueltig

set "JAVA_VERSION_TEXT="
for /f "tokens=2 delims==" %%v in ('findstr /b /c:"JAVA_VERSION=" "%JDK_KANDIDAT%\release"') do set "JAVA_VERSION_TEXT=%%~v"
if not defined JAVA_VERSION_TEXT goto fehler_jdk_ungueltig
set "JAVA_HAUPT="
for /f "tokens=1 delims=." %%m in ("%JAVA_VERSION_TEXT%") do set "JAVA_HAUPT=%%m"
set "JAVA_HAUPT_ZAHL=0"
if defined JAVA_HAUPT set /a JAVA_HAUPT_ZAHL=JAVA_HAUPT 2>nul
if %JAVA_HAUPT_ZAHL% LSS %MIN_JAVA% goto fehler_jdk_version
set "JAVA_EXE=%JDK_KANDIDAT%\bin\java.exe"

if not defined ORDINATA_KONFIGURATION set "ORDINATA_KONFIGURATION=%PROG_DIR%..\betrieb\config\ordinata.properties"
if not exist "%ORDINATA_KONFIGURATION%" goto fehler_konfiguration

if not exist "%PROG_DIR%Ordinata.jar" goto fehler_programm
if not exist "%PROG_DIR%javafx\javafx-graphics-21-win.jar" goto fehler_programm
if not exist "%PROG_DIR%lib" goto fehler_programm

echo Ordinata - Startumgebung
echo   Java:           %JDK_KANDIDAT% (Version %JAVA_VERSION_TEXT%, Quelle: %JDK_QUELLE%)
echo   Konfiguration:  %ORDINATA_KONFIGURATION%
echo   Programm:       %PROG_DIR%
echo.

rem JavaFX als Module (wie javafx:run), Anwendung und Bibliotheken ueber den Manifest-Class-Path von Ordinata.jar
if /i "%~1"=="/pruefen" goto pruefen
"%JAVA_EXE%" --module-path "%PROG_DIR%javafx" --add-modules javafx.controls,javafx.fxml,javafx.swing -Dordinata.konfiguration="%ORDINATA_KONFIGURATION%" -cp "%PROG_DIR%Ordinata.jar" de.kluecki.db.PostverordnungenApp
if errorlevel 1 goto fehler_start
goto ende

:pruefen
"%JAVA_EXE%" --dry-run --module-path "%PROG_DIR%javafx" --add-modules javafx.controls,javafx.fxml,javafx.swing -Dordinata.konfiguration="%ORDINATA_KONFIGURATION%" -cp "%PROG_DIR%Ordinata.jar" de.kluecki.db.PostverordnungenApp
if errorlevel 1 goto fehler_start
echo Pruefung erfolgreich: Java, Konfigurationspfad, Programmdateien und JavaFX-Module sind startbereit.
echo Ordinata wurde nicht gestartet; es fand kein Datenbankzugriff statt.
goto ende

:fehler_verzeichnis
echo FEHLER: Der Programmordner "%PROG_DIR%" ist nicht erreichbar.
goto abbruch

:fehler_kein_jdk
echo FEHLER: Kein Java (Version %MIN_JAVA% oder neuer) konfiguriert.
echo Abhilfe: Datei "%JDK_DATEI%" mit dem Java-Ordner in der ersten Zeile anlegen
echo oder die Umgebungsvariable JAVA_HOME setzen.
goto abbruch

:fehler_jdk_leer
echo FEHLER: Die %JDK_QUELLE% enthaelt keinen Java-Pfad.
goto abbruch

:fehler_jdk_ungueltig
echo FEHLER: Der in der %JDK_QUELLE% angegebene Ordner ist keine gueltige Java-Installation:
echo   "%JDK_KANDIDAT%"
echo Erwartet werden bin\java.exe und die Datei release. Es wird nicht ausgewichen.
goto abbruch

:fehler_jdk_version
echo FEHLER: Java "%JDK_KANDIDAT%" hat Version %JAVA_VERSION_TEXT%; benoetigt wird %MIN_JAVA% oder neuer.
goto abbruch

:fehler_konfiguration
echo FEHLER: Die externe Sicherheitskonfiguration wurde nicht gefunden:
echo   "%ORDINATA_KONFIGURATION%"
echo Ohne diese Datei startet Ordinata nicht. ORDINATA_KONFIGURATION ggf. auf den absoluten Pfad setzen.
goto abbruch

:fehler_programm
echo FEHLER: Der Programmordner ist unvollstaendig (Ordinata.jar, lib oder javafx fehlt).
echo Bitte erneut bereitstellen: app\Postverordnungen\bereitstellung\Ordinata_bereitstellen.ps1
goto abbruch

:fehler_start
echo.
echo FEHLER: Ordinata wurde mit einem Fehler beendet (Code %errorlevel%).
echo Hinweise stehen in den Meldungen oben bzw. im Sicherheitsprotokoll.
goto abbruch

:abbruch
echo.
if not "%ORDINATA_OHNE_PAUSE%"=="1" pause
endlocal
exit /b 1

:ende
endlocal
exit /b 0
