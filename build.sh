#!/usr/bin/env bash
set -euo pipefail
mkdir -p out/tests
javac -encoding UTF-8 --release 8 -d out/tests app/src/main/java/ru/sapphire/sms/Rules.java tests/Checks.java
java -ea -cp out/tests ru.sapphire.sms.Checks
