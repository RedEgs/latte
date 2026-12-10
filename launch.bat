@echo off
rem ---------------------------------------------------------------------------
rem  Latte launcher: compiles all modules with plain javac (no Maven, no IDE)
rem  and starts the editor or the game runtime.
rem
rem    launch.bat                     build + start the editor (last project)
rem    launch.bat editor [project]    build + start the editor on a project folder
rem    launch.bat game [path]         build + run a project folder or scene .json
rem    launch.bat build               only compile
rem
rem  Add "--no-build" anywhere to skip compiling and start the last build.
rem  Uses JAVA_HOME if set, otherwise IntelliJ's bundled JBR, otherwise PATH.
rem ---------------------------------------------------------------------------
setlocal EnableDelayedExpansion
cd /d "%~dp0"

set "OUT=target\launch\classes"
set "CP=%OUT%;latte-core\src\main\resources;jars\*"

rem --- arguments -------------------------------------------------------------
set "MODE=editor"
set "BUILD=1"
set "TARGET="
for %%A in (%*) do (
    if /i "%%~A"=="--no-build" (set "BUILD=0"
    ) else if /i "%%~A"=="editor" (set "MODE=editor"
    ) else if /i "%%~A"=="game" (set "MODE=game"
    ) else if /i "%%~A"=="build" (set "MODE=build"
    ) else set "TARGET=%%~A"
)

rem --- find a JDK ------------------------------------------------------------
set "JAVA_BIN="
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" set "JAVA_BIN=%JAVA_HOME%\bin"
if not defined JAVA_BIN (
    for /d %%D in ("%LOCALAPPDATA%\Programs\IntelliJ IDEA*" "%ProgramFiles%\JetBrains\IntelliJ IDEA*") do (
        if exist "%%~D\jbr\bin\javac.exe" set "JAVA_BIN=%%~D\jbr\bin"
    )
)
if not defined JAVA_BIN (
    for %%J in (javac.exe) do if not "%%~$PATH:J"=="" set "JAVA_BIN=%%~dp$PATH:J"
)
if not defined JAVA_BIN (
    echo [latte] No JDK found. Set JAVA_HOME to a JDK 21+ install.
    goto :fail
)
if "%JAVA_BIN:~-1%"=="\" set "JAVA_BIN=%JAVA_BIN:~0,-1%"

rem --- compile ---------------------------------------------------------------
if "%BUILD%"=="1" (
    echo [latte] Compiling with "%JAVA_BIN%\javac.exe" ...
    if exist "%OUT%" rmdir /s /q "%OUT%"
    mkdir "%OUT%"
    set "LIST=target\launch\sources.txt"
    if exist "!LIST!" del "!LIST!"
    for %%M in (latte-core latte-runtime latte-editor) do (
        for /f "delims=" %%F in ('dir /s /b "%%M\src\main\java\*.java"') do (
            set "F=%%F"
            >>"!LIST!" echo "!F:\=/!"
        )
    )
    "%JAVA_BIN%\javac.exe" --release 21 -encoding UTF-8 -proc:none -nowarn -XDsuppressNotes -cp "jars\*" -d "%OUT%" @"!LIST!"
    if errorlevel 1 (
        echo [latte] Build failed.
        goto :fail
    )
    echo [latte] Build OK.
)

if not exist "%OUT%\redegs" (
    echo [latte] Nothing built yet; run without --no-build first.
    goto :fail
)

rem --- run -------------------------------------------------------------------
set "JVM=--enable-native-access=ALL-UNNAMED"
if /i "%MODE%"=="build" goto :eof
if /i "%MODE%"=="game" (
    if not defined TARGET set "TARGET=sandbox"
    "%JAVA_BIN%\java.exe" %JVM% -cp "%CP%" redegs.runtime.GameLauncher "!TARGET!"
) else (
    if defined TARGET (
        "%JAVA_BIN%\java.exe" %JVM% -cp "%CP%" redegs.editor.EditorApp "!TARGET!"
    ) else (
        "%JAVA_BIN%\java.exe" %JVM% -cp "%CP%" redegs.editor.EditorApp
    )
)
if errorlevel 1 goto :fail
goto :eof

:fail
rem Keep a double-clicked window open so the error can be read.
echo %cmdcmdline% | "%SystemRoot%\System32\find.exe" /i "/c" >nul && pause
exit /b 1
