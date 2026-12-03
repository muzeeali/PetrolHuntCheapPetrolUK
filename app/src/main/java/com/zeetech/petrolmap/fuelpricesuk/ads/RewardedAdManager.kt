package com.zeetech.petrolmap.fuelpricesuk.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object RewardedAdManager {
    private const val TAG = "RewardedAdManager"
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rewardedAd: RewardedAd? = null
    private var isLoading = false
    private var hasShownInSession = false

    private val _isReadyFlow = MutableStateFlow(false)
    val isReadyFlow: StateFlow<Boolean> = _isReadyFlow.asStateFlow()

    val isReady: Boolean
        get() = !BillingManager.isProFlow.value && rewardedAd != null && !hasShownInSession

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
            if (!config.adsEnabled || !config.rewardedEnabled) return@runOnMain
            if (hasShownInSession) return@runOnMain
            if (!AdManager.isSdkInitialized.value) return@runOnMain
            if (isLoading || rewardedAd != null) return@runOnMain

            isLoading = true
            RewardedAd.load(
                appContext,
                AdIds.REWARDED,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        rewardedAd = ad
                        isLoading = false
                        _isReadyFlow.value = true
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.w(TAG, "Rewarded ad failed to load: ${error.message} (code=${error.code})")
                        rewardedAd = null
                        isLoading = false
                        _isReadyFlow.value = false
                    }
                }
            )
        }
    }

    fun showIfReady(
        activity: Activity,
        onRewardEarned: () -> Unit,
        onFallback: () -> Unit = onRewardEarned
    ) {
        runOnMain {
            if (BillingManager.isProFlow.value) {
                onFallback()
                return@runOnMain
            }
            if (activity.isFinishing || activity.isDestroyed) {
                onFallback()
                return@runOnMain
            }
            val config = AdConfigManager.currentConfig
            if (!config.adsEnabled || !config.rewardedEnabled || hasShownInSession || AdManager.isFullScreenAdShowing) {
                onFallback()
                return@runOnMain
            }

            val ad = rewardedAd
            if (ad == null) {
                loadAd(activity)
                onFallback()
                return@runOnMain
            }

            var rewardEarned = false
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdShowedFullScreenContent() {
                    hasShownInSession = true
                    _isReadyFlow.value = false
                    AdManager.isFullScreenAdShowing = true
                }

                override fun onAdDismissedFullScreenContent() {
                    AdManager.isFullScreenAdShowing = false
                    if (rewardEarned) {
                        onRewardEarned()
                    } else {
                        onFallback()
                    }
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    Log.w(TAG, "Rewarded ad failed to show: ${adError.message}")
                    AdManager.isFullScreenAdShowing = false
                    onFallback()
                }
            }

            rewardedAd = null
            _isReadyFlow.value = false
            AdManager.isFullScreenAdShowing = true
            try {
                ad.show(activity) {
                    rewardEarned = true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Rewarded ad failed to show: ${e.message}")
                AdManager.isFullScreenAdShowing = false
                onFallback()
            }
        }
    }
}
