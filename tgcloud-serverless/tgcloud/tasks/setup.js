import { api, kv } from 'sdk';
import {
  bytesToHex,
  exportPublicKeySpkiBase64,
  generateEd25519KeyPair,
  parsePrivateSeed,
} from '../lib/ed25519.js';
import { KV_KEYS } from '../lib/config.js';

/**
 * One-time / admin configuration task executed securely via `npx tgcloud run tasks/setup '{...}'`.
 * Stores owner ID, Ed25519 signing seed, public SPKI key, and payment instructions inside Telegram Serverless KV.
 * Secrets are never written to git-tracked code files.
 */
export default async function (input) {
  if (!input || !input.ownerId) {
    throw new Error('ownerId (numeric Telegram User ID) is required');
  }

  const ownerId = Number(input.ownerId);
  if (!Number.isSafeInteger(ownerId) || ownerId <= 0) {
    throw new Error('ownerId must be a positive integer');
  }

  let seedHex;
  let publicKeySpki;

  if (input.privateKey) {
    const seed = parsePrivateSeed(String(input.privateKey));
    seedHex = bytesToHex(seed);
    publicKeySpki = exportPublicKeySpkiBase64(seed);
  } else if (input.generateKeys) {
    const kp = generateEd25519KeyPair();
    seedHex = kp.seedHex;
    publicKeySpki = kp.publicKeySpkiBase64;
  } else {
    const existingSeed = await kv.get(KV_KEYS.SIGNING_SEED_HEX);
    const existingPub = await kv.get(KV_KEYS.PUBLIC_KEY_SPKI);
    if (!existingSeed || !existingPub) {
      throw new Error('Provide either generateKeys: true or privateKey: "<hex|pkcs8_base64>"');
    }
    seedHex = existingSeed;
    publicKeySpki = existingPub;
  }

  await kv.set(KV_KEYS.OWNER_ID, ownerId);
  await kv.set(KV_KEYS.SIGNING_SEED_HEX, seedHex);
  await kv.set(KV_KEYS.PUBLIC_KEY_SPKI, publicKeySpki);

  if (typeof input.paymentInfo === 'string' && input.paymentInfo.trim().length > 0) {
    await kv.set(KV_KEYS.PAYMENT_INFO, input.paymentInfo.trim());
  }

  if (input.notifyOwner !== false) {
    try {
      await api.sendMessage({
        chat_id: ownerId,
        text: [
          'Telegrive Serverless Bot configured.',
          '',
          'Android .env / GitHub Secret TELEGRIVE_LICENSE_PUBLIC_KEY:',
          publicKeySpki,
        ].join('\n'),
      });
    } catch {
      // Ignore if owner has not started the bot chat yet
    }
  }

  return {
    configured: true,
    ownerId,
    publicKeySpki,
    paymentConfigured: Boolean(input.paymentInfo || (await kv.get(KV_KEYS.PAYMENT_INFO))),
  };
}
