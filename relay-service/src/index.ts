import { createRelayServer } from "./relayApp";

const port = parseInt(process.env.PORT || "8080", 10);
const server = createRelayServer({
  port,
  cacheDir: process.env.RELAY_CACHE_DIR || "/var/cache/telegrive-relay",
  maxCacheEntries: Math.max(2, parseInt(process.env.RELAY_MAX_CACHE_ENTRIES || "5", 10)),
  downloadTicketSecret: process.env.DOWNLOAD_TICKET_SECRET || "",
  relayInternalSecret: process.env.RELAY_INTERNAL_SECRET || "",
  botToken: process.env.BOT_TOKEN || "",
  telegramChannelId: process.env.TELEGRAM_UPDATE_CHANNEL_ID || "",
  localBotApiBaseUrl: (process.env.TELEGRAM_BOT_API_BASE_URL || "http://127.0.0.1:8081").replace(
    /\/+$/,
    ""
  ),
  firestoreDatabaseId:
    process.env.FIRESTORE_DATABASE_ID ||
    "ai-studio-android-telegriv-84be94b5-0669-49bd-b713-c70cf1db2e26",
});

server.listen(port, "0.0.0.0", () => {
  console.log(`Telegrive APK Relay listening on port ${port}`);
});
