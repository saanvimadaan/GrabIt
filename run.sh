#!/usr/bin/env bash
# GrabIt launcher for Linux / macOS.
#   ./run.sh            compile and start the web app on http://localhost:8080
#   ./run.sh test       compile and run the self-tests
#   ./run.sh console    run the console programs (strings, arrays, collections, exceptions, threads)
# Extra options are passed to the app, e.g.  ./run.sh --port 9000 --speed 60
cd "$(dirname "$0")" || exit 1
rm -rf out && mkdir -p out
javac -encoding UTF-8 -d out $(find src -name "*.java") || exit 1
case "$1" in
  test)    javac -encoding UTF-8 -cp out -d out $(find test -name "*.java") && java -cp out com.grabit.SelfTests ;;
  console) java -cp out com.grabit.ConsoleDemo ;;
  *)       java -cp out com.grabit.Main "$@" ;;
esac
