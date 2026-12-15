package com.example.domain.telegram

import android.net.Uri
import com.example.domain.model.LicensePlanType

object TelegramBotSalesRouter {
    const val BOT_USERNAME = "Telegrive_Plan_Seller_Bot"

    fun buildDeepLink(botPlanId: String): Uri {
        return Uri.Builder()
            .scheme("https")
            .authority("t.me")
            .appendPath(BOT_USERNAME)
            .appendQueryParameter("start", "buy_$botPlanId")
            .build()
    }

    fun mapTierToBotPlanId(tierId: String, billingCycle: LicensePlanType): String? {
        // CUSTOM is not supported / unconfigured per instructions
        if (billingCycle == LicensePlanType.CUSTOM) return null

        return when (tierId) {
            "tier_50gb" -> when (billingCycle) {
                LicensePlanType.MONTHLY -> "50gb_monthly"
                LicensePlanType.YEARLY -> "50gb_yearly"
                else -> null
            }
            "tier_100gb" -> when (billingCycle) {
                LicensePlanType.MONTHLY -> "100gb_monthly"
                LicensePlanType.YEARLY -> "100gb_yearly"
                else -> null
            }
            "tier_250gb" -> when (billingCycle) {
                LicensePlanType.MONTHLY -> "250gb_monthly"
                LicensePlanType.YEARLY -> "250gb_yearly"
                else -> null
            }
            "tier_500gb" -> when (billingCycle) {
                LicensePlanType.MONTHLY -> "500gb_monthly"
                LicensePlanType.YEARLY -> "500gb_yearly"
                else -> null
            }
            "tier_1tb" -> when (billingCycle) {
                LicensePlanType.MONTHLY -> "1tb_monthly"
                LicensePlanType.YEARLY -> "1tb_yearly"
                else -> null
            }
            "tier_2tb" -> when (billingCycle) {
                LicensePlanType.MONTHLY -> "2tb_monthly"
                LicensePlanType.YEARLY -> "2tb_yearly"
                else -> null
            }
            "tier_5tb" -> when (billingCycle) {
                LicensePlanType.MONTHLY -> "5tb_monthly"
                LicensePlanType.YEARLY -> "5tb_yearly"
                else -> null
            }
            "tier_10tb" -> when (billingCycle) {
                LicensePlanType.MONTHLY -> "10tb_monthly"
                LicensePlanType.YEARLY -> "10tb_yearly"
                else -> null
            }
            else -> null
        }
    }
}
