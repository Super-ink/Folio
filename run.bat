@echo off
setlocal
cd /d "%~dp0"

rem Apply a prepared update. The running app holds the old jar open on Windows.
if exist "%~dp0Folio.jar.pending" (
    move /y "%~dp0Folio.jar.pending" "%~dp0Folio.jar" >nul 2>nul
    if exist "%~dp0Folio.jar.pending" (
        echo [ERROR] Folio is still running.
        echo Close the app, then run this file again.
        pause
        exit /b 1
    )
)

where javaw >nul 2>nul
if errorlevel 1 (
    echo [ERROR] javaw was not found. Install JDK 17 or newer and add it to PATH.
    pause
    exit /b 1
)

if not exist "Folio.jar" (
    call "%~dp0build.bat"
    if not exist "Folio.jar" (
        echo.
        echo [ERROR] Folio.jar is missing. Run build.bat first.
        pause
        exit /b 1
    )
)

start "" javaw -Dsun.java2d.d3d=false -Dsun.java2d.opengl=false -jar "%~dp0Folio.jar"
