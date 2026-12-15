from dataclasses import dataclass
from typing import Dict

GB = 1024 * 1024 * 1024
TB = 1024 * GB


@dataclass(frozen=True)
class BotPlan:
    bot_plan_id: str
    tier_id: str
    plan_name: str
    quota_bytes: int
    plan_type: str  # "MONTHLY" or "YEARLY"
    duration_days: int
    base_monthly_mmk: int
    promo_discount_percent: int = 30
    yearly_discount_percent: int = 25

    @property
    def effective_monthly_mmk(self) -> int:
        return (self.base_monthly_mmk * (100 - self.promo_discount_percent)) // 100

    @property
    def price_mmk(self) -> int:
        if self.plan_type == "MONTHLY":
            return self.effective_monthly_mmk
        annual_base = self.effective_monthly_mmk * 12
        return (annual_base * (100 - self.yearly_discount_percent)) // 100


FREE_PLAN_NAME = "Kiddo (10 GB)"
FREE_PLAN_QUOTA_BYTES = 10 * GB

_TIER_SPECS = [
    ("tier_50gb", "50gb", "Vanta Pulse (50 GB)", 50 * GB, 5_000),
    ("tier_100gb", "100gb", "Nebula Vault (100 GB)", 100 * GB, 10_000),
    ("tier_250gb", "250gb", "Quantum Core (250 GB)", 250 * GB, 22_000),
    ("tier_500gb", "500gb", "Aether Cloud (500 GB)", 500 * GB, 40_000),
    ("tier_1tb", "1tb", "Eternity Prime (1 TB)", 1 * TB, 70_000),
    ("tier_2tb", "2tb", "Titan Infinite (2 TB)", 2 * TB, 120_000),
    ("tier_5tb", "5tb", "Cosmos Titan (5 TB)", 5 * TB, 240_000),
    ("tier_10tb", "10tb", "Galaxy Supreme (10 TB)", 10 * TB, 400_000),
]

PLANS: Dict[str, BotPlan] = {}
for _tier_id, _slug, _name, _quota, _base_mmk in _TIER_SPECS:
    m_id = f"{_slug}_monthly"
    y_id = f"{_slug}_yearly"
    PLANS[m_id] = BotPlan(
        bot_plan_id=m_id,
        tier_id=_tier_id,
        plan_name=_name,
        quota_bytes=_quota,
        plan_type="MONTHLY",
        duration_days=30,
        base_monthly_mmk=_base_mmk,
    )
    PLANS[y_id] = BotPlan(
        bot_plan_id=y_id,
        tier_id=_tier_id,
        plan_name=_name,
        quota_bytes=_quota,
        plan_type="YEARLY",
        duration_days=365,
        base_monthly_mmk=_base_mmk,
    )
