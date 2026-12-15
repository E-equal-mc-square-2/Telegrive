import { kv } from 'sdk';

export const KV_KEYS = {
  OWNER_ID: 'config:owner_id',
  SIGNING_SEED_HEX: 'config:signing_seed_hex',
  PUBLIC_KEY_SPKI: 'config:public_key_spki',
  PAYMENT_INFO: 'config:payment_info',
};

export async function getBotConfig() {
  const [ownerId, signingSeedHex, publicKeySpki, paymentInfo] = await kv.getMany([
    KV_KEYS.OWNER_ID,
    KV_KEYS.SIGNING_SEED_HEX,
    KV_KEYS.PUBLIC_KEY_SPKI,
    KV_KEYS.PAYMENT_INFO,
  ]);
  return {
    ownerId: ownerId !== null ? Number(ownerId) : null,
    signingSeedHex: typeof signingSeedHex === 'string' ? signingSeedHex : null,
    publicKeySpki: typeof publicKeySpki === 'string' ? publicKeySpki : null,
    paymentInfo:
      typeof paymentInfo === 'string' && paymentInfo.trim().length > 0
        ? paymentInfo
        : 'Payment account is not configured yet. Please wait for owner confirmation or contact support.',
  };
}

export async function isOwner(telegramUserId) {
  const ownerId = await kv.get(KV_KEYS.OWNER_ID);
  return ownerId !== null && Number(ownerId) === Number(telegramUserId);
}
