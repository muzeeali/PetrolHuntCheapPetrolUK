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

    private val _isSdkInitialized = MutableStateFlow(false)
    val isSdkInitialized: StateFlow<Boolean> = _isSdkInitialized.asStateFlow()

    @Volatile
    var isFullScreenAdShowing: Boolean = false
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

        consentInformation.requestConsentInfoUpdate(
            activity,
            params,
            {
                if (activity.isFinishing || activity.isDestroyed) {
                    if (consentInformation.canRequestAds()) {
                        initializeMobileAdsSdk(activity.applicationContext, notifyReady)
                    }
                    return@requestConsentInfoUpdate
                }
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                    if (consentInformation.canRequestAds()) {
                        initializeMobileAdsSdk(activity.applicationContext, notifyReady)
                    }
                }
            },
            {
                if (consentInformation.canRequestAds()) {
                    initializeMobileAdsSdk(activity.applicationContext, notifyReady)
                }
            }
        )

        if (consentInformation.canRequestAds()) {
            initializeMobileAdsSdk(activity.applicationContext, notifyReady)
        }
    }

    private fun initializeMobileAdsSdk(context: Context, onReady: () -> Unit) {
        if (isMobileAdsInitializeCalled.getAndSet(true)) {
            if (_isSdkInitialized.value) {
                onReady()
            }
            return
        }

        scope.launch {
            MobileAds.initialize(context) {
                _isSdkInitialized.value = true
                onReady()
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
