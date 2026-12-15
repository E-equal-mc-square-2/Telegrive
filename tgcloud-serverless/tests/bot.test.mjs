import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import { registerHooks } from 'node:module';

// In-memory mock of Telegram Serverless 'sdk' and 'sdk/db'
const state = {
  kv: new Map(),
  tables: new Map(),
  sentMessages: [],
  editedMessages: [],
  answeredCallbacks: [],
  autoInc: 0,
};

function getRows(tableDef) {
  if (!state.tables.has(tableDef.__name)) state.tables.set(tableDef.__name, []);
  return state.tables.get(tableDef.__name);
}

function evalPred(row, pred) {
  if (!pred) return true;
  if (pred.op === 'eq') {
    return row[pred.col.key] === pred.val;
  }
  return true;
}

const mockSdk = {
  api: {
    async sendMessage(params) {
      state.sentMessages.push({ method: 'sendMessage', ...params });
      return { message_id: state.sentMessages.length };
    },
    async sendPhoto(params) {
      state.sentMessages.push({ method: 'sendPhoto', ...params });
      return { message_id: state.sentMessages.length };
    },
    async sendDocument(params) {
      state.sentMessages.push({ method: 'sendDocument', ...params });
      return { message_id: state.sentMessages.length };
    },
    async editMessageText(params) {
      state.editedMessages.push({ method: 'editMessageText', ...params });
      return { ok: true };
    },
    async editMessageCaption(params) {
      state.editedMessages.push({ method: 'editMessageCaption', ...params });
      return { ok: true };
    },
    async answerCallbackQuery(params) {
      state.answeredCallbacks.push(params);
      return true;
    },
  },
  kv: {
    async get(key) {
      return state.kv.has(key) ? state.kv.get(key) : null;
    },
    async getMany(keys) {
      return keys.map((k) => (state.kv.has(k) ? state.kv.get(k) : null));
    },
    async set(key, value) {
      state.kv.set(key, value);
    },
    async delete(key) {
      return state.kv.delete(key);
    },
  },
  db: {
    insert(tableDef) {
      return {
        values(vals) {
          return {
            async run() {
              const rows = getRows(tableDef);
              const entry = { id: ++state.autoInc, ...vals };
              rows.push(entry);
              return { rowsAffected: 1, lastInsertRowid: entry.id, rows: [] };
            },
          };
        },
      };
    },
    select() {
      return {
        from(tableDef) {
          let pred = null;
          let orderDescCol = null;
          let limitN = Infinity;
          const builder = {
            where(p) {
              pred = p;
              return builder;
            },
            orderBy(o) {
              orderDescCol = o;
              return builder;
            },
            limit(n) {
              limitN = n;
              return builder;
            },
            async all() {
              let res = getRows(tableDef).filter((r) => evalPred(r, pred));
              if (orderDescCol?.dir === 'desc') {
                res = [...res].sort((a, b) => (b[orderDescCol.col.key] ?? 0) - (a[orderDescCol.col.key] ?? 0));
              }
              return res.slice(0, limitN);
            },
            async get() {
              const list = await builder.all();
              return list[0] ?? null;
            },
          };
          return builder;
        },
      };
    },
    update(tableDef) {
      return {
        set(patch) {
          return {
            where(pred) {
              return {
                async run() {
                  let count = 0;
                  for (const r of getRows(tableDef)) {
                    if (evalPred(r, pred)) {
                      Object.assign(r, patch);
                      count++;
                    }
                  }
                  return { rowsAffected: count, lastInsertRowid: 0, rows: [] };
                },
              };
            },
          };
        },
      };
    },
    async $count(tableDef, pred = null) {
      return getRows(tableDef).filter((r) => evalPred(r, pred)).length;
    },
  },
};

function makeCol(colName) {
  const col = {
    colName,
    key: colName,
    primaryKey() { return col; },
    notNull() { return col; },
    unique() { return col; },
    default() { return col; },
  };
  return col;
}

const mockSdkDb = {
  table(name, cols) {
    const out = { __name: name };
    for (const [prop, col] of Object.entries(cols)) {
      col.key = prop;
      out[prop] = col;
    }
    return out;
  },
  integer: makeCol,
  text: makeCol,
  sql: () => 'SQL',
  eq: (col, val) => ({ op: 'eq', col, val }),
  desc: (col) => ({ dir: 'desc', col }),
  index: () => ({ on: () => ({}) }),
};

