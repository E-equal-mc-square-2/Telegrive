# Telegrive TGCloud Bot & Key Generator Bundle

This standalone bundle connects **@Telegrive_Plan_Seller_Bot** and the **Telegrive Android app** (`com.telegrive.mm.app`).

## 1. Quick Setup
1. Install Python dependencies:
   ```bash
   pip install -r requirements.txt
   ```
2. Generate your Ed25519 keypair:
   ```bash
   python tgcloud_cli.py init-keys
   ```
3. Copy `.env.example` to `.env`:
   - Set `TELEGRAM_BOT_TOKEN` (from `@BotFather`)
   - Set `OWNER_TELEGRAM_USER_ID` (your numeric Telegram user ID — use `/myid` in the bot to find it)
   - Set `TELEGRIVE_ED25519_PRIVATE_KEY_B64` (keep strictly secret!)
4. Copy the printed `TELEGRIVE_LICENSE_PUBLIC_KEY` into **AI Studio Secrets** (or your Android `.env`) so the Android app verifies keys signed by your bot.

## 2. How It Connects With Telegrive Android
- Inside Telegrive, tapping **Order** on any paid plan opens:
  `https://t.me/Telegrive_Plan_Seller_Bot?start=buy_<BOT_PLAN_ID>`
- All plan IDs (`50gb_monthly`, `50gb_yearly`, ..., `10tb_yearly`), plan names with storage sizes `(50 GB)`–`(10 TB)`, the **Forever 30% Off Sale**, and the **Yearly +25% Extra Off** bonus match the Android app catalog.
- When a buyer submits payment, you receive an approval prompt in Telegram. Tapping **Approve & Send TGV1 Key** automatically generates a signed `TGV1.` license token bound to the buyer's Telegram User ID and sends it to them.

## 3. Owner Unlimited Key Generation
Only `OWNER_TELEGRAM_USER_ID` can generate keys without paying:
- In Telegram Bot:
  - `/genkey <telegram_user_id> <bot_plan_id>` (e.g. `/genkey 123456789 1tb_yearly`)
  - `/customkey <telegram_user_id> <quota_gb> <duration_days> <plan_name>` (e.g. `/customkey 123456789 500 365 Owner VIP (500 GB)`)
- In CLI (`tgcloud_cli.py`):
  ```bash
  python tgcloud_cli.py issue 123456789 1tb_yearly
  python tgcloud_cli.py custom 123456789 2000 3650 "Owner Unlimited (2 TB)"
  ```
