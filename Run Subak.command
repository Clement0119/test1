#!/bin/bash
# Double-click on macOS: starts the Java backend, which also serves the
# Subak web app at http://localhost:8080/ . Close this window to stop it.
cd "$(dirname "$0")" || exit 1
if ! command -v java >/dev/null 2>&1; then
  echo "Java is not installed. Install a JDK (e.g. Temurin 17+) and try again."
  read -r -p "Press Enter to close."
  exit 1
fi
if command -v javac >/dev/null 2>&1; then
  echo "Compiling the backend..."
  javac -d backend/out backend/src/*.java backend/src/exceptions/*.java || { read -r -p "Compile failed. Press Enter to close."; exit 1; }
fi
( sleep 3; open "http://localhost:8080/" ) &
java -cp backend/out Main
