import { table, integer, text, sql, index } from 'sdk/db';

export const orders = table(
  'orders',
  {
    id: integer('id').primaryKey({ autoIncrement: true }),
    orderCode: text('order_code').notNull().unique(),
    telegramUserId: integer('telegram_user_id').notNull(),
    chatId: integer('chat_id').notNull(),
    username: text('username'),
    fullName: text('full_name'),
    botPlanId: text('bot_plan_id').notNull(),
    planLabel: text('plan_label').notNull(),
    amountMmk: integer('amount_mmk').notNull(),
    status: text('status').notNull().default('PENDING_PAYMENT'),
    paymentProof: text('payment_proof'),
    paymentFileId: text('payment_file_id'),
    licenseId: text('license_id'),
    createdAt: integer('created_at', { mode: 'timestamp' }).default(sql`(unixepoch())`),
    updatedAt: integer('updated_at', { mode: 'timestamp' }).default(sql`(unixepoch())`),
  },
  (t) => ({
    userIdx: index('idx_orders_user_id').on(t.telegramUserId),
    statusIdx: index('idx_orders_status').on(t.status),
  }),
);

export const issuedLicenses = table(
  'issued_licenses',
  {
    id: integer('id').primaryKey({ autoIncrement: true }),
    licenseId: text('license_id').notNull().unique(),
    telegramUserId: integer('telegram_user_id').notNull(),
    planName: text('plan_name').notNull(),
    planType: text('plan_type').notNull(),
    quotaBytes: integer('quota_bytes').notNull(),
    durationDays: integer('duration_days').notNull(),
    amountMmk: integer('amount_mmk').notNull().default(0),
    issuedBy: text('issued_by').notNull(),
    note: text('note'),
    issuedAtMs: integer('issued_at_ms').notNull(),
    expiresAtMs: integer('expires_at_ms').notNull(),
    revoked: integer('revoked', { mode: 'boolean' }).notNull().default(false),
  },
  (t) => ({
    uidIdx: index('idx_licenses_user_id').on(t.telegramUserId),
  }),
);
