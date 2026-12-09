@echo off
rem Double-click this file to run Knights of Bali.
rem It starts the Java backend in its own window, waits for it, then opens the app.
cd /d "%~dp0"

if not exist "backend\out\Main.class" (
    echo Compiling the Java backend...
    dir /s /b "backend\src\*.java" > "%TEMP%\kob-sources.txt"
    javac -d backend\out "@%TEMP%\kob-sources.txt"
    del "%TEMP%\kob-sources.txt"
    if not exist "backend\out\Main.class" (
        echo.
        echo Could not compile the backend. Is the JDK installed and on PATH?
        pause
        exit /b 1
    )
)

echo Starting the backend...
start "Knights of Bali - backend" cmd /k "cd /d "%~dp0" && java -cp backend\out Main"

rem Give ApiServer a moment to bind port 8080 before the app polls it.
timeout /t 4 /nobreak >nul

echo Opening the app...
start "" "http://localhost:8080/"

exit /b 0