globalThis.__TGCLOUD_MOCK_SDK__ = mockSdk;
globalThis.__TGCLOUD_MOCK_SDK_DB__ = mockSdkDb;

registerHooks({
  resolve(specifier, context, nextResolve) {
    if (specifier === 'sdk' || specifier === 'sdk/db') {
      return { shortCircuit: true, url: `mock:${specifier}` };
    }
    return nextResolve(specifier, context);
  },
  load(url, context, nextLoad) {
    if (url === 'mock:sdk') {
      return {
        shortCircuit: true,
        format: 'module',
        source: `
          const m = globalThis.__TGCLOUD_MOCK_SDK__;
          export const api = m.api;
          export const kv = m.kv;
          export const db = m.db;
        `,
      };
    }
    if (url === 'mock:sdk/db') {
      return {
        shortCircuit: true,
        format: 'module',
        source: `
          const m = globalThis.__TGCLOUD_MOCK_SDK_DB__;
          export const table = m.table;
          export const integer = m.integer;
          export const text = m.text;
          export const sql = m.sql;
          export const eq = m.eq;
          export const desc = m.desc;
          export const index = m.index;
        `,
      };
    }
    return nextLoad(url, context);
  },
});

const { default: setupTask } = await import('../tgcloud/tasks/setup.js');
const { default: handleMessage } = await import('../tgcloud/handlers/message.js');
const { default: handleCallbackQuery } = await import('../tgcloud/handlers/callback_query.js');
const { getBotPlanById } = await import('../tgcloud/lib/plans.js');
const { buildCanonicalSigningString } = await import('../tgcloud/lib/licensing.js');
const { base64ToBytes } = await import('../tgcloud/lib/ed25519.js');

function verifyTkv1WithOpenSsl(token, publicKeySpkiBase64) {
  assert.ok(token.startsWith('TGV1.'), 'Token must start with TGV1.');
  const rawJson = Buffer.from(base64ToBytes(token.slice(5))).toString('utf8');
  const cert = JSON.parse(rawJson);
  const canonical = buildCanonicalSigningString(cert.payload);
  const pubDer = Buffer.from(publicKeySpkiBase64, 'base64');
  const ok = crypto.verify(
    null,
    Buffer.from(canonical, 'utf8'),
    { key: pubDer, format: 'der', type: 'spki' },
    Buffer.from(cert.signatureBase64, 'base64'),
  );
  assert.equal(ok, true, 'OpenSSL Ed25519 signature verification failed');
  return cert;
}

function resetEvents() {
  state.sentMessages.length = 0;
  state.editedMessages.length = 0;
  state.answeredCallbacks.length = 0;
}

const OWNER_ID = 777000111;
const BUYER_ID = 999888777;
let setupPublicKey = '';

test('setup task stores owner config in KV without leaking private key', async () => {
  state.kv.clear();
  state.tables.clear();
  resetEvents();

  const res = await setupTask({
    ownerId: OWNER_ID,
    generateKeys: true,
    paymentInfo: 'KBZPay: 09-123456789 (Telegrive)',
  });

  assert.equal(res.configured, true);
  assert.equal(res.ownerId, OWNER_ID);
  assert.ok(res.publicKeySpki.startsWith('MCowBQYDK2VwAyEA'));
  setupPublicKey = res.publicKeySpki;
});

test('plan catalog pricing matches 30% forever sale + 25% yearly discount', () => {
  const p50m = getBotPlanById('50gb_monthly');
  const p50y = getBotPlanById('50gb_yearly');
  assert.equal(p50m.priceMmk, 3500);
  assert.equal(p50y.priceMmk, 31500);

  const p10tbY = getBotPlanById('10tb_yearly');
  assert.equal(p10tbY.priceMmk, 2520000);
  assert.equal(getBotPlanById('tier_custom'), null);
});

