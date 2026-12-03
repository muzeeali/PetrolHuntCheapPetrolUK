package com.zeetech.petrolmap.fuelpricesuk.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

object AdManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val isMobileAdsInitializeCalled = AtomicBoolean(false)
    private val pendingReadyLock = Any()
    private val pendingReadyListeners = mutableListOf<() -> Unit>()

    private val _isSdkInitialized = MutableStateFlow(false)
    val isSdkInitialized: StateFlow<Boolean> = _isSdkInitialized.asStateFlow()

    @Volatile
    var isFullScreenAdShowing: Boolean = false
        internal set

    @Volatile
    var lastFullScreenAdDismissedMs: Long = 0L
        internal set

    fun initialize(activity: Activity, onReady: () -> Unit = {}) {
        val onReadyCalled = AtomicBoolean(false)
        val notifyReady: () -> Unit = {
            if (onReadyCalled.compareAndSet(false, true)) {
                scope.launch(Dispatchers.Main) {
                    onReady()
                }
            }
        }

        if (BillingManager.isProFlow.value) {
            notifyReady()
            return
        }

        val consentInformation = UserMessagingPlatform.getConsentInformation(activity)
        val params = ConsentRequestParameters.Builder().build()

        // If consent was already granted in a prior session, initialize MobileAds immediately
        // so App Open ads preload without waiting for UMP's network round-trip.
        if (consentInformation.canRequestAds()) {
            initializeMobileAdsSdk(activity.applicationContext, notifyReady)
        }

        val handleConsentComplete = {
            if (consentInformation.canRequestAds()) {
                initializeMobileAdsSdk(activity.applicationContext, notifyReady)
            } else {
                notifyReady()
            }
        }

        consentInformation.requestConsentInfoUpdate(
            activity,
            params,
            {
                if (activity.isFinishing || activity.isDestroyed) {
                    handleConsentComplete()
                    return@requestConsentInfoUpdate
                }
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                    handleConsentComplete()
                }
            },
            {
                handleConsentComplete()
            }
        )
    }

    private fun initializeMobileAdsSdk(context: Context, onReady: () -> Unit) {
        synchronized(pendingReadyLock) {
            if (_isSdkInitialized.value) {
                scope.launch(Dispatchers.Main) { onReady() }
                return
            }
            pendingReadyListeners.add(onReady)
            if (isMobileAdsInitializeCalled.getAndSet(true)) {
                return
            }
        }

        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            MobileAds.initialize(appContext) {
                val listeners: List<() -> Unit>
                synchronized(pendingReadyLock) {
                    _isSdkInitialized.value = true
                    listeners = pendingReadyListeners.toList()
                    pendingReadyListeners.clear()
                }
                scope.launch(Dispatchers.Main) {
                    listeners.forEach { it() }
                }
            }
        }
    }

    fun isPrivacyOptionsRequired(context: Context): Boolean {
        val consentInformation = UserMessagingPlatform.getConsentInformation(context)
        return consentInformation.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit = {}) {
        if (activity.isFinishing || activity.isDestroyed) {
            onDismissed()
            return
        }
        UserMessagingPlatform.showPrivacyOptionsForm(activity) {
            onDismissed()
        }
    }
}
