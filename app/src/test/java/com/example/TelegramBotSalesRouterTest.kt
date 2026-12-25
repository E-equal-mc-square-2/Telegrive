package com.example

import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.LicensePlanType
import com.example.domain.model.TelegramUser
import com.example.domain.telegram.TelegramBotSalesRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TelegramBotSalesRouterTest {

    @Test
    fun testDirectOwnerDmDeepLinkFormat() {
        val uri = TelegramBotSalesRouter.buildDeepLink("Aether Cloud (500 GB)")
        assertNotNull(uri)
        assertEquals("https", uri.scheme)
        assertEquals("t.me", uri.authority)
        assertEquals("/E_equal_mc_squared", uri.path)
        val text = uri.getQueryParameter("text").orEmpty()
        assertTrue(text.contains("KilooDrive"))
        assertTrue(text.contains("500 GB"))
    }

    @Test
    fun testDirectOrderUriPrefillsPickedPlanAndUserInfo() {
        val tierPro = DefaultPricingCatalog.initialTiers.first { it.id == "tier_pro_monthly" }
        val buyer = TelegramUser(4242L, "Min", "Khant", "minkhant", "+95912345678")

        val customUri = TelegramBotSalesRouter.buildDirectOrderUri(
            tier = tierPro,
            billingCycle = LicensePlanType.CUSTOM,
            currentUser = buyer,
            customMonths = 6
        )
        assertEquals("/E_equal_mc_squared", customUri.path)
        val msg = customUri.getQueryParameter("text").orEmpty()
        assertTrue(msg.contains("Pro Monthly"))
        assertTrue(msg.contains("Custom 6 Month(s)"))
        assertTrue(msg.contains("+95912345678"))
        assertTrue(msg.contains("@minkhant"))
    }

    @Test
    fun testValidMonthlyYearlyAndCustomMappings() {
        assertEquals("50gb_monthly", TelegramBotSalesRouter.mapTierToBotPlanId("tier_50gb", LicensePlanType.MONTHLY))
        assertEquals("50gb_yearly", TelegramBotSalesRouter.mapTierToBotPlanId("tier_50gb", LicensePlanType.YEARLY))
        assertEquals("500gb_custom", TelegramBotSalesRouter.mapTierToBotPlanId("tier_500gb", LicensePlanType.CUSTOM))
        assertEquals("10tb_yearly", TelegramBotSalesRouter.mapTierToBotPlanId("tier_10tb", LicensePlanType.YEARLY))
        assertNull(TelegramBotSalesRouter.mapTierToBotPlanId("unknown_tier", LicensePlanType.MONTHLY))
    }
}
