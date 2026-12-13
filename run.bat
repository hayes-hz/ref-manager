@echo off
setlocal
cd /d "%~dp0"

rem jar name matches the top-level folder name (no non-ASCII literal here,
rem so the console code page cannot corrupt the script).
for %%I in ("%CD%") do set "APPNAME=%%~nxI"

if not defined APPNAME (
    echo [ERROR] Cannot determine the application name from the folder path.
    pause
    exit /b 1
)

if not exist "%APPNAME%.jar" (
    echo [ERROR] %APPNAME%.jar not found. Please run build.bat first.
    pause
    exit /b 1
)

rem Put lib\*.jar on the classpath when the MySQL driver is present.
rem The application itself still starts fine without it (no-database mode,
rem which falls back to the built-in sample library).
set "LIBCP="
if exist "lib\*.jar" set "LIBCP=;%~dp0lib\*"

start "" javaw -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "%~dp0%APPNAME%.jar%LIBCP%" Main
exit /b 0
