package com.zeetech.petrolmap.fuelpricesuk.ads

import org.json.JSONObject

data class AdConfig(
    val adsEnabled: Boolean = true,
    val bannerEnabled: Boolean = true,
    val detailBannerEnabled: Boolean = true,
    val searchBannerEnabled: Boolean = true,
    val nativeEnabled: Boolean = true,
    val interstitialEnabled: Boolean = true,
    val appOpenEnabled: Boolean = true,
    val rewardedEnabled: Boolean = true,
    val nativeInterval: Int = 3,
    val interstitialActionThreshold: Int = 3,
    val interstitialCooldownSeconds: Int = 60,
    val appOpenMinBackgroundSeconds: Int = 30,
    val paywallEnabled: Boolean = true,
    val paywallCooldownHours: Int = 24,
    val paywallSkipFirstOpen: Boolean = true
) {
    companion object {
        fun fromJson(json: String): AdConfig {
            val obj = JSONObject(json)
            val defaults = AdConfig()
            return AdConfig(
                adsEnabled = obj.optBoolean("ads_enabled", defaults.adsEnabled),
                bannerEnabled = obj.optBoolean("banner_enabled", defaults.bannerEnabled),
                detailBannerEnabled = obj.optBoolean("detail_banner_enabled", defaults.detailBannerEnabled),
                searchBannerEnabled = obj.optBoolean("search_banner_enabled", defaults.searchBannerEnabled),
                nativeEnabled = obj.optBoolean("native_enabled", defaults.nativeEnabled),
                interstitialEnabled = obj.optBoolean("interstitial_enabled", defaults.interstitialEnabled),
                appOpenEnabled = obj.optBoolean("app_open_enabled", defaults.appOpenEnabled),
                rewardedEnabled = obj.optBoolean("rewarded_enabled", defaults.rewardedEnabled),
                nativeInterval = obj.optInt("native_interval", defaults.nativeInterval).coerceAtLeast(1),
                interstitialActionThreshold = obj.optInt(
                    "interstitial_action_threshold",
                    defaults.interstitialActionThreshold
                ).coerceAtLeast(1),
                interstitialCooldownSeconds = obj.optInt(
                    "interstitial_cooldown_seconds",
                    defaults.interstitialCooldownSeconds
                ).coerceAtLeast(0),
                appOpenMinBackgroundSeconds = obj.optInt(
                    "app_open_min_background_seconds",
                    defaults.appOpenMinBackgroundSeconds
                ).coerceAtLeast(0),
                paywallEnabled = obj.optBoolean("paywall_enabled", defaults.paywallEnabled),
                paywallCooldownHours = obj.optInt(
                    "paywall_cooldown_hours",
                    defaults.paywallCooldownHours
                ).coerceAtLeast(0),
                paywallSkipFirstOpen = obj.optBoolean(
                    "paywall_skip_first_open",
                    defaults.paywallSkipFirstOpen
                )
            )
        }
    }
}
