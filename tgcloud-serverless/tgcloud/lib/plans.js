export const GB = 1024 * 1024 * 1024;
export const TB = 1024 * GB;

export const PROMO_DISCOUNT_PERCENT = 30;
export const YEARLY_DISCOUNT_PERCENT = 25;

export const TIERS = [
  { id: 'tier_50gb', slug: '50gb', title: 'Vanta Pulse (50 GB)', quotaBytes: 50 * GB, baseMonthlyMmk: 5_000 },
  { id: 'tier_100gb', slug: '100gb', title: 'Nebula Vault (100 GB)', quotaBytes: 100 * GB, baseMonthlyMmk: 10_000 },
  { id: 'tier_250gb', slug: '250gb', title: 'Quantum Core (250 GB)', quotaBytes: 250 * GB, baseMonthlyMmk: 22_000 },
  { id: 'tier_500gb', slug: '500gb', title: 'Aether Cloud (500 GB)', quotaBytes: 500 * GB, baseMonthlyMmk: 40_000 },
  { id: 'tier_1tb', slug: '1tb', title: 'Eternity Prime (1 TB)', quotaBytes: 1 * TB, baseMonthlyMmk: 70_000 },
  { id: 'tier_2tb', slug: '2tb', title: 'Titan Infinite (2 TB)', quotaBytes: 2 * TB, baseMonthlyMmk: 120_000 },
  { id: 'tier_5tb', slug: '5tb', title: 'Cosmos Titan (5 TB)', quotaBytes: 5 * TB, baseMonthlyMmk: 240_000 },
  { id: 'tier_10tb', slug: '10tb', title: 'Galaxy Supreme (10 TB)', quotaBytes: 10 * TB, baseMonthlyMmk: 400_000 },
];

export function effectiveMonthlyPriceMmk(baseMonthlyMmk) {
  return Math.trunc((baseMonthlyMmk * (100 - PROMO_DISCOUNT_PERCENT)) / 100);
}

export function effectiveYearlyPriceMmk(baseMonthlyMmk) {
  const annualBase = effectiveMonthlyPriceMmk(baseMonthlyMmk) * 12;
  return Math.trunc((annualBase * (100 - YEARLY_DISCOUNT_PERCENT)) / 100);
}

const PLAN_MAP = new Map();
for (const tier of TIERS) {
  const monthlyMmk = effectiveMonthlyPriceMmk(tier.baseMonthlyMmk);
  const yearlyMmk = effectiveYearlyPriceMmk(tier.baseMonthlyMmk);

  PLAN_MAP.set(`${tier.slug}_monthly`, {
    botPlanId: `${tier.slug}_monthly`,
    tierId: tier.id,
    title: tier.title,
    planName: `${tier.title} Monthly`,
    planType: 'MONTHLY',
    quotaBytes: tier.quotaBytes,
    durationDays: 30,
    durationMonths: 1,
    originalPriceMmk: tier.baseMonthlyMmk,
    priceMmk: monthlyMmk,
    discountSummary: '30% Forever Sale',
  });

  PLAN_MAP.set(`${tier.slug}_yearly`, {
    botPlanId: `${tier.slug}_yearly`,
    tierId: tier.id,
    title: tier.title,
    planName: `${tier.title} Yearly`,
    planType: 'YEARLY',
    quotaBytes: tier.quotaBytes,
    durationDays: 365,
    durationMonths: 12,
    originalPriceMmk: tier.baseMonthlyMmk * 12,
    priceMmk: yearlyMmk,
    discountSummary: '30% Forever Sale + 25% Yearly Off',
  });
}

export function getBotPlanById(botPlanId) {
  if (!botPlanId) return null;
  return PLAN_MAP.get(String(botPlanId).trim().toLowerCase()) ?? null;
}

export function listPlansByCycle(cycle = 'MONTHLY') {
  const target = cycle.toUpperCase() === 'YEARLY' ? 'YEARLY' : 'MONTHLY';
  return Array.from(PLAN_MAP.values()).filter((p) => p.planType === target);
}

export function formatMmk(amount) {
  return `${Number(amount).toLocaleString('en-US')} MMK`;
}

export function formatStorage(bytes) {
  if (bytes >= TB) {
    const tb = bytes / TB;
    return `${Number.isInteger(tb) ? tb : tb.toFixed(1)} TB`;
  }
  const gb = bytes / GB;
  return `${Number.isInteger(gb) ? gb : gb.toFixed(1)} GB`;
}
