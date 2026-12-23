package com.bloop.core.design

import androidx.dynamicanimation.animation.SpringForce

/**
 * Shared spring physics presets for 120Hz silky capsule shells and playful mascot rebound.
 */
object BloopSprings {
    // Plush liquid bounce for island expand/collapse & Super-Deck morphing
    const val EXPAND_STIFFNESS = 265f
    const val EXPAND_DAMPING = 0.64f

    const val COLLAPSE_STIFFNESS = 340f
    const val COLLAPSE_DAMPING = 0.76f

    // Silky sliding page & liquid navbar pill spring
    const val PAGER_STIFFNESS = 290f
    const val PAGER_DAMPING = 0.66f

    const val SPLIT_PILL_STIFFNESS = 310f
    const val SPLIT_PILL_DAMPING = 0.60f

    const val MAGNETIC_SNAP_STIFFNESS = 420f
    const val MAGNETIC_SNAP_DAMPING = 0.62f

    const val SQUASH_STIFFNESS = 280f
    const val SQUASH_DAMPING = 0.50f

    const val PRESS_STIFFNESS = 520f
    const val PRESS_DAMPING = 0.62f

    const val REDUCED_MOTION_DURATION_MS = 110L

    fun makeSpring(stiffness: Float, damping: Float): SpringForce =
        SpringForce(0f).setStiffness(stiffness).setDampingRatio(damping)
}
