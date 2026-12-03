package com.zeetech.petrolmap.fuelpricesuk.ads

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingManager

@Composable
fun BannerAdView(
    modifier: Modifier = Modifier
) {
    val isPro by BillingManager.isProFlow.collectAsState()
    val config by AdConfigManager.configFlow.collectAsState()
    val isSdkInitialized by AdManager.isSdkInitialized.collectAsState()

    if (isPro || !config.adsEnabled || !config.bannerEnabled || !isSdkInitialized) {
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        if (maxWidth < 300.dp) {
            return@BoxWithConstraints
        }

        val adWidth = maxWidth.value.toInt().coerceAtLeast(300)
        val adSize = remember(adWidth) {
            AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, adWidth)
        }
        val adView = remember(adSize) {
            AdView(context).apply {
                adUnitId = AdIds.BANNER
                setAdSize(adSize)
                loadAd(AdRequest.Builder().build())
            }
        }

        DisposableEffect(adView, lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> adView.resume()
                    Lifecycle.Event.ON_PAUSE -> adView.pause()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                adView.destroy()
            }
        }

        key(adView) {
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { adView }
            )
        }
    }
}
