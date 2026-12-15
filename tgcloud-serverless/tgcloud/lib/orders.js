import { api, db, kv } from 'sdk';
import { desc, eq } from 'sdk/db';
import { orders } from '../schema.js';
import { getBotConfig } from './config.js';
import { formatMmk, listPlansByCycle } from './plans.js';
import { randomOrderCode } from './licensing.js';

export function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');
}

export function buildPlanCatalogView(cycle = 'MONTHLY') {
  const normalized = cycle.toUpperCase() === 'YEARLY' ? 'YEARLY' : 'MONTHLY';
  const plans = listPlansByCycle(normalized);
  const header =
    normalized === 'YEARLY'
      ? '<b>Telegrive Cloud Plans — Yearly (30% Forever Sale + 25% Extra Off)</b>'
      : '<b>Telegrive Cloud Plans — Monthly (30% Forever Sale)</b>';

  const keyboard = [
    [
      {
        text: normalized === 'MONTHLY' ? '✅ Monthly (-30%)' : 'Monthly (-30%)',
        callback_data: 'cycle:MONTHLY',
      },
      {
        text: normalized === 'YEARLY' ? '✅ Yearly (-30% + 25%)' : 'Yearly (-30% + 25%)',
        callback_data: 'cycle:YEARLY',
      },
    ],
  ];

  for (let i = 0; i < plans.length; i += 2) {
    const row = [plans[i], plans[i + 1]]
      .filter(Boolean)
      .map((p) => ({
        text: `${p.title} • ${formatMmk(p.priceMmk)}`,
        callback_data: `select_plan:${p.botPlanId}`,
      }));
    keyboard.push(row);
  }

  return {
    text: [
      header,
      '',
      'Kiddo (10 GB) is already forever free inside the Telegrive app.',
      'Choose a paid expansion tier below to start your order:',
    ].join('\n'),
    reply_markup: { inline_keyboard: keyboard },
  };
}

export async function createPendingOrderAndPrompt({ chatId, fromUser, plan }) {
  const cfg = await getBotConfig();
  const orderCode = randomOrderCode();
  const fullName = [fromUser.first_name, fromUser.last_name].filter(Boolean).join(' ').trim();
  const username = fromUser.username ? `@${fromUser.username}` : null;

  await db
    .insert(orders)
    .values({
      orderCode,
      telegramUserId: fromUser.id,
      chatId,
      username,
      fullName: fullName || `User ${fromUser.id}`,
      botPlanId: plan.botPlanId,
      planLabel: plan.planName,
      amountMmk: plan.priceMmk,
      status: 'PENDING_PAYMENT',
    })
    .run();

  await kv.set(`awaiting_proof:${fromUser.id}`, orderCode, { ttl: 86400 });

  const message = [
    `<b>Order Created:</b> <code>${escapeHtml(orderCode)}</code>`,
    `<b>Plan:</b> ${escapeHtml(plan.planName)}`,
    `<b>Discount:</b> ${escapeHtml(plan.discountSummary)}`,
    `<b>Total Due:</b> <b>${escapeHtml(formatMmk(plan.priceMmk))}</b> (Regular ${escapeHtml(formatMmk(plan.originalPriceMmk))})`,
    `<b>Telegram User ID:</b> <code>${fromUser.id}</code>`,
    '',
    '<b>Payment Instructions:</b>',
    escapeHtml(cfg.paymentInfo),
    '',
    'After transferring, reply here with your <b>payment screenshot</b> or <b>transaction ID/note</b>.',
    'Once verified by the owner, your account-bound <code>TGV1.</code> license key will arrive automatically.',
  ].join('\n');

  await api.sendMessage({
    chat_id: chatId,
    text: message,
    parse_mode: 'HTML',
  });

  return orderCode;
}

export async function getLatestPendingOrder(telegramUserId) {
  const activeCode = await kv.get(`awaiting_proof:${telegramUserId}`);
  if (typeof activeCode === 'string') {
    const byKey = await db
      .select()
      .from(orders)
      .where(eq(orders.orderCode, activeCode))
      .get();
    if (byKey && byKey.status === 'PENDING_PAYMENT') return byKey;
  }

  const recent = await db
    .select()
    .from(orders)
    .where(eq(orders.telegramUserId, telegramUserId))
    .orderBy(desc(orders.id))
    .limit(5)
    .all();

  return recent.find((o) => o.status === 'PENDING_PAYMENT') ?? null;
}
