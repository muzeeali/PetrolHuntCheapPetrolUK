package com.zeetech.petrolmap.fuelpricesuk.ads

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.android.gms.ads.AdActivity
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.appopen.AppOpenAd
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Date

object AppOpenAdManager : DefaultLifecycleObserver, Application.ActivityLifecycleCallbacks {

    private const val TAG = "AppOpenAdManager"
    private const val CACHE_EXPIRY_HOURS = 4L
    private const val COLD_START_TIMEOUT_MS = 6_000L
    private const val COLD_START_RETRY_DELAY_MS = 600L
    private val mainHandler = Handler(Looper.getMainLooper())
    private val coldStartTimeoutRunnable = Runnable {
        Log.w(TAG, "coldStartTimeoutRunnable: timed out after ${COLD_START_TIMEOUT_MS}ms (showOnColdStartLoad=$showOnColdStartLoad)")
        if (showOnColdStartLoad) {
            showOnColdStartLoad = false
            notifyColdStartComplete()
        }
    }
    private val coldStartRetryRunnable = Runnable {
        if (showOnColdStartLoad && !isColdStartCompleted) {
            Log.d(TAG, "coldStartRetryRunnable: retrying cold-start AppOpenAd load")
            loadAd(applicationContext)
        }
    }

    private var appOpenAd: AppOpenAd? = null
    private var isLoadingAd = false
    private var isShowingAd = false
    private var loadTimeMs: Long = 0L
    private var lastBackgroundTimeMs: Long = 0L
    private var currentActivity: Activity? = null
    private var applicationContext: Context? = null
    private var hasHandledColdStart = false
    private var hasRetriedColdStartLoad = false
    private var showOnColdStartLoad = false
    private var isColdStartCompleted = false
    private var coldStartCompleteListener: (() -> Unit)? = null

    private val _isColdStartPendingFlow = MutableStateFlow(true)
    val isColdStartPendingFlow: StateFlow<Boolean> = _isColdStartPendingFlow.asStateFlow()

    @Volatile
    var suppressAutoShow: Boolean = false

    fun setOnColdStartCompleteListener(listener: () -> Unit) {
        runOnMain {
            if (isColdStartCompleted) {
                listener()
            } else {
                coldStartCompleteListener = listener
            }
        }
    }

    private fun notifyColdStartComplete() {
        runOnMain {
            mainHandler.removeCallbacks(coldStartTimeoutRunnable)
            mainHandler.removeCallbacks(coldStartRetryRunnable)
            _isColdStartPendingFlow.value = false
            if (isColdStartCompleted) return@runOnMain
            isColdStartCompleted = true
            val listener = coldStartCompleteListener
            coldStartCompleteListener = null
            listener?.invoke()
        }
    }

