@echo off
rem Deck's dev tool. Run deck help. The tool is scripts\deck\*.java, compiled to build\deck-tool
rem when a file changes. Uses the same Java as gradlew.bat: JAVA_HOME, else java on PATH.
setlocal EnableDelayedExpansion
set "ROOT=%~dp0."
set "BIN="
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" set "BIN=%JAVA_HOME%\bin\"
set "SRC=%ROOT%\scripts\deck"
set "OUT=%ROOT%\build\deck-tool"
rem Every source's time and size: recompile when any of them changes.
set "STAMP="
for %%F in ("%SRC%\*.java") do set "STAMP=!STAMP!%%~nxF %%~tF %%~zF;"
set "OLD="
if exist "%OUT%\stamp.txt" set /p OLD=<"%OUT%\stamp.txt"
if exist "%OUT%\Deck.class" if "!OLD!"=="!STAMP!" goto run
if exist "%OUT%" rmdir /s /q "%OUT%"
mkdir "%OUT%"
rem javac doesn't expand *.java on Windows: list the sources in a file (with / so \ isn't an escape).
(for %%F in ("%SRC%\*.java") do (
    set "F=%%~fF"
    echo "!F:\=/!"
)) >"%OUT%\sources.txt"
"%BIN%javac" -nowarn -encoding UTF-8 -d "%OUT%" "@%OUT%\sources.txt"
if errorlevel 1 (
    echo deck: couldn't compile the tool. It needs JDK 17 or newer: install one, or set JAVA_HOME. 1>&2
    exit /b 1
)
>"%OUT%\stamp.txt" echo !STAMP!
:run
"%BIN%java" -XX:TieredStopAtLevel=1 -Xshare:auto -Ddeck.root="%ROOT%" -cp "%OUT%" Deck %*
exit /b %ERRORLEVEL%
