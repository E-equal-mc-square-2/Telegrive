import { generateEd25519KeyPair, parsePublicKeyRaw, verifyEd25519, base64ToBytes, utf8Encode } from '../tgcloud/lib/ed25519.js';
import { buildCanonicalSigningString } from '../tgcloud/lib/licensing.js';

const cmd = process.argv[2] ?? 'keygen';

if (cmd === 'keygen') {
  const kp = generateEd25519KeyPair();
  console.log(JSON.stringify(kp, null, 2));
} else if (cmd === 'verify') {
  const token = process.argv[3];
  const publicKeySpki = process.argv[4];
  if (!token || !publicKeySpki) {
    console.error('Usage: node tools/keygen.mjs verify <TGV1_TOKEN> <PUBLIC_KEY_SPKI_BASE64>');
    process.exit(1);
  }
  const raw = token.startsWith('TGV1.') ? token.slice(5) : token;
  const cert = JSON.parse(new TextDecoder().decode(base64ToBytes(raw)));
  const canonical = buildCanonicalSigningString(cert.payload);
  const ok = verifyEd25519(
    utf8Encode(canonical),
    base64ToBytes(cert.signatureBase64),
    parsePublicKeyRaw(publicKeySpki),
  );
  console.log(JSON.stringify({ valid: ok, payload: cert.payload }, null, 2));
  if (!ok) process.exit(2);
} else {
  console.error('Unknown command. Use "keygen" or "verify".');
  process.exit(1);
}
