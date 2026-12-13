@echo off
setlocal
cd /d "%~dp0"

rem Switch console to UTF-8 so the Chinese output of SelfTest renders correctly.
chcp 65001 >nul

set "PROJ=RefManager"
set "OUTDIR=%PROJ%\out\production\RefManager"

if not exist "%OUTDIR%\Main.class" (
    echo [ERROR] Main classes not found. Please run build.bat first.
    pause
    exit /b 1
)

echo ==========================================================
echo   Logic Self Test
echo ==========================================================
echo.

echo [1/2] Compiling SelfTest ...
if not exist "tools\out" mkdir "tools\out"
javac -encoding UTF-8 -cp "%OUTDIR%" -d "tools\out" "tools\SelfTest.java"
if errorlevel 1 goto fail

rem lib\*.jar 也放进 classpath：这样自测既能覆盖「有数据库」分支，
rem 也能覆盖「连不上数据库自动降级」分支（把库停掉或改错库名即可验证）。
set "LIBCP="
if exist "lib\*.jar" set "LIBCP=%~dp0lib\*;"

echo [2/2] Running SelfTest ...
echo.
java -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -cp "%OUTDIR%;%LIBCP%tools\out" SelfTest
if errorlevel 1 goto fail

echo.
pause
exit /b 0

:fail
echo.
echo [FAILED] Self test did not pass. See the output above.
echo.
pause
exit /b 1
