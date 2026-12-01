@echo off
setlocal
cd /d "%~dp0"

rem Apply a prepared update. The running app holds the old jar open on Windows.
if exist "%~dp0CppWorkbench.jar.pending" (
    move /y "%~dp0CppWorkbench.jar.pending" "%~dp0CppWorkbench.jar" >nul 2>nul
    if exist "%~dp0CppWorkbench.jar.pending" (
        echo [ERROR] CppWorkbench is still running.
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

if not exist "CppWorkbench.jar" (
    call "%~dp0build.bat"
    if not exist "CppWorkbench.jar" (
        echo.
        echo [ERROR] CppWorkbench.jar is missing. Run build.bat first.
        pause
        exit /b 1
    )
)

start "" javaw -Dsun.java2d.d3d=false -Dsun.java2d.opengl=false -jar "%~dp0CppWorkbench.jar"
