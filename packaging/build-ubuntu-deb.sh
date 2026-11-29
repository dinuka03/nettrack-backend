#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
APP_VERSION="${1:-1.0.0}"
DEST_DIR="${2:-${REPO_ROOT}/dist/ubuntu}"
JAR_PATH="${REPO_ROOT}/target/nettrack-backend-0.0.1-SNAPSHOT.jar"

if [[ ! -f "${JAR_PATH}" ]]; then
  echo "ERROR: Packaged JAR not found at ${JAR_PATH}. Run 'mvn clean package' first." >&2
  exit 1
fi

INPUT_DIR="${REPO_ROOT}/target/jpackage-input"
rm -rf "${INPUT_DIR}"
mkdir -p "${INPUT_DIR}" "${DEST_DIR}"
cp "${JAR_PATH}" "${INPUT_DIR}/"
cp "${SCRIPT_DIR}/ubuntu/nettrack-add-desktop-shortcut.sh" "${INPUT_DIR}/"
chmod +x "${INPUT_DIR}/nettrack-add-desktop-shortcut.sh"

jpackage \
  --type deb \
  --name NetTrack \
  --app-version "${APP_VERSION}" \
  --vendor "NetTrack" \
  --description "NetTrack Network Bandwidth Monitor" \
  --input "${INPUT_DIR}" \
  --main-jar "nettrack-backend-0.0.1-SNAPSHOT.jar" \
  --dest "${DEST_DIR}" \
  --linux-package-name nettrack \
  --linux-shortcut \
  --linux-menu-group "Network" \
  --linux-app-category "Network" \
  --java-options "-Dnettrack.desktop.enabled=true" \
  --java-options "-Dnettrack.monitoring.enabled=true" \
  --java-options "-Djava.awt.headless=false"

echo "Ubuntu .deb package created under: ${DEST_DIR}"
echo "To add a Desktop shortcut for the signed-in user after installing:"
echo "  /opt/nettrack/lib/app/nettrack-add-desktop-shortcut.sh"
