package com.connor.health.notifications

/**
 * Process-level visibility so a food-log reply notifies when the user is
 * not already looking at the Chat tab.
 */
object AppVisibility {
    @Volatile
    var inForeground: Boolean = false

    /** True while the Chat tab is the resumed screen. */
    @Volatile
    var chatVisible: Boolean = false

    @Volatile
    var backgroundedSinceWait: Boolean = false
        private set

    fun markBackgrounded() {
        backgroundedSinceWait = true
    }

    fun clearBackgrounded() {
        backgroundedSinceWait = false
    }

    fun shouldNotify(): Boolean {
        if (backgroundedSinceWait) return true
        if (!inForeground) return true
        return !chatVisible
    }
}
