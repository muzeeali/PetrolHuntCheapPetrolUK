package com.zeetech.petrolmap.fuelpricesuk.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.text.style.TextDecoration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingConstants
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingManager
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.AppleMotion
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolBackground
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolBorder
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolBrandGreen
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolDarkGreen
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolMutedText
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolPrimaryText
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolSecondaryText
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolSurface
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolSurfaceElevated
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.applePressEffect

@Composable
fun PaywallDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val isPro by BillingManager.isProFlow.collectAsState()
    val plansState by BillingManager.plansFlow.collectAsState()

    var selectedPlanId by remember { mutableStateOf(BillingConstants.BASE_PLAN_YEARLY) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isRestoring by remember { mutableStateOf(false) }
    var isPurchasing by remember { mutableStateOf(false) }
    var showTermsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!plansState.isStoreReady && !plansState.isLoading) {
            BillingManager.refreshPlans()
        }
    }

    LaunchedEffect(Unit) {
        BillingManager.eventsFlow.collect { event ->
            when (event) {
                is BillingEvent.PurchaseSuccess -> {
                    isPurchasing = false
                    statusMessage = null
                    onDismiss()
                }
                is BillingEvent.PurchasePending -> {
                    isPurchasing = false
                    statusMessage = "Purchase is pending approval. Pro will unlock automatically once payment completes."
                }
                is BillingEvent.PurchaseError -> {
                    isPurchasing = false
                    statusMessage = event.message
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !BillingManager.isBillingFlowActive) {
                isPurchasing = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(isPro) {
        if (isPro) {
            onDismiss()
        }
    }

    val yearlyPlan = plansState.yearlyPlan
    val monthlyPlan = plansState.monthlyPlan

    LaunchedEffect(plansState.isStoreReady, yearlyPlan, monthlyPlan) {
        if (plansState.isStoreReady) {
            if (yearlyPlan == null && monthlyPlan != null) {
                selectedPlanId = BillingConstants.BASE_PLAN_MONTHLY
            } else if (yearlyPlan != null && monthlyPlan == null) {
                selectedPlanId = BillingConstants.BASE_PLAN_YEARLY
            }
        }
    }

    val selectedPlan = when (selectedPlanId) {
        BillingConstants.BASE_PLAN_YEARLY -> yearlyPlan
        BillingConstants.BASE_PLAN_MONTHLY -> monthlyPlan
        else -> null
    }
    val canPurchase = plansState.isStoreReady && !plansState.isLoading && selectedPlan != null && !isPurchasing
    val ctaText = when {
        isPurchasing -> "Processing..."
        selectedPlan?.hasFreeTrial == true -> "Start ${selectedPlan.trialPeriodText ?: "Free Trial"}"
        !selectedPlan?.introPriceText.isNullOrBlank() -> "Start Intro Offer (${selectedPlan?.introPriceText})"
        else -> "Subscribe"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .border(1.dp, PetrolBorder, RoundedCornerShape(24.dp)),
            shape = RoundedCornerShape(24.dp),
            color = PetrolBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                // Top bar: Premium badge + close ("Not now" / X)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        PetrolBrandGreen.copy(alpha = 0.24f),
                                        PetrolDarkGreen.copy(alpha = 0.14f)
                                    )
                                )
                            )
                            .border(
                                1.dp,
                                PetrolBrandGreen.copy(alpha = 0.45f),
                                RoundedCornerShape(14.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.WorkspacePremium,
                            contentDescription = "Petrol Map Pro",
                            tint = PetrolBrandGreen,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDismiss) {
                            Text(
                                text = "Not now",
                                color = PetrolSecondaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(PetrolSurfaceElevated)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = PetrolSecondaryText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Title & Subtitle
                Text(
                    text = "Petrol Map Pro",
                    color = PetrolPrimaryText,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = AppleMotion.DisplayLargeTracking
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Go Ad-Free & Support Live UK Fuel Prices",
                    color = PetrolSecondaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )

                Spacer(modifier = Modifier.height(18.dp))

                // 4 Concise Benefit Rows
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, PetrolBorder, RoundedCornerShape(16.dp)),
                    shape = RoundedCornerShape(16.dp),
                    color = PetrolSurfaceElevated
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        PaywallBenefitRow(
                            icon = Icons.Default.Shield,
                            text = "Zero Ads Everywhere"
                        )
                        PaywallBenefitRow(
                            icon = Icons.Default.Bolt,
                            text = "Instant App Launch"
                        )
                        PaywallBenefitRow(
                            icon = Icons.Default.Directions,
                            text = "Direct Navigation Without Ads"
                        )
                        PaywallBenefitRow(
                            icon = Icons.Default.LocalGasStation,
                            text = "Live UK Forecourt Updates"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Plans Section: 3 clean states (Loading / Error+Retry / Store Ready)
                when {
                    plansState.isLoading -> {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, PetrolBorder, RoundedCornerShape(16.dp)),
                            shape = RoundedCornerShape(16.dp),
                            color = PetrolSurfaceElevated
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 2.5.dp,
                                    color = PetrolBrandGreen
                                )
                                Text(
                                    text = "Loading plans from Google Play...",
                                    color = PetrolSecondaryText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    !plansState.isStoreReady -> {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, PetrolBorder, RoundedCornerShape(16.dp)),
                            shape = RoundedCornerShape(16.dp),
                            color = PetrolSurfaceElevated
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = plansState.statusMessage ?: "Unable to load plans from Google Play",
                                    color = PetrolSecondaryText,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    textAlign = TextAlign.Center
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(PetrolBrandGreen.copy(alpha = 0.14f))
                                        .border(
                                            1.dp,
                                            PetrolBrandGreen.copy(alpha = 0.45f),
                                            RoundedCornerShape(10.dp)
                                        )
                                        .applePressEffect(
                                            scaleOnPress = 0.96f,
                                            onClick = {
                                                statusMessage = null
                                                BillingManager.refreshPlans()
                                            }
                                        )
                                        .padding(horizontal = 20.dp, vertical = 9.dp)
                                ) {
                                    Text(
                                        text = "Retry",
                                        color = PetrolBrandGreen,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        if (yearlyPlan != null) {
                            val yearlyPriceText = "${yearlyPlan.formattedPrice} / ${yearlyPlan.billingPeriod}"
                            val yearlyPrimaryBadge = plansState.yearlySavingsPercent?.let { "SAVE $it%" } ?: "BEST VALUE"
                            val yearlySecondaryBadge = when {
                                yearlyPlan.hasFreeTrial -> yearlyPlan.trialPeriodText?.takeIf { it.isNotBlank() }
                                !yearlyPlan.introPriceText.isNullOrBlank() -> "INTRO OFFER"
                                else -> null
                            }
                            val yearlySubtitle = when {
                                yearlyPlan.hasFreeTrial -> "${yearlyPlan.trialPeriodText ?: "Free trial"}, then $yearlyPriceText"
                                !yearlyPlan.introPriceText.isNullOrBlank() -> "Intro ${yearlyPlan.introPriceText}, then $yearlyPriceText"
                                else -> "Billed annually"
                            }

                            PlanSelectorCard(
                                title = "Yearly",
                                priceText = yearlyPriceText,
                                subtitle = yearlySubtitle,
                                primaryBadge = yearlyPrimaryBadge,
                                secondaryBadge = yearlySecondaryBadge,
                                isSelected = selectedPlanId == BillingConstants.BASE_PLAN_YEARLY,
                                onClick = {
                                    selectedPlanId = BillingConstants.BASE_PLAN_YEARLY
                                    statusMessage = null
                                }
                            )
                        }

                        if (yearlyPlan != null && monthlyPlan != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        if (monthlyPlan != null) {
                            val monthlyPriceText = "${monthlyPlan.formattedPrice} / ${monthlyPlan.billingPeriod}"
                            val monthlySecondaryBadge = when {
                                monthlyPlan.hasFreeTrial -> monthlyPlan.trialPeriodText?.takeIf { it.isNotBlank() }
                                !monthlyPlan.introPriceText.isNullOrBlank() -> "INTRO OFFER"
                                else -> null
                            }
                            val monthlySubtitle = when {
                                monthlyPlan.hasFreeTrial -> "${monthlyPlan.trialPeriodText ?: "Free trial"}, then $monthlyPriceText"
                                !monthlyPlan.introPriceText.isNullOrBlank() -> "Intro ${monthlyPlan.introPriceText}, then $monthlyPriceText"
                                else -> "Billed monthly"
                            }

                            PlanSelectorCard(
                                title = "Monthly",
                                priceText = monthlyPriceText,
                                subtitle = monthlySubtitle,
                                primaryBadge = null,
                                secondaryBadge = monthlySecondaryBadge,
                                isSelected = selectedPlanId == BillingConstants.BASE_PLAN_MONTHLY,
                                onClick = {
                                    selectedPlanId = BillingConstants.BASE_PLAN_MONTHLY
                                    statusMessage = null
                                }
                            )
                        }
                    }
                }

                if (statusMessage != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PetrolSurface)
                            .border(1.dp, PetrolBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = statusMessage!!,
                            color = PetrolSecondaryText,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Primary CTA Button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .alpha(if (canPurchase) 1f else 0.45f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(PetrolBrandGreen, PetrolDarkGreen)
                            )
                        )
                        .then(
                            if (canPurchase) {
                                Modifier.applePressEffect(
                                    scaleOnPress = 0.97f,
                                    onClick = {
                                        if (isPurchasing) return@applePressEffect
                                        if (activity != null) {
                                            isPurchasing = true
                                            statusMessage = null
                                            BillingManager.launchPurchase(activity, selectedPlanId) { msg ->
                                                isPurchasing = false
                                                statusMessage = msg
                                            }
                                        } else {
                                            statusMessage = "Unable to start purchase from this screen."
                                        }
                                    }
                                )
                            } else {
                                Modifier
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ctaText,
                        color = PetrolBackground,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Restore Purchases Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        enabled = !isRestoring,
                        onClick = {
                            isRestoring = true
                            statusMessage = null
                            BillingManager.restorePurchases { _, message ->
                                isRestoring = false
                                statusMessage = message
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        if (isRestoring) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = PetrolBrandGreen
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = if (isRestoring) "Restoring..." else "Restore Purchases",
                            color = PetrolSecondaryText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Play Store trial-to-paid conversion, auto-renewal & cancel-anytime disclosure
                val disclosureText = when {
                    selectedPlan?.hasFreeTrial == true -> {
                        val trialLabel = selectedPlan.trialPeriodText ?: "free trial"
                        "After your $trialLabel ends, your subscription automatically converts to ${selectedPlan.formattedPrice}/${selectedPlan.billingPeriod} and renews unless cancelled at least 24 hours before the end of the period. Manage or cancel anytime in Google Play Store."
                    }
                    !selectedPlan?.introPriceText.isNullOrBlank() -> {
                        "Introductory offer (${selectedPlan?.introPriceText}) automatically converts to ${selectedPlan?.formattedPrice}/${selectedPlan?.billingPeriod} and renews unless cancelled at least 24 hours before the end of the period. Manage or cancel anytime in Google Play Store."
                    }
                    selectedPlan != null -> {
                        "Billed at ${selectedPlan.formattedPrice}/${selectedPlan.billingPeriod}. Subscription automatically renews unless cancelled at least 24 hours before the end of the current period. Manage or cancel anytime in Google Play Store."
                    }
                    else -> {
                        "Subscription automatically renews unless cancelled at least 24 hours before the end of the current period. Manage or cancel anytime in Google Play Store."
                    }
                }
                Text(
                    text = disclosureText,
                    color = PetrolMutedText,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Terms of Use",
                        color = PetrolSecondaryText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showTermsDialog = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    Text(
                        text = "·",
                        color = PetrolMutedText,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "Privacy Policy",
                        color = PetrolSecondaryText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                val privacyUrl = "https://zeetechsolutionspvt.blogspot.com/2026/10/petrol-map-uk-fuel-prices.html"
                                try {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(privacyUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                } catch (_: Exception) {
                                    Toast.makeText(context, "Unable to open Privacy Policy link.", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }

    if (showTermsDialog) {
        AlertDialog(
            onDismissRequest = { showTermsDialog = false },
            title = {
                Text(
                    text = "Terms of Use",
                    color = PetrolPrimaryText,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Petrol Map Pro subscriptions are billed through Google Play and automatically renew unless cancelled at least 24 hours before the end of the current billing period. Any unused portion of a free trial is forfeited upon purchasing a subscription. Manage or cancel anytime in Google Play Store.\n\nFuel prices are sourced via open public data under the UK Fuel Finder & CMA Open Data Scheme and should always be verified at the pump.",
                    color = PetrolSecondaryText,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showTermsDialog = false }) {
                    Text("Close", color = PetrolBrandGreen, fontWeight = FontWeight.Bold)
                }
            },
            containerColor = PetrolSurfaceElevated,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun PaywallBenefitRow(
    icon: ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(PetrolBrandGreen.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = PetrolBrandGreen,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = text,
            color = PetrolPrimaryText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            tint = PetrolBrandGreen,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun PlanSelectorCard(
    title: String,
    priceText: String,
    subtitle: String,
    primaryBadge: String?,
    secondaryBadge: String?,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) PetrolBrandGreen else PetrolBorder,
        animationSpec = AppleMotion.CriticallyDampedColor,
        label = "plan_border"
    )
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) PetrolBrandGreen.copy(alpha = 0.09f) else PetrolSurfaceElevated,
        animationSpec = AppleMotion.CriticallyDampedColor,
        label = "plan_bg"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(16.dp)
            )
            .applePressEffect(scaleOnPress = 0.985f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Selection indicator
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) PetrolBrandGreen else Color.Transparent)
                    .border(
                        width = 1.5.dp,
                        color = if (isSelected) PetrolBrandGreen else PetrolMutedText,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = PetrolBackground,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        color = PetrolPrimaryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = priceText,
                        color = if (isSelected) PetrolBrandGreen else PetrolPrimaryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                if (primaryBadge != null || secondaryBadge != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (primaryBadge != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(PetrolBrandGreen)
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = primaryBadge,
                                    color = PetrolBackground,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.4.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        if (secondaryBadge != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(PetrolBrandGreen.copy(alpha = 0.16f))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = secondaryBadge,
                                    color = PetrolBrandGreen,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    color = PetrolSecondaryText,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
        }
    }
}
