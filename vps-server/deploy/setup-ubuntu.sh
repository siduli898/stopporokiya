#!/usr/bin/env bash
set -euo pipefail

# Nirapod Family Lite — Automated Ubuntu 22.04/24.04 VPS Setup Script
# Run directly on your VPS via SSH:
#   sudo bash deploy/setup-ubuntu.sh 141.229.76.79.nip.io 141.229.76.79 you@example.com

DOMAIN="${1:-141.229.76.79.nip.io}"
PUBLIC_IP="${2:-141.229.76.79}"
CERT_EMAIL="${3:-admin@${DOMAIN}}"
APP_DIR="/opt/nirapod/vps-server"

if [[ "$(id -u)" -ne 0 ]]; then
  echo "Please run as root (sudo bash deploy/setup-ubuntu.sh ...)"
  exit 1
fi

echo "==> Installing system packages (Nginx, Certbot, coturn, UFW, build tools)..."
apt-get update -y
apt-get install -y curl ca-certificates gnupg nginx certbot python3-certbot-nginx coturn ufw build-essential python3 sqlite3

if ! command -v node >/dev/null 2>&1 || [[ "$(node -v | sed 's/v//' | cut -d. -f1)" -lt 20 ]]; then
  echo "==> Installing Node.js 22 LTS..."
  curl -fsSL https://deb.nodesource.com/setup_22.x | bash -
  apt-get install -y nodejs
fi

echo "==> Creating service user and app directory..."
id -u nirapod >/dev/null 2>&1 || useradd --system --home /opt/nirapod --shell /usr/sbin/nologin nirapod
mkdir -p "$APP_DIR/data"
if [[ "$(pwd)" != "$APP_DIR" ]]; then
  SCRIPT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
  cp -a "$SCRIPT_ROOT"/. "$APP_DIR"/
fi

echo "==> Installing Node.js dependencies..."
cd "$APP_DIR"
npm install --omit=dev

if [[ ! -f "$APP_DIR/.env" ]]; then
  JWT_SECRET="$(openssl rand -hex 32)"
  REFRESH_SECRET="$(openssl rand -hex 32)"
  TURN_SECRET="$(openssl rand -hex 32)"
  cat > "$APP_DIR/.env" <<EOF
PORT=3000
HOST=127.0.0.1
NODE_ENV=production
PUBLIC_DOMAIN=${DOMAIN}
PUBLIC_IP=${PUBLIC_IP}
DATABASE_PATH=${APP_DIR}/data/nirapod.db
JWT_SECRET=${JWT_SECRET}
REFRESH_SECRET=${REFRESH_SECRET}
TURN_SECRET=${TURN_SECRET}
CORS_ALLOWED_ORIGINS=https://${DOMAIN}
ACCESS_TOKEN_TTL_SEC=3600
REFRESH_TOKEN_TTL_DAYS=30
TRIAL_DURATION_HOURS=72
TRIAL_MAX_DEVICES=2
LOCATION_RETENTION_DAYS=14
EOF
  chmod 600 "$APP_DIR/.env"
  echo "==> Generated fresh .env with unique random JWT & TURN secrets."
fi

TURN_SECRET="$(grep '^TURN_SECRET=' "$APP_DIR/.env" | cut -d= -f2-)"
chown -R nirapod:nirapod /opt/nirapod

echo "==> Configuring UFW firewall..."
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw allow 3478/tcp
ufw allow 3478/udp
ufw allow 5349/tcp
ufw allow 5349/udp
ufw allow 49152:65535/udp
ufw --force enable

echo "==> Obtaining Let's Encrypt TLS certificate for ${DOMAIN}..."
mkdir -p /var/www/html/.well-known/acme-challenge
# Bootstrap an HTTP-only vhost so the webroot challenge can be served while issuing
# the first certificate (also keeps renewals working without stopping Nginx).
cat > /etc/nginx/sites-available/nirapod <<EOF
server {
    listen 80;
    listen [::]:80;
    server_name ${DOMAIN};

    location /.well-known/acme-challenge/ {
        root /var/www/html;
    }

    location / {
        return 404;
    }
}
EOF
ln -sf /etc/nginx/sites-available/nirapod /etc/nginx/sites-enabled/nirapod
rm -f /etc/nginx/sites-enabled/default
nginx -t
systemctl enable --now nginx
systemctl reload nginx
if [[ ! -f "/etc/letsencrypt/live/${DOMAIN}/fullchain.pem" ]]; then
  certbot certonly --webroot -w /var/www/html -d "$DOMAIN" --non-interactive --agree-tos -m "$CERT_EMAIL"
fi

echo "==> Configuring Nginx reverse proxy..."
sed "s/DOMAIN_PLACEHOLDER/${DOMAIN}/g" "$APP_DIR/deploy/nginx-nirapod.conf" > /etc/nginx/sites-available/nirapod
ln -sf /etc/nginx/sites-available/nirapod /etc/nginx/sites-enabled/nirapod
rm -f /etc/nginx/sites-enabled/default
nginx -t
systemctl reload nginx

echo "==> Staging TLS certificates for coturn..."
install -d -o turnserver -g turnserver -m 700 /etc/coturn/certs
install -o turnserver -g turnserver -m 600 "/etc/letsencrypt/live/${DOMAIN}/fullchain.pem" /etc/coturn/certs/fullchain.pem
install -o turnserver -g turnserver -m 600 "/etc/letsencrypt/live/${DOMAIN}/privkey.pem" /etc/coturn/certs/privkey.pem
mkdir -p /etc/letsencrypt/renewal-hooks/deploy
cat > /etc/letsencrypt/renewal-hooks/deploy/coturn-certs.sh <<HOOK
#!/bin/sh
set -e
install -d -o turnserver -g turnserver -m 700 /etc/coturn/certs
install -o turnserver -g turnserver -m 600 /etc/letsencrypt/live/${DOMAIN}/fullchain.pem /etc/coturn/certs/fullchain.pem
install -o turnserver -g turnserver -m 600 /etc/letsencrypt/live/${DOMAIN}/privkey.pem /etc/coturn/certs/privkey.pem
systemctl restart coturn
HOOK
chmod 755 /etc/letsencrypt/renewal-hooks/deploy/coturn-certs.sh

echo "==> Configuring coturn STUN/TURN relay..."
sed -e "s/DOMAIN_PLACEHOLDER/${DOMAIN}/g" \
    -e "s/PUBLIC_IP_PLACEHOLDER/${PUBLIC_IP}/g" \
    -e "s/TURN_SECRET_PLACEHOLDER/${TURN_SECRET}/g" \
    "$APP_DIR/deploy/turnserver.conf.template" > /etc/turnserver.conf
sed -i 's/^#*TURNSERVER_ENABLED=.*/TURNSERVER_ENABLED=1/' /etc/default/coturn || echo 'TURNSERVER_ENABLED=1' >> /etc/default/coturn
chmod 640 /etc/turnserver.conf
chown root:turnserver /etc/turnserver.conf
systemctl enable --now coturn
systemctl restart coturn

echo "==> Enabling Nirapod API systemd service..."
cp "$APP_DIR/deploy/nirapod-api.service" /etc/systemd/system/nirapod-api.service
systemctl daemon-reload
systemctl enable --now nirapod-api

echo ""
echo "Setup complete!"
echo "  Health check : https://${DOMAIN}/health"
echo "  WebSocket    : wss://${DOMAIN}/ws/signal"
echo "  Generate key : cd ${APP_DIR} && sudo -u nirapod npm run license:generate -- --plan='Annual Family' --days=365 --devices=3 --count=5"
