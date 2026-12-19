#!/usr/bin/env bash
set -Eeuo pipefail

startup_timeout="${CLIENT_STARTUP_TIMEOUT:-480}"
stability_seconds="${CLIENT_STABILITY_SECONDS:-20}"
runtime_profile="${CLIENT_RUNTIME_PROFILE:-jei}"
case "$runtime_profile" in
  jei) expected_viewer=jei ;;
  rei) expected_viewer=roughlyenoughitems ;;
  emi) expected_viewer=emi ;;
  *)
    echo "CLIENT_RUNTIME_PROFILE must be jei, rei, or emi (got $runtime_profile)." >&2
    exit 2
    ;;
esac
script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
repo_root="$(cd "${script_dir}/.." && pwd -P)"
target="${STONECUTTER_TARGET:-}"
generation="${BUILD_GENERATION:-}"

if [[ -z "$target" ]]; then
  echo "STONECUTTER_TARGET is required for client smoke tests." >&2
  exit 2
fi

if [[ -z "$generation" ]]; then
  generation="$({
    REPO_ROOT="$repo_root" TARGET_ID="$target" python3 - <<'PY'
import os
import sys
from pathlib import Path
root = Path(os.environ["REPO_ROOT"])
sys.path.insert(0, str(root / "scripts"))
from source_layout import load_properties, target_layout
print(target_layout(os.environ["TARGET_ID"], load_properties()).generation)
PY
  })"
fi

build_root="${repo_root}/builds/${generation}"
target_config="${repo_root}/build-config/targets.properties"
common_config="${repo_root}/build-config/common.properties"
run_dir="${repo_root}/run-client-smoke/${generation}/${target}/${runtime_profile}"
client_log="${CLIENT_LOG_FILE:-${repo_root}/ci-client-${generation}-${target}-${runtime_profile}.log}"
latest_log="${run_dir}/logs/latest.log"
debug_log="${run_dir}/logs/debug.log"
client_pid=""

if [[ ! -x "${build_root}/gradlew" || ! -f "$target_config" ]]; then
  echo "Incomplete ${generation} build root: ${build_root}" >&2
  exit 2
fi
if ! command -v xvfb-run >/dev/null 2>&1; then
  echo "xvfb-run is required for the client smoke test." >&2
  exit 2
fi

source "${script_dir}/ci-smoke-common.sh"

show_tail() {
  echo "--- ${client_log} (last 200 lines) ---"
  tail -n 200 "$client_log" 2>/dev/null || true
  if [[ -f "$latest_log" ]]; then
    echo "--- ${latest_log} (last 200 lines) ---"
    tail -n 200 "$latest_log" 2>/dev/null || true
  fi
  if [[ -f "$debug_log" && "$target" == *-forge ]]; then
    echo "--- ${debug_log} (last 100 lines) ---"
    tail -n 100 "$debug_log" 2>/dev/null || true
  fi
}

# Loader-authored evidence only: do not count Gradle coordinates, JAR discovery,
# strings in stack traces or the name of a viewer's compatibility library.
loaded_recipe_viewers() {
  local loader="${target##*-}"
  awk -v loader="$loader" '
    FNR == 1 { list = "" }
    {
      line = $0
      # Captured console output can still contain terminal coloring from the game.
      gsub(/\033\[[0-9;]*m/, "", line)
      sub(/\r$/, "", line)
    }
    loader == "fabric" && line ~ /\[main\/INFO\](:| \(FabricLoader\)) Loading [0-9]+ mods:$/ {
      list = "fabric"
      next
    }
    loader == "neoforge" && line ~ /^[[:space:]]*Mod List:$/ {
      list = "neoforge"
      next
    }
    list == "fabric" &&
        match(line, /^[[:blank:]]+[-|\\]+[[:blank:]]+(jei|roughlyenoughitems|emi)[[:blank:]]+[^[:blank:]]/) {
      id = substr(line, RSTART, RLENGTH)
      sub(/^[[:blank:]]+[-|\\]+[[:blank:]]+/, "", id)
      sub(/[[:blank:]].*$/, "", id)
      print id
    }
    list == "neoforge" && line ~ /^[[:blank:]]+[^[:space:]].*[[:blank:]]\((jei|roughlyenoughitems|emi)\)$/ {
      id = line
      sub(/^.*\(/, "", id)
      sub(/\)$/, "", id)
      print id
    }
    loader == "forge" &&
        line ~ /FMLModContainer\/LOADING\]: Loaded mod instance (jei|roughlyenoughitems|emi) of type / {
      id = line
      sub(/^.*Loaded mod instance /, "", id)
      sub(/[[:blank:]].*$/, "", id)
      print id
    }
    list != "" && line !~ /^[[:space:]]/ && line != "" { list = "" }
  ' "$@" | sort -u
}

