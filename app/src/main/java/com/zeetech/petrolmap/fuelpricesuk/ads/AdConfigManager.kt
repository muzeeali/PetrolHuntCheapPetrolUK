package com.zeetech.petrolmap.fuelpricesuk.ads

import android.content.Context
import android.content.SharedPreferences
import com.google.android.gms.tasks.Tasks
import com.google.firebase.ktx.Firebase
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.ktx.remoteConfig
import com.google.firebase.remoteconfig.ktx.remoteConfigSettings
import com.zeetech.petrolmap.fuelpricesuk.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object AdConfigManager {
    private const val CONFIG_URL =
        "https://raw.githubusercontent.com/muzeeali/PetrolHuntCheapPetrolUK/main/config/ad_config.json"
    private const val PREFS_NAME = "ad_config_prefs"
    private const val KEY_CACHED_JSON = "cached_ad_config_json"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val _configFlow = MutableStateFlow(AdConfig())
    val configFlow: StateFlow<AdConfig> = _configFlow.asStateFlow()

    val currentConfig: AdConfig
        get() = _configFlow.value

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var listenerRegistered = false

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        val sharedPrefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sharedPrefs

        sharedPrefs.getString(KEY_CACHED_JSON, null)?.let { cached ->
            runCatching { AdConfig.fromJson(cached) }
                .onSuccess { _configFlow.value = it }
        }

        setupFirebaseRemoteConfig()
    }

    private fun setupFirebaseRemoteConfig() {
        var chained = false
        runCatching {
            val remoteConfig = Firebase.remoteConfig
            val defaults = AdConfig()
            val configSettings = remoteConfigSettings {
                minimumFetchIntervalInSeconds = if (BuildConfig.DEBUG) 0L else 300L
            }
            val settingsTask = remoteConfig.setConfigSettingsAsync(configSettings)
            val defaultsTask = remoteConfig.setDefaultsAsync(
                mapOf(
                    "ads_enabled" to defaults.adsEnabled,
                    "banner_enabled" to defaults.bannerEnabled,
                    "detail_banner_enabled" to defaults.detailBannerEnabled,
                    "search_banner_enabled" to defaults.searchBannerEnabled,
                    "native_enabled" to defaults.nativeEnabled,
                    "interstitial_enabled" to defaults.interstitialEnabled,
                    "app_open_enabled" to defaults.appOpenEnabled,
                    "rewarded_enabled" to defaults.rewardedEnabled,
                    "native_interval" to defaults.nativeInterval.toLong(),
                    "interstitial_action_threshold" to defaults.interstitialActionThreshold.toLong(),
                    "interstitial_cooldown_seconds" to defaults.interstitialCooldownSeconds.toLong(),
                    "app_open_min_background_seconds" to defaults.appOpenMinBackgroundSeconds.toLong(),
                    "paywall_enabled" to defaults.paywallEnabled,
                    "paywall_cooldown_hours" to defaults.paywallCooldownHours.toLong(),
                    "paywall_skip_first_open" to defaults.paywallSkipFirstOpen
                )
            )
            if (!listenerRegistered) {
                listenerRegistered = true
                remoteConfig.addOnConfigUpdateListener(object : ConfigUpdateListener {
                    override fun onUpdate(configUpdate: ConfigUpdate) {
                        remoteConfig.activate().addOnCompleteListener { task ->
                            if (task.isSuccessful) {
                                applyFirebaseRemoteConfig(remoteConfig)
                            }
                        }
                    }

                    override fun onError(error: FirebaseRemoteConfigException) {
                        // Ignore realtime listener errors; periodic fetch still runs.
                    }
                })
            }
            Tasks.whenAllComplete(settingsTask, defaultsTask).addOnCompleteListener {
                fetchRemoteConfig()
            }
            chained = true
        }
        if (!chained) {
            fetchGitFallbackConfig()
        }
    }

    fun fetchRemoteConfig() {
        var firebaseHandled = false
        runCatching {
            val remoteConfig = Firebase.remoteConfig
            remoteConfig.fetchAndActivate().addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    applyFirebaseRemoteConfig(remoteConfig)
                } else {
                    fetchGitFallbackConfig()
                }
            }
            firebaseHandled = true
        }
        if (!firebaseHandled) {
            fetchGitFallbackConfig()
        }
    }

    private fun applyFirebaseRemoteConfig(remoteConfig: FirebaseRemoteConfig) {
        val updated = AdConfig(
            adsEnabled = remoteConfig.getBoolean("ads_enabled"),
            bannerEnabled = remoteConfig.getBoolean("banner_enabled"),
            detailBannerEnabled = remoteConfig.getBoolean("detail_banner_enabled"),
            searchBannerEnabled = remoteConfig.getBoolean("search_banner_enabled"),
            nativeEnabled = remoteConfig.getBoolean("native_enabled"),
            interstitialEnabled = remoteConfig.getBoolean("interstitial_enabled"),
            appOpenEnabled = remoteConfig.getBoolean("app_open_enabled"),
            rewardedEnabled = remoteConfig.getBoolean("rewarded_enabled"),
            nativeInterval = remoteConfig.getLong("native_interval").toInt().coerceAtLeast(1),
            interstitialActionThreshold = remoteConfig.getLong("interstitial_action_threshold")
                .toInt().coerceAtLeast(1),
            interstitialCooldownSeconds = remoteConfig.getLong("interstitial_cooldown_seconds")
                .toInt().coerceAtLeast(0),
            appOpenMinBackgroundSeconds = remoteConfig.getLong("app_open_min_background_seconds")
                .toInt().coerceAtLeast(0),
            paywallEnabled = remoteConfig.getBoolean("paywall_enabled"),
            paywallCooldownHours = remoteConfig.getLong("paywall_cooldown_hours")
                .toInt().coerceAtLeast(0),
            paywallSkipFirstOpen = remoteConfig.getBoolean("paywall_skip_first_open")
        )
        _configFlow.value = updated
        cacheConfig(updated)
    }

    private fun cacheConfig(config: AdConfig) {
        val json = JSONObject().apply {
            put("ads_enabled", config.adsEnabled)
            put("banner_enabled", config.bannerEnabled)
            put("detail_banner_enabled", config.detailBannerEnabled)
            put("search_banner_enabled", config.searchBannerEnabled)
            put("native_enabled", config.nativeEnabled)
            put("interstitial_enabled", config.interstitialEnabled)
            put("app_open_enabled", config.appOpenEnabled)
            put("rewarded_enabled", config.rewardedEnabled)
            put("native_interval", config.nativeInterval)
            put("interstitial_action_threshold", config.interstitialActionThreshold)
            put("interstitial_cooldown_seconds", config.interstitialCooldownSeconds)
            put("app_open_min_background_seconds", config.appOpenMinBackgroundSeconds)
            put("paywall_enabled", config.paywallEnabled)
            put("paywall_cooldown_hours", config.paywallCooldownHours)
            put("paywall_skip_first_open", config.paywallSkipFirstOpen)
        }.toString()
        prefs?.edit()?.putString(KEY_CACHED_JSON, json)?.apply()
    }

    private fun fetchGitFallbackConfig() {
        scope.launch {
            runCatching {
                val request = Request.Builder()
                    .url(CONFIG_URL)
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body?.string() ?: return@use
                    val parsed = AdConfig.fromJson(body)
                    _configFlow.value = parsed
                    prefs?.edit()?.putString(KEY_CACHED_JSON, body)?.apply()
                }
            }
        }
    }
}
