package com.zeetech.petrolmap.fuelpricesuk.billing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

data class PlanUiModel(
    val basePlanId: String,
    val formattedPrice: String,
    val priceAmountMicros: Long,
    val priceCurrencyCode: String,
    val billingPeriod: String,
    val hasFreeTrial: Boolean,
    val trialPeriodText: String?,
    val offerId: String?,
    val offerToken: String
)

data class SubscriptionPlansState(
    val monthlyPlan: PlanUiModel? = null,
    val yearlyPlan: PlanUiModel? = null,
    val yearlySavingsPercent: Int? = null,
    val isLoading: Boolean = true,
    val isStoreReady: Boolean = false,
    val statusMessage: String? = null
)

object BillingManager {
    private const val PREFS_NAME = "billing_prefs"
    private const val KEY_IS_PRO = "is_pro_cached"

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _isProFlow = MutableStateFlow(false)
    val isProFlow: StateFlow<Boolean> = _isProFlow.asStateFlow()

    private val _plansFlow = MutableStateFlow(SubscriptionPlansState())
    val plansFlow: StateFlow<SubscriptionPlansState> = _plansFlow.asStateFlow()

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var billingClient: BillingClient? = null

    @Volatile
    private var cachedProductDetails: ProductDetails? = null

    @Volatile
    private var isConnecting = false

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (purchases != null) {
                    handlePurchases(purchases)
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                queryActivePurchases()
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            else -> Unit
        }
    }

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        val sharedPrefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sharedPrefs
        _isProFlow.value = sharedPrefs.getBoolean(KEY_IS_PRO, false)

        if (billingClient == null) {
            billingClient = BillingClient.newBuilder(appContext)
                .setListener(purchasesUpdatedListener)
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder()
                        .enableOneTimeProducts()
                        .enablePrepaidPlans()
                        .build()
                )
                .build()
        }

        connectIfNeeded()
    }

    private fun connectIfNeeded(onConnected: (() -> Unit)? = null) {
        val client = billingClient ?: return
        if (client.isReady) {
            onConnected?.invoke()
            return
        }
        if (isConnecting) return
        isConnecting = true
        _plansFlow.value = _plansFlow.value.copy(isLoading = true, statusMessage = null)

        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                isConnecting = false
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    queryActivePurchases()
                    queryProductDetails()
                    onConnected?.invoke()
                } else {
                    _plansFlow.value = _plansFlow.value.copy(
                        isLoading = false,
                        isStoreReady = false,
                        statusMessage = "Google Play Billing unavailable (${billingResult.responseCode})."
                    )
                }
            }

            override fun onBillingServiceDisconnected() {
                isConnecting = false
                _plansFlow.value = _plansFlow.value.copy(
                    isLoading = false,
                    isStoreReady = false
                )
            }
        })
    }

    private fun queryActivePurchases(onComplete: ((Boolean, Boolean) -> Unit)? = null) {
        val client = billingClient
        if (client == null || !client.isReady) {
            onComplete?.invoke(false, _isProFlow.value)
            return
        }

        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()

        client.queryPurchasesAsync(params) { billingResult, purchasesList ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val hasActivePro = handlePurchases(purchasesList)
                onComplete?.invoke(true, hasActivePro)
            } else {
                onComplete?.invoke(false, _isProFlow.value)
            }
        }
    }

    private fun handlePurchases(purchases: List<Purchase>): Boolean {
        var hasActivePro = false
        for (purchase in purchases) {
            if (purchase.products.contains(BillingConstants.PRODUCT_ID_PRO) &&
                purchase.purchaseState == Purchase.PurchaseState.PURCHASED
            ) {
                hasActivePro = true
                if (!purchase.isAcknowledged) {
                    acknowledgePurchase(purchase)
                }
            }
        }
        updateProStatus(hasActivePro)
        return hasActivePro
    }

    private fun acknowledgePurchase(purchase: Purchase) {
        val client = billingClient ?: return
        val params = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        client.acknowledgePurchase(params) { /* Acknowledged asynchronously */ }
    }

    private fun updateProStatus(isPro: Boolean) {
        _isProFlow.value = isPro
        prefs?.edit()?.putBoolean(KEY_IS_PRO, isPro)?.apply()
    }

    fun refreshPlans() {
        val client = billingClient
        if (client == null) {
            _plansFlow.value = _plansFlow.value.copy(
                isLoading = false,
                isStoreReady = false,
                statusMessage = "Billing is not initialized."
            )
            return
        }

        _plansFlow.value = _plansFlow.value.copy(isLoading = true, statusMessage = null)
        if (!client.isReady) {
            connectIfNeeded()
        } else {
            queryActivePurchases()
            queryProductDetails()
        }
    }

    private fun queryProductDetails() {
        val client = billingClient ?: return
        if (!client.isReady) {
            _plansFlow.value = _plansFlow.value.copy(isLoading = false, isStoreReady = false)
            return
        }

        _plansFlow.value = _plansFlow.value.copy(isLoading = true, statusMessage = null)

        val productList = listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(BillingConstants.PRODUCT_ID_PRO)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        )
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        client.queryProductDetailsAsync(params) { billingResult, queryProductDetailsResult ->
            if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                _plansFlow.value = SubscriptionPlansState(
                    isLoading = false,
                    isStoreReady = false,
                    statusMessage = "Unable to load subscription plans."
                )
                return@queryProductDetailsAsync
            }

            val productDetails = queryProductDetailsResult.productDetailsList.firstOrNull {
                it.productId == BillingConstants.PRODUCT_ID_PRO
            }
            cachedProductDetails = productDetails

            if (productDetails == null) {
                _plansFlow.value = SubscriptionPlansState(
                    isLoading = false,
                    isStoreReady = false,
                    statusMessage = "Subscriptions will be available once configured in Google Play Console."
                )
                return@queryProductDetailsAsync
            }

            val offers = productDetails.subscriptionOfferDetails.orEmpty()
            val monthlyPlan = extractPlanUiModel(offers, BillingConstants.BASE_PLAN_MONTHLY)
            val yearlyPlan = extractPlanUiModel(offers, BillingConstants.BASE_PLAN_YEARLY)
            val yearlySavingsPercent = calculateYearlySavingsPercent(monthlyPlan, yearlyPlan)

            _plansFlow.value = SubscriptionPlansState(
                monthlyPlan = monthlyPlan,
                yearlyPlan = yearlyPlan,
                yearlySavingsPercent = yearlySavingsPercent,
                isLoading = false,
                isStoreReady = monthlyPlan != null || yearlyPlan != null,
                statusMessage = if (monthlyPlan == null && yearlyPlan == null) {
                    "No subscription plans available in Google Play."
                } else {
                    null
                }
            )
        }
    }

    private fun calculateYearlySavingsPercent(
        monthlyPlan: PlanUiModel?,
        yearlyPlan: PlanUiModel?
    ): Int? {
        if (monthlyPlan == null || yearlyPlan == null) return null
        if (monthlyPlan.priceAmountMicros <= 0L || yearlyPlan.priceAmountMicros <= 0L) return null
        if (monthlyPlan.priceCurrencyCode != yearlyPlan.priceCurrencyCode) return null
        val annualMonthlyCost = monthlyPlan.priceAmountMicros * 12.0
        val percent = (((annualMonthlyCost - yearlyPlan.priceAmountMicros) / annualMonthlyCost) * 100.0).roundToInt()
        return percent.takeIf { it > 0 }
    }

    private fun extractPlanUiModel(
        offers: List<ProductDetails.SubscriptionOfferDetails>,
        basePlanId: String
    ): PlanUiModel? {
        val matchingOffers = offers.filter { it.basePlanId == basePlanId }
        if (matchingOffers.isEmpty()) return null

        val preferredOffer = matchingOffers.firstOrNull {
            it.offerId == BillingConstants.OFFER_FREE_TRIAL
        } ?: matchingOffers.firstOrNull { offer ->
            offer.pricingPhases.pricingPhaseList.any { it.priceAmountMicros == 0L }
        } ?: matchingOffers.firstOrNull {
            it.offerId == null
        } ?: matchingOffers.first()

        val phases = preferredOffer.pricingPhases.pricingPhaseList
        if (phases.isEmpty()) return null

        val freeTrialPhase = phases.firstOrNull { it.priceAmountMicros == 0L }
        val recurringPhase = phases.lastOrNull { it.priceAmountMicros > 0L } ?: phases.lastOrNull() ?: return null

        return PlanUiModel(
            basePlanId = basePlanId,
            formattedPrice = recurringPhase.formattedPrice,
            priceAmountMicros = recurringPhase.priceAmountMicros,
            priceCurrencyCode = recurringPhase.priceCurrencyCode,
            billingPeriod = formatBillingPeriod(recurringPhase.billingPeriod),
            hasFreeTrial = freeTrialPhase != null,
            trialPeriodText = freeTrialPhase?.let { formatTrialPeriod(it.billingPeriod) },
            offerId = preferredOffer.offerId,
            offerToken = preferredOffer.offerToken
        )
    }

    private fun formatBillingPeriod(isoPeriod: String): String = when (isoPeriod) {
        "P1W" -> "week"
        "P1M" -> "month"
        "P3M" -> "3 months"
        "P6M" -> "6 months"
        "P1Y" -> "year"
        else -> isoPeriod
    }

    private fun formatTrialPeriod(isoPeriod: String): String = when (isoPeriod) {
        "P3D" -> "3-Day Free Trial"
        "P7D", "P1W" -> "7-Day Free Trial"
        "P14D", "P2W" -> "14-Day Free Trial"
        "P1M" -> "1-Month Free Trial"
        else -> {
            val match = Regex("^P(\\d+)([DWMY])$").matchEntire(isoPeriod)
            if (match != null) {
                val count = match.groupValues[1].toIntOrNull()
                val unit = match.groupValues[2]
                when {
                    count == null -> "Free Trial"
                    unit == "W" -> "${count * 7}-Day Free Trial"
                    unit == "D" -> "$count-Day Free Trial"
                    unit == "M" -> if (count == 1) "1-Month Free Trial" else "$count-Month Free Trial"
                    unit == "Y" -> if (count == 1) "1-Year Free Trial" else "$count-Year Free Trial"
                    else -> "Free Trial"
                }
            } else {
                "Free Trial"
            }
        }
    }

    fun launchPurchase(
        activity: Activity,
        basePlanId: String,
        onMessage: (String) -> Unit
    ) {
        val details = cachedProductDetails
        val plan = when (basePlanId) {
            BillingConstants.BASE_PLAN_MONTHLY -> _plansFlow.value.monthlyPlan
            BillingConstants.BASE_PLAN_YEARLY -> _plansFlow.value.yearlyPlan
            else -> null
        }

        if (details == null || plan == null) {
            connectIfNeeded()
            onMessage("Subscriptions will be available once configured in Google Play Console.")
            return
        }

        val client = billingClient
        if (client == null || !client.isReady) {
            connectIfNeeded()
            onMessage("Connecting to Google Play Store. Please try again.")
            return
        }

        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(plan.offerToken)
            .build()

        val billingFlowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()

        val result = client.launchBillingFlow(activity, billingFlowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK &&
            result.responseCode != BillingClient.BillingResponseCode.USER_CANCELED
        ) {
            onMessage(result.debugMessage.ifBlank { "Unable to start purchase flow." })
        }
    }

    fun restorePurchases(onResult: (Boolean, String) -> Unit) {
        val client = billingClient
        if (client == null) {
            mainHandler.post { onResult(false, "Billing is not initialized.") }
            return
        }

        if (!client.isReady) {
            connectIfNeeded {
                queryActivePurchases { success, hasActivePro ->
                    mainHandler.post {
                        when {
                            !success -> onResult(false, "Unable to check purchases right now. Please try again.")
                            hasActivePro -> onResult(true, "Petrol Map Pro subscription restored.")
                            else -> onResult(false, "No active Petrol Map Pro subscription found.")
                        }
                    }
                }
            }
            return
        }

        queryActivePurchases { success, hasActivePro ->
            mainHandler.post {
                when {
                    !success -> onResult(false, "Unable to check purchases right now. Please try again.")
                    hasActivePro -> onResult(true, "Petrol Map Pro subscription restored.")
                    else -> onResult(false, "No active Petrol Map Pro subscription found.")
                }
            }
        }
    }

    fun openManageSubscriptions(context: Context) {
        runCatching {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse(BillingConstants.MANAGE_SUBSCRIPTIONS_URL)
            ).apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }
    }
}
