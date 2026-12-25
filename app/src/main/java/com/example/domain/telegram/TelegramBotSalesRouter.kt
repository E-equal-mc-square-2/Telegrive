package com.example.domain.telegram

import android.net.Uri
import com.example.domain.model.LicensePlanType
import com.example.domain.model.PricingTier
import com.example.domain.model.TelegramUser
import com.example.ui.util.Formatters

/**
 * Routes all KilooDrive plan orders directly to the Owner's personal Telegram DM
 * (`@E_equal_mc_squared`) with the selected plan, billing cycle, price, and buyer details pre-filled.
 */
object TelegramBotSalesRouter {
    const val OWNER_HANDLE = "E_equal_mc_squared"

    fun buildDeepLink(planTitle: String): Uri {
        val encodedText = Uri.encode(
            "Hello! I want to order KilooDrive $planTitle. Please send my offline secure license key."
        )
        return Uri.parse("https://t.me/$OWNER_HANDLE?text=$encodedText")
    }

    fun buildDirectOrderUri(
        tier: PricingTier,
        billingCycle: LicensePlanType,
        currentUser: TelegramUser? = null,
        customMonths: Int? = null
    ): Uri {
        val cycleDetails = when (billingCycle) {
            LicensePlanType.MONTHLY -> "${Formatters.formatMmk(tier.effectiveMonthlyPriceMmk())} / month (Monthly)"
            LicensePlanType.YEARLY -> "${Formatters.formatMmk(tier.effectiveYearlyPriceMmk())} / year (Yearly +${tier.yearlyDiscountPercent}% Extra Off)"
            LicensePlanType.CUSTOM -> {
                val months = (customMonths ?: 3).coerceAtLeast(1)
                "Custom $months Month(s)"
            }
        }
        val buyerInfoParts = buildList {
            currentUser?.phoneNumber?.takeIf { it.isNotBlank() }?.let { add("Phone: $it") }
            currentUser?.username?.takeIf { it.isNotBlank() }?.let { add("Telegram: @$it") }
            currentUser?.displayName?.takeIf { it.isNotBlank() }?.let { add("Name: $it") }
        }
        val buyerLine = if (buyerInfoParts.isNotEmpty()) {
            "\n" + buyerInfoParts.joinToString(" | ")
        } else {
            ""
        }
        val msg = "Hello Kyaw Zayar! I want to order KilooDrive:\n" +
            "• Plan: ${tier.label}\n" +
            "• Billing: $cycleDetails" +
            buyerLine +
            "\nPlease generate my private offline license key."

        return Uri.parse("https://t.me/$OWNER_HANDLE?text=${Uri.encode(msg)}")
    }

    fun mapTierToBotPlanId(tierId: String, billingCycle: LicensePlanType): String? {
        return when (tierId) {
            "tier_50gb" -> "50gb_${billingCycle.name.lowercase()}"
            "tier_100gb" -> "100gb_${billingCycle.name.lowercase()}"
            "tier_250gb" -> "250gb_${billingCycle.name.lowercase()}"
            "tier_500gb" -> "500gb_${billingCycle.name.lowercase()}"
            "tier_1tb" -> "1tb_${billingCycle.name.lowercase()}"
            "tier_2tb" -> "2tb_${billingCycle.name.lowercase()}"
            "tier_5tb" -> "5tb_${billingCycle.name.lowercase()}"
            "tier_10tb" -> "10tb_${billingCycle.name.lowercase()}"
            else -> null
        }
    }
}
