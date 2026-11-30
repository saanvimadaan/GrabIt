@echo off
rem GrabIt launcher for Windows.
rem   run.bat            compile and start the web app on http://localhost:8080
rem   run.bat test       compile and run the self-tests
rem   run.bat console    run the console programs
cd /d "%~dp0"
if exist out rmdir /s /q out
mkdir out
javac -encoding UTF-8 -d out src\com\grabit\*.java src\com\grabit\model\*.java src\com\grabit\exception\*.java src\com\grabit\util\*.java src\com\grabit\db\*.java src\com\grabit\service\*.java src\com\grabit\web\*.java
if errorlevel 1 exit /b 1
if "%1"=="test" (
  javac -encoding UTF-8 -cp out -d out test\com\grabit\SelfTests.java
  java -cp out com.grabit.SelfTests
) else if "%1"=="console" (
  java -cp out com.grabit.ConsoleDemo
) else (
  java -cp out com.grabit.Main %*
)
