#!/bin/sh
# Builds and tests the adapter for both Cloud Integration runtimes in parallel.
# Results: dist/vMLLP-camel4.jar and dist/vMLLP-camel3.esa. Requires JDK 17 or later, Maven and Python 3.
set -u
cd "$(dirname "$0")" || exit 1
work=$(mktemp -d) || exit 1
trap 'rm -rf "$work"' EXIT
mkdir -p dist

build() {
  # Separate copies, because both runtimes would otherwise share target/.
  mkdir "$work/$1" && cp -R pom.xml config.adk src docs "$work/$1/" &&
    (cd "$work/$1" && mvn -B -ntp clean install -P "$1") > "dist/build-$1.log" 2>&1 &&
    cp "$work/$1"/target/build/*."$2" "dist/vMLLP-$1.$2"
}

rm -f dist/vMLLP-camel4.jar dist/vMLLP-camel3.esa
build camel4 jar & pid4=$!
build camel3 esa & pid3=$!
status=0
wait "$pid4" || { echo "camel4 failed, see dist/build-camel4.log" >&2; status=1; }
wait "$pid3" || { echo "camel3 failed, see dist/build-camel3.log" >&2; status=1; }
grep -H 'Tests run:.*Skipped: [0-9]*$' dist/build-camel*.log
ls dist/vMLLP-*
if [ "$status" -eq 0 ]; then
  python3 tools/check_release.py dist/vMLLP-camel4.jar dist/vMLLP-camel3.esa > dist/contents.txt || status=1
fi
exit $status