cleanup() {
  terminate_smoke_process_group "${client_pid:-}"
}
trap cleanup EXIT

java_version="$(read_target_property java.version)"
mod_version="$(read_property_file "$common_config" "common.mod.version")"
expected_buildcraft_version="${mod_version}+${target//-/+}"
if [[ -z "$mod_version" ]]; then
  echo "Missing BuildCraft mod version metadata." >&2
  exit 2
fi
# Check the game toolchain exists, then launch the Gradle wrapper on its own JDK.
select_java_home "$java_version" >/dev/null
java_home="$(select_gradle_java_home "$build_root")"
mkdir -p "$run_dir" "$(dirname "$client_log")"
rm -f "$latest_log" "$debug_log"
: > "$client_log"

# Minecraft 26.3 switched to SDL3/RenderPearl. Under Xvfb its OpenGL context
# requests a GLX visual that Mesa's virtual display does not expose. Provide
# Mesa Lavapipe's real Vulkan WSI/device instead of skipping the client smoke.
# Earlier targets retain their existing OpenGL setup and environment.
if [[ "$target" == "26.3-neoforge" || "$target" == "26.3-fabric" || "$target" == "26.4-neoforge" || "$target" == "26.4-fabric" || "$target" == "26.4.1-neoforge" || "$target" == "26.4.1-fabric" ]]; then
  lavapipe_icd=""
  for candidate in /usr/share/vulkan/icd.d/lvp_icd.x86_64.json /usr/share/vulkan/icd.d/lvp_icd.json; do
    if [[ -f "$candidate" ]]; then
      lavapipe_icd="$candidate"
      break
    fi
  done
  if [[ -z "$lavapipe_icd" ]]; then
    echo "Minecraft 26.3 needs the Mesa Lavapipe Vulkan ICD (mesa-vulkan-drivers)." >&2
    exit 2
  fi
  export VK_DRIVER_FILES="$lavapipe_icd"
  export VK_ICD_FILENAMES="$lavapipe_icd"
  export SDL_VIDEO_DRIVER=x11
  if [[ "$target" == 26.4-* || "$target" == 26.4.1-* ]]; then
    # 26.4 RenderPearl skips CPU devices unless explicitly permitted.
    export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-Drenderpearl.vulkan.allowcpudevice=true"
  fi
  export LIBGL_ALWAYS_SOFTWARE=1
  echo "Minecraft 26.3: using Mesa Lavapipe Vulkan ICD $lavapipe_icd"

  if command -v vulkaninfo >/dev/null 2>&1; then
    vulkan_probe="$(mktemp)"
    if ! xvfb-run -a -s '-screen 0 1280x720x24' vulkaninfo > "$vulkan_probe" 2>&1; then
      echo "Lavapipe failed to initialize under Xvfb:" >&2
      tail -n 60 "$vulkan_probe" >&2
      rm -f "$vulkan_probe"
      exit 2
    fi
    for extension in VK_KHR_surface VK_KHR_xcb_surface VK_KHR_swapchain; do
      if ! grep -Fq "$extension" "$vulkan_probe"; then
        echo "Lavapipe is missing required Vulkan extension: $extension" >&2
        tail -n 60 "$vulkan_probe" >&2
        rm -f "$vulkan_probe"
        exit 2
      fi
    done
    rm -f "$vulkan_probe"
    echo "Lavapipe Vulkan display/swapchain extensions: OK"
  fi
fi

# Each profile isolates a single recipe viewer while exercising BuildCraft's
# model bake, texture stitching and client classloading.
echo "Starting client smoke ${generation}/${target} (profile=${runtime_profile}, timeout=${startup_timeout}s)."
(
  cd "$build_root"
  export JAVA_HOME="$java_home"
  export PATH="$JAVA_HOME/bin:$PATH"
  exec setsid xvfb-run -a -s '-screen 0 1280x720x24' \
    ./gradlew --no-daemon --console=plain --stacktrace \
    -Pci_client_smoke=true -Pci_runtime_profile="${runtime_profile}" \
    -Precipe_viewer_mod="${runtime_profile}" ":${target}:runClient"
) > "$client_log" 2>&1 &
client_pid=$!

