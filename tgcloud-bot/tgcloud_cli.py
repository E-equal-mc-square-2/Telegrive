#!/usr/bin/env python3
import argparse
import os
import sys

from license_crypto import generate_keypair, issue_tgv1_token, verify_tgv1_token
from plans import FREE_PLAN_NAME, PLANS, GB


def main() -> int:
    parser = argparse.ArgumentParser(description="TGCloud / Telegrive Owner License CLI")
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("init-keys", help="Generate a fresh Ed25519 keypair for Telegrive & TGCloud")
    sub.add_parser("plans", help="List all configured bot plans and pricing")

    p_issue = sub.add_parser("issue", help="Issue a TGV1 license for a configured bot plan ID")
    p_issue.add_argument("telegram_user_id", type=int)
    p_issue.add_argument("bot_plan_id", choices=sorted(PLANS.keys()))
    p_issue.add_argument("--note", default="Owner CLI Issue")

    p_custom = sub.add_parser("custom", help="Issue a custom TGV1 license (any quota, any days, any name)")
    p_custom.add_argument("telegram_user_id", type=int)
    p_custom.add_argument("quota_gb", type=int)
    p_custom.add_argument("duration_days", type=int)
    p_custom.add_argument("plan_name")
    p_custom.add_argument("--note", default="Owner Custom CLI Issue")

    p_verify = sub.add_parser("verify", help="Verify a TGV1 token against a public SPKI Base64 key")
    p_verify.add_argument("token")
    p_verify.add_argument("--public-key", default=os.environ.get("TELEGRIVE_LICENSE_PUBLIC_KEY", ""))

    args = parser.parse_args()

    if args.command == "init-keys":
        priv_b64, pub_b64 = generate_keypair()
        print("# Keep PRIVATE key strictly secret in tgcloud-bot/.env (NEVER put in Android app or Git):")
        print(f"TELEGRIVE_ED25519_PRIVATE_KEY_B64={priv_b64}")
        print("\n# Put PUBLIC key in AI Studio Secrets / Android .env:")
        print(f"TELEGRIVE_LICENSE_PUBLIC_KEY={pub_b64}")
        return 0

    if args.command == "plans":
        print(f"Free Tier: {FREE_PLAN_NAME} (10 GB) - 0 MMK")
        for pid, plan in PLANS.items():
            print(f"{pid:14s} | {plan.plan_name:26s} | {plan.plan_type:7s} | {plan.duration_days:3d}d | {plan.price_mmk:,} MMK")
        return 0

    if args.command == "verify":
        if not args.public_key:
            print("Error: --public-key or TELEGRIVE_LICENSE_PUBLIC_KEY env var is required.", file=sys.stderr)
            return 1
        cert = verify_tgv1_token(args.token, args.public_key)
        print("VALID:", cert["payload"])
        return 0

    priv_b64 = os.environ.get("TELEGRIVE_ED25519_PRIVATE_KEY_B64", "").strip()
    if not priv_b64:
        print("Error: TELEGRIVE_ED25519_PRIVATE_KEY_B64 env var is required.", file=sys.stderr)
        return 1

    if args.command == "issue":
        plan = PLANS[args.bot_plan_id]
        token, cert = issue_tgv1_token(
            private_key_b64=priv_b64,
            telegram_user_id=args.telegram_user_id,
            quota_bytes=plan.quota_bytes,
            plan_name=plan.plan_name,
            plan_type=plan.plan_type,
            duration_days=plan.duration_days,
            note=args.note,
        )
        print(f"License ID: {cert['payload']['licenseId']}")
        print(token)
        return 0

    if args.command == "custom":
        token, cert = issue_tgv1_token(
            private_key_b64=priv_b64,
            telegram_user_id=args.telegram_user_id,
            quota_bytes=args.quota_gb * GB,
            plan_name=args.plan_name,
            plan_type="CUSTOM",
            duration_days=args.duration_days,
            note=args.note,
        )
        print(f"Custom License ID: {cert['payload']['licenseId']}")
        print(token)
        return 0

    return 1


if __name__ == "__main__":
    raise SystemExit(main())
