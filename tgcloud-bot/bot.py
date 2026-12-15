import logging
import os
from typing import Dict

from dotenv import load_dotenv
from telegram import InlineKeyboardButton, InlineKeyboardMarkup, Update
from telegram.ext import (
    Application,
    CallbackQueryHandler,
    CommandHandler,
    ContextTypes,
    MessageHandler,
    filters,
)

from license_crypto import issue_tgv1_token
from plans import FREE_PLAN_NAME, PLANS, GB

load_dotenv()

logging.basicConfig(
    format="%(asctime)s - %(name)s - %(levelname)s - %(message)s",
    level=logging.INFO,
)
logger = logging.getLogger("telegrive_bot")

BOT_TOKEN = os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()
OWNER_ID = int(os.environ.get("OWNER_TELEGRAM_USER_ID", "0") or "0")
PRIVATE_KEY_B64 = os.environ.get("TELEGRIVE_ED25519_PRIVATE_KEY_B64", "").strip()
PAYMENT_INSTRUCTIONS = os.environ.get(
    "PAYMENT_INSTRUCTIONS",
    "Please transfer the plan amount to the official payment account provided by @E_equal_mc_squared and reply here with your payment screenshot or transaction reference.",
).strip()

# In-memory pending orders: order_id -> {buyer_id, buyer_username, plan_id}
PENDING_ORDERS: Dict[str, Dict[str, str | int]] = {}


def is_owner(update: Update) -> bool:
    user = update.effective_user
    return user is not None and OWNER_ID != 0 and user.id == OWNER_ID