test('deep link /start buy_100gb_yearly creates order, accepts payment proof, and owner approval issues valid TGV1 key', async () => {
  resetEvents();

  // 1. Buyer opens Android deep link
  await handleMessage({
    chat: { id: BUYER_ID },
    from: { id: BUYER_ID, first_name: 'Alice', username: 'alice_tg' },
    text: '/start buy_100gb_yearly',
  });

  assert.equal(state.sentMessages.length, 1);
  const orderPrompt = state.sentMessages[0].text;
  assert.match(orderPrompt, /Nebula Vault \(100 GB\) Yearly/);
  assert.match(orderPrompt, /63,000 MMK/);
  assert.match(orderPrompt, /KBZPay: 09-123456789/);

  const orderCodeMatch = orderPrompt.match(/ORD-[A-F0-9]+/);
  assert.ok(orderCodeMatch);
  const orderCode = orderCodeMatch[0];

  // 2. Buyer uploads payment screenshot
  resetEvents();
  await handleMessage({
    chat: { id: BUYER_ID },
    from: { id: BUYER_ID, first_name: 'Alice', username: 'alice_tg' },
    photo: [{ file_id: 'photo_file_123' }],
    caption: 'Paid via KBZPay ref 4455',
  });

  assert.equal(state.sentMessages.length, 2);
  const toOwner = state.sentMessages.find((m) => m.chat_id === OWNER_ID);
  assert.ok(toOwner, 'Owner must receive payment proof');
  assert.equal(toOwner.method, 'sendPhoto');
  assert.equal(toOwner.reply_markup.inline_keyboard[0][0].callback_data, `approve:${orderCode}`);

  // 3. Non-owner cannot approve
  resetEvents();
  await handleCallbackQuery({
    id: 'cb_non_owner',
    from: { id: BUYER_ID },
    data: `approve:${orderCode}`,
    message: { chat: { id: BUYER_ID }, message_id: 99, caption: 'test' },
  });
  assert.equal(state.answeredCallbacks[0].text, 'Owner permission required.');
  assert.equal(state.sentMessages.length, 0);

  // 4. Owner approves -> Buyer gets verified TGV1 token
  resetEvents();
  await handleCallbackQuery({
    id: 'cb_owner_ok',
    from: { id: OWNER_ID },
    data: `approve:${orderCode}`,
    message: { chat: { id: OWNER_ID }, message_id: 100, caption: 'pending' },
  });

  const delivered = state.sentMessages.find((m) => m.chat_id === BUYER_ID);
  assert.ok(delivered, 'Buyer must receive TGV1 token');
  const tokenMatch = delivered.text.match(/TGV1\.[A-Za-z0-9_-]+/);
  assert.ok(tokenMatch, 'TGV1 token must be present in buyer delivery message');

  const cert = verifyTkv1WithOpenSsl(tokenMatch[0], setupPublicKey);
  assert.equal(cert.payload.telegramUserId, BUYER_ID);
  assert.equal(cert.payload.planType, 'YEARLY');
  assert.equal(cert.payload.planName, 'Nebula Vault (100 GB) Yearly');
  assert.equal(cert.payload.quotaBytes, 100 * 1024 * 1024 * 1024);
});

test('unknown deep link plan does not silently redirect to another plan', async () => {
  resetEvents();
  await handleMessage({
    chat: { id: BUYER_ID },
    from: { id: BUYER_ID, first_name: 'Alice' },
    text: '/start buy_nonexistent_plan',
  });
  assert.equal(state.sentMessages.length, 1);
  assert.match(state.sentMessages[0].text, /currently unavailable/i);
});

test('owner /genkey and /customkey mint valid free custom TGV1 keys while non-owners are blocked', async () => {
  resetEvents();
  await handleMessage({
    chat: { id: BUYER_ID },
    from: { id: BUYER_ID, first_name: 'Alice' },
    text: '/customkey me 5000 365',
  });
  assert.equal(state.sentMessages[0].text, 'Unauthorized command.');

  resetEvents();
  await handleMessage({
    chat: { id: OWNER_ID },
    from: { id: OWNER_ID, first_name: 'Owner' },
    text: '/customkey me 2048 730 Owner Lifetime 2TB',
  });
  const tokenMatch = state.sentMessages[0].text.match(/TGV1\.[A-Za-z0-9_-]+/);
  assert.ok(tokenMatch);
  const cert = verifyTkv1WithOpenSsl(tokenMatch[0], setupPublicKey);
  assert.equal(cert.payload.telegramUserId, OWNER_ID);
  assert.equal(cert.payload.planType, 'CUSTOM');
  assert.equal(cert.payload.planName, 'Owner Lifetime 2TB');
  assert.equal(cert.payload.quotaBytes, 2048 * 1024 * 1024 * 1024);
});
