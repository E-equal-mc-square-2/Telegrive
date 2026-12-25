package com.example.data.ai

import android.util.Log
import com.example.domain.model.PriceAnnouncement
import com.example.domain.model.PricingTier
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.UUID

private const val TAG = "OwnerPricingAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class TierPriceDiff(
    val previous: PricingTier,
    val updated: PricingTier
) {
    val changed: Boolean
        get() = previous.monthlyPriceMmk != updated.monthlyPriceMmk ||
            previous.promoDiscountPercent != updated.promoDiscountPercent ||
            previous.yearlyDiscountPercent != updated.yearlyDiscountPercent ||
            (previous.promoLabel ?: "") != (updated.promoLabel ?: "") ||
            previous.isEnabled != updated.isEnabled
}

data class AiPricingProposal(
    val rationale: String,
    val updatedTiers: List<PricingTier>,
    val diffs: List<TierPriceDiff>,
    val announcement: PriceAnnouncement
)

sealed interface PricingAiUiState {
    data object Idle : PricingAiUiState
    data object Loading : PricingAiUiState
    data class Streaming(val statusText: String) : PricingAiUiState
    data class ProposalReady(val proposal: AiPricingProposal) : PricingAiUiState
    data class Error(val message: String) : PricingAiUiState
}

/**
 * Owner-only Firebase AI Logic service strictly scoped to:
 * 1) Calculating KilooDrive MMK subscription price updates.
 * 2) Writing customer-facing announcements when plan prices change.
 */
class OwnerPricingAiService {

