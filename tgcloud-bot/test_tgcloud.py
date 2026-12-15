import unittest

from plans import FREE_PLAN_NAME, PLANS


class TestPlansCatalog(unittest.TestCase):
    def test_plan_names_include_storage_size(self):
        self.assertIn("(10 GB)", FREE_PLAN_NAME)
        for plan in PLANS.values():
            self.assertTrue(
                plan.plan_name.endswith(" GB)") or plan.plan_name.endswith(" TB)"),
                f"Missing storage size suffix in {plan.plan_name}",
            )

    def test_yearly_plus_25_percent_discount(self):
        m = PLANS["50gb_monthly"]
        y = PLANS["50gb_yearly"]
        self.assertEqual(3_500, m.price_mmk)  # 5000 * 0.70 (Forever 30% Off)
        self.assertEqual(31_500, y.price_mmk)  # (3500 * 12) * 0.75 (+25% Yearly Off)


if __name__ == "__main__":
    unittest.main()
