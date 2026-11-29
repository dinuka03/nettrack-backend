# NetTrack Backend

Spring Boot backend for NetTrack — monitors `/proc/net/dev` (`wlp3s0` on Ubuntu), persists completed interval deltas to SQLite, exposes REST endpoints (`/api/network/current`, `/api/network/history`, `/api/network/summary`), and bundles the built React frontend into a single runnable JAR.

## Build the Runnable JAR (Backend + Frontend)

From the parent workspace directory containing both `nettrack-frontend` and `nettrack-backend`:

1. Build the frontend production bundle:
   ```bash
   cd nettrack-frontend
   npm ci
   npm test
   npm run build
   ```
2. Build the backend JAR (automatically bundles `../nettrack-frontend/dist` into `static/`):
   ```bash
   cd ../nettrack-backend
   mvn clean package
   ```

The runnable JAR is created at:

```text
nettrack-backend/target/nettrack-backend-0.0.1-SNAPSHOT.jar
```

## SQLite Database

By default, the application uses:

```text
data/nettrack.db
```

relative to the working directory where `java -jar` is launched (configured via `spring.datasource.url=jdbc:sqlite:data/nettrack.db`). Parent directories are created automatically on startup. Override the database path with `--spring.datasource.url=jdbc:sqlite:/path/to/nettrack.db`.

## Run in Production (Ubuntu)

Start the packaged application on one local origin (`http://localhost:8080`):

```bash
java -jar nettrack-backend/target/nettrack-backend-0.0.1-SNAPSHOT.jar
```

Then open `http://localhost:8080` in your browser. Periodic `wlp3s0` sampling is enabled by default (`nettrack.monitoring.enabled=true`). Optionally override the reporting timezone with `--nettrack.reporting.timezone=Asia/Colombo`.

## Run on Windows (Sampling Disabled)

Windows does not expose `/proc/net/dev`, so disable Linux sampling and point to a temporary SQLite file for local verification:

```powershell
java -jar nettrack-backend/target/nettrack-backend-0.0.1-SNAPSHOT.jar --nettrack.monitoring.enabled=false --spring.datasource.url=jdbc:sqlite:$env:TEMP\nettrack-test.db
```
