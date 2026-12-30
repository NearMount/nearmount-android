package com.nearmount

import android.content.Context
import android.os.Build

/** User-visible device name shown on Windows and as the Explorer drive label. */
object DevicePrefs {
    private const val PREFS = "nearmount_device"
    private const val KEY_NAME = "name"
    const val MAX_NAME_LENGTH = 32

    private fun defaultName(): String =
        Build.MODEL.trim().takeIf { it.isNotEmpty() } ?: "Android cihaz"

    fun deviceName(context: Context): String {
        val saved = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_NAME, "")
            ?.trim()
            .orEmpty()
        return if (saved.isNotEmpty()) saved else defaultName()
    }

    /** Saves a normalized non-empty name; returns null when the input is blank. */
    fun setDeviceName(context: Context, raw: String): String? {
        val name = raw.trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH)
        if (name.isEmpty()) return null
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NAME, name)
            .apply()
        return name
    }
}

/** Persisted share switch so reboot/sticky restarts respect a user stop. */
object SharePrefs {
    private const val PREFS = "nearmount_share"
    private const val KEY_ENABLED = "enabled"

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }
}

/** Six-state flow shared by both clients (see docs/ui-ux-plan.md). */
enum class State {
    Permission, Discover, Connected, Mounted, Closing, Error
}

enum class Event {
    PermissionGranted, PermissionDenied, DeviceFound, Connect, Connected,
    Mount, Mounted, Close, Closed, Failed, Retry
}

object StateMachine {
    fun transition(state: State, event: Event): State = when {
        state == State.Permission && event == Event.PermissionGranted -> State.Discover
        state == State.Permission && event == Event.PermissionDenied -> State.Permission

        state == State.Discover && event == Event.DeviceFound -> State.Discover
        state == State.Discover && (event == Event.Connect || event == Event.Connected) -> State.Connected
        state == State.Discover && event == Event.Failed -> State.Error
        state == State.Discover && event == Event.PermissionDenied -> State.Permission

        state == State.Connected && (event == Event.Mount || event == Event.Mounted) -> State.Mounted
        state == State.Connected && event == Event.Close -> State.Closing
        state == State.Connected && event == Event.Failed -> State.Error

        state == State.Mounted && event == Event.Close -> State.Closing
        state == State.Mounted && event == Event.Failed -> State.Error

        state == State.Closing && event == Event.Closed -> State.Discover
        state == State.Closing && event == Event.Failed -> State.Error

        state == State.Error && event == Event.Retry -> State.Discover
        state == State.Error && event == Event.PermissionDenied -> State.Permission

        else -> state
    }

    fun progress(state: State): Int = when (state) {
        State.Permission -> 0
        State.Discover -> 1
        State.Connected -> 2
        State.Mounted -> 3
        State.Closing -> 2
        State.Error -> 1
    }
}