async def cmd_start(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    user = update.effective_user
    if user is None or update.message is None:
        return

    args = context.args or []
    if args and args[0].startswith("buy_"):
        bot_plan_id = args[0][4:].strip()
        plan = PLANS.get(bot_plan_id)
        if not plan:
            await update.message.reply_text(
                "Sorry, this plan is currently unavailable. Use /plans to view active plans."
            )
            return

        keyboard = InlineKeyboardMarkup([
            [InlineKeyboardButton("I Paid — Submit Order", callback_data=f"submit_order:{bot_plan_id}")]
        ])
        discount_note = "30% Off Sale" if plan.plan_type == "MONTHLY" else "30% Off Sale + 25% Extra Yearly Off"
        await update.message.reply_text(
            f"Telegrive Premium Order\n\n"
            f"Plan: {plan.plan_name}\n"
            f"Billing: {plan.plan_type} ({plan.duration_days} days)\n"
            f"Promo: {discount_note}\n"
            f"Total: {plan.price_mmk:,} MMK\n"
            f"Your Telegram User ID: {user.id}\n\n"
            f"{PAYMENT_INSTRUCTIONS}\n\n"
            f"After sending payment, tap 'I Paid — Submit Order' or send your payment screenshot.",
            reply_markup=keyboard,
        )
        return

    await update.message.reply_text(
        f"Welcome to Telegrive (@Telegrive_Plan_Seller_Bot)!\n\n"
        f"• Free Plan: {FREE_PLAN_NAME} is already active inside the app (no key needed).\n"
        f"• Paid Plans: Tap 'Order' inside Telegrive or use /plans here.\n"
        f"• Forever 30% Off Sale on all 50 GB+ plans, plus +25% extra off for Yearly!\n\n"
        f"Your Telegram User ID: {user.id}\n"
        f"Commands: /plans, /myid"
    )


async def cmd_plans(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if update.message is None:
        return
    lines = [
        f"Free Tier: {FREE_PLAN_NAME} — 0 MMK (Active by default)",
        "",
        "Paid Plans (Forever 30% Off Sale | Yearly +25% Extra Off):",
    ]
    seen_tiers = set()
    for plan in PLANS.values():
        if plan.tier_id in seen_tiers:
            continue
        seen_tiers.add(plan.tier_id)
        slug = plan.bot_plan_id.rsplit("_", 1)[0]
        m_plan = PLANS[f"{slug}_monthly"]
        y_plan = PLANS[f"{slug}_yearly"]
        lines.append(
            f"• {m_plan.plan_name}\n"
            f"  Monthly: {m_plan.price_mmk:,} MMK | Yearly: {y_plan.price_mmk:,} MMK"
        )
    await update.message.reply_text("\n".join(lines))


async def cmd_myid(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if update.message and update.effective_user:
        await update.message.reply_text(f"Your Telegram User ID: {update.effective_user.id}")


async def cmd_genkey(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    """Owner-only command: /genkey <telegram_user_id> <bot_plan_id>"""
    if update.message is None:
        return
    if not is_owner(update):
        await update.message.reply_text("Access denied. Only the owner can generate keys directly. Please purchase a plan via /plans.")
        return
    if not PRIVATE_KEY_B64:
        await update.message.reply_text("TELEGRIVE_ED25519_PRIVATE_KEY_B64 is not configured.")
        return
    if not context.args or len(context.args) < 2:
        await update.message.reply_text("Usage: /genkey <telegram_user_id> <bot_plan_id>\nExample: /genkey 123456789 1tb_yearly")
        return

    try:
        target_uid = int(context.args[0])
        plan_id = context.args[1].strip()
        plan = PLANS.get(plan_id)
        if not plan:
            await update.message.reply_text(f"Unknown plan_id '{plan_id}'. Available: {', '.join(PLANS.keys())}")
            return

        token, cert = issue_tgv1_token(
            private_key_b64=PRIVATE_KEY_B64,
            telegram_user_id=target_uid,
            quota_bytes=plan.quota_bytes,
            plan_name=plan.plan_name,
            plan_type=plan.plan_type,
            duration_days=plan.duration_days,
            note="Owner Direct Issue",
        )
        await update.message.reply_text(
            f"License Issued ({cert['payload']['licenseId']})\n"
            f"UID: {target_uid} | Plan: {plan.plan_name} ({plan.plan_type})\n\n"
            f"{token}"
        )
    except Exception as exc:
        await update.message.reply_text(f"Failed to generate key: {exc}")


async def cmd_customkey(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    """Owner-only command: /customkey <telegram_user_id> <quota_gb> <duration_days> <plan_name...>"""
    if update.message is None:
        return
    if not is_owner(update):
        await update.message.reply_text("Access denied. Only the owner can generate custom keys.")
        return
    if not PRIVATE_KEY_B64:
        await update.message.reply_text("TELEGRIVE_ED25519_PRIVATE_KEY_B64 is not configured.")
        return
    if not context.args or len(context.args) < 4:
        await update.message.reply_text(
            "Usage: /customkey <telegram_user_id> <quota_gb> <duration_days> <plan_name>\n"
            "Example: /customkey 123456789 500 365 Owner VIP (500 GB)"
        )
        return

    try:
        target_uid = int(context.args[0])
        quota_gb = int(context.args[1])
        days = int(context.args[2])
        plan_name = " ".join(context.args[3:]).strip()
        token, cert = issue_tgv1_token(
            private_key_b64=PRIVATE_KEY_B64,
            telegram_user_id=target_uid,
            quota_bytes=quota_gb * GB,
            plan_name=plan_name,
            plan_type="CUSTOM",
            duration_days=days,
            note="Owner Custom Issue",
        )
        await update.message.reply_text(
            f"Custom License Issued ({cert['payload']['licenseId']})\n"
            f"UID: {target_uid} | {quota_gb} GB | {days} days | {plan_name}\n\n"
            f"{token}"
        )
    except Exception as exc:
        await update.message.reply_text(f"Failed to generate custom key: {exc}")


async def on_callback(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    query = update.callback_query
    if query is None or query.data is None or query.from_user is None:
        return
    await query.answer()

    if query.data.startswith("submit_order:"):
        plan_id = query.data.split(":", 1)[1]
        plan = PLANS.get(plan_id)
        if not plan:
            await query.edit_message_text("This plan is unavailable.")
            return
        if OWNER_ID == 0:
            await query.edit_message_text("Owner notification is not configured yet. Please contact @E_equal_mc_squared directly.")
            return

        buyer = query.from_user
        order_id = f"{buyer.id}_{plan_id}"
        PENDING_ORDERS[order_id] = {
            "buyer_id": buyer.id,
            "buyer_username": buyer.username or buyer.full_name,
            "plan_id": plan_id,
        }

        owner_kb = InlineKeyboardMarkup([
            [
                InlineKeyboardButton("Approve & Send TGV1 Key", callback_data=f"approve:{order_id}"),
                InlineKeyboardButton("Reject", callback_data=f"reject:{order_id}"),
            ]
        ])
        await context.bot.send_message(
            chat_id=OWNER_ID,
            text=(
                f"New Telegrive Order Request\n\n"
                f"Buyer: {buyer.full_name} (@{buyer.username or 'no_username'})\n"
                f"Telegram UID: {buyer.id}\n"
                f"Plan: {plan.plan_name} ({plan.plan_type})\n"
                f"Amount: {plan.price_mmk:,} MMK"
            ),
            reply_markup=owner_kb,
        )
        await query.edit_message_text(
            f"Order submitted for {plan.plan_name} ({plan.price_mmk:,} MMK).\n"
            f"Please send your payment receipt/screenshot here if you haven't already. Once verified, your TGV1 license key will be sent automatically."
        )
        return

    if query.data.startswith("approve:") or query.data.startswith("reject:"):
        if query.from_user.id != OWNER_ID:
            return
        action, order_id = query.data.split(":", 1)
        order = PENDING_ORDERS.pop(order_id, None)
        if not order:
            await query.edit_message_text("Order already processed or expired.")
            return

        buyer_id = int(order["buyer_id"])
        plan = PLANS[str(order["plan_id"])]

        if action == "reject":
            await context.bot.send_message(
                chat_id=buyer_id,
                text=f"Your order for {plan.plan_name} could not be verified. Contact @E_equal_mc_squared for help.",
            )
            await query.edit_message_text(f"Rejected order for UID {buyer_id} ({plan.plan_name}).")
            return

        if not PRIVATE_KEY_B64:
            await query.edit_message_text("Error: TELEGRIVE_ED25519_PRIVATE_KEY_B64 is not configured.")
            return

        token, cert = issue_tgv1_token(
            private_key_b64=PRIVATE_KEY_B64,
            telegram_user_id=buyer_id,
            quota_bytes=plan.quota_bytes,
            plan_name=plan.plan_name,
            plan_type=plan.plan_type,
            duration_days=plan.duration_days,
            note=f"Bot Order {plan.bot_plan_id}",
        )
        await context.bot.send_message(
            chat_id=buyer_id,
            text=(
                f"Payment Verified! Your Telegrive License Key is ready:\n\n"
                f"Plan: {plan.plan_name} ({plan.plan_type})\n"
                f"License ID: {cert['payload']['licenseId']}\n"
                f"Bound UID: {buyer_id}\n\n"
                f"Copy & paste this token in Telegrive -> Premium -> Activate Key:\n\n"
                f"{token}"
            ),
        )
        await query.edit_message_text(
            f"Approved & sent {cert['payload']['licenseId']} to UID {buyer_id} ({plan.plan_name})."
        )


async def forward_payment_proof(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    """Forward non-command buyer messages/screenshots to the owner for payment verification."""
    if update.message is None or update.effective_user is None:
        return
    if is_owner(update):
        return
    if OWNER_ID == 0:
        return
    user = update.effective_user
    await context.bot.send_message(
        chat_id=OWNER_ID,
        text=f"Payment message from {user.full_name} (@{user.username or 'no_username'}, UID: {user.id}):",
    )
    await update.message.forward(chat_id=OWNER_ID)
    await update.message.reply_text("Received! Forwarded to the owner for verification.")


def main() -> None:
    if not BOT_TOKEN:
        raise RuntimeError("TELEGRAM_BOT_TOKEN environment variable is required.")

    app = Application.builder().token(BOT_TOKEN).build()
    app.add_handler(CommandHandler("start", cmd_start))
    app.add_handler(CommandHandler("plans", cmd_plans))
    app.add_handler(CommandHandler("myid", cmd_myid))
    app.add_handler(CommandHandler("genkey", cmd_genkey))
    app.add_handler(CommandHandler("customkey", cmd_customkey))
    app.add_handler(CallbackQueryHandler(on_callback))
    app.add_handler(MessageHandler((filters.PHOTO | filters.TEXT) & ~filters.COMMAND, forward_payment_proof))

    logger.info("Telegrive Sales Bot running...")
    app.run_polling(allowed_updates=Update.ALL_TYPES)


if __name__ == "__main__":
    main()
