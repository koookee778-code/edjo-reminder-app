package com.edjo.reminder

/** Tracks whether the app itself is on screen, so the floating card only shows over other apps. */
object AppState {
    @Volatile var foreground: Boolean = false
}
