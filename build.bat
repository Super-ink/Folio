@echo off
setlocal
cd /d "%~dp0"

where javac >nul 2>nul
if errorlevel 1 (
    echo [ERROR] javac was not found. Install JDK 17 or newer and add it to PATH.
    exit /b 1
)

if exist "build\classes" rmdir /s /q "build\classes"
mkdir "build\classes"

echo Compiling sources...
javac -encoding UTF-8 --release 17 -d "build\classes" src\*.java
if errorlevel 1 (
    echo.
    echo [ERROR] Compilation failed.
    exit /b 1
)

if exist "assets\fonts" (
    xcopy "assets\fonts" "build\classes\fonts" /e /i /y >nul
)

jar --create --file "Folio.jar" --main-class CppWorkbench -C "build\classes" .
if errorlevel 1 (
    echo.
    echo [ERROR] Packaging failed.
    exit /b 1
)

echo.
echo Build OK: Folio.jar
