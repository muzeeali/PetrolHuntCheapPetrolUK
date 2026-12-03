package com.zeetech.petrolmap.fuelpricesuk.billing

import android.content.Context
import android.content.SharedPreferences
import com.zeetech.petrolmap.fuelpricesuk.ads.AdConfigManager

object PaywallScheduler {
    private const val PREFS_NAME = "paywall_scheduler_prefs"
    private const val KEY_FIRST_OPEN_COMPLETED = "first_open_completed"
    private const val KEY_LAST_PAYWALL_SHOWN_MS = "last_paywall_shown_ms"

    @Volatile
    private var prefs: SharedPreferences? = null

    fun initialize(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun shouldShowOnColdStart(isFirstLaunchOnboarding: Boolean): Boolean {
        val sharedPrefs = prefs ?: return false
        if (BillingManager.isProFlow.value) return false

        val config = AdConfigManager.currentConfig
        if (!config.paywallEnabled) return false

        val firstOpenCompleted = sharedPrefs.getBoolean(KEY_FIRST_OPEN_COMPLETED, false)
        if (isFirstLaunchOnboarding || !firstOpenCompleted) {
            sharedPrefs.edit().putBoolean(KEY_FIRST_OPEN_COMPLETED, true).apply()
            if (config.paywallSkipFirstOpen || isFirstLaunchOnboarding) {
                return false
            }
        }

        val cooldownHours = config.paywallCooldownHours
        if (cooldownHours <= 0) return true

        val lastShownMs = sharedPrefs.getLong(KEY_LAST_PAYWALL_SHOWN_MS, 0L)
        if (lastShownMs <= 0L) return true

        val cooldownMs = cooldownHours * 3_600_000L
        return System.currentTimeMillis() - lastShownMs >= cooldownMs
    }

    fun markPaywallShown() {
        prefs?.edit()
            ?.putBoolean(KEY_FIRST_OPEN_COMPLETED, true)
            ?.putLong(KEY_LAST_PAYWALL_SHOWN_MS, System.currentTimeMillis())
            ?.apply()
    }
}
