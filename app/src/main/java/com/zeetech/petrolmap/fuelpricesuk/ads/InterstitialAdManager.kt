package com.zeetech.petrolmap.fuelpricesuk.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingManager

object InterstitialAdManager {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var interstitialAd: InterstitialAd? = null
    private var isLoading = false
    private var actionCount = 0
    private var lastShownTimeMs = 0L

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun loadAd(context: Context) {
        val appContext = context.applicationContext
        runOnMain {
            if (BillingManager.isProFlow.value) return@runOnMain
            val config = AdConfigManager.currentConfig
            if (!config.adsEnabled || !config.interstitialEnabled) return@runOnMain
            if (!AdManager.isSdkInitialized.value) return@runOnMain
            if (isLoading || interstitialAd != null) return@runOnMain

            isLoading = true
            InterstitialAd.load(
                appContext,
                AdIds.INTERSTITIAL,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        interstitialAd = ad
                        isLoading = false
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        interstitialAd = null
                        isLoading = false
                    }
                }
            )
        }
    }

    fun recordActionAndMaybeShow(activity: Activity, onComplete: () -> Unit = {}) {
        runOnMain {
            if (BillingManager.isProFlow.value) {
                onComplete()
                return@runOnMain
            }
            val config = AdConfigManager.currentConfig
            if (!config.adsEnabled || !config.interstitialEnabled) {
                onComplete()
                return@runOnMain
            }

            actionCount++
            val now = SystemClock.elapsedRealtime()
            val lastDismissed = maxOf(lastShownTimeMs, AdManager.lastFullScreenAdDismissedMs)
            val cooldownElapsed = lastDismissed == 0L ||
                (now - lastDismissed) >= config.interstitialCooldownSeconds * 1000L

            if (actionCount < config.interstitialActionThreshold || !cooldownElapsed) {
                if (interstitialAd == null) loadAd(activity)
                onComplete()
                return@runOnMain
            }

            showIfReady(activity, onComplete)
        }
    }

    fun showIfReady(activity: Activity, onComplete: () -> Unit = {}) {
        runOnMain {
            if (BillingManager.isProFlow.value) {
                onComplete()
                return@runOnMain
            }
            if (activity.isFinishing || activity.isDestroyed) {
                onComplete()
                return@runOnMain
            }
            val config = AdConfigManager.currentConfig
            if (!config.adsEnabled || !config.interstitialEnabled || AdManager.isFullScreenAdShowing) {
                onComplete()
                return@runOnMain
            }

            val ad = interstitialAd
            if (ad == null) {
                loadAd(activity)
                onComplete()
                return@runOnMain
            }

            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdShowedFullScreenContent() {
                    AdManager.isFullScreenAdShowing = true
                    lastShownTimeMs = SystemClock.elapsedRealtime()
                    actionCount = 0
                }

                override fun onAdDismissedFullScreenContent() {
                    AdManager.isFullScreenAdShowing = false
                    AdManager.lastFullScreenAdDismissedMs = SystemClock.elapsedRealtime()
                    loadAd(activity)
                    onComplete()
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    AdManager.isFullScreenAdShowing = false
                    loadAd(activity)
                    onComplete()
                }
            }

            interstitialAd = null
            AdManager.isFullScreenAdShowing = true
            try {
                ad.show(activity)
            } catch (_: Exception) {
                AdManager.isFullScreenAdShowing = false
                loadAd(activity)
                onComplete()
            }
        }
    }
}
