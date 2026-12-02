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
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.appopen.AppOpenAd
import java.util.Date

object AppOpenAdManager : DefaultLifecycleObserver, Application.ActivityLifecycleCallbacks {

    private const val CACHE_EXPIRY_HOURS = 4L
    private val mainHandler = Handler(Looper.getMainLooper())

    private var appOpenAd: AppOpenAd? = null
    private var isLoadingAd = false
    private var isShowingAd = false
    private var loadTimeMs: Long = 0L
    private var lastBackgroundTimeMs: Long = 0L
    private var currentActivity: Activity? = null
    private var applicationContext: Context? = null
    private var hasHandledColdStart = false
    private var showOnColdStartLoad = false

    @Volatile
    var suppressAutoShow: Boolean = false

    fun initialize(application: Application) {
        if (applicationContext != null) return
        applicationContext = application.applicationContext
        application.registerActivityLifecycleCallbacks(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    fun onSdkReady(activity: Activity) {
        currentActivity = activity
        val config = AdConfigManager.currentConfig
        if (!config.adsEnabled || !config.appOpenEnabled) {
            hasHandledColdStart = true
            return
        }
        if (!hasHandledColdStart) {
            hasHandledColdStart = true
            if (!suppressAutoShow) {
                if (isAdAvailable()) {
                    showAdIfAvailable(activity)
                } else {
                    showOnColdStartLoad = true
                    loadAd(activity.applicationContext)
                }
                return
            }
        }
        loadAd(activity.applicationContext)
    }

    override fun onStop(owner: LifecycleOwner) {
        lastBackgroundTimeMs = SystemClock.elapsedRealtime()
        showOnColdStartLoad = false
    }

    override fun onStart(owner: LifecycleOwner) {
        val activity = currentActivity ?: return
        val config = AdConfigManager.currentConfig
        if (!config.adsEnabled || !config.appOpenEnabled || suppressAutoShow) return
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
        val ctx = context?.applicationContext ?: applicationContext ?: return
        runOnMain {
            val config = AdConfigManager.currentConfig
            if (!config.adsEnabled || !config.appOpenEnabled) return@runOnMain
            if (!AdManager.isSdkInitialized.value) return@runOnMain
            if (isLoadingAd || isAdAvailable()) return@runOnMain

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
                            val activity = currentActivity
                            if (activity != null && !suppressAutoShow) {
                                showAdIfAvailable(activity)
                            }
                        }
                    }

                    override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                        isLoadingAd = false
                        showOnColdStartLoad = false
                    }
                }
            )
        }
    }

    fun showAdIfAvailable(activity: Activity, onShowComplete: () -> Unit = {}) {
        runOnMain {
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
        if (!isShowingAd) {
            currentActivity = activity
        }
    }

    override fun onActivityResumed(activity: Activity) {
        if (!isShowingAd) {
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