    fun initialize(application: Application) {
        if (applicationContext != null) return
        applicationContext = application.applicationContext
        application.registerActivityLifecycleCallbacks(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    fun onSdkReady(activity: Activity) {
        Log.d(
            TAG,
            "onSdkReady: activity=${activity::class.java.simpleName}, hasHandledColdStart=$hasHandledColdStart, isPro=${BillingManager.isProFlow.value}"
        )
        if (activity.isFinishing || activity.isDestroyed) {
            Log.d(TAG, "onSdkReady: activity finishing/destroyed, completing cold start")
            hasHandledColdStart = true
            notifyColdStartComplete()
            return
        }
        if (!AdManager.isFullScreenAdShowing && activity !is AdActivity) {
            currentActivity = activity
        }
        if (BillingManager.isProFlow.value) {
            Log.d(TAG, "onSdkReady: user is Pro, completing cold start")
            hasHandledColdStart = true
            notifyColdStartComplete()
            return
        }
        val config = AdConfigManager.currentConfig
        if (!config.adsEnabled || !config.appOpenEnabled) {
            Log.d(TAG, "onSdkReady: ads disabled (adsEnabled=${config.adsEnabled}, appOpenEnabled=${config.appOpenEnabled})")
            hasHandledColdStart = true
            notifyColdStartComplete()
            return
        }
        if (!hasHandledColdStart) {
            hasHandledColdStart = true
            if (!suppressAutoShow && !BillingManager.isBillingFlowActive) {
                if (isAdAvailable()) {
                    Log.d(TAG, "onSdkReady: cached ad available, showing immediately")
                    showAdIfAvailable(activity) { notifyColdStartComplete() }
                } else {
                    Log.d(TAG, "onSdkReady: no cached ad, loading with ${COLD_START_TIMEOUT_MS}ms cold-start timeout")
                    showOnColdStartLoad = true
                    hasRetriedColdStartLoad = false
                    mainHandler.removeCallbacks(coldStartTimeoutRunnable)
                    mainHandler.removeCallbacks(coldStartRetryRunnable)
                    mainHandler.postDelayed(coldStartTimeoutRunnable, COLD_START_TIMEOUT_MS)
                    loadAd(activity.applicationContext)
                }
                return
            } else {
                Log.d(TAG, "onSdkReady: auto-show suppressed (suppressAutoShow=$suppressAutoShow, billingActive=${BillingManager.isBillingFlowActive})")
                notifyColdStartComplete()
            }
        }
        loadAd(activity.applicationContext)
    }

    override fun onStop(owner: LifecycleOwner) {
        lastBackgroundTimeMs = SystemClock.elapsedRealtime()
        if (showOnColdStartLoad) {
            showOnColdStartLoad = false
            notifyColdStartComplete()
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        if (BillingManager.isProFlow.value) return
        val activity = currentActivity ?: return
        val config = AdConfigManager.currentConfig
        if (!config.adsEnabled || !config.appOpenEnabled || suppressAutoShow || BillingManager.isBillingFlowActive) return
        if (lastBackgroundTimeMs == 0L) return

        val elapsedSeconds = (SystemClock.elapsedRealtime() - lastBackgroundTimeMs) / 1000L
        if (elapsedSeconds >= config.appOpenMinBackgroundSeconds) {
            showAdIfAvailable(activity)
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun loadAd(context: Context? = applicationContext) {
        val ctx = context?.applicationContext ?: applicationContext
        if (ctx == null) {
            Log.w(TAG, "loadAd: context is null, aborting")
            if (showOnColdStartLoad) {
                showOnColdStartLoad = false
                notifyColdStartComplete()
            }
            return
        }
        runOnMain {
            if (BillingManager.isProFlow.value) {
                Log.d(TAG, "loadAd: user is Pro, skipping")
                if (showOnColdStartLoad) {
                    showOnColdStartLoad = false
                    notifyColdStartComplete()
                }
                return@runOnMain
            }
            val config = AdConfigManager.currentConfig
            if (!config.adsEnabled || !config.appOpenEnabled || !AdManager.isSdkInitialized.value) {
                Log.d(
                    TAG,
                    "loadAd: skipping (adsEnabled=${config.adsEnabled}, appOpenEnabled=${config.appOpenEnabled}, sdkInit=${AdManager.isSdkInitialized.value})"
                )
                if (showOnColdStartLoad) {
                    showOnColdStartLoad = false
                    notifyColdStartComplete()
                }
                return@runOnMain
            }
            if (isLoadingAd) {
                Log.d(TAG, "loadAd: already loading")
                return@runOnMain
            }
            if (isAdAvailable()) {
                Log.d(TAG, "loadAd: cached ad already available (showOnColdStartLoad=$showOnColdStartLoad)")
                if (showOnColdStartLoad) {
                    showOnColdStartLoad = false
                    mainHandler.removeCallbacks(coldStartTimeoutRunnable)
                    val activity = currentActivity
                    if (activity != null && !suppressAutoShow && !BillingManager.isBillingFlowActive) {
                        showAdIfAvailable(activity) { notifyColdStartComplete() }
                    } else {
                        notifyColdStartComplete()
                    }
                }
                return@runOnMain
            }

            isLoadingAd = true
            Log.d(TAG, "loadAd: requesting AppOpenAd (showOnColdStartLoad=$showOnColdStartLoad)")
            val request = AdRequest.Builder().build()
            AppOpenAd.load(
                ctx,
                AdIds.APP_OPEN,
                request,
                object : AppOpenAd.AppOpenAdLoadCallback() {
                    override fun onAdLoaded(ad: AppOpenAd) {
                        Log.d(TAG, "onAdLoaded: AppOpenAd loaded (showOnColdStartLoad=$showOnColdStartLoad)")
                        appOpenAd = ad
                        isLoadingAd = false
                        loadTimeMs = Date().time
                        if (showOnColdStartLoad) {
                            showOnColdStartLoad = false
                            mainHandler.removeCallbacks(coldStartTimeoutRunnable)
                            mainHandler.removeCallbacks(coldStartRetryRunnable)
                            val activity = currentActivity
                            if (activity != null && !suppressAutoShow &&
                                !BillingManager.isBillingFlowActive && !BillingManager.isProFlow.value
                            ) {
                                showAdIfAvailable(activity) { notifyColdStartComplete() }
                            } else {
                                notifyColdStartComplete()
                            }
                        }
                    }

                    override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                        isLoadingAd = false
                        Log.w(
                            TAG,
                            "onAdFailedToLoad: code=${loadAdError.code}, message=${loadAdError.message}, " +
                                "showOnColdStartLoad=$showOnColdStartLoad, hasRetriedColdStartLoad=$hasRetriedColdStartLoad"
                        )
                        if (showOnColdStartLoad) {
                            if (!hasRetriedColdStartLoad) {
                                hasRetriedColdStartLoad = true
                                Log.d(TAG, "onAdFailedToLoad: scheduling cold-start retry in ${COLD_START_RETRY_DELAY_MS}ms")
                                mainHandler.removeCallbacks(coldStartRetryRunnable)
                                mainHandler.postDelayed(coldStartRetryRunnable, COLD_START_RETRY_DELAY_MS)
                            } else {
                                showOnColdStartLoad = false
                                notifyColdStartComplete()
                            }
                        }
                    }
                }
            )
        }
    }

    fun showAdIfAvailable(activity: Activity, onShowComplete: () -> Unit = {}) {
        runOnMain {
            if (BillingManager.isProFlow.value || BillingManager.isBillingFlowActive) {
                Log.d(TAG, "showAdIfAvailable: skipping (isPro=${BillingManager.isProFlow.value}, billingActive=${BillingManager.isBillingFlowActive})")
                onShowComplete()
                return@runOnMain
            }
            if (activity.isFinishing || activity.isDestroyed) {
                Log.d(TAG, "showAdIfAvailable: activity finishing/destroyed, skipping")
                onShowComplete()
                return@runOnMain
            }
            val config = AdConfigManager.currentConfig
            if (!config.adsEnabled || !config.appOpenEnabled) {
                Log.d(TAG, "showAdIfAvailable: ads disabled, skipping")
                onShowComplete()
                return@runOnMain
            }
            if (isShowingAd || AdManager.isFullScreenAdShowing) {
                Log.d(TAG, "showAdIfAvailable: ad already showing (isShowingAd=$isShowingAd, fullScreen=${AdManager.isFullScreenAdShowing})")
                onShowComplete()
                return@runOnMain
            }
            if (!isAdAvailable()) {
                Log.d(TAG, "showAdIfAvailable: no cached ad available, triggering loadAd")
                loadAd(activity.applicationContext)
                onShowComplete()
                return@runOnMain
            }

            val ad = appOpenAd
            if (ad == null) {
                Log.d(TAG, "showAdIfAvailable: appOpenAd is null, triggering loadAd")
                loadAd(activity.applicationContext)
                onShowComplete()
                return@runOnMain
            }

            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    Log.d(TAG, "showAdIfAvailable: onAdDismissedFullScreenContent")
                    isShowingAd = false
                    AdManager.isFullScreenAdShowing = false
                    AdManager.lastFullScreenAdDismissedMs = SystemClock.elapsedRealtime()
                    onShowComplete()
                    loadAd(activity.applicationContext)
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    Log.w(TAG, "showAdIfAvailable: onAdFailedToShowFullScreenContent code=${adError.code}, message=${adError.message}")
                    isShowingAd = false
                    AdManager.isFullScreenAdShowing = false
                    onShowComplete()
                    loadAd(activity.applicationContext)
                }

                override fun onAdShowedFullScreenContent() {
                    Log.d(TAG, "showAdIfAvailable: onAdShowedFullScreenContent")
                    isShowingAd = true
                    AdManager.isFullScreenAdShowing = true
                }
            }

            appOpenAd = null
            isShowingAd = true
            AdManager.isFullScreenAdShowing = true
            Log.d(TAG, "showAdIfAvailable: calling ad.show(${activity::class.java.simpleName})")
            try {
                ad.show(activity)
            } catch (e: Exception) {
                Log.e(TAG, "showAdIfAvailable: exception showing ad", e)
                isShowingAd = false
                AdManager.isFullScreenAdShowing = false
                loadAd(activity.applicationContext)
                onShowComplete()
            }
        }
    }

    private fun isAdAvailable(): Boolean {
        return appOpenAd != null && wasLoadTimeLessThanNHoursAgo(CACHE_EXPIRY_HOURS)
    }

    private fun wasLoadTimeLessThanNHoursAgo(numHours: Long): Boolean {
        val dateDifference = Date().time - loadTimeMs
        val numMillisPerHour = 3_600_000L
        return dateDifference < numMillisPerHour * numHours
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {
        if (!isShowingAd && !AdManager.isFullScreenAdShowing && activity !is AdActivity) {
            currentActivity = activity
        }
    }

    override fun onActivityResumed(activity: Activity) {
        if (!isShowingAd && !AdManager.isFullScreenAdShowing && activity !is AdActivity) {
            currentActivity = activity
        }
    }

    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {
        if (currentActivity == activity) {
            currentActivity = null
        }
    }
}
