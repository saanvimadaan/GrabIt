@echo off
rem GrabIt launcher for Windows.  Needs a JDK (Java 17 or newer).
rem   run.bat                   compile and start the web app on http://localhost:8080
rem   run.bat test              compile and run the self-tests
rem   run.bat console [topic]   console programs: oop strings exceptions collections threads jdbc streams generics files grabit
rem Any other option is passed to the app, e.g.  run.bat --port 9000 --college "ABC Institute" --pin 4321
rem   run.bat --storage file    plain text files instead of the SQL database
cd /d "%~dp0"
if exist out rmdir /s /q out
mkdir out
javac -encoding UTF-8 -cp "lib\*" -d out src\com\grabit\*.java src\com\grabit\model\*.java src\com\grabit\exception\*.java src\com\grabit\util\*.java src\com\grabit\db\*.java src\com\grabit\io\*.java src\com\grabit\service\*.java src\com\grabit\web\*.java src\com\grabit\demo\*.java
if errorlevel 1 exit /b 1
if "%1"=="test" (
  javac -encoding UTF-8 -cp "out;lib\*" -d out test\com\grabit\*.java
  if errorlevel 1 exit /b 1
  java -cp "out;lib\*" com.grabit.SelfTests
) else if "%1"=="console" (
  java -cp "out;lib\*" com.grabit.ConsoleDemo %2
) else (
  java -cp "out;lib\*" com.grabit.Main %*
)