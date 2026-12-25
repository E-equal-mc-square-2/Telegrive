package com.example

import com.example.data.preferences.UserPreferencesState
import com.example.domain.model.DefaultPricingCatalog
import com.example.util.ProgressThrottler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductTruthAndThemeTest {

    @Test
    fun cleanOriginalThemeIsDefaultAndAiStartsOff() {
        val defaults = UserPreferencesState()
        assertEquals("CLEAN_ORIGINAL", defaults.appThemeStyle)
        assertEquals("READ_ONLY", defaults.deVantaPermissionScope)
        assertFalse(defaults.deVantaEnabled)
    }

    @Test
    fun pricingCatalogContainsNoFakeTbPlansOrForeverSales() {
        val tiers = DefaultPricingCatalog.initialTiers
        assertTrue(tiers.isNotEmpty())
        tiers.forEach { tier ->
            val label = tier.label.lowercase()
            val promo = tier.promoLabel.orEmpty().lowercase()
            assertFalse("Unexpected TB plan: ${tier.label}", label.contains("500tb") || label.contains("500 tb") || label.contains(" tb"))
            assertFalse(
                "Unexpected forever sale badge: ${tier.promoLabel}",
                promo.contains("forever") && (promo.contains("sale") || promo.contains("off") || promo.contains("%"))
            )
        }
        assertTrue(tiers.any { it.id == "tier_free" && it.monthlyPriceMmk == 0L })
    }

    @Test
    fun progressThrottlerLimitsUpdatesToFourPerSecondWithBoundaries() {
        val throttler = ProgressThrottler(minIntervalMs = 250L)
        assertTrue(throttler.shouldEmit(0, nowMs = 0L))
        assertFalse(throttler.shouldEmit(10, nowMs = 50L))
        assertFalse(throttler.shouldEmit(20, nowMs = 200L))
        assertTrue(throttler.shouldEmit(25, nowMs = 250L))
        assertFalse(throttler.shouldEmit(30, nowMs = 350L))
        assertTrue(throttler.shouldEmit(100, nowMs = 360L)) // Boundary 100 always emits
    }
}
