package com.vipx.ultimate

import kotlin.math.abs
import kotlin.math.atan2

/** Motion labels inferred from consecutive pose frames; estimates, not inertial measurements. */
internal enum class BodyMotionEvent {
    STANDING, MOVING, JUMP_ASCENT, AIRBORNE, LANDING, FALLING, RECOVERING, UNKNOWN
}

internal data class BodyMotionState(
    val event: BodyMotionEvent,
    val verticalVelocity: Double,
    val torsoLeanDegrees: Double
) {
    val arabicLabel: String get() = when (event) {
        BodyMotionEvent.STANDING -> "ثبات"
        BodyMotionEvent.MOVING -> "حركة"
        BodyMotionEvent.JUMP_ASCENT -> "قفز • صعود"
        BodyMotionEvent.AIRBORNE -> "قفز • في الهواء"
        BodyMotionEvent.LANDING -> "هبوط بعد القفز"
        BodyMotionEvent.FALLING -> "سقوط محتمل"
        BodyMotionEvent.RECOVERING -> "استعادة التوازن"
        BodyMotionEvent.UNKNOWN -> "الحركة غير واضحة"
    }
}

/**
 * Uses pelvis/chest displacement and torso orientation across real tracked frames.
 * A single frame is never enough to label a jump or fall.
 */
internal class PoseMotionEventTracker {
    private var previousPelvisY: Double? = null
    private var previousTimestampMs: Long = -1L
    private var airborne = false
    private var lastEvent = BodyMotionEvent.UNKNOWN
    private var eventUntilMs = 0L
    private var baselinePelvisY: Double? = null

    fun update(rig: ArticulatedRig3D): BodyMotionState {
        val pelvis = rig.joints["pelvis"] ?: return BodyMotionState(BodyMotionEvent.UNKNOWN, 0.0, 0.0)
        val chest = rig.joints["chest"] ?: return BodyMotionState(BodyMotionEvent.UNKNOWN, 0.0, 0.0)
        if (minOf(pelvis.confidence, chest.confidence) < 0.45) {
            return BodyMotionState(BodyMotionEvent.UNKNOWN, 0.0, 0.0)
        }
        val now = rig.timestampNanos / 1_000_000L
        val delta = if (previousTimestampMs >= 0L) now - previousTimestampMs else 0L
        val velocity = if (delta in 16L..250L && previousPelvisY != null) {
            (pelvis.position.y - previousPelvisY!!) / (delta / 1000.0)
        } else 0.0
        val dx = chest.position.x - pelvis.position.x
        val dy = chest.position.y - pelvis.position.y
        val lean = Math.toDegrees(atan2(abs(dx), abs(dy).coerceAtLeast(1e-6))).toDouble()
        val previousEvent = lastEvent
        val event = when {
            lean > 58.0 && velocity < -0.42 -> {
                airborne = false
                BodyMotionEvent.FALLING
            }
            velocity > 0.62 -> {
                airborne = true
                baselinePelvisY = baselinePelvisY ?: previousPelvisY ?: pelvis.position.y
                BodyMotionEvent.JUMP_ASCENT
            }
            airborne && velocity < -0.35 -> {
                airborne = false
                BodyMotionEvent.LANDING
            }
            airborne -> BodyMotionEvent.AIRBORNE
            previousEvent == BodyMotionEvent.FALLING && lean < 38.0 -> BodyMotionEvent.RECOVERING
            abs(velocity) > 0.12 -> BodyMotionEvent.MOVING
            else -> BodyMotionEvent.STANDING
        }
        if (event != BodyMotionEvent.STANDING && event != BodyMotionEvent.MOVING) {
            lastEvent = event
            eventUntilMs = now + when (event) {
                BodyMotionEvent.LANDING, BodyMotionEvent.RECOVERING -> 420L
                BodyMotionEvent.FALLING -> 600L
                else -> 220L
            }
        } else if (now < eventUntilMs && lastEvent in setOf(
                BodyMotionEvent.LANDING, BodyMotionEvent.FALLING, BodyMotionEvent.RECOVERING
            )) {
            // Preserve short high-energy events across one noisy frame.
            return BodyMotionState(lastEvent, velocity, lean)
        } else {
            lastEvent = event
        }
        previousPelvisY = pelvis.position.y
        previousTimestampMs = now
        return BodyMotionState(event, velocity, lean)
    }

    fun reset() {
        previousPelvisY = null
        previousTimestampMs = -1L
        airborne = false
        lastEvent = BodyMotionEvent.UNKNOWN
        eventUntilMs = 0L
        baselinePelvisY = null
    }
}
