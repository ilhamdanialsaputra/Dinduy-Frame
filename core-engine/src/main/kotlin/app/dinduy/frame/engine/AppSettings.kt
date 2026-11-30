package app.dinduy.frame.engine

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** User settings. Stored in SharedPreferences and exposed as a flow so every screen reacts at once. */
data class SettingsValues(
    val themeMode: String = "SYSTEM",
    val dynamicColor: Boolean = true,
    val leftHanded: Boolean = false,
    val proMode: Boolean = false,
    val haptics: Boolean = true,
    val performanceMode: PerformanceMode = PerformanceMode.AUTO,
    val snapping: Boolean = true,
    val showGrid: Boolean = false,
    val showSafeArea: Boolean = false,
    val showRulers: Boolean = false,
    val autoMotion: Boolean = false,
    val onboardingDone: Boolean = false,
)

class AppSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("dinduy_frame_settings", Context.MODE_PRIVATE)
    private val _values = MutableStateFlow(read())
    val values: StateFlow<SettingsValues> = _values.asStateFlow()

    private fun read() = SettingsValues(
        themeMode = prefs.getString("theme", "SYSTEM") ?: "SYSTEM",
        dynamicColor = prefs.getBoolean("dynamic", true),
        leftHanded = prefs.getBoolean("left", false),
        proMode = prefs.getBoolean("pro", false),
        haptics = prefs.getBoolean("haptics", true),
        performanceMode = runCatching { PerformanceMode.valueOf(prefs.getString("perf", "AUTO") ?: "AUTO") }.getOrDefault(PerformanceMode.AUTO),
        snapping = prefs.getBoolean("snapping", true),
        showGrid = prefs.getBoolean("grid", false),
        showSafeArea = prefs.getBoolean("safe", false),
        showRulers = prefs.getBoolean("rulers", false),
        autoMotion = prefs.getBoolean("automotion", false),
        onboardingDone = prefs.getBoolean("onboarding", false),
    )

    fun update(f: (SettingsValues) -> SettingsValues) {
        val v = f(_values.value)
        _values.value = v
        prefs.edit()
            .putString("theme", v.themeMode).putBoolean("dynamic", v.dynamicColor).putBoolean("left", v.leftHanded)
            .putBoolean("pro", v.proMode).putBoolean("haptics", v.haptics).putString("perf", v.performanceMode.name)
            .putBoolean("snapping", v.snapping).putBoolean("grid", v.showGrid).putBoolean("safe", v.showSafeArea)
            .putBoolean("rulers", v.showRulers).putBoolean("automotion", v.autoMotion).putBoolean("onboarding", v.onboardingDone)
            .apply()
    }
}
