#!/bin/bash

# Build the whole integration-tests reactor NUM_RUNS times and check every produced
# target/quarkus-app is byte-identical across builds (diffoscope). CI only; needs diffoscope.
#
# A reactor build that fails says nothing about reproducibility: it is discarded and run
# again, up to MAX_BUILD_RETRIES times in total.
#
# Exit codes: 0 = reproducible, 1 = not reproducible, 2 = missing tooling,
# 3 = inconclusive (the reactor kept failing to build).

set -u -o pipefail

NUM_RUNS="${NUM_RUNS:-5}"
MAX_BUILD_RETRIES="${MAX_BUILD_RETRIES:-2}"
OUTPUT_DIR="${OUTPUT_DIR:-reproducibility-checks/$(date -u +%Y-%m-%dT%H-%M-%SZ)}"
EXTRA_MAVEN_ARGS="${EXTRA_MAVEN_ARGS:-}"
# Allows to use a custom diffoscope command for testing
DIFFOSCOPE="${DIFFOSCOPE:-diffoscope}"

command -v "${DIFFOSCOPE%% *}" >/dev/null || { echo "ERROR: '${DIFFOSCOPE%% *}' not found on PATH" >&2; exit 2; }

REF_DIR="$OUTPUT_DIR/reference"
DIFF_DIR="$OUTPUT_DIR/diffs"
REPORT="$OUTPUT_DIR/report.md"
MODULES="$OUTPUT_DIR/modules.txt"
FAILED="$OUTPUT_DIR/not-reproducible.txt"
BUILD_FAILURES="$OUTPUT_DIR/build-failures.txt"
BUILD_LOG="$OUTPUT_DIR/build.log"
mkdir -p "$REF_DIR" "$DIFF_DIR"
: > "$FAILED"
: > "$BUILD_FAILURES"
: > "$MODULES"

build() {
  ./mvnw -e -B --fail-at-end -T2C -f integration-tests/pom.xml \
    -DskipTests -Dquarkus.build.skip=false -Dno-build-cache \
    -Dproject.build.outputTimestamp=2024-01-01T00:00:00Z \
    $EXTRA_MAVEN_ARGS clean package
}

run=1
build_retries=0
inconclusive=false

while ((run <= NUM_RUNS)); do
  echo "::group::Reactor build $run/$NUM_RUNS"
  build 2>&1 | tee "$BUILD_LOG"
  build_status=$?
  echo "::endgroup::"

  if [[ "$build_status" -ne 0 ]]; then
    # Not a reproducibility result: record which projects failed and build again.
    failed_projects=$(grep -oE 'Failed to execute goal .* on project [^: ]+' "$BUILD_LOG" \
      | sed -E 's/.* on project //' | sort -u | paste -sd ' ' -)
    echo "build $run: ${failed_projects:-unknown failure}" >> "$BUILD_FAILURES"
    echo "!! build $run failed (${failed_projects:-unknown failure})"
    if ((build_retries >= MAX_BUILD_RETRIES)); then
      echo "!! giving up after $((build_retries + 1)) failed builds"
      inconclusive=true
      break
    fi
    build_retries=$((build_retries + 1))
    echo ">> discarding build $run and building again (retry $build_retries/$MAX_BUILD_RETRIES)"
    continue
  fi

  if [[ "$run" -eq 1 ]]; then
    while IFS= read -r app; do
      module="${app%/target/quarkus-app}"
      cp -a "$app" "$REF_DIR/${module//\//__}"
      echo "$module" >> "$MODULES"
    done < <(find integration-tests -type d -name quarkus-app | sort)
    echo ">> reference: $(wc -l < "$MODULES") modules"
    run=$((run + 1))
    continue
  fi

  # Diff each reference module against this build. The build succeeded, so a vanished
  # quarkus-app (diffoscope errors) is a genuine difference and counts as not reproducible.
  while IFS= read -r module; do
    grep -qxF "$module" "$FAILED" && continue
    safe="${module//\//__}"
    if ! $DIFFOSCOPE --exclude-directory-metadata=recursive --html "$DIFF_DIR/$safe.html" \
        "$REF_DIR/$safe" "$module/target/quarkus-app"; then
      echo "!! [$module] not reproducible"
      echo "$module" >> "$FAILED"
    fi
  done < "$MODULES"
  run=$((run + 1))
done

rm -f "$BUILD_LOG"

n_failed=$(wc -l < "$FAILED" | tr -d ' ')
n_build_failures=$(wc -l < "$BUILD_FAILURES" | tr -d ' ')
{
  echo "# Integration test reproducibility report"
  echo
  echo "- Reactor builds: \`$((run - 1))\` of \`$NUM_RUNS\`"
  echo "- Modules checked: \`$(wc -l < "$MODULES" | tr -d ' ')\`"
  echo "- Not reproducible: \`$n_failed\`"
  echo "- Failed builds: \`$n_build_failures\`"
  if [[ "$inconclusive" == true ]]; then
    echo
    echo "**Inconclusive: the reactor kept failing to build, this is not a reproducibility result.**"
  fi
  if [[ "$n_failed" -gt 0 ]]; then
    echo
    echo "## Not reproducible"
    echo
    while IFS= read -r m; do echo "- \`$m\`"; done < "$FAILED"
  fi
  if [[ "$n_build_failures" -gt 0 ]]; then
    echo
    echo "## Failed builds"
    echo
    echo "These builds were discarded and are not reproducibility results."
    echo
    while IFS= read -r m; do echo "- $m"; done < "$BUILD_FAILURES"
  fi
} > "$REPORT"

echo "Report written to $REPORT"
[[ "$n_failed" -gt 0 ]] && exit 1
[[ "$inconclusive" == true ]] && exit 3
exit 0