ready_regex='Created: .*minecraft:textures/atlas/blocks\.png-atlas|minecraft:textures/atlas/blocks\.png-atlas'
fatal_regex='Mod loading has failed|Loading errors encountered|Exception caught during firing event|A fatal error has been detected|UnsupportedClassVersionError|NoClassDefFoundError|ExceptionInInitializerError|ReportedException: Rendering|Caught exception from BuildCraft|Crash report saved to|Could not execute entrypoint stage|Failed to create mod instance|Failed to register automatic subscribers|Caught exception during event .*dispatch for modid|[Mm]ixin (apply|transformation).*failed|LanguageAdapterException|Failed to initialize (the )?(REI|EMI|Roughly Enough Items)([^[:alnum:]_]|$)|Errors? during (REI|EMI|Roughly Enough Items).{0,4} initialization'
resource_regex='(Missing model for variant|Failed to load model|Unable to load model|Using missing texture, unable to load).*(buildcraft)|buildcraft.*(Missing model for variant|Failed to load model|Unable to load model|Using missing texture, unable to load)|Invalid path in pack: buildcraft'
deadline=$((SECONDS + startup_timeout))
ready_at=-1
atlas_ready=0
viewer_ready=0
bcce_ready=0
resource_error_seen=0

while (( SECONDS < deadline )); do
  logs=("$client_log")
  [[ -f "$latest_log" ]] && logs+=("$latest_log")
  # Legacy Forge logs the successfully constructed mod instance at TRACE.
  viewer_logs=("${logs[@]}")
  [[ "$target" == *-forge && -f "$debug_log" ]] && viewer_logs+=("$debug_log")

  if grep -Eiq "$fatal_regex" "${logs[@]}" 2>/dev/null; then
    echo "Client reported a fatal startup/render error."
    show_tail
    exit 1
  fi
  # In 26.3 both rendering backends failing means startup is impossible. Fail
  # immediately rather than waiting the entire client startup timeout.
  if [[ "$target" == "26.3-neoforge" || "$target" == "26.3-fabric" || "$target" == "26.4-neoforge" || "$target" == "26.4-fabric" || "$target" == "26.4.1-neoforge" || "$target" == "26.4.1-fabric" ]] \
      && grep -Eiq 'Failed to create backend OpenGL' "${logs[@]}" 2>/dev/null \
      && grep -Eiq 'Failed to create backend Vulkan' "${logs[@]}" 2>/dev/null; then
    echo "Minecraft 26.3 has no usable OpenGL or Vulkan rendering backend."
    show_tail
    exit 1
  fi
  if grep -Eiq "$resource_regex" "${logs[@]}" 2>/dev/null; then
    if (( resource_error_seen == 0 )); then
      echo "Client reported a BuildCraft resource/model error; collecting the rest of the reload before failing."
    fi
    resource_error_seen=1
  fi

  viewers="$(loaded_recipe_viewers "${viewer_logs[@]}")"
  while IFS= read -r viewer; do
    [[ -z "$viewer" ]] && continue
    if [[ "$viewer" != "$expected_viewer" ]]; then
      echo "Client loaded unexpected recipe viewer '$viewer' in the $runtime_profile smoke (expected only '$expected_viewer')."
      show_tail
      exit 1
    fi
    if (( viewer_ready == 0 )); then
      echo "Recipe viewer verified by the mod loader: $expected_viewer."
      viewer_ready=1
    fi
  done <<< "$viewers"

  if (( bcce_ready == 0 )) && buildcraft_startup_banner_matches "$mod_version" "$expected_buildcraft_version" "${logs[@]}"; then
    bcce_ready=1
    echo "BuildCraft startup version verified: $expected_buildcraft_version."
  fi

  if (( atlas_ready == 0 )) && grep -Eiq "$ready_regex" "${logs[@]}" 2>/dev/null; then
    atlas_ready=1
    echo "Client completed block-atlas creation."
  fi

  if ! kill -0 "$client_pid" 2>/dev/null; then
    set +e
    wait "$client_pid"
    status=$?
    set -e
    echo "Client process exited before smoke completion (status $status)."
    show_tail
    exit 1
  fi

  if (( ready_at < 0 && atlas_ready && viewer_ready && bcce_ready )); then
    ready_at=$SECONDS
    echo "Client and recipe viewer are ready; observing ${stability_seconds}s for late client errors."
  fi

  if (( ready_at >= 0 && SECONDS - ready_at >= stability_seconds )); then
    if (( resource_error_seen != 0 )); then
      echo "Client completed model/atlas startup but BuildCraft resource/model errors were detected."
      show_tail
      exit 1
    fi
    echo "Client smoke reached model/atlas-ready state with $expected_viewer and remained stable."
    exit 0
  fi

  sleep 3
done

if (( viewer_ready == 0 )); then
  echo "No loader evidence for the expected recipe viewer '$expected_viewer' within ${startup_timeout}s."
fi
if (( bcce_ready == 0 )); then
  echo "Client did not report BuildCraft startup version $mod_version or $expected_buildcraft_version."
fi
if (( atlas_ready == 0 )); then
  echo "Client did not finish model/atlas startup within ${startup_timeout}s."
elif (( viewer_ready && bcce_ready )); then
  echo "Client did not complete the stability window within ${startup_timeout}s."
fi
show_tail
exit 1
