#!/usr/bin/env bash
# Shared by the client and dedicated-server smoke runners.
# Script callers set target, target_config and common_config before sourcing.

read_property_file() {
  local file="$1" key="$2"
  awk -F= -v key="$key" '$1 == key { sub(/^[^=]*=/, ""); sub(/\r$/, ""); print; exit }' "$file"
}

read_target_property() {
  local suffix="$1" value
  value="$(read_property_file "$target_config" "target.${target}.${suffix}")"
  if [[ -z "$value" ]]; then
    value="$(read_property_file "$common_config" "common.${suffix}")"
  fi
  printf '%s\n' "$value"
}

select_java_home() {
  local major="$1"
  local var="JAVA_HOME_${major}_X64"
  local home="${!var:-}"
  if [[ -n "$home" && -x "$home/bin/java" ]]; then
    printf '%s\n' "$home"
    return 0
  fi
  if command -v java >/dev/null 2>&1; then
    local detected java_path
    detected="$(java -version 2>&1 | sed -nE '1s/.*version "([0-9]+).*/\1/p')"
    if [[ "$detected" == "$major" ]]; then
      java_path="$(readlink -f "$(command -v java)")"
      dirname "$(dirname "$java_path")"
      return 0
    fi
  fi
  echo "Java ${major} is required for ${target}, but ${var} is not available." >&2
  return 1
}

# Userdev runs are Gradle processes; installed-server runs use the game JDK.
select_gradle_java_home() {
  local build_root="$1" major
  major="$(read_property_file "${build_root}/gradle/gradle-daemon-jvm.properties" toolchainVersion)"
  if [[ -z "$major" ]]; then
    echo "Missing Gradle daemon JVM criteria for ${build_root}." >&2
    return 1
  fi
  select_java_home "$major"
}

terminate_smoke_process_group() {
  local pid="${1:-}"
  if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
    kill -TERM -- "-$pid" 2>/dev/null || kill -TERM "$pid" 2>/dev/null || true
    for _ in $(seq 1 10); do
      if ! kill -0 "$pid" 2>/dev/null; then break; fi
      sleep 1
    done
    if kill -0 "$pid" 2>/dev/null; then
      kill -KILL -- "-$pid" 2>/dev/null || kill -KILL "$pid" 2>/dev/null || true
    fi
  fi
}

# Forge/NeoForge log the base version at end of line. Fabric's production
# startup banner includes the target-qualified version followed by "on <loader>".
# Check the complete version token: reject prefixes, foreign loader suffixes,
# placeholder build metadata and arbitrary trailing text.
buildcraft_startup_banner_matches() {
  local base_version="$1" target_version="$2" log_file line banner
  shift 2
  for log_file in "$@"; do
    [[ -f "$log_file" ]] || continue
    while IFS= read -r line || [[ -n "$line" ]]; do
      line="${line%$'\r'}"
      [[ "$line" == *"Starting BuildCraft "* ]] || continue
      banner="${line#*"Starting BuildCraft "}"
      case "$banner" in
        "$base_version") return 0 ;;
        "$target_version") return 0 ;;
        "$base_version on "*) return 0 ;;
        "$target_version on "*) return 0 ;;
      esac
    done < "$log_file"
  done
  return 1
}

# Require both markers from this invocation's freshly created logs. A startup
# banner, a partial match, or a successful server without the addon is not a pass.
api_test_addon_passed() {
  python3 "$(dirname "${BASH_SOURCE[0]}")/ci-api-test-markers.py" "$@"
}

# A production server may reach Done after the recipe listener caught a mapping
# error and retained its old registry. Require real non-empty datapack publication.
machine_recipe_datapacks_loaded() {
  if grep -Eq 'Cannot enumerate datapack recipe/blacklist layers:|Recipe definitions were not replaced|Machine recipe reload aborted|Recipe registry unavailable; discovered blacklist' "$@" 2>/dev/null; then
    return 1
  fi
  grep -Eq 'Recipe reload published: [1-9][0-9]* machine JSON recipes, [0-9]+ blacklist rules, [0-9]+ warnings' "$@" 2>/dev/null
}
