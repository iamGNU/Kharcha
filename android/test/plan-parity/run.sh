#!/bin/bash
# Checks that the app's Plan.java and the laptop's fin_plan.py give the same plan on nine made-up
# ledgers. Uses a temporary folder; never touches data/. Build the app once first (./build.sh).
set -e
T=$(cd "$(dirname "$0")" && pwd)
S=$(mktemp -d)
trap 'rm -rf "$S"' EXIT
"$T/build_scenarios.sh" "$S"
JAVA_HOME=${JAVA_HOME:-$HOME/.local/share/parley-android/jdk}
AJ=$(ls -d ~/Android/Sdk/platforms/android-3*/android.jar | tail -1)
OJ=$(ls ~/.gradle/caches/modules-2/files-2.1/org.json/json/*/*/json-*.jar | head -1)
G=$T/../../build/gen/app/fin/sms
mkdir "$S/out"
"$JAVA_HOME/bin/javac" -nowarn -d "$S/out" -cp "$AJ" "$T"/../../src/app/fin/sms/*.java "$G/R.java" "$G/Flavor.java" \
    "$T/app/fin/sms/PlanCheck.java" 2>&1 | grep -v "^Note:" || true
for s in s1 s2 s3 s4 s5 s6 s7 s8 s9; do
  "$JAVA_HOME/bin/java" -cp "$S/out:$OJ:$AJ" app.fin.sms.PlanCheck "$S/$s/state.json" > "$S/$s/java.json"
done
python3 "$T/compare.py" "$S"
# KEEP=1 ./run.sh also prints the new money figures for the last two ledgers
if [ -n "$KEEP" ]; then
  for s in s7 s8; do python3 -c "import json,sys; m=json.load(open(sys.argv[1]))[\"month\"]; print(sys.argv[2], {k: m[k] for k in (\"set_aside\",\"old_paid\",\"available\",\"short\",\"safe\")})" "$S/$s/py.json" $s; done
fi
