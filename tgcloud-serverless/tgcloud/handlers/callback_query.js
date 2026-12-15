import { api, db } from 'sdk';
import { eq } from 'sdk/db';
import { orders } from '../schema.js';
import { isOwner } from '../lib/config.js';
import { formatMmk, getBotPlanById } from '../lib/plans.js';
import { issueAndRecordLicense } from '../lib/licensing.js';
import {
  buildPlanCatalogView,
  createPendingOrderAndPrompt,
  escapeHtml,
} from '../lib/orders.js';

export default async function (query) {
  if (!query || !query.data || !query.from) return;

  const data = String(query.data);
  const callerId = query.from.id;
  const chatId = query.message?.chat?.id ?? callerId;
  const messageId = query.message?.message_id;

  if (data.startsWith('cycle:')) {
    const cycle = data.slice(6);
    const view = buildPlanCatalogView(cycle);
    if (messageId) {
      await api.editMessageText({
        chat_id: chatId,
        message_id: messageId,
        text: view.text,
        reply_markup: view.reply_markup,
        parse_mode: 'HTML',
      });
    }
    await api.answerCallbackQuery({ callback_query_id: query.id });
    return;
  }

  if (data.startsWith('select_plan:')) {
    const botPlanId = data.slice(12).trim();
    const plan = getBotPlanById(botPlanId);
    if (!plan) {
      await api.answerCallbackQuery({
        callback_query_id: query.id,
        text: 'This plan is currently unavailable.',
        show_alert: true,
      });
      return;
    }
    await api.answerCallbackQuery({ callback_query_id: query.id, text: `Selected ${plan.planName}` });
    await createPendingOrderAndPrompt({ chatId, fromUser: query.from, plan });
    return;
  }

  if (data.startsWith('approve:')) {
    if (!(await isOwner(callerId))) {
      await api.answerCallbackQuery({
        callback_query_id: query.id,
        text: 'Owner permission required.',
        show_alert: true,
      });
      return;
    }

    const orderCode = data.slice(8).trim();
    const order = await db.select().from(orders).where(eq(orders.orderCode, orderCode)).get();
    if (!order) {
      await api.answerCallbackQuery({
        callback_query_id: query.id,
        text: 'Order not found.',
        show_alert: true,
      });
      return;
    }
    if (order.status === 'APPROVED') {
      await api.answerCallbackQuery({
        callback_query_id: query.id,
        text: `Already approved (License ${order.licenseId ?? ''})`,
        show_alert: true,
      });
      return;
    }

    const plan = getBotPlanById(order.botPlanId);
    if (!plan) {
      await api.answerCallbackQuery({
        callback_query_id: query.id,
        text: `Plan configuration missing for ${order.botPlanId}`,
        show_alert: true,
      });
      return;
    }

    const issued = await issueAndRecordLicense({
      telegramUserId: order.telegramUserId,
      quotaBytes: plan.quotaBytes,
      planName: plan.planName,
      planType: plan.planType,
      durationDays: plan.durationDays,
      amountMmk: order.amountMmk,
      issuedBy: 'BOT_SALE',
      note: `Order ${order.orderCode}`,
    });

    await db
      .update(orders)
      .set({
        status: 'APPROVED',
        licenseId: issued.payload.licenseId,
      })
      .where(eq(orders.orderCode, orderCode))
      .run();

    await api.sendMessage({
      chat_id: order.chatId,
      text: [
        `<b>Payment Verified — License Activated!</b>`,
        `<b>Order:</b> <code>${escapeHtml(order.orderCode)}</code>`,
        `<b>License ID:</b> <code>${escapeHtml(issued.payload.licenseId)}</code>`,
        `<b>Plan:</b> ${escapeHtml(plan.planName)} (${plan.durationDays} days)`,
        `<b>Bound Telegram ID:</b> <code>${order.telegramUserId}</code>`,
        '',
        'Copy your activation token below and paste it into <b>Telegrive → Premium → Activate License</b>:',
        '',
        `<code>${escapeHtml(issued.token)}</code>`,
      ].join('\n'),
      parse_mode: 'HTML',
    });

    const approvedText = [
      `✅ <b>APPROVED &amp; DELIVERED</b>`,
      `<b>Order:</b> <code>${escapeHtml(order.orderCode)}</code>`,
      `<b>License ID:</b> <code>${escapeHtml(issued.payload.licenseId)}</code>`,
      `<b>Customer ID:</b> <code>${order.telegramUserId}</code>`,
      `<b>Plan:</b> ${escapeHtml(plan.planName)} (${escapeHtml(formatMmk(order.amountMmk))})`,
    ].join('\n');

    if (messageId) {
      if (query.message?.caption !== undefined) {
        await api.editMessageCaption({
          chat_id: chatId,
          message_id: messageId,
          caption: approvedText,
          parse_mode: 'HTML',
        });
      } else {
        await api.editMessageText({
          chat_id: chatId,
          message_id: messageId,
          text: approvedText,
          parse_mode: 'HTML',
        });
      }
    }

    await api.answerCallbackQuery({
      callback_query_id: query.id,
      text: `License ${issued.payload.licenseId} issued and sent!`,
    });
    return;
  }

  if (data.startsWith('reject:')) {
    if (!(await isOwner(callerId))) {
      await api.answerCallbackQuery({
        callback_query_id: query.id,
        text: 'Owner permission required.',
        show_alert: true,
      });
      return;
    }

    const orderCode = data.slice(7).trim();
    const order = await db.select().from(orders).where(eq(orders.orderCode, orderCode)).get();
    if (!order) {
      await api.answerCallbackQuery({ callback_query_id: query.id, text: 'Order not found.' });
      return;
    }

    await db
      .update(orders)
      .set({ status: 'REJECTED' })
      .where(eq(orders.orderCode, orderCode))
      .run();

    await api.sendMessage({
      chat_id: order.chatId,
      text: [
        `Order <code>${escapeHtml(order.orderCode)}</code> could not be verified.`,
        'Please double-check your transfer details and send /plans to submit again or contact support.',
      ].join('\n'),
      parse_mode: 'HTML',
    });

    const rejectedText = `❌ <b>REJECTED</b> — Order <code>${escapeHtml(order.orderCode)}</code> (User <code>${order.telegramUserId}</code>)`;
    if (messageId) {
      if (query.message?.caption !== undefined) {
        await api.editMessageCaption({
          chat_id: chatId,
          message_id: messageId,
          caption: rejectedText,
          parse_mode: 'HTML',
        });
      } else {
        await api.editMessageText({
          chat_id: chatId,
          message_id: messageId,
          text: rejectedText,
          parse_mode: 'HTML',
        });
      }
    }

    await api.answerCallbackQuery({ callback_query_id: query.id, text: 'Order rejected.' });
  }
}
