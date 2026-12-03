package com.zeetech.petrolmap.fuelpricesuk.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.zeetech.petrolmap.fuelpricesuk.data.location.NavigationHelper
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.applePressEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeetech.petrolmap.fuelpricesuk.R
import com.zeetech.petrolmap.fuelpricesuk.ads.AdConfigManager
import com.zeetech.petrolmap.fuelpricesuk.ads.BannerAdView
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingManager
import com.zeetech.petrolmap.fuelpricesuk.data.local.PreferencesManager
import com.zeetech.petrolmap.fuelpricesuk.data.model.FuelType
import com.zeetech.petrolmap.fuelpricesuk.data.model.NavigationApp
import com.zeetech.petrolmap.fuelpricesuk.data.model.SortMode
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolBackground
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolBorder
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolBrandGreen
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolError
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolMutedText
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolPrimaryText
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolSecondaryText
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolSurface
import com.zeetech.petrolmap.fuelpricesuk.ui.theme.PetrolSurfaceElevated

@Composable
fun SettingsScreen(
    currentFuel: FuelType,
    currentRadius: Int,
    currentSort: SortMode,
    currentNavApp: NavigationApp,
    isLocationGranted: Boolean,
    fuelAlertsEnabled: Boolean,
    lastUpdatedTime: String?,
    onFuelClick: () -> Unit,
    onRadiusClick: () -> Unit,
    onSortClick: () -> Unit,
    onNavAppChanged: (NavigationApp) -> Unit,
    onToggleAlerts: () -> Unit,
    onLocationPermissionClick: () -> Unit,
    onRefreshPrices: () -> Unit,
    onClearSavedData: () -> Unit,
    onUpgradeClick: () -> Unit = {},
    prefs: PreferencesManager? = null
) {
    val context = LocalContext.current
    val effectivePrefs = prefs ?: remember(context) { PreferencesManager(context) }
    val isPro by BillingManager.isProFlow.collectAsState()
    val plansState by BillingManager.plansFlow.collectAsState()
    val proSubtitle = remember(isPro, plansState) {
        if (isPro) {
            "All ads are removed"
        } else {
            val plans = listOfNotNull(plansState.yearlyPlan, plansState.monthlyPlan)
            val trialText = plans.firstOrNull { it.hasFreeTrial }?.trialPeriodText
            val introText = plans.firstOrNull { !it.introPriceText.isNullOrBlank() }?.introPriceText
            when {
                !trialText.isNullOrBlank() -> "Includes $trialText · Monthly & Yearly"
                plans.any { it.hasFreeTrial } -> "Includes free trial · Monthly & Yearly"
                !introText.isNullOrBlank() -> "Intro offer $introText · Monthly & Yearly"
                plans.isNotEmpty() -> "Monthly & Yearly plans available"
                else -> "Remove all ads across map & search"
            }
        }
    }
    var showClearConfirm by remember { mutableStateOf(false) }
    var infoDialogTitle by remember { mutableStateOf<String?>(null) }
    var infoDialogMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PetrolBackground)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
        Spacer(modifier = Modifier.height(14.dp))

        // Header Title & Sync Active in a single row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Settings",
                color = PetrolPrimaryText,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(PetrolSurfaceElevated)
                    .border(1.dp, PetrolBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(PetrolBrandGreen)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "SYNC ACTIVE",
                        color = PetrolBrandGreen,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "Customise your fuel preferences & app settings",
            color = PetrolSecondaryText,
            fontSize = 12.sp
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Top App Identity Card (Unified single hero section for brand logo & app info)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = PetrolSurfaceElevated),
            shape = RoundedCornerShape(16.dp),
            border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(PetrolBorder))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.app_logo),
                    contentDescription = "Petrol Map Logo",
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Petrol Map",
                        color = PetrolPrimaryText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "UK Forecourts & Live Fuel Prices",
                        color = PetrolSecondaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(PetrolBrandGreen.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "v${com.zeetech.petrolmap.fuelpricesuk.BuildConfig.VERSION_NAME}",
                        color = PetrolBrandGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Petrol Map Pro Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = PetrolSurfaceElevated),
            shape = RoundedCornerShape(16.dp),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = androidx.compose.ui.graphics.SolidColor(
                    if (isPro) PetrolBrandGreen.copy(alpha = 0.5f) else PetrolBorder
                )
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(PetrolBrandGreen.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.WorkspacePremium,
                        contentDescription = "Petrol Map Pro",
                        tint = PetrolBrandGreen,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isPro) "Petrol Map Pro Active" else "Go Ad-Free with Petrol Map Pro",
                        color = PetrolPrimaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = proSubtitle,
                        color = PetrolSecondaryText,
                        fontSize = 12.sp
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isPro) PetrolSurface else PetrolBrandGreen)
                        .then(
                            if (isPro) {
                                Modifier.border(1.dp, PetrolBorder, RoundedCornerShape(10.dp))
                            } else {
                                Modifier
                            }
                        )
                        .applePressEffect(
                            scaleOnPress = 0.96f,
                            onClick = {
                                if (isPro) {
                                    BillingManager.openManageSubscriptions(context)
                                } else {
                                    onUpgradeClick()
                                }
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = if (isPro) "Manage" else "Upgrade",
                        color = if (isPro) PetrolPrimaryText else PetrolBackground,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // SECTION A: PREFERENCES
        SectionHeader(icon = Icons.Default.Tune, title = "PREFERENCES")

        SettingsGroup {
            SettingsRow(
                icon = Icons.Default.LocalGasStation,
                title = "Default Fuel",
                value = currentFuel.label,
                onClick = onFuelClick
            )

            SettingsRow(
                icon = Icons.Default.MyLocation,
                title = "Search Radius",
                value = "$currentRadius miles",
                onClick = onRadiusClick
            )

            SettingsRow(
                icon = Icons.AutoMirrored.Filled.Sort,
                title = "Default Sorting",
                value = currentSort.label,
                onClick = onSortClick
            )

            SettingsRow(
                icon = Icons.Default.MyLocation,
                title = "Location Permission",
                value = if (isLocationGranted) "Granted" else "Disabled",
                valueColor = if (isLocationGranted) PetrolBrandGreen else PetrolError,
                onClick = onLocationPermissionClick
            )

            SettingsRow(
                icon = Icons.Default.Notifications,
                title = "Price Drop Alerts",
                value = if (fuelAlertsEnabled) "Enabled" else "Off",
                valueColor = if (fuelAlertsEnabled) PetrolBrandGreen else PetrolSecondaryText,
                onClick = onToggleAlerts,
                isLast = true
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // SECTION B: NAVIGATION
        SectionHeader(icon = Icons.Default.DirectionsCar, title = "NAVIGATION")

        val installedNavApps = remember(context) { NavigationHelper.getInstalledNavigationApps(context) }
        var rememberChoice by remember { mutableStateOf(effectivePrefs.rememberNavigationAppChoice) }

        LaunchedEffect(installedNavApps) {
            if (currentNavApp !in installedNavApps && installedNavApps.isNotEmpty()) {
                onNavAppChanged(installedNavApps.first())
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = PetrolSurfaceElevated),
            shape = RoundedCornerShape(14.dp),
            border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(PetrolBorder))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Preferred Route App",
                    color = PetrolSecondaryText,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    installedNavApps.forEach { app ->
                        val isSelected = app == currentNavApp
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) PetrolBrandGreen else PetrolSurface)
                                .border(1.dp, if (isSelected) PetrolBrandGreen else PetrolBorder, RoundedCornerShape(10.dp))
                                .applePressEffect(scaleOnPress = 0.95f) { onNavAppChanged(app) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (app) {
                                    NavigationApp.SYSTEM_DEFAULT -> "System Default"
                                    NavigationApp.GOOGLE_MAPS -> "Google Maps"
                                    NavigationApp.WAZE -> "Waze"
                                },
                                color = if (isSelected) PetrolBackground else PetrolPrimaryText,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .applePressEffect(scaleOnPress = 0.99f) {
                            val newVal = !rememberChoice
                            rememberChoice = newVal
                            effectivePrefs.rememberNavigationAppChoice = newVal
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Direct 1-Tap Navigation",
                            color = PetrolPrimaryText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (rememberChoice)
                                "Opens ${currentNavApp.label} directly without asking"
                            else
                                "Prompt with available map choices each time",
                            color = PetrolMutedText,
                            fontSize = 11.sp
                        )
                    }

                    Switch(
                        checked = rememberChoice,
                        onCheckedChange = { newVal ->
                            rememberChoice = newVal
                            effectivePrefs.rememberNavigationAppChoice = newVal
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PetrolBackground,
                            checkedTrackColor = PetrolBrandGreen,
                            uncheckedThumbColor = PetrolMutedText,
                            uncheckedTrackColor = PetrolSurface
                        )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // SECTION C: DATA & CACHE
        SectionHeader(icon = Icons.Default.Refresh, title = "DATA & CACHE")

        SettingsGroup {
            SettingsRow(
                icon = Icons.Default.Refresh,
                title = "Refresh Forecourt Prices",
                value = if (lastUpdatedTime != null) "Updated" else "Sync Now",
                valueColor = PetrolBrandGreen,
                onClick = {
                    onRefreshPrices()
                    Toast.makeText(context, "Fetching latest UK fuel prices...", Toast.LENGTH_SHORT).show()
                }
            )

            SettingsRow(
                icon = Icons.Default.DeleteOutline,
                title = "Clear Cached Data",
                value = "Clear",
                valueColor = PetrolError,
                onClick = { showClearConfirm = true },
                isLast = true
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // SECTION D: SUPPORT & FEEDBACK
        SectionHeader(icon = Icons.Default.ThumbUp, title = "SUPPORT & COMMUNITY")

        SettingsGroup {
            SettingsRow(
                icon = Icons.Default.Star,
                title = "Rate on Google Play",
                value = "Review",
                valueColor = PetrolBrandGreen,
                onClick = {
                    val act = context as? android.app.Activity
                    if (act != null) {
                        com.zeetech.petrolmap.fuelpricesuk.utils.InAppReviewHelper.launchDirectReview(act, effectivePrefs)
                    } else {
                        val packageName = context.packageName
                        try {
                            val rateIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                            }
                            context.startActivity(rateIntent)
                        } catch (_: Exception) {
                            try {
                                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName")).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(webIntent)
                            } catch (_: Exception) {
                                Toast.makeText(context, "Unable to open Google Play Store", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            )

            SettingsRow(
                icon = Icons.Default.Share,
                title = "Share Petrol Map",
                value = "Share",
                onClick = {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "Find the cheapest petrol & diesel prices across the UK with Petrol Map: https://play.google.com/store/apps/details?id=${context.packageName}"
                        )
                    }
                    try {
                        context.startActivity(Intent.createChooser(sendIntent, "Share Petrol Map"))
                    } catch (_: Exception) {
                        Toast.makeText(context, "Unable to open share sheet", Toast.LENGTH_SHORT).show()
                    }
                }
            )

            SettingsRow(
                icon = Icons.Default.Email,
                title = "Report Price / Feedback",
                value = "Contact",
                onClick = {
                    val emailSubject = "[Petrol Map UK] Price Discrepancy & Feedback"
                    val emailBody = """
Hello Petrol Map Team,

I would like to report a fuel price discrepancy / share feedback:

• Station / Brand: 
• Location / Postcode: 
• Fuel Type (E10, B7, etc.): 
• Price Shown in App: 
• Actual Pump Price: 
• Comments / Feedback: 

---
App Version: ${com.zeetech.petrolmap.fuelpricesuk.BuildConfig.VERSION_NAME} (${com.zeetech.petrolmap.fuelpricesuk.BuildConfig.VERSION_CODE})
Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})
                    """.trimIndent()

                    val intent = Intent(Intent.ACTION_SENDTO).apply {
                        data = Uri.parse("mailto:muzeeali8@gmail.com?subject=${Uri.encode(emailSubject)}&body=${Uri.encode(emailBody)}")
                    }
                    try {
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        Toast.makeText(context, "No email app found. Reach us at muzeeali8@gmail.com", Toast.LENGTH_LONG).show()
                    }
                },
                isLast = true
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // SECTION E: LEGAL & ABOUT (Policies, Attribution & Disclaimers)
        SectionHeader(icon = Icons.Default.Security, title = "LEGAL & ABOUT")

        SettingsGroup {
            SettingsRow(
                icon = Icons.Default.Lock,
                title = "Privacy Policy",
                value = "View",
                onClick = {
                    val privacyUrl = "https://zeetechsolutionspvt.blogspot.com/2026/10/petrol-map-uk-fuel-prices.html"
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(privacyUrl)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        infoDialogTitle = "Privacy Policy"
                        infoDialogMessage = "Petrol Map: UK Fuel Prices Privacy Policy:\n\nHosted Policy: $privacyUrl\n\n• Location Data: Used on-device only while using the app to query nearby stations and calculate distances. Location data is never stored on servers.\n• Fuel Queries: Anonymized requests sent through our Cloudflare API edge proxy.\n• Analytics & Diagnostics: Google Firebase Analytics and Crashlytics collect non-personally identifiable diagnostic and crash information to maintain app quality.\n• Notifications: Push alerts delivered via Firebase Cloud Messaging if enabled.\n• No Account: Petrol Map requires no user login, tracking accounts, or personal data collection."
                    }
                }
            )

            SettingsRow(
                icon = Icons.Default.Description,
                title = "Terms of Use",
                value = "View",
                onClick = {
                    infoDialogTitle = "Terms of Use"
                    infoDialogMessage = "Petrol Map provides fuel price comparison as an informational convenience utility.\n\nPrices are sourced via open public data under the UK Fuel Finder & CMA Open Data Scheme. While forecourts update regularly, pump prices at point of sale may vary.\n\nAlways verify at the pump.\n\nAlways drive safely and observe UK road traffic laws."
                }
            )

            SettingsRow(
                icon = Icons.Default.Public,
                title = "Data Attribution & Disclaimer",
                value = "gov.uk",
                valueColor = PetrolBrandGreen,
                onClick = {
                    infoDialogTitle = "Fuel Data Attribution & Disclaimer"
                    infoDialogMessage = "Prices are sourced via open public data provided under the UK Fuel Finder & CMA Open Data Scheme (https://www.gov.uk/government/collections/fuel-finder).\n\nWhile forecourts update regularly, pump prices at point of sale may vary. Always verify prices at the pump.\n\nGovernment Non-Affiliation:\nPetrol Map is an independent UK fuel price tool and is not affiliated with, sponsored by, or endorsed by the UK Government or any government agency. Fuel price data is sourced from open public data provided under the UK Fuel Finder scheme."
                },
                isLast = true
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Crafted for UK Drivers · Drive smart, save per litre",
            color = PetrolBrandGreen,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(30.dp))
        }

        val adConfig by AdConfigManager.configFlow.collectAsState()
        if (!isPro && adConfig.adsEnabled && adConfig.bannerEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(PetrolBorder)
            )
            BannerAdView(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 12.dp)
            )
        }
    }

    // Clear Data Confirmation Dialog
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = {
                Text(
                    text = "Clear saved data?",
                    color = PetrolPrimaryText,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This removes saved station results and local search history. Your preferences will be retained.",
                    color = PetrolSecondaryText
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearSavedData()
                        showClearConfirm = false
                        Toast.makeText(context, "Saved data cleared", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Clear data", color = PetrolError, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel", color = PetrolSecondaryText)
                }
            },
            containerColor = PetrolSurfaceElevated,
            shape = RoundedCornerShape(16.dp)
        )
    }

    // Informational Dialog (Privacy, Terms, Disclaimer)
    if (infoDialogTitle != null) {
        AlertDialog(
            onDismissRequest = { infoDialogTitle = null },
            title = {
                Text(
                    text = infoDialogTitle ?: "",
                    color = PetrolPrimaryText,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = infoDialogMessage ?: "",
                        color = PetrolSecondaryText,
                        lineHeight = 20.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { infoDialogTitle = null }) {
                    Text("Close", color = PetrolBrandGreen, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                if (infoDialogTitle == "Privacy Policy") {
                    TextButton(onClick = {
                        val privacyUrl = "https://zeetechsolutionspvt.blogspot.com/2026/10/petrol-map-uk-fuel-prices.html"
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(privacyUrl)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                        } catch (_: Exception) {}
                    }) {
                        Text("Open Online", color = PetrolPrimaryText)
                    }
                } else if (infoDialogTitle?.contains("Attribution") == true) {
                    TextButton(onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.gov.uk/government/collections/fuel-finder")).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                        } catch (_: Exception) {}
                    }) {
                        Text("Open gov.uk", color = PetrolPrimaryText)
                    }
                }
            },
            containerColor = PetrolSurfaceElevated,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

@Composable
private fun SectionHeader(icon: ImageVector, title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(bottom = 8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = PetrolBrandGreen,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = title,
            color = PetrolMutedText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp
        )
    }
}

@Composable
private fun SettingsGroup(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PetrolSurfaceElevated),
        shape = RoundedCornerShape(16.dp),
        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(PetrolBorder.copy(alpha = 0.8f)))
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp)) {
            content()
        }
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = PetrolPrimaryText,
    onClick: () -> Unit,
    isLast: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .applePressEffect(scaleOnPress = 0.99f, onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = PetrolSecondaryText,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = title,
                color = PetrolPrimaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = value,
                color = valueColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = PetrolMutedText,
                modifier = Modifier.size(18.dp)
            )
        }
    }

    if (!isLast) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 30.dp)
                .height(0.6.dp)
                .background(PetrolBorder.copy(alpha = 0.7f))
        )
    }
}