    private val pricingProposalSchema = Schema.obj(
        properties = mapOf(
            "rationale" to Schema.string(
                description = "Concise explanation of the calculated price adjustments in MMK."
            ),
            "tierAdjustments" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "tierId" to Schema.string(description = "Exact existing tier ID, e.g. tier_500tb"),
                        "monthlyPriceMmk" to Schema.integer(description = "Base monthly price in MMK (0 for Kiddo 10GB free tier)"),
                        "yearlyDiscountPercent" to Schema.integer(description = "Extra yearly discount percentage from 0 to 70"),
                        "promoLabel" to Schema.string(description = "Short promotional badge label or empty string"),
                        "promoDiscountPercent" to Schema.integer(description = "Promo discount percentage from 0 to 80"),
                        "isEnabled" to Schema.boolean(description = "Whether the plan is enabled for users")
                    )
                ),
                description = "Only include tiers that exist in the provided catalog."
            ),
            "announcementTitle" to Schema.string(description = "Short announcement headline (max 90 chars)"),
            "announcementMessage" to Schema.string(description = "Friendly, clear customer announcement explaining the price update and savings."),
            "announcementBadge" to Schema.string(description = "Short 2-3 word pill badge such as Price Update or 500 TB Launch"),
            "effectiveNote" to Schema.string(description = "Short timing/validity note, e.g. Effective immediately for new orders & renewals"),
            "changedSummary" to Schema.string(description = "One-line summary of the main plan rates after adjustment")
        )
    )

    private val sharedSystemInstruction = content {
        text(
            """
            You are strictly the KilooDrive Owner Pricing Calculator and Plan Announcement Writer.
            Your ONLY responsibilities are:
            1) Calculating fair, mathematically consistent Myanmar Kyat (MMK) subscription prices for KilooDrive cloud storage tiers based on the Owner's instructions.
            2) Writing a clear, honest, friendly customer announcement summarizing the price change.

            Strict mathematical & discount rules:
            - CRITICAL: When the Owner instruction asks for "X% off", "discount", "reduce", or "lower", you MUST SUBTRACT / REDUCE the price by X% (i.e. lower monthlyPriceMmk or set promoDiscountPercent = X). NEVER increase prices or add percentages when a discount is requested.
            - Only return adjustments for tierIds provided in the prompt. Never invent unknown tierIds.
            - Keep 'tier_kiddo' (10 GB) at monthlyPriceMmk = 0 unless the Owner explicitly asks otherwise.
            - Preserve monotonic value progression so larger storage tiers remain better value per GB/TB than smaller tiers, and keep Cosmic Galaxy Plan (500 TB / tier_500tb) reasonably affordable in MMK.
            - Prices in monthlyPriceMmk should be clean rounded MMK amounts (e.g. multiples of 500 or 1000 MMK).
            - Refrain from answering general non-pricing chat topics; if asked anything unrelated to KilooDrive pricing, keep current prices unchanged and state in rationale that AI is strictly limited to pricing updates.
            """.trimIndent()
        )
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = sharedSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = pricingProposalSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW keeps latency low.
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary pricing model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary pricing model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun calculatePricingAndAnnouncement(
        currentTiers: List<PricingTier>,
        ownerInstruction: String,
        onStreamProgress: (String) -> Unit
    ): Result<AiPricingProposal> {
        val cleanInstruction = ownerInstruction.trim()
        if (cleanInstruction.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter a pricing goal or instruction first."))
        }

        return try {
            val catalogSnapshotText = currentTiers.joinToString("\n") { tier ->
                val effMonthly = tier.effectiveMonthlyPriceMmk()
                val effYearly = tier.effectiveYearlyPriceMmk()
                "- tierId=${tier.id} | label=\"${tier.label}\" | baseMonthlyMmk=${tier.monthlyPriceMmk} | promoDiscountPercent=${tier.promoDiscountPercent} | promoLabel=\"${tier.promoLabel.orEmpty()}\" | effectiveMonthlyMmk=$effMonthly | yearlyDiscountPercent=${tier.yearlyDiscountPercent} | effectiveYearlyMmk=$effYearly | isEnabled=${tier.isEnabled}"
            }

            val prompt = """
                Current KilooDrive Storage Pricing Catalog:
                $catalogSnapshotText

                Owner Pricing Instruction:
                $cleanInstruction

                Calculate the updated MMK prices for the relevant tiers and write the customer-facing announcement.
                Include every tier whose price, discount, promo label, or enabled status should change in 'tierAdjustments' (or all paid tiers for catalog-wide adjustments).
            """.trimIndent()

            val jsonString = runWithFallback { model ->
                onStreamProgress("Calculating updated plan prices...")
                val buffer = StringBuilder()
                var emittedChunkNotice = false
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        if (!emittedChunkNotice) {
                            emittedChunkNotice = true
                            onStreamProgress("Drafting price announcement...")
                        }
                    }
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                return Result.failure(IllegalStateException("AI returned an empty pricing response."))
            }

            val parsed = parseProposalJson(
                rawJson = jsonString,
                currentTiers = currentTiers,
                ownerInstruction = cleanInstruction
            )
            Result.success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI pricing calculation timed out", e)
            Result.failure(IllegalStateException("AI pricing request timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI pricing calculation failed", e)
            Result.failure(e)
        }
    }

    internal fun parseProposalJson(
        rawJson: String,
        currentTiers: List<PricingTier>,
        ownerInstruction: String = ""
    ): AiPricingProposal {
        val root = JSONObject(rawJson)
        val rationale = root.optString("rationale").trim().ifBlank {
            "Calculated updated pricing for KilooDrive storage tiers."
        }
        val adjustmentsArray = root.optJSONArray("tierAdjustments")
        val adjustmentsById = mutableMapOf<String, PricingTier>()
        val existingById = currentTiers.associateBy { it.id }

        val discountMode = isDiscountInstruction(ownerInstruction)
        val explicitDiscountPct = if (discountMode) extractRequestedDiscountPercent(ownerInstruction) else null

        if (adjustmentsArray != null) {
            for (i in 0 until adjustmentsArray.length()) {
                val obj = adjustmentsArray.optJSONObject(i) ?: continue
                val tierId = obj.optString("tierId").trim()
                val base = existingById[tierId] ?: continue

                val nextMonthly = if (obj.has("monthlyPriceMmk")) {
                    obj.optLong("monthlyPriceMmk", base.monthlyPriceMmk).coerceIn(0L, 50_000_000L)
                } else {
                    base.monthlyPriceMmk
                }
                val nextYearlyDiscount = if (obj.has("yearlyDiscountPercent")) {
                    obj.optInt("yearlyDiscountPercent", base.yearlyDiscountPercent).coerceIn(0, 75)
                } else {
                    base.yearlyDiscountPercent
                }
                val nextPromoDiscount = if (obj.has("promoDiscountPercent")) {
                    obj.optInt("promoDiscountPercent", base.promoDiscountPercent).coerceIn(0, 80)
                } else {
                    base.promoDiscountPercent
                }
                val nextPromoLabel = if (obj.has("promoLabel")) {
                    obj.optString("promoLabel").trim().take(60).takeIf { it.isNotEmpty() }
                } else {
                    base.promoLabel
                }
                val nextEnabled = if (obj.has("isEnabled")) {
                    obj.optBoolean("isEnabled", base.isEnabled)
                } else {
                    base.isEnabled
                }

                val candidate = base.copy(
                    monthlyPriceMmk = nextMonthly,
                    yearlyDiscountPercent = nextYearlyDiscount,
                    promoLabel = nextPromoLabel,
                    promoDiscountPercent = nextPromoDiscount,
                    isEnabled = nextEnabled
                )
                adjustmentsById[tierId] = enforceDiscountSanity(
                    base = base,
                    candidate = candidate,
                    discountMode = discountMode,
                    explicitDiscountPct = explicitDiscountPct
                )
            }
        }

        val updatedTiers = currentTiers.map { existing ->
            adjustmentsById[existing.id] ?: existing
        }

        val diffs = currentTiers.zip(updatedTiers) { prev, next ->
            TierPriceDiff(previous = prev, updated = next)
        }.filter { it.changed }

        val title = root.optString("announcementTitle").trim().take(160).ifBlank {
            "KilooDrive Plan & Price Update"
        }
        val message = root.optString("announcementMessage").trim().take(1200).ifBlank {
            "We updated our KilooDrive cloud storage plans to bring you even better value."
        }
        val badge = root.optString("announcementBadge").trim().take(60).ifBlank {
            "Price Update"
        }
        val effectiveNote = root.optString("effectiveNote").trim().take(240).ifBlank {
            "Effective immediately across all KilooDrive apps."
        }
        val changedSummary = root.optString("changedSummary").trim().take(400)

        val announcement = PriceAnnouncement(
            id = "ann_${UUID.randomUUID().toString().replace("-", "").take(12)}",
            title = title,
            message = message,
            highlightBadge = badge,
            effectiveNote = effectiveNote,
            changedSummary = changedSummary,
            aiGenerated = true,
            publishedAtEpochMs = System.currentTimeMillis()
        )

        return AiPricingProposal(
            rationale = rationale,
            updatedTiers = updatedTiers,
            diffs = diffs,
            announcement = announcement
        )
    }

    companion object {
        private val DISCOUNT_INTENT_REGEX = Regex(
            "\\b(?:discount|reduce|lower|cut|cheaper|slash|drop|sale|promo|mark\\s*down)\\b|\\d{1,2}\\s*(?:%|percent)\\s*off",
            RegexOption.IGNORE_CASE
        )
        private val INCREASE_INTENT_REGEX = Regex(
            "\\b(?:increase|raise|higher|markup|hike|bump|add\\s+\\d{1,2}\\s*%)\\b",
            RegexOption.IGNORE_CASE
        )
        private val EXPLICIT_DISCOUNT_PCT_REGEX = Regex(
            "(?:(\\d{1,2})\\s*(?:%|percent)\\s*(?:off|discount)?)|(?:(?:discount|reduce|lower|cut)\\s*(?:by)?\\s*(\\d{1,2})\\s*(?:%|percent))",
            RegexOption.IGNORE_CASE
        )

        internal fun isDiscountInstruction(instruction: String): Boolean {
            if (instruction.isBlank()) return false
            return DISCOUNT_INTENT_REGEX.containsMatchIn(instruction) &&
                !INCREASE_INTENT_REGEX.containsMatchIn(instruction)
        }

        internal fun extractRequestedDiscountPercent(instruction: String): Int? {
            val match = EXPLICIT_DISCOUNT_PCT_REGEX.find(instruction) ?: return null
            val num = (match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
                ?: match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() })
                ?.toIntOrNull()
            return num?.coerceIn(1, 80)
        }

        internal fun enforceDiscountSanity(
            base: PricingTier,
            candidate: PricingTier,
            discountMode: Boolean,
            explicitDiscountPct: Int?
        ): PricingTier {
            if (!discountMode || base.id == "tier_kiddo" || base.monthlyPriceMmk <= 0L) {
                return candidate
            }

            // Never allow base price inflation when applying a discount instruction.
            val normalizedBaseCandidate = if (candidate.monthlyPriceMmk > base.monthlyPriceMmk) {
                candidate.copy(monthlyPriceMmk = base.monthlyPriceMmk)
            } else {
                candidate
            }

            val baseEffective = base.effectiveMonthlyPriceMmk()
            val candidateEffective = normalizedBaseCandidate.effectiveMonthlyPriceMmk()
            if (candidateEffective < baseEffective) {
                return normalizedBaseCandidate
            }

            // AI failed to reduce price (kept same or accidentally added %). Fix deterministically.
            val pctToApply = explicitDiscountPct
                ?: if (candidate.monthlyPriceMmk > base.monthlyPriceMmk) {
                    (((candidate.monthlyPriceMmk - base.monthlyPriceMmk).toDouble() / base.monthlyPriceMmk.toDouble()) * 100.0)
                        .toInt()
                        .coerceIn(1, 80)
                } else {
                    candidate.promoDiscountPercent.takeIf { it > 0 } ?: 10
                }

            return normalizedBaseCandidate.copy(
                monthlyPriceMmk = base.monthlyPriceMmk,
                promoDiscountPercent = pctToApply,
                promoLabel = normalizedBaseCandidate.promoLabel?.ifBlank { "$pctToApply% OFF" } ?: "$pctToApply% OFF"
            )
        }
    }
}
