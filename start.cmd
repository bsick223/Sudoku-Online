@echo off
rem ---------------------------------------------------------------------------
rem  Starts Sudoku Online (Windows). Double-click this file or run:  start.cmd
rem  Then open http://localhost:8080 . Press Ctrl+C to stop.
rem
rem  Needs Java 21 and the MySQL database from DEPLOYMENT.md (step 2).
rem  No MySQL?  Run:  start.cmd demo   (uses a built-in database instead)
rem ---------------------------------------------------------------------------
setlocal
cd /d "%~dp0"

set "JAVA_EXE=java"
if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\bin\java"
"%JAVA_EXE%" -version 2>&1 | findstr /r /c:"version \"2[1-9]" /c:"version \"[3-9][0-9]" >nul
if errorlevel 1 (
    echo.
    echo  Sudoku Online needs Java 21 or newer, but this computer is using an older Java.
    echo  Install Java 21 from https://adoptium.net and point JAVA_HOME at it, e.g.:
    echo      setx JAVA_HOME "C:\Program Files\Eclipse Adoptium\jdk-21..."
    echo  then open a NEW terminal and run start.cmd again.
    echo.
    pause
    exit /b 1
)

if /i "%~1"=="demo" (
    echo Starting Sudoku Online in demo mode ^(built-in database^)...
    call mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo"
    goto :end
)

if "%SUDOKU_DB_PASSWORD%"=="" (
    set /p "SUDOKU_DB_PASSWORD=Database password (the one you chose during setup): "
)
echo Starting Sudoku Online...
call mvnw.cmd spring-boot:run

:end
pause
endlocal
