package com.antigravity.otgtoolkit.core

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/**
 * Subtle, tactile HyperOS 4 / Miuix-inspired motion helpers.
 */
object UiAnimations {

    private val decelerate = DecelerateInterpolator(1.6f)
    private val overshoot = OvershootInterpolator(1.6f)

    /**
     * Adds soft press-down scale feedback while preserving the view's normal click listener.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun applyPressScale(vararg views: View, downScale: Float = 0.96f) {
        for (view in views) {
            view.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.animate()
                            .scaleX(downScale)
                            .scaleY(downScale)
                            .setDuration(90L)
                            .setInterpolator(decelerate)
                            .start()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(170L)
                            .setInterpolator(overshoot)
                            .start()
                    }
                }
                false
            }
        }
    }

    /**
     * Gentle entrance animation (short vertical settle + fade in).
     */
    fun entranceFadeUp(view: View, delayMs: Long = 0L, distanceDp: Float = 10f) {
        val density = view.resources.displayMetrics.density
        view.alpha = 0f
        view.translationY = distanceDp * density
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(delayMs)
            .setDuration(260L)
            .setInterpolator(decelerate)
            .start()
    }

    /**
     * Subtle micro-pop when selecting a tab icon.
     */
    fun tabIconPop(view: View) {
        view.scaleX = 0.86f
        view.scaleY = 0.86f
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220L)
            .setInterpolator(overshoot)
            .start()
    }

    /**
     * Brief soft pulse when tapping refresh/scan actions.
     */
    fun pulse(view: View) {
        view.animate()
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(90L)
            .withEndAction {
                view.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(160L)
                    .setInterpolator(overshoot)
                    .start()
            }
            .start()
    }

    /**
     * Smoothly slide and fade the floating bottom navigation pill when IME toggles.
     */
    fun setFloatingBarVisible(bar: View, visible: Boolean) {
        val density = bar.resources.displayMetrics.density
        if (visible) {
            if (bar.visibility != View.VISIBLE) {
                bar.visibility = View.VISIBLE
                bar.alpha = 0f
                bar.translationY = 24f * density
            }
            bar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(200L)
                .setInterpolator(decelerate)
                .start()
        } else if (bar.visibility == View.VISIBLE) {
            bar.animate()
                .alpha(0f)
                .translationY(24f * density)
                .setDuration(140L)
                .setInterpolator(decelerate)
                .withEndAction { bar.visibility = View.GONE }
                .start()
        }
    }
}
