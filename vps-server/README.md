# Nirapod Family Lite — Ubuntu VPS Backend

Lightweight **Node.js Fastify + SQLite (WAL) + `coturn`** server sized for a **1 vCPU / 2 GB RAM / 80 GB SSD / 1 TB bandwidth** Ubuntu VPS serving ~70 users (Parent + Child APKs).

## 1. Quick Deploy (Run via SSH on Your VPS)

Upload the `vps-server/` folder to `/opt/nirapod/vps-server` (for example with `scp`), then run:

```bash
cd /opt/nirapod/vps-server
sudo bash deploy/setup-ubuntu.sh ivps72.allserverdns.com 141.229.76.79 your-email@example.com
```

Verify the server is live:

```bash
curl https://ivps72.allserverdns.com/health
sudo systemctl status nirapod-api
sudo systemctl status coturn
```

> **Security Note:** Rotate your VPS root and control panel passwords after setup, and never copy `.env` or server secrets into either Android APK.

## 2. Generate, List, and Revoke License Keys

Keys are generated in `NRPD-XXXX-XXXX-XXXX` format. Only SHA-256 hashes are stored in SQLite.

```bash
cd /opt/nirapod/vps-server

# Generate 10 annual keys (up to 3 child devices each)
sudo -u nirapod npm run license:generate -- --plan="Annual Family" --days=365 --devices=3 --count=10

# Generate 5 monthly keys (up to 2 child devices each)
sudo -u nirapod npm run license:generate -- --plan="Monthly Lite" --days=30 --devices=2 --count=5

# List keys and redemption status
sudo -u nirapod npm run license:list

# Revoke a specific key
sudo -u nirapod npm run license:revoke -- --key=NRPD-XXXX-XXXX-XXXX
```

## 3. Android Parent App Connection

The **Nirapod Family Lite Parent App** defaults to `https://ivps72.allserverdns.com` and connects over:
- HTTPS REST API: `https://ivps72.allserverdns.com/api/v1/*`
- WSS Signaling: `wss://ivps72.allserverdns.com/ws/signal?token=<jwt>`

## 4. Child App API Endpoints (Ready for Next Build)

- `POST /api/v1/pairing/claim` — Redeems a 6-digit pairing code and returns a scoped `deviceToken`.
- `GET /api/v1/child/policy` — Fetches current `antiUninstallEnabled`, `pinConfigured`, and `locationIntervalSec`.
- `POST /api/v1/child/heartbeat` — Reports battery %, charging, signal, and Device Admin state.
- `POST /api/v1/child/location` — Saves GPS point and pushes live `location.update` to the parent WebSocket.
- `POST /api/v1/child/guard/verify-pin` — Rate-limited Child protection PIN verification.
- `POST /api/v1/child/guard/verify-unlock` — Consumes a one-time emergency unlock code.
- `WS /ws/signal?token=<deviceToken>` — Sends `webrtc.answer`, `webrtc.ice`, `audio.level`, and `stream.ended`.

## 5. Renewing Let's Encrypt Certificates

Add a monthly cron or rely on `certbot.timer` (`systemctl status certbot.timer`). Reload `nginx` and `coturn` after renewal.
