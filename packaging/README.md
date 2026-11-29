# NetTrack Desktop Packaging

Both Windows (`.exe`) and Ubuntu (`.deb`) installers bundle the Spring Boot + React
production JAR with a JDK 21 runtime using `jpackage`.

## Desktop Launcher Behavior

When started from the desktop shortcut or Applications/Start Menu:
- Checks `http://localhost:8080/api/network/current`. If NetTrack is already running, opens the existing dashboard in the default browser and exits without starting a duplicate server.
- Stores SQLite history in a per-user directory that survives app updates:
  - **Windows:** `%LOCALAPPDATA%\NetTrack\nettrack.db`
  - **Ubuntu:** `${XDG_DATA_HOME:-~/.local/share}/NetTrack/nettrack.db`
- Opens `http://localhost:8080` in the default browser once ready.
- Provides **Open NetTrack Dashboard** and **Quit NetTrack** via the system tray (or a minimal control window if the desktop environment has no tray).

## Building the Windows Installer (`.exe`)

Requires JDK 21 (`jpackage`) and WiX Toolset 3.x on `PATH`:

```powershell
# 1. Build frontend
npm.cmd --prefix ..\nettrack-frontend ci
npm.cmd --prefix ..\nettrack-frontend run build

# 2. Build Spring Boot JAR
mvn clean package

# 3. Build per-user .exe installer
.\packaging\build-windows-installer.ps1 -DestDir D:\My\NetTrack\dist\windows
```

Output: `D:\My\NetTrack\dist\windows\NetTrack-1.0.0.exe`

## Building the Ubuntu Package (`.deb`)

Run on an Ubuntu host with JDK 21 (`jpackage`), `dpkg-deb`, and `fakeroot`:

```bash
# 1. Build frontend
npm --prefix ../nettrack-frontend ci
npm --prefix ../nettrack-frontend run build

# 2. Build Spring Boot JAR
mvn clean package

# 3. Build .deb package
./packaging/build-ubuntu-deb.sh 1.0.0 ../dist/ubuntu

# 4. Install
sudo apt install ./dist/ubuntu/nettrack_1.0.0_amd64.deb

# 5. Optional: Add Desktop shortcut for the signed-in user
/opt/nettrack/lib/app/nettrack-add-desktop-shortcut.sh
```

If Ubuntu GNOME shows a non-executable `.desktop` icon on the Desktop, right-click `NetTrack.desktop` and choose **Allow Launching**.
