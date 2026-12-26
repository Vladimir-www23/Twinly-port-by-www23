#!/usr/bin/env bash
# Run from the checkout with JDK 25. No server or renderer is started.
set -euo pipefail
cd "$(dirname "$0")/../.."
twin=$(realpath -e "${1:?Supply a built Twinly JAR}")
art=$(realpath -e "${2:?Supply an installed Emerald 1.4.24 JAR}")
mkdir -p build
work=$(mktemp -d "$PWD/build/emerald.XXXXXXXX")
cat > "$work/classpath.gradle" <<'GRADLE'
allprojects {
    tasks.register("emeraldClasspath") {
        doLast { println configurations.runtimeClasspath.asPath }
    }
}
GRADLE
cp=$(bash gradlew -q --no-configuration-cache -I "$work/classpath.gradle" emeraldClasspath | tail -1)
javac -proc:none -cp "$cp" -d "$work" tools/emerald/Launch.java
javac -proc:none -cp "$cp:$twin:$art" -d "$work/fixture" tools/emerald/Probe.java
cd "$work"
java -XX:TieredStopAtLevel=1 -Dfabric.development=true -cp ".:$cp:$twin:$art" Launch | tee result.log
grep -q 'cursor reacquisition OK' result.log
