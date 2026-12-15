# Telegrive Telegram Serverless Bot (`@Telegrive_Plan_Seller_Bot`)

Built strictly for **Telegram Serverless** (`https://core.telegram.org/bots/serverless`) using `@tgcloud/cli` — no VPS, no Docker, no webhooks to manage, and no secrets committed to Git.

## 1. Install & Authenticate
1. Open `@BotFather` -> Select your bot (`@Telegrive_Plan_Seller_Bot`) -> **Serverless** -> **CLI Access** -> copy your CLI token (`app<id>:<secret>`).
2. Inside this folder:
```bash
npm install
npx tgcloud login
```

## 2. Deploy Modules & Migrate Built-in SQLite Database
```bash
npx tgcloud push
npx tgcloud migrate
```

## 3. Configure Owner ID, Signing Key & Payment Account in KV (Secure, Not in Code)
Run `tasks/setup` once via `npx tgcloud run` so secrets live only in Telegram Serverless persistent `kv`:

- Option A — Generate a brand new Ed25519 keypair:
```bash
npx tgcloud run tasks/setup '{ ownerId: YOUR_TELEGRAM_USER_ID, generateKeys: true, paymentInfo: "KBZPay: 09... | WavePay: 09..." }'
```
- Option B — Reuse your existing PKCS#8 Base64 private key from `:license-generator`:
```bash
npx tgcloud run tasks/setup '{ ownerId: YOUR_TELEGRAM_USER_ID, privateKey: "YOUR_PKCS8_BASE64", paymentInfo: "KBZPay: 09... | WavePay: 09..." }'
```

Copy the printed `publicKeySpki` into AI Studio Secrets / `.env` as `TELEGRIVE_LICENSE_PUBLIC_KEY`.

## 4. Bot Commands
- **Customers** (via Android app deep links `https://t.me/Telegrive_Plan_Seller_Bot?start=buy_<BOT_PLAN_ID>`):
  - `/start`, `/plans`, `/myid`, `/myorders`
  - Upload payment screenshot or transaction reference to request owner approval.
- **Owner Only**:
  - Tap **Approve & Issue Key** / **Reject** inline buttons on customer payment submissions.
  - `/genkey <userId|me> <botPlanId> [note]` — mint free/complimentary `TGV1.` key immediately.
  - `/customkey <userId|me> <quotaGB> <days> [planName]` — mint unlimited custom quota/duration key immediately.
  - `/setpayment <instructions>` — update payment instructions live.
  - `/stats` — view order & license counts.

## 5. Run Local Tests
```bash
npm test
```
