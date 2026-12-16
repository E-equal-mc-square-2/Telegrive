#!/usr/bin/env bash
set -euo pipefail

# Provision persistent Telegram Local Bot API Server on Ubuntu/Debian Compute Engine VM
sudo apt-get update -y
sudo apt-get install -y docker.io docker-compose-plugin curl

sudo systemctl enable --now docker
sudo mkdir -p /opt/telegrive/telegram-bot-api
sudo cp docker-compose.yml /opt/telegrive/telegram-bot-api/docker-compose.yml

if [ ! -f /opt/telegrive/telegram-bot-api/.env ]; then
  echo "Create /opt/telegrive/telegram-bot-api/.env with TELEGRAM_API_ID and TELEGRAM_API_HASH first."
  exit 1
fi

cd /opt/telegrive/telegram-bot-api
sudo docker compose up -d
sudo docker compose ps
