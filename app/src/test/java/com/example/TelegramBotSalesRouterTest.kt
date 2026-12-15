package com.example

import com.example.domain.model.LicensePlanType
import com.example.domain.telegram.TelegramBotSalesRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TelegramBotSalesRouterTest {

    @Test
    fun testDeepLinkBuilderFormat() {
        val uri = TelegramBotSalesRouter.buildDeepLink("50gb_monthly")
        assertNotNull(uri)
        assertEquals("https", uri.scheme)
        assertEquals("t.me", uri.authority)
        assertEquals("/Telegrive_Plan_Seller_Bot", uri.path)
        assertEquals("buy_50gb_monthly", uri.getQueryParameter("start"))
        assertEquals("https://t.me/Telegrive_Plan_Seller_Bot?start=buy_50gb_monthly", uri.toString())
    }

    @Test
    fun testValidMonthlyAndYearlyMappings() {
        assertEquals("50gb_monthly", TelegramBotSalesRouter.mapTierToBotPlanId("tier_50gb", LicensePlanType.MONTHLY))
        assertEquals("50gb_yearly", TelegramBotSalesRouter.mapTierToBotPlanId("tier_50gb", LicensePlanType.YEARLY))
        assertEquals("1tb_monthly", TelegramBotSalesRouter.mapTierToBotPlanId("tier_1tb", LicensePlanType.MONTHLY))
        assertEquals("10tb_yearly", TelegramBotSalesRouter.mapTierToBotPlanId("tier_10tb", LicensePlanType.YEARLY))
    }

    @Test
    fun testMissingMappingsAndCustomBillingReturnNull() {
        // CUSTOM billing cycle is unconfigured and returns null
        assertNull(TelegramBotSalesRouter.mapTierToBotPlanId("tier_50gb", LicensePlanType.CUSTOM))
        assertNull(TelegramBotSalesRouter.mapTierToBotPlanId("tier_1tb", LicensePlanType.CUSTOM))

        // Unknown tier ID returns null
        assertNull(TelegramBotSalesRouter.mapTierToBotPlanId("unknown_tier", LicensePlanType.MONTHLY))
    }
}
