package com.example.util

/**
 * Throttles transfer progress callbacks to at most 4 updates/sec (250ms window)
 * per item so UI lists never recompose excessively during fast transfers.
 */
class ProgressThrottler(
    private val minIntervalMs: Long = 250L
) {
    private var hasEmitted: Boolean = false
    private var lastEmitMs: Long = 0L
    private var lastPercent: Int = -1

    fun shouldEmit(percent: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        val clamped = percent.coerceIn(0, 100)
        if (hasEmitted && clamped == lastPercent) return false
        val isBoundary = clamped == 0 || clamped == 100
        if (!hasEmitted || isBoundary || (nowMs - lastEmitMs) >= minIntervalMs) {
            hasEmitted = true
            lastEmitMs = nowMs
            lastPercent = clamped
            return true
        }
        return false
    }

    fun reset() {
        hasEmitted = false
        lastEmitMs = 0L
        lastPercent = -1
    }
}
