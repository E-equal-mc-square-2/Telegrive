import { api, db, kv } from 'sdk';
import { desc, eq } from 'sdk/db';
import { issuedLicenses, orders } from '../schema.js';
import { getBotConfig, isOwner, KV_KEYS } from '../lib/config.js';
import { formatMmk, formatStorage, GB, getBotPlanById } from '../lib/plans.js';
import { issueAndRecordLicense } from '../lib/licensing.js';
import {
  buildPlanCatalogView,
  createPendingOrderAndPrompt,
  escapeHtml,
  getLatestPendingOrder,
} from '../lib/orders.js';

function parseCommand(text) {
  const trimmed = String(text ?? '').trim();
  if (!trimmed.startsWith('/')) return null;
  const firstSpace = trimmed.search(/\s/);
  const head = firstSpace === -1 ? trimmed : trimmed.slice(0, firstSpace);
  const argsStr = firstSpace === -1 ? '' : trimmed.slice(firstSpace + 1).trim();
  const cmd = head.split('@')[0].slice(1).toLowerCase();
  return { cmd, argsStr };
}

export default async function (message) {
  if (!message || !message.chat || !message.from) return;

  const chatId = message.chat.id;
  const fromUser = message.from;
  const userId = fromUser.id;
  const parsed = parseCommand(message.text);

  if (parsed) {
    const { cmd, argsStr } = parsed;

    if (cmd === 'start') {
      if (argsStr.startsWith('buy_')) {
        const botPlanId = argsStr.slice(4).trim();
        const plan = getBotPlanById(botPlanId);
        if (!plan) {
          const catalog = buildPlanCatalogView('MONTHLY');
          await api.sendMessage({
            chat_id: chatId,
            text: [
              `Plan <code>${escapeHtml(botPlanId || '(empty)')}</code> is currently unavailable or not configured.`,
              'Please choose an available Monthly or Yearly plan below:',
            ].join('\n'),
            reply_markup: catalog.reply_markup,
            parse_mode: 'HTML',
          });
          return;
        }
        await createPendingOrderAndPrompt({ chatId, fromUser, plan });
        return;
      }

      const view = buildPlanCatalogView('MONTHLY');
      await api.sendMessage({
        chat_id: chatId,
        text: view.text,
        reply_markup: view.reply_markup,
        parse_mode: 'HTML',
      });
      return;
    }

    if (cmd === 'plans') {
      const cycle = argsStr.toLowerCase().includes('year') ? 'YEARLY' : 'MONTHLY';
      const view = buildPlanCatalogView(cycle);
      await api.sendMessage({
        chat_id: chatId,
        text: view.text,
        reply_markup: view.reply_markup,
        parse_mode: 'HTML',
      });
      return;
    }

    if (cmd === 'myid') {
      await api.sendMessage({
        chat_id: chatId,
        text: `Your Telegram User ID: <code>${userId}</code>`,
        parse_mode: 'HTML',
      });
      return;
    }

    if (cmd === 'myorders') {
      const list = await db
        .select()
        .from(orders)
        .where(eq(orders.telegramUserId, userId))
        .orderBy(desc(orders.id))
        .limit(5)
        .all();

      if (list.length === 0) {
        await api.sendMessage({
          chat_id: chatId,
          text: 'You have no orders yet. Send /plans to view paid storage tiers.',
        });
        return;
      }

      const lines = list.map(
        (o) =>
          `• <code>${escapeHtml(o.orderCode)}</code> — ${escapeHtml(o.planLabel)} (${escapeHtml(formatMmk(o.amountMmk))}) — <b>${escapeHtml(o.status)}</b>`,
      );
      await api.sendMessage({
        chat_id: chatId,
        text: ['<b>Your Recent Orders</b>', '', ...lines].join('\n'),
        parse_mode: 'HTML',
      });
      return;
    }

    if (cmd === 'genkey') {
      if (!(await isOwner(userId))) {
        await api.sendMessage({ chat_id: chatId, text: 'Unauthorized command.' });
        return;
      }
      const parts = argsStr.split(/\s+/).filter(Boolean);
      if (parts.length < 2) {
        await api.sendMessage({
          chat_id: chatId,
          text: [
            '<b>Usage:</b> <code>/genkey &lt;userId|me&gt; &lt;botPlanId&gt; [note]</code>',
            '<b>Example:</b> <code>/genkey me 1tb_yearly</code>',
            '<b>Example:</b> <code>/genkey 987654321 100gb_monthly VIP promo</code>',
          ].join('\n'),
          parse_mode: 'HTML',
        });
        return;
      }
      const targetUserId = parts[0].toLowerCase() === 'me' ? userId : Number(parts[0]);
      const plan = getBotPlanById(parts[1]);
      if (!Number.isSafeInteger(targetUserId) || targetUserId <= 0 || !plan) {
        await api.sendMessage({
          chat_id: chatId,
          text: 'Invalid user ID or botPlanId (e.g. 50gb_monthly, 100gb_yearly, 1tb_yearly).',
        });
        return;
      }
      const note = parts.slice(2).join(' ') || 'Owner complimentary key';
      const issued = await issueAndRecordLicense({
        telegramUserId: targetUserId,
        quotaBytes: plan.quotaBytes,
        planName: plan.planName,
        planType: plan.planType,
        durationDays: plan.durationDays,
        amountMmk: 0,
        issuedBy: 'OWNER_GENKEY',
        note,
      });

      await api.sendMessage({
        chat_id: chatId,
        text: [
          `<b>Generated Complimentary Key</b>`,
          `<b>License ID:</b> <code>${escapeHtml(issued.payload.licenseId)}</code>`,
          `<b>Bound User ID:</b> <code>${targetUserId}</code>`,
          `<b>Plan:</b> ${escapeHtml(plan.planName)} (${plan.durationDays} days)`,
          '',
          `<code>${escapeHtml(issued.token)}</code>`,
        ].join('\n'),
        parse_mode: 'HTML',
      });
      return;
    }

    if (cmd === 'customkey') {
      if (!(await isOwner(userId))) {
        await api.sendMessage({ chat_id: chatId, text: 'Unauthorized command.' });
        return;
      }
      const parts = argsStr.split(/\s+/).filter(Boolean);
      if (parts.length < 3) {
        await api.sendMessage({
          chat_id: chatId,
          text: [
            '<b>Usage:</b> <code>/customkey &lt;userId|me&gt; &lt;quotaGB&gt; &lt;days&gt; [planName]</code>',
            '<b>Example:</b> <code>/customkey me 10240 3650 Owner Lifetime 10TB</code>',
          ].join('\n'),
          parse_mode: 'HTML',
        });
        return;
      }
      const targetUserId = parts[0].toLowerCase() === 'me' ? userId : Number(parts[0]);
      const quotaGb = Number(parts[1]);
      const durationDays = Number(parts[2]);
      if (
        !Number.isSafeInteger(targetUserId) ||
        targetUserId <= 0 ||
        !Number.isFinite(quotaGb) ||
        quotaGb <= 0 ||
        !Number.isInteger(durationDays) ||
        durationDays <= 0
      ) {
        await api.sendMessage({
          chat_id: chatId,
          text: 'Invalid arguments. quotaGB and days must be positive numbers.',
        });
        return;
      }
      const quotaBytes = Math.round(quotaGb * GB);
      const customPlanName = parts.slice(3).join(' ') || `Owner Custom (${formatStorage(quotaBytes)})`;
      const issued = await issueAndRecordLicense({
        telegramUserId: targetUserId,
        quotaBytes,
        planName: customPlanName,
        planType: 'CUSTOM',
        durationDays,
        amountMmk: 0,
        issuedBy: 'OWNER_CUSTOM',
        note: 'Generated via /customkey',
      });

      await api.sendMessage({
        chat_id: chatId,
        text: [
          `<b>Generated Custom Key</b>`,
          `<b>License ID:</b> <code>${escapeHtml(issued.payload.licenseId)}</code>`,
          `<b>Bound User ID:</b> <code>${targetUserId}</code>`,
          `<b>Plan:</b> ${escapeHtml(customPlanName)} (${durationDays} days)`,
          '',
          `<code>${escapeHtml(issued.token)}</code>`,
        ].join('\n'),
        parse_mode: 'HTML',
      });
      return;
    }

    if (cmd === 'setpayment') {
      if (!(await isOwner(userId))) {
        await api.sendMessage({ chat_id: chatId, text: 'Unauthorized command.' });
        return;
      }
      if (!argsStr) {
        await api.sendMessage({
          chat_id: chatId,
          text: 'Usage: /setpayment <payment instructions shown to customers>',
        });
        return;
      }
      await kv.set(KV_KEYS.PAYMENT_INFO, argsStr);
      await api.sendMessage({
        chat_id: chatId,
        text: 'Payment instructions updated in Telegram Serverless KV.',
      });
      return;
    }

    if (cmd === 'stats') {
      if (!(await isOwner(userId))) {
        await api.sendMessage({ chat_id: chatId, text: 'Unauthorized command.' });
        return;
      }
      const [totalOrders, awaitingOrders, approvedOrders, totalLicenses] = await Promise.all([
        db.$count(orders),
        db.$count(orders, eq(orders.status, 'AWAITING_APPROVAL')),
        db.$count(orders, eq(orders.status, 'APPROVED')),
        db.$count(issuedLicenses),
      ]);
      await api.sendMessage({
        chat_id: chatId,
        text: [
          '<b>Telegrive Bot Stats</b>',
          `Total Orders: <b>${totalOrders}</b>`,
          `Awaiting Approval: <b>${awaitingOrders}</b>`,
          `Approved Orders: <b>${approvedOrders}</b>`,
          `Issued Licenses: <b>${totalLicenses}</b>`,
        ].join('\n'),
        parse_mode: 'HTML',
      });
      return;
    }

    await api.sendMessage({
      chat_id: chatId,
      text: 'Unknown command. Use /plans to browse plans or /myid to view your Telegram User ID.',
    });
    return;
  }

  // Handle customer payment proof (photo, document, or transaction reference text)
  const pending = await getLatestPendingOrder(userId);
  if (!pending) {
    await api.sendMessage({
      chat_id: chatId,
      text: 'Send /plans to select a storage plan before submitting payment proof.',
    });
    return;
  }

  const photo = Array.isArray(message.photo) && message.photo.length > 0
    ? message.photo[message.photo.length - 1]
    : null;
  const doc = message.document ?? null;
  const proofFileId = photo?.file_id ?? doc?.file_id ?? null;
  const proofText = (message.caption ?? message.text ?? '').trim() || (proofFileId ? '[Attachment uploaded]' : '');

  if (!proofFileId && !proofText) {
    await api.sendMessage({
      chat_id: chatId,
      text: 'Please send a screenshot photo or transaction ID text.',
    });
    return;
  }

  await db
    .update(orders)
    .set({
      status: 'AWAITING_APPROVAL',
      paymentProof: proofText.slice(0, 1000),
      paymentFileId: proofFileId,
    })
    .where(eq(orders.orderCode, pending.orderCode))
    .run();
  await kv.delete(`awaiting_proof:${userId}`);

  const cfg = await getBotConfig();
  if (cfg.ownerId) {
    const summary = [
      `<b>Payment Verification Needed</b>`,
      `<b>Order:</b> <code>${escapeHtml(pending.orderCode)}</code>`,
      `<b>Customer:</b> ${escapeHtml(pending.fullName)} (${escapeHtml(pending.username || 'no username')})`,
      `<b>User ID:</b> <code>${pending.telegramUserId}</code>`,
      `<b>Plan:</b> ${escapeHtml(pending.planLabel)}`,
      `<b>Amount:</b> ${escapeHtml(formatMmk(pending.amountMmk))}`,
      `<b>Reference/Note:</b> ${escapeHtml(proofText)}`,
    ].join('\n');

    const markup = {
      inline_keyboard: [
        [
          { text: '✅ Approve & Issue Key', callback_data: `approve:${pending.orderCode}` },
          { text: '❌ Reject', callback_data: `reject:${pending.orderCode}` },
        ],
      ],
    };

    if (photo?.file_id) {
      await api.sendPhoto({
        chat_id: cfg.ownerId,
        photo: photo.file_id,
        caption: summary,
        parse_mode: 'HTML',
        reply_markup: markup,
      });
    } else if (doc?.file_id) {
      await api.sendDocument({
        chat_id: cfg.ownerId,
        document: doc.file_id,
        caption: summary,
        parse_mode: 'HTML',
        reply_markup: markup,
      });
    } else {
      await api.sendMessage({
        chat_id: cfg.ownerId,
        text: summary,
        parse_mode: 'HTML',
        reply_markup: markup,
      });
    }
  }

  await api.sendMessage({
    chat_id: chatId,
    text: [
      `Payment proof received for order <code>${escapeHtml(pending.orderCode)}</code>.`,
      'Your order is now awaiting owner approval. You will receive your <code>TGV1.</code> activation key here automatically once approved.',
    ].join('\n'),
    parse_mode: 'HTML',
  });
}
