import base64
import json
import time
import uuid
from typing import Any, Dict, Tuple

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import (
    Ed25519PrivateKey,
    Ed25519PublicKey,
)


def generate_keypair() -> Tuple[str, str]:
    """Generate an Ed25519 keypair matching Telegrive Android's X.509 SPKI public key format."""
    private_key = Ed25519PrivateKey.generate()
    public_key = private_key.public_key()

    priv_pkcs8 = private_key.private_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PrivateFormat.PKCS8,
        encryption_algorithm=serialization.NoEncryption(),
    )
    pub_spki = public_key.public_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    return (
        base64.b64encode(priv_pkcs8).decode("utf-8"),
        base64.b64encode(pub_spki).decode("utf-8"),
    )


def _load_private_key(private_key_b64: str) -> Ed25519PrivateKey:
    raw = base64.b64decode(private_key_b64.strip())
    if len(raw) == 32:
        return Ed25519PrivateKey.from_private_bytes(raw)
    loaded = serialization.load_der_private_key(raw, password=None)
    if not isinstance(loaded, Ed25519PrivateKey):
        raise ValueError("Provided private key is not an Ed25519 key.")
    return loaded


def _load_public_key(public_key_spki_b64: str) -> Ed25519PublicKey:
    raw = base64.b64decode(public_key_spki_b64.strip())
    if len(raw) == 32:
        return Ed25519PublicKey.from_public_bytes(raw)
    loaded = serialization.load_der_public_key(raw)
    if not isinstance(loaded, Ed25519PublicKey):
        raise ValueError("Provided public key is not an Ed25519 key.")
    return loaded


def canonical_signing_string(payload: Dict[str, Any]) -> str:
    """Exact canonical string verified by com.example.domain.model.LicensePayload."""
    return "|".join([
        f"v={payload['version']}",
        f"id={payload['licenseId']}",
        f"uid={payload['telegramUserId']}",
        f"quota={payload['quotaBytes']}",
        f"plan={payload['planName']}",
        f"type={payload['planType']}",
        f"iat={payload['issuedAtEpochMs']}",
        f"act={payload['activatedAtEpochMs']}",
        f"exp={payload['expiresAtEpochMs']}",
    ])


def issue_tgv1_token(
    private_key_b64: str,
    telegram_user_id: int,
    quota_bytes: int,
    plan_name: str,
    plan_type: str,
    duration_days: int,
    note: str = "Issued via TGCloud Bot",
    now_ms: int | None = None,
) -> Tuple[str, Dict[str, Any]]:
    if plan_type not in ("MONTHLY", "YEARLY", "CUSTOM"):
        raise ValueError(f"Unsupported plan_type: {plan_type}")
    if duration_days <= 0:
        raise ValueError("duration_days must be positive")
    if quota_bytes <= 0:
        raise ValueError("quota_bytes must be positive")

    now = now_ms if now_ms is not None else int(time.time() * 1000)
    expires_ms = now + (duration_days * 24 * 60 * 60 * 1000)
    license_id = f"TGL-{uuid.uuid4().hex[:8].upper()}"

    payload: Dict[str, Any] = {
        "licenseId": license_id,
        "telegramUserId": int(telegram_user_id),
        "quotaBytes": int(quota_bytes),
        "planName": plan_name,
        "planType": plan_type,
        "issuedAtEpochMs": now,
        "activatedAtEpochMs": now,
        "expiresAtEpochMs": expires_ms,
        "version": 1,
        "note": note,
    }

    canonical = canonical_signing_string(payload).encode("utf-8")
    priv = _load_private_key(private_key_b64)
    sig_b64 = base64.b64encode(priv.sign(canonical)).decode("utf-8")

    cert = {
        "payload": payload,
        "signatureBase64": sig_b64,
    }
    json_bytes = json.dumps(cert, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    token = "TGV1." + base64.urlsafe_b64encode(json_bytes).decode("utf-8").rstrip("=")
    return token, cert


def verify_tgv1_token(token: str, public_key_spki_b64: str) -> Dict[str, Any]:
    raw = token.strip()
    if raw.startswith("TGV1."):
        encoded = raw[5:]
        padding = "=" * ((4 - len(encoded) % 4) % 4)
        cert_json = base64.urlsafe_b64decode(encoded + padding).decode("utf-8")
    else:
        cert_json = raw

    cert = json.loads(cert_json)
    payload = cert["payload"]
    sig_b64 = cert["signatureBase64"]
    sig_bytes = base64.b64decode(sig_b64)

    pub = _load_public_key(public_key_spki_b64)
    canonical = canonical_signing_string(payload).encode("utf-8")
    try:
        pub.verify(sig_bytes, canonical)
    except InvalidSignature as exc:
        raise ValueError("Ed25519 signature verification failed") from exc
    return cert
