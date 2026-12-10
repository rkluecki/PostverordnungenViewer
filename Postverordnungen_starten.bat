@echo off
setlocal EnableExtensions
rem Ordinata starten - ENTWICKLUNGSSTART ueber den Maven Wrapper (ORD-SEC-01)
rem Programmstart ohne Maven/Internet: bereitstellung\Ordinata_bereitstellen.ps1 und <Ordinata>\programm\Ordinata_starten.bat (ORD-REST-05)
rem - arbeitet relativ zum Ablageort dieser Datei
rem - verwendet den Maven Wrapper (kein Maven im PATH erforderlich)
rem - JDK-Erkennung, nur fuer diesen Prozess (keine globale Aenderung von PATH/JAVA_HOME):
rem     1. lokale Datei konfiguration\jdk-pfad.lokal.txt (erste Zeile = JDK-Ordner,
rem        nicht versioniert, Vorlage: konfiguration\jdk-pfad.lokal.txt.vorlage)
rem     2. sonst eine bereits gesetzte Umgebungsvariable JAVA_HOME
rem   Die gewaehlte Quelle wird geprueft; ist sie ungueltig, bricht der Start ab
rem   (kein stiller Rueckfall auf eine andere Java-Installation).
rem - die externe Sicherheitskonfiguration liegt ausserhalb des Repositorys und ist
rem   zwingend; eine bereits gesetzte Umgebungsvariable ORDINATA_KONFIGURATION hat Vorrang.

set "MIN_JAVA=21"
set "APP_DIR=%~dp0"
set "JDK_DATEI=%APP_DIR%konfiguration\jdk-pfad.lokal.txt"
set "JDK_KANDIDAT="
set "JDK_QUELLE="

cd /d "%APP_DIR%" || goto fehler_verzeichnis

if not exist "%JDK_DATEI%" goto jdk_aus_umgebung
set /p JDK_KANDIDAT=<"%JDK_DATEI%"
set "JDK_QUELLE=Datei konfiguration\jdk-pfad.lokal.txt"
goto jdk_pruefen

:jdk_aus_umgebung
if not defined JAVA_HOME goto fehler_kein_jdk
set "JDK_KANDIDAT=%JAVA_HOME%"
set "JDK_QUELLE=Umgebungsvariable JAVA_HOME"

:jdk_pruefen
rem Anfuehrungszeichen und abschliessenden Backslash entfernen
set "JDK_KANDIDAT=%JDK_KANDIDAT:"=%"
if "%JDK_KANDIDAT%"=="" goto fehler_jdk_leer
if "%JDK_KANDIDAT:~-1%"=="\" set "JDK_KANDIDAT=%JDK_KANDIDAT:~0,-1%"
if not exist "%JDK_KANDIDAT%\bin\java.exe" goto fehler_jdk_ungueltig
if not exist "%JDK_KANDIDAT%\bin\javac.exe" goto fehler_jdk_ungueltig
if not exist "%JDK_KANDIDAT%\release" goto fehler_jdk_ungueltig

set "JAVA_VERSION_TEXT="
for /f "tokens=2 delims==" %%v in ('findstr /b /c:"JAVA_VERSION=" "%JDK_KANDIDAT%\release"') do set "JAVA_VERSION_TEXT=%%~v"
if not defined JAVA_VERSION_TEXT goto fehler_jdk_ungueltig
set "JAVA_HAUPT="
for /f "tokens=1 delims=." %%m in ("%JAVA_VERSION_TEXT%") do set "JAVA_HAUPT=%%m"
set "JAVA_HAUPT_ZAHL=0"
if defined JAVA_HAUPT set /a JAVA_HAUPT_ZAHL=JAVA_HAUPT 2>nul
if %JAVA_HAUPT_ZAHL% LSS %MIN_JAVA% goto fehler_jdk_version

rem Nur fuer diesen Prozess gueltig (setlocal)
set "JAVA_HOME=%JDK_KANDIDAT%"
set "PATH=%JAVA_HOME%\bin;%PATH%"

rem Externe Sicherheitskonfiguration (zwingend)
if not defined ORDINATA_KONFIGURATION set "ORDINATA_KONFIGURATION=%APP_DIR%..\..\betrieb\config\ordinata.properties"
if not exist "%ORDINATA_KONFIGURATION%" goto fehler_konfiguration

if not exist "%APP_DIR%mvnw.cmd" goto fehler_mvnw

echo Ordinata wird gestartet ...
echo   JDK:            %JAVA_HOME% (Java %JAVA_VERSION_TEXT%, Quelle: %JDK_QUELLE%)
echo   Konfiguration:  %ORDINATA_KONFIGURATION%
echo.

call "%APP_DIR%mvnw.cmd" -q javafx:run
if errorlevel 1 goto fehler_start
goto ende

:fehler_verzeichnis
echo FEHLER: Das Anwendungsverzeichnis "%APP_DIR%" ist nicht erreichbar.
goto abbruch

:fehler_kein_jdk
echo FEHLER: Kein Java Development Kit (JDK %MIN_JAVA% oder neuer) konfiguriert.
echo.
echo Abhilfe (eine der beiden Moeglichkeiten):
echo   a^) Datei "%JDK_DATEI%" anlegen
echo      und in die erste Zeile den JDK-Ordner schreiben, z. B.
echo      C:\Pfad\zum\jdk-21
echo      ^(Vorlage: konfiguration\jdk-pfad.lokal.txt.vorlage^)
echo   b^) Umgebungsvariable JAVA_HOME auf den JDK-Ordner setzen.
goto abbruch

:fehler_jdk_leer
echo FEHLER: Die %JDK_QUELLE% enthaelt keinen JDK-Pfad.
goto abbruch

:fehler_jdk_ungueltig
echo FEHLER: Der in der %JDK_QUELLE% angegebene Ordner ist kein gueltiges JDK:
echo   "%JDK_KANDIDAT%"
echo Erwartet werden bin\java.exe, bin\javac.exe und die Datei release.
echo Es wird nicht auf eine andere Java-Installation ausgewichen.
goto abbruch

:fehler_jdk_version
echo FEHLER: Das JDK "%JDK_KANDIDAT%" hat Version %JAVA_VERSION_TEXT%.
echo Ordinata benoetigt JDK %MIN_JAVA% oder neuer.
goto abbruch

:fehler_konfiguration
echo FEHLER: Die externe Sicherheitskonfiguration wurde nicht gefunden:
echo   "%ORDINATA_KONFIGURATION%"
echo Ohne diese Datei startet Ordinata nicht. Bitte Ablage pruefen oder
echo ORDINATA_KONFIGURATION auf den richtigen absoluten Pfad setzen.
goto abbruch

:fehler_mvnw
echo FEHLER: Der Maven Wrapper "%APP_DIR%mvnw.cmd" fehlt.
goto abbruch

:fehler_start
echo.
echo FEHLER: Ordinata wurde mit einem Fehler beendet (Code %errorlevel%).
echo Hinweise stehen in den Meldungen oben bzw. im Sicherheitsprotokoll.
goto abbruch

:abbruch
echo.
pause
endlocal
exit /b 1

:ende
pause
endlocal
exit /b 0
