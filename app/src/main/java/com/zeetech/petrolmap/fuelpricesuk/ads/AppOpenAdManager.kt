package com.zeetech.petrolmap.fuelpricesuk.ads

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import java.util.Date

object AppOpenAdManager : DefaultLifecycleObserver, Application.ActivityLifecycleCallbacks {

    private const val CACHE_EXPIRY_HOURS = 4L
    private const val COLD_START_TIMEOUT_MS = 5_000L
    private val mainHandler = Handler(Looper.getMainLooper())
    private val coldStartTimeoutRunnable = Runnable {
        if (showOnColdStartLoad) {
            showOnColdStartLoad = false
            notifyColdStartComplete()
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
    private var showOnColdStartLoad = false
    private var isColdStartCompleted = false
    private var coldStartCompleteListener: (() -> Unit)? = null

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
        if (activity.isFinishing || activity.isDestroyed) {
            hasHandledColdStart = true
            notifyColdStartComplete()
            return
        }
        if (!AdManager.isFullScreenAdShowing && activity !is AdActivity) {
            currentActivity = activity
        }
        if (BillingManager.isProFlow.value) {
            hasHandledColdStart = true
            notifyColdStartComplete()
            return
        }
        val config = AdConfigManager.currentConfig
        if (!config.adsEnabled || !config.appOpenEnabled) {
            hasHandledColdStart = true
            notifyColdStartComplete()
            return
        }
        if (!hasHandledColdStart) {
            hasHandledColdStart = true
            if (!suppressAutoShow && !BillingManager.isBillingFlowActive) {
                if (isAdAvailable()) {
                    showAdIfAvailable(activity) { notifyColdStartComplete() }
                } else {
                    showOnColdStartLoad = true
                    mainHandler.removeCallbacks(coldStartTimeoutRunnable)
                    mainHandler.postDelayed(coldStartTimeoutRunnable, COLD_START_TIMEOUT_MS)
                    loadAd(activity.applicationContext)
                }
                return
            } else {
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
            if (showOnColdStartLoad) {
                showOnColdStartLoad = false
                notifyColdStartComplete()
            }
            return
        }
        runOnMain {
            if (BillingManager.isProFlow.value) {
                if (showOnColdStartLoad) {
                    showOnColdStartLoad = false
                    notifyColdStartComplete()
                }
                return@runOnMain
            }
            val config = AdConfigManager.currentConfig
            if (!config.adsEnabled || !config.appOpenEnabled || !AdManager.isSdkInitialized.value) {
                if (showOnColdStartLoad) {
                    showOnColdStartLoad = false
                    notifyColdStartComplete()
                }
                return@runOnMain
            }
            if (isLoadingAd) return@runOnMain
            if (isAdAvailable()) {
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
            val request = AdRequest.Builder().build()
            AppOpenAd.load(
                ctx,
                AdIds.APP_OPEN,
                request,
                object : AppOpenAd.AppOpenAdLoadCallback() {
                    override fun onAdLoaded(ad: AppOpenAd) {
                        appOpenAd = ad
                        isLoadingAd = false
                        loadTimeMs = Date().time
                        if (showOnColdStartLoad) {
                            showOnColdStartLoad = false
                            mainHandler.removeCallbacks(coldStartTimeoutRunnable)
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
                        if (showOnColdStartLoad) {
                            showOnColdStartLoad = false
                            notifyColdStartComplete()
                        }
                    }
                }
            )
        }
    }

    fun showAdIfAvailable(activity: Activity, onShowComplete: () -> Unit = {}) {
        runOnMain {
            if (BillingManager.isProFlow.value || BillingManager.isBillingFlowActive) {
                onShowComplete()
                return@runOnMain
            }
            if (activity.isFinishing || activity.isDestroyed) {
                onShowComplete()
                return@runOnMain
            }
            val config = AdConfigManager.currentConfig
            if (!config.adsEnabled || !config.appOpenEnabled) {
                onShowComplete()
                return@runOnMain
            }
            if (isShowingAd || AdManager.isFullScreenAdShowing) {
                onShowComplete()
                return@runOnMain
            }
            if (!isAdAvailable()) {
                loadAd(activity.applicationContext)
                onShowComplete()
                return@runOnMain
            }

            val ad = appOpenAd
            if (ad == null) {
                loadAd(activity.applicationContext)
                onShowComplete()
                return@runOnMain
            }

            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    isShowingAd = false
                    AdManager.isFullScreenAdShowing = false
                    AdManager.lastFullScreenAdDismissedMs = SystemClock.elapsedRealtime()
                    onShowComplete()
                    loadAd(activity.applicationContext)
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    isShowingAd = false
                    AdManager.isFullScreenAdShowing = false
                    onShowComplete()
                    loadAd(activity.applicationContext)
                }

                override fun onAdShowedFullScreenContent() {
                    isShowingAd = true
                    AdManager.isFullScreenAdShowing = true
                }
            }

            appOpenAd = null
            isShowingAd = true
            AdManager.isFullScreenAdShowing = true
            try {
                ad.show(activity)
            } catch (_: Exception) {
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
