#!/usr/bin/env bash
# GrabIt launcher for Linux / macOS.  Needs a JDK (Java 17 or newer).
#   ./run.sh                     compile and start the web app on http://localhost:8080
#   ./run.sh test                compile and run the self-tests
#   ./run.sh console [topic]     console programs: oop strings exceptions collections threads jdbc streams generics files grabit
# Any other option is passed to the app, for example:
#   ./run.sh --port 9000 --speed 60 --college "ABC Institute of Technology" --pin 4321
#   ./run.sh --storage file                                   (plain text files instead of the SQL database)
#   ./run.sh --db jdbc:mysql://localhost:3306/grabit --db-user root --db-pass secret   (MySQL, see README)
cd "$(dirname "$0")" || exit 1
CP="out:lib/*"
rm -rf out && mkdir -p out
javac -encoding UTF-8 -cp "lib/*" -d out $(find src -name "*.java") || exit 1
case "$1" in
  test)    javac -encoding UTF-8 -cp "$CP" -d out $(find test -name "*.java") && java -cp "$CP" com.grabit.SelfTests ;;
  console) shift; java -cp "$CP" com.grabit.ConsoleDemo "$@" ;;
  *)       java -cp "$CP" com.grabit.Main "$@" ;;
esac
