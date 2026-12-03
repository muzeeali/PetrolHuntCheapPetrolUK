package com.zeetech.petrolmap.fuelpricesuk.ads

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.nativead.AdChoicesView
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAd
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingManager
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolBorder
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolBrandGreen
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolMutedText
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolPrimaryText
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolSecondaryText
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolSurface
import com.google.android.gms.ads.nativead.NativeAdView as GmsNativeAdView

@Composable
fun NativeAdCard(
    modifier: Modifier = Modifier
) {
    val isPro by BillingManager.isProFlow.collectAsState()
    val config by AdConfigManager.configFlow.collectAsState()
    val isSdkInitialized by AdManager.isSdkInitialized.collectAsState()

    if (isPro || !config.adsEnabled || !config.nativeEnabled || !isSdkInitialized) {
        return
    }

    val context = LocalContext.current
    var nativeAd by remember { mutableStateOf<NativeAd?>(null) }

    DisposableEffect(Unit) {
        var disposed = false
        val adLoader = AdLoader.Builder(context, AdIds.NATIVE)
            .forNativeAd { ad ->
                if (disposed) {
                    ad.destroy()
                } else {
                    nativeAd?.destroy()
                    nativeAd = ad
                }
            }
            .build()
        adLoader.loadAd(AdRequest.Builder().build())

        onDispose {
            disposed = true
            nativeAd?.destroy()
            nativeAd = null
        }
    }

    val loadedAd = nativeAd ?: return
    val shape = RoundedCornerShape(16.dp)
    val primaryColor = PetrolPrimaryText.toArgb()
    val secondaryColor = PetrolSecondaryText.toArgb()
    val mutedColor = PetrolMutedText.toArgb()
    val brandGreenColor = PetrolBrandGreen.toArgb()
    val borderColor = PetrolBorder.toArgb()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PetrolSurface)
            .background(PetrolBrandGreen.copy(alpha = 0.04f))
            .border(
                width = 1.dp,
                color = PetrolBrandGreen.copy(alpha = 0.25f),
                shape = shape
            )
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxWidth(),
            factory = { ctx ->
                val density = ctx.resources.displayMetrics.density
                fun dp(value: Int): Int = (value * density).toInt()

                val adView = GmsNativeAdView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }

                val rootCol = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }

                val rootRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }

                val iconView = ImageView(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply {
                        marginEnd = dp(12)
                    }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply {
                        cornerRadius = dp(8).toFloat()
                        setColor(borderColor)
                    }
                    clipToOutline = true
                }

                val textCol = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                    )
                }

                val topRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                val adBadge = TextView(ctx).apply {
                    text = "Ad"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(brandGreenColor)
                    setPadding(dp(5), dp(1), dp(5), dp(1))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(4).toFloat()
                        setStroke(dp(1), brandGreenColor)
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginEnd = dp(6)
                    }
                }

                val headlineView = TextView(ctx).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(primaryColor)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                    )
                }

                val adChoicesView = AdChoicesView(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginStart = dp(4)
                    }
                }

                topRow.addView(adBadge)
                topRow.addView(headlineView)
                topRow.addView(adChoicesView)

                val bodyView = TextView(ctx).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(secondaryColor)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(2), 0, 0)
                }

                val advertiserView = TextView(ctx).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(mutedColor)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }

                textCol.addView(topRow)
                textCol.addView(bodyView)
                textCol.addView(advertiserView)

                val ctaButton = Button(ctx).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(android.graphics.Color.WHITE)
                    isAllCaps = false
                    setPadding(dp(12), dp(4), dp(12), dp(4))
                    minHeight = dp(32)
                    minimumHeight = dp(32)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(brandGreenColor)
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginStart = dp(8)
                    }
                }

                val mediaView = MediaView(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(120)
                    ).apply {
                        topMargin = dp(8)
                    }
                    visibility = View.GONE
                }

                rootRow.addView(iconView)
                rootRow.addView(textCol)
                rootRow.addView(ctaButton)
                rootCol.addView(rootRow)
                rootCol.addView(mediaView)
                adView.addView(rootCol)

                adView.iconView = iconView
                adView.headlineView = headlineView
                adView.bodyView = bodyView
                adView.advertiserView = advertiserView
                adView.callToActionView = ctaButton
                adView.adChoicesView = adChoicesView
                adView.mediaView = mediaView

                adView
            },
            onRelease = { adView ->
                adView.tag = null
                adView.destroy()
            },
            update = { adView ->
                if (adView.tag !== loadedAd) {
                    adView.tag = loadedAd
                    (adView.headlineView as? TextView)?.text = loadedAd.headline
                    (adView.bodyView as? TextView)?.apply {
                        text = loadedAd.body
                        visibility = if (loadedAd.body.isNullOrBlank()) View.GONE else View.VISIBLE
                    }
                    (adView.advertiserView as? TextView)?.apply {
                        text = loadedAd.advertiser
                        visibility = if (loadedAd.advertiser.isNullOrBlank()) View.GONE else View.VISIBLE
                    }
                    (adView.callToActionView as? Button)?.apply {
                        text = loadedAd.callToAction ?: "Learn More"
                        visibility = if (loadedAd.callToAction.isNullOrBlank()) View.GONE else View.VISIBLE
                    }
                    (adView.iconView as? ImageView)?.apply {
                        val iconDrawable = loadedAd.icon?.drawable
                        setImageDrawable(iconDrawable)
                        visibility = if (iconDrawable == null) View.GONE else View.VISIBLE
                    }
                    adView.mediaView?.apply {
                        val hasMedia = loadedAd.mediaContent?.let {
                            it.hasVideoContent() || it.mainImage != null
                        } == true
                        visibility = if (hasMedia) View.VISIBLE else View.GONE
                    }
                    adView.setNativeAd(loadedAd)
                }
            }
        )
    }
}
