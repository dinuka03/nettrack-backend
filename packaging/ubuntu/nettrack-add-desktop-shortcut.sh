#!/usr/bin/env bash
set -euo pipefail

DESKTOP_DIR="${XDG_DESKTOP_DIR:-}"
if [[ -z "${DESKTOP_DIR}" && -f "${HOME}/.config/user-dirs.dirs" ]]; then
  # shellcheck disable=SC1091
  source "${HOME}/.config/user-dirs.dirs" || true
  DESKTOP_DIR="${XDG_DESKTOP_DIR:-}"
fi
DESKTOP_DIR="${DESKTOP_DIR:-${HOME}/Desktop}"

mkdir -p "${DESKTOP_DIR}"

SOURCE_DESKTOP=""
for candidate in \
  "/usr/share/applications/nettrack-NetTrack.desktop" \
  "/usr/share/applications/NetTrack.desktop" \
  "/opt/nettrack/lib/nettrack-NetTrack.desktop"; do
  if [[ -f "${candidate}" ]]; then
    SOURCE_DESKTOP="${candidate}"
    break
  fi
done

TARGET_DESKTOP="${DESKTOP_DIR}/NetTrack.desktop"
if [[ -n "${SOURCE_DESKTOP}" ]]; then
  cp "${SOURCE_DESKTOP}" "${TARGET_DESKTOP}"
else
  cat > "${TARGET_DESKTOP}" <<'EOF'
[Desktop Entry]
Name=NetTrack
Comment=NetTrack Network Bandwidth Monitor
Exec=/opt/nettrack/bin/NetTrack
Terminal=false
Type=Application
Categories=Network;
StartupNotify=true
EOF
fi

chmod +x "${TARGET_DESKTOP}"
if command -v gio >/dev/null 2>&1; then
  gio set "${TARGET_DESKTOP}" metadata::trusted true || true
fi

echo "Created Desktop shortcut at ${TARGET_DESKTOP}"
echo "If Ubuntu displays 'Allow Launching' on right-click, select 'Allow Launching' once."
