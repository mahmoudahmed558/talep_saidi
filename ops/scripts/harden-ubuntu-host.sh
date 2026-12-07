#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — Ubuntu 24.04 LTS Host Hardening Script (OPS-011)
# Reference: final.pdf p. 90, 120
# Usage (as root on fresh VPS):
#   ADMIN_SSH_CIDR="41.33.0.0/16" ./ops/scripts/harden-ubuntu-host.sh
# ==============================================================================
set -euo pipefail

ADMIN_SSH_CIDR="${ADMIN_SSH_CIDR:?ADMIN_SSH_CIDR is required (your admin IP/CIDR for SSH port 22)}"
DEPLOY_USER="${DEPLOY_USER:-deploy}"
APP_ROOT="${APP_ROOT:-/opt/taleb-saidi}"

echo "== 1) Installing security packages (ufw, fail2ban, unattended-upgrades)"
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq ufw fail2ban unattended-upgrades curl ca-certificates rclone openssl

echo "== 2) Creating least-privilege deploy user (${DEPLOY_USER})"
if ! id -u "$DEPLOY_USER" >/dev/null 2>&1; then
  useradd --create-home --shell /bin/bash "$DEPLOY_USER"
fi
usermod -aG docker "$DEPLOY_USER" 2>/dev/null || true

echo "== 3) Hardening OpenSSH (Key-only, no root login, max 3 auth tries)"
cat >/etc/ssh/sshd_config.d/99-taleb-saidi-hardening.conf <<'EOF'
PermitRootLogin no
PasswordAuthentication no
KbdInteractiveAuthentication no
ChallengeResponseAuthentication no
PubkeyAuthentication yes
MaxAuthTries 3
X11Forwarding no
AllowAgentForwarding no
ClientAliveInterval 300
ClientAliveCountMax 2
EOF
sshd -t
systemctl reload ssh || systemctl reload sshd

echo "== 4) Configuring UFW Firewall (ONLY 80/443 public + restricted SSH; DB/Redis/App closed)"
ufw --force reset
ufw default deny incoming
ufw default allow outgoing
ufw allow from "$ADMIN_SSH_CIDR" to any port 22 proto tcp comment 'Restricted Admin SSH'
ufw allow 80/tcp comment 'HTTP Redirect'
ufw allow 443/tcp comment 'HTTPS Edge'
ufw --force enable

echo "== 5) Enabling Fail2ban SSH protection & Unattended Security Upgrades"
cat >/etc/fail2ban/jail.d/taleb-saidi-sshd.local <<'EOF'
[sshd]
enabled = true
maxretry = 4
findtime = 10m
bantime = 1h
EOF
systemctl enable --now fail2ban
dpkg-reconfigure -f noninteractive unattended-upgrades

echo "== 6) Enforcing strict file permissions on secrets & backup directories"
mkdir -p "$APP_ROOT" /var/backups/lms
chmod 0750 "$APP_ROOT"
chmod 0700 /var/backups/lms
if [ -f "${APP_ROOT}/.env" ]; then
  chown root:root "${APP_ROOT}/.env"
  chmod 0600 "${APP_ROOT}/.env"
fi

echo "HARDENING COMPLETE. Listening external ports:"
ss -tulnp
