#!/usr/bin/env bash
# Launch every dist jar in a production client and record a third-person cape shot.
# Uses portablemc with the Fabric, Forge, and NeoForge installers. Fabric API comes from Modrinth.
# Does not publish.
set -u
cd "$(dirname "$0")/.."
ROOT="$(pwd)"
export PATH="${HOME}/.local/bin:${PATH}"

DIST="${ROOT}/dist"
MAIN="${ROOT}/build/prod-smoke/main"
SHOTS="${ROOT}/docs/prod-smoke"
REPORT="${ROOT}/docs/PROD-SMOKE.md"
MATRIX="${SMOKE_MATRIX:-${ROOT}/build/prod-smoke/matrix.tsv}"
mkdir -p "${MAIN}" "${SHOTS}" "${ROOT}/build/prod-smoke/runs"

resolve_java_bin() {
  local major="$1"
  local env_name="JAVA_HOME_${major}"
  local explicit="${!env_name:-}"
  if [[ -n "${explicit}" ]]; then
    if [[ -x "${explicit}/bin/java" ]]; then
      echo "${explicit}/bin/java"
      return 0
    fi
    echo "error: ${env_name} is set to '${explicit}', but ${explicit}/bin/java is missing or not executable" >&2
    return 1
  fi
  local candidates=()
  if [[ "${major}" == "21" ]]; then
    [[ -n "${JAVA_HOME_GAME:-}" ]] && candidates+=("${JAVA_HOME_GAME}")
    candidates+=("/usr/lib/jvm/java-21-openjdk-amd64" "/usr/lib/jvm/temurin-21-jdk-amd64")
  elif [[ "${major}" == "25" ]]; then
    candidates+=("/opt/jdk25" "/usr/lib/jvm/java-25-openjdk-amd64" "/usr/lib/jvm/temurin-25-jdk-amd64")
  fi
  local gradle_jdks="${GRADLE_USER_HOME:-${HOME}/.gradle}/jdks"
  if [[ -d "${gradle_jdks}" ]]; then
    local jdk_dir
    for jdk_dir in "${gradle_jdks}"/*; do
      [[ -x "${jdk_dir}/bin/java" ]] && candidates+=("${jdk_dir}")
    done
  fi
  local home ver_major
  for home in "${candidates[@]}"; do
    [[ -x "${home}/bin/java" ]] || continue
    ver_major="$("${home}/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -1)"
    if [[ "${ver_major}" == "${major}" ]]; then
      echo "${home}/bin/java"
      return 0
    fi
  done
  echo "error: Java ${major} runtime not found; set ${env_name} to a Java ${major} home" >&2
  return 1
}

if [[ -z "${SMOKE_MATRIX:-}" ]]; then
  gradle_java_home="${JAVA_HOME:-}"
  if gradle_java_25="$(resolve_java_bin 25 2>/dev/null)"; then
    gradle_java_home="$(dirname "$(dirname "${gradle_java_25}")")"
  fi
  if ! JAVA_HOME="${gradle_java_home}" ./gradlew --no-daemon -q exportSmokeMatrix -PsmokeMatrixOut="${MATRIX}" >/dev/null; then
    echo "error: failed to export smoke matrix from Gradle" >&2
    exit 1
  fi
fi
if [[ ! -s "${MATRIX}" ]]; then
  echo "error: smoke matrix file is missing or empty: ${MATRIX}" >&2
  exit 1
fi

declare -A MATRIX_JAVA=()
declare -A MATRIX_INSTALLER=()
declare -A MATRIX_FABRIC_API=()
declare -A MATRIX_UNOBFUSCATED=()
while IFS=$'\t' read -r m_loader m_mc m_java m_installer m_fabric_api m_unobfuscated; do
  [[ -z "${m_loader}" || "${m_loader}" == "loader" || "${m_loader}" == \#* ]] && continue
  m_id="${m_loader}-${m_mc}"
  MATRIX_JAVA["${m_id}"]="${m_java}"
  MATRIX_INSTALLER["${m_id}"]="${m_installer}"
  MATRIX_FABRIC_API["${m_id}"]="${m_fabric_api}"
  MATRIX_UNOBFUSCATED["${m_id}"]="${m_unobfuscated}"
done < "${MATRIX}"

fetch_fabric_api() {
  local mc="$1" preferred="$2" dest="$3"
  local query
  query="$(python3 -c 'import urllib.parse,sys; print(urllib.parse.quote(sys.argv[1]))' "[\"${mc}\"]")"
  local body
  body="$(curl -fsSL -A "QuarkOS-Capes/1.0.0 (prod-smoke)" \
    "https://api.modrinth.com/v2/project/fabric-api/version?game_versions=${query}&loaders=%5B%22fabric%22%5D")" \
    || return 1
  python3 -c '
import json, sys, urllib.request
versions = json.loads(sys.argv[1])
preferred = sys.argv[2]
dest = sys.argv[3]
def primary(version):
    for f in version.get("files", []):
        if f.get("primary") and f.get("filename", "").endswith(".jar"):
            return f
    for f in version.get("files", []):
        if f.get("filename", "").endswith(".jar"):
            return f
    return None
chosen = None
for version in versions:
    if version.get("version_number") == preferred:
        chosen = version
        break
if chosen is None and versions:
    chosen = versions[0]
if chosen is None:
    sys.exit(2)
file = primary(chosen)
if file is None:
    sys.exit(3)
opener = urllib.request.build_opener()
opener.addheaders = [("User-Agent", "QuarkOS-Capes/1.0.0 (prod-smoke)")]
urllib.request.install_opener(opener)
urllib.request.urlretrieve(file["url"], dest)
print(chosen.get("version_number", ""))
' "${body}" "${preferred}" "${dest}"
}

rows="${ROOT}/build/prod-smoke/rows.tsv"
if [[ $# -eq 0 || ! -s "${rows}" ]]; then
  : > "${rows}"
fi

write_report() {
  {
    echo "# Production smoke"
    echo
    echo "Each \`dist/\` jar was launched with [portablemc](https://github.com/mindstorm38/portablemc) and the real Fabric, Forge, or NeoForge installer (Java 21 for 1.20.1–1.21.11; Java 25 for Fabric 26.3). Fabric API was downloaded from Modrinth. Forge and NeoForge have no extra required mod; Cloth Config is inside the jars that need it. The client loads a flat creative world, wears the bundled cloak, and saves a third-person shot. Nothing is published."
    echo
    echo "| Result | Loader | Minecraft | Installer | Modrinth deps | Screenshot |"
    echo "| --- | --- | --- | --- | --- | --- |"
    if [[ -s "${rows}" ]]; then
      sort -t $'\t' -k2,2 -k3,3V "${rows}" | while IFS=$'\t' read -r result loader mc installer deps shot; do
        echo "| ${result} | ${loader} | ${mc} | \`${installer}\` | ${deps} | ${shot} |"
      done
    fi
    echo
    echo "A pass needs the log line \`quarkos_capes prod smoke ok\` and a screenshot larger than 1000 bytes."
  } > "${REPORT}"
}

shopt -s nullglob
jars=("${DIST}"/quarkos-capes-*.jar)
if [[ ${#jars[@]} -eq 0 ]]; then
  echo "no jars in dist/. Run scripts/release.sh first." >&2
  exit 1
fi
if [[ $# -gt 0 ]]; then
  filtered=()
  for jar in "${jars[@]}"; do
    for want in "$@"; do
      if [[ "$(basename "${jar}")" == *"+${want}.jar" ]]; then
        filtered+=("${jar}")
      fi
    done
  done
  jars=("${filtered[@]}")
fi
if [[ ${#jars[@]} -eq 0 ]]; then
  echo "no dist jar matched: $*" >&2
  exit 1
fi

for jar in "${jars[@]}"; do
  base="$(basename "${jar}")"
  rest="${base#quarkos-capes-}"
  rest="${rest%.jar}"
  coord="${rest#*+}"
  loader="${coord%%-*}"
  mc="${coord#*-}"
  id="${loader}-${mc}"
  if [[ -z "${MATRIX_INSTALLER[${id}]+x}" ]]; then
    echo "error: no smoke matrix entry for dist jar '${base}' (target '${id}')" >&2
    exit 1
  fi
  if ! resolve_java_bin "${MATRIX_JAVA[${id}]}" >/dev/null; then
    echo "error: missing required Java ${MATRIX_JAVA[${id}]} runtime for '${id}'" >&2
    exit 1
  fi
done

if ! command -v portablemc >/dev/null 2>&1; then
  python3 -m pip install --user portablemc
fi

failures=0
if [[ $# -gt 0 && -s "${rows}" ]]; then
  kept="${rows}.kept"
  : > "${kept}"
  while IFS= read -r line; do
    [[ -z "${line}" ]] && continue
    loader="${line#*$'\t'}"
    loader="${loader%%$'\t'*}"
    mc="${line#*$'\t'}"
    mc="${mc#*$'\t'}"
    mc="${mc%%$'\t'*}"
    drop=0
    for want in "$@"; do
      if [[ "${loader}-${mc}" == "${want}" ]]; then
        drop=1
      fi
    done
    if [[ "${drop}" -eq 0 ]]; then
      printf '%s\n' "${line}" >> "${kept}"
    fi
  done < "${rows}"
  mv "${kept}" "${rows}"
fi
for jar in "${jars[@]}"; do
  base="$(basename "${jar}")"
  # quarkos-capes-1.0.0+fabric-1.21.11.jar
  rest="${base#quarkos-capes-}"
  rest="${rest%.jar}"
  coord="${rest#*+}"
  loader="${coord%%-*}"
  mc="${coord#*-}"
  id="${loader}-${mc}"
  java_major="${MATRIX_JAVA[${id}]}"
  installer="${MATRIX_INSTALLER[${id}]}"
  fabric_api="${MATRIX_FABRIC_API[${id}]}"
  unobfuscated="${MATRIX_UNOBFUSCATED[${id}]}"
  java_bin="$(resolve_java_bin "${java_major}")"
  run="${ROOT}/build/prod-smoke/runs/${id}"
  rm -rf "${run}"
  mkdir -p "${run}/mods" "${run}/logs"
  cp "${jar}" "${run}/mods/"
  deps="none"
  result="fail"
  shot_cell="—"
  reason=""
  if [[ -z "${installer}" ]]; then
    reason="no installer mapping"
  elif [[ "${loader}" == "fabric" ]]; then
    if [[ -z "${fabric_api}" || "${fabric_api}" == "-" ]]; then
      reason="missing deps.fabric_api in smoke matrix"
    elif api_version="$(fetch_fabric_api "${mc}" "${fabric_api}" "${run}/mods/fabric-api.jar")"; then
      deps="fabric-api ${api_version}"
    else
      reason="Modrinth fabric-api download failed"
    fi
  fi
  png="${SHOTS}/${id}.png"
  rm -f "${png}" "${png}.trace"
  log="${run}/client.log"
  if [[ -z "${reason}" ]]; then
    gl_env=()
    if [[ "${unobfuscated}" != "true" ]]; then
      gl_env=(env LIBGL_ALWAYS_SOFTWARE=1 MESA_GL_VERSION_OVERRIDE=3.3)
    fi
    set +e
    xvfb-run -a --server-args="-screen 0 1280x720x24" \
      ${gl_env[@]+"${gl_env[@]}"} \
      timeout 1200 portablemc \
        --main-dir "${MAIN}" \
        start "${installer}" \
        --mc-dir "${run}" \
        --jvm "${java_bin}" \
        --username CapeSmoke \
        --resolution 1280x720 \
        --disable-chat \
        --disable-multiplayer \
        --jvm-arg="-Dquarkos_capes.prodSmoke=true,-Dquarkos_capes.prodSmokeShot=${png},-Dquarkos_capes.width=1280,-Dquarkos_capes.height=720,-Xms512m,-Xmx2G" \
        > "${log}" 2>&1
    code=$?
    set -e
    game_log="${run}/logs/latest.log"
    if { grep -q "quarkos_capes prod smoke ok" "${log}" || grep -q "quarkos_capes prod smoke ok" "${game_log}"; } \
        && [[ -f "${png}" ]] && [[ "$(stat -c%s "${png}")" -gt 1000 ]]; then
      result="pass"
      shot_cell="[docs/prod-smoke/${id}.png](prod-smoke/${id}.png)"
    else
      reason="exit ${code}"
      if grep -q "quarkos_capes prod smoke fail" "${log}" "${game_log}"; then
        reason="$(grep "quarkos_capes prod smoke fail" "${log}" "${game_log}" | tail -1)"
      elif [[ -f "${png}.trace" ]]; then
        reason="$(tail -1 "${png}.trace")"
      fi
      failures=$((failures + 1))
    fi
  else
    failures=$((failures + 1))
    echo "${reason}" > "${log}"
  fi
  printf '%s\t%s\t%s\t%s\t%s\t%s\n' "${result}" "${loader}" "${mc}" "${installer:-—}" "${deps}" "${shot_cell}" >> "${rows}"
  rm -f "${png}.trace"
  if [[ "${result}" != "pass" ]]; then
    echo "FAIL ${id}: ${reason}" >&2
  else
    echo "PASS ${id}"
  fi
  write_report
done

write_report
echo "wrote ${REPORT} (${failures} failed)"
exit "${failures}"
