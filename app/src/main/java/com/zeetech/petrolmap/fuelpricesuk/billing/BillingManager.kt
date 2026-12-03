package com.zeetech.petrolmap.fuelpricesuk.billing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Collections
import kotlin.math.roundToInt

sealed interface BillingEvent {
    data object PurchaseSuccess : BillingEvent
    data object PurchasePending : BillingEvent
    data class PurchaseError(val message: String) : BillingEvent
}

data class PlanUiModel(
    val basePlanId: String,
    val formattedPrice: String,
    val priceAmountMicros: Long,
    val priceCurrencyCode: String,
    val billingPeriod: String,
    val isoBillingPeriod: String = "",
    val hasFreeTrial: Boolean,
    val trialPeriodText: String?,
    val introPriceText: String? = null,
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
    private const val TAG = "BillingManager"
    private const val PREFS_NAME = "billing_prefs"
    private const val KEY_IS_PRO = "is_pro_cached"
    private const val MAX_ACKNOWLEDGE_ATTEMPTS = 4
    private const val INITIAL_ACKNOWLEDGE_BACKOFF_MS = 1_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val connectionLock = Any()
    private val pendingConnectCallbacks = mutableListOf<() -> Unit>()
    private val acknowledgingTokens = Collections.synchronizedSet(mutableSetOf<String>())

    private val _isProFlow = MutableStateFlow(false)
    val isProFlow: StateFlow<Boolean> = _isProFlow.asStateFlow()

    private val _plansFlow = MutableStateFlow(SubscriptionPlansState())
    val plansFlow: StateFlow<SubscriptionPlansState> = _plansFlow.asStateFlow()

    private val _events = MutableSharedFlow<BillingEvent>(extraBufferCapacity = 16)
    val eventsFlow: SharedFlow<BillingEvent> = _events.asSharedFlow()

    private val _hasCompletedInitialEntitlementCheck = MutableStateFlow(false)
    val hasCompletedInitialEntitlementCheck: StateFlow<Boolean> =
        _hasCompletedInitialEntitlementCheck.asStateFlow()

    @Volatile
    var isBillingFlowActive: Boolean = false
        private set

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var billingClient: BillingClient? = null

    @Volatile
    private var cachedProductDetails: ProductDetails? = null

    private var isConnecting = false

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        isBillingFlowActive = false
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (purchases != null) {
                    handlePurchases(purchases, fromPurchaseUpdate = true)
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                queryActivePurchases { success, hasActivePro ->
                    if (success && hasActivePro) {
                        _events.tryEmit(BillingEvent.PurchaseSuccess)
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            else -> {
                val message = billingResult.debugMessage.ifBlank {
                    "Purchase failed (${billingResult.responseCode})."
                }
                _events.tryEmit(BillingEvent.PurchaseError(message))
            }
        }
    }

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        val sharedPrefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sharedPrefs
        _isProFlow.value = sharedPrefs.getBoolean(KEY_IS_PRO, false)

        synchronized(connectionLock) {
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
        }

        connectIfNeeded()
    }

    private fun connectIfNeeded(onConnected: (() -> Unit)? = null) {
        val client = billingClient ?: run {
            onConnected?.let { cb -> mainHandler.post { cb() } }
            return
        }

        var shouldStartConnection = false
        var invokeImmediately = false

        synchronized(connectionLock) {
            if (client.isReady) {
                invokeImmediately = true
            } else {
                if (onConnected != null) {
                    pendingConnectCallbacks.add(onConnected)
                }
                if (!isConnecting) {
                    isConnecting = true
                    shouldStartConnection = true
                }
            }
        }

        if (invokeImmediately) {
            onConnected?.invoke()
            return
        }

        if (!shouldStartConnection) return

        _plansFlow.update { it.copy(isLoading = true, statusMessage = null) }

        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                val callbacks: List<() -> Unit>
                synchronized(connectionLock) {
                    isConnecting = false
                    callbacks = pendingConnectCallbacks.toList()
                    pendingConnectCallbacks.clear()
                }

                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    queryActivePurchases()
                    queryProductDetails()
                } else {
                    _hasCompletedInitialEntitlementCheck.value = true
                    _plansFlow.update {
                        it.copy(
                            isLoading = false,
                            isStoreReady = false,
                            statusMessage = "Google Play Billing unavailable (${billingResult.responseCode})."
                        )
                    }
                }
                callbacks.forEach { it.invoke() }
            }

            override fun onBillingServiceDisconnected() {
                val callbacks: List<() -> Unit>
                synchronized(connectionLock) {
                    isConnecting = false
                    callbacks = pendingConnectCallbacks.toList()
                    pendingConnectCallbacks.clear()
                }
                _plansFlow.update {
                    it.copy(
                        isLoading = false,
                        isStoreReady = false
                    )
                }
                callbacks.forEach { it.invoke() }
            }
        })
    }

    fun refreshEntitlements() {
        isBillingFlowActive = false
        val client = billingClient ?: return
        if (!client.isReady) {
            connectIfNeeded()
        } else {
            queryActivePurchases()
        }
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
                val hasActivePro = handlePurchases(purchasesList, fromPurchaseUpdate = false)
                _hasCompletedInitialEntitlementCheck.value = true
                onComplete?.invoke(true, hasActivePro)
            } else {
                _hasCompletedInitialEntitlementCheck.value = true
                onComplete?.invoke(false, _isProFlow.value)
            }
        }
    }

    private fun handlePurchases(
        purchases: List<Purchase>,
        fromPurchaseUpdate: Boolean = false
    ): Boolean {
        var hasActivePro = false
        var hasPendingPro = false
        for (purchase in purchases) {
            if (!purchase.products.contains(BillingConstants.PRODUCT_ID_PRO)) continue
            when (purchase.purchaseState) {
                Purchase.PurchaseState.PURCHASED -> {
                    hasActivePro = true
                    if (!purchase.isAcknowledged) {
                        acknowledgePurchase(purchase)
                    }
                }
                Purchase.PurchaseState.PENDING -> {
                    hasPendingPro = true
                }
                else -> Unit
            }
        }
        updateProStatus(hasActivePro)
        if (fromPurchaseUpdate) {
            when {
                hasActivePro -> _events.tryEmit(BillingEvent.PurchaseSuccess)
                hasPendingPro -> _events.tryEmit(BillingEvent.PurchasePending)
            }
        } else if (hasPendingPro && !hasActivePro) {
            _events.tryEmit(BillingEvent.PurchasePending)
        }
        return hasActivePro
    }

    private fun acknowledgePurchase(purchase: Purchase, attempt: Int = 1) {
        val token = purchase.purchaseToken
        if (attempt == 1 && !acknowledgingTokens.add(token)) {
            return
        }

        val client = billingClient
        if (client == null || !client.isReady) {
            if (attempt < MAX_ACKNOWLEDGE_ATTEMPTS) {
                scheduleAcknowledgeRetry(purchase, attempt)
            } else {
                acknowledgingTokens.remove(token)
            }
            return
        }

        val params = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(token)
            .build()

        client.acknowledgePurchase(params) { billingResult ->
            val code = billingResult.responseCode
            if (code == BillingClient.BillingResponseCode.OK) {
                acknowledgingTokens.remove(token)
            } else if (isTransientAcknowledgeError(code) && attempt < MAX_ACKNOWLEDGE_ATTEMPTS) {
                Log.w(
                    TAG,
                    "Acknowledge purchase transient error ($code) on attempt $attempt: ${billingResult.debugMessage}"
                )
                scheduleAcknowledgeRetry(purchase, attempt)
            } else {
                acknowledgingTokens.remove(token)
                Log.e(
                    TAG,
                    "Acknowledge purchase failed ($code) after $attempt attempt(s): ${billingResult.debugMessage}"
                )
            }
        }
    }

    private fun isTransientAcknowledgeError(responseCode: Int): Boolean = when (responseCode) {
        BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
        BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
        BillingClient.BillingResponseCode.NETWORK_ERROR,
        BillingClient.BillingResponseCode.ERROR -> true
        else -> false
    }

    private fun scheduleAcknowledgeRetry(purchase: Purchase, attempt: Int) {
        val delayMs = INITIAL_ACKNOWLEDGE_BACKOFF_MS * (1L shl (attempt - 1))
        mainHandler.postDelayed({
            val client = billingClient
            if (client != null && client.isReady) {
                acknowledgePurchase(purchase, attempt + 1)
            } else {
                connectIfNeeded {
                    acknowledgePurchase(purchase, attempt + 1)
                }
            }
        }, delayMs)
    }

    private fun updateProStatus(isPro: Boolean) {
        _isProFlow.value = isPro
        prefs?.edit()?.putBoolean(KEY_IS_PRO, isPro)?.apply()
    }

    fun refreshPlans() {
        val client = billingClient
        if (client == null) {
            _plansFlow.update {
                it.copy(
                    isLoading = false,
                    isStoreReady = false,
                    statusMessage = "Billing is not initialized."
                )
            }
            return
        }

        _plansFlow.update { it.copy(isLoading = true, statusMessage = null) }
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
            _plansFlow.update { it.copy(isLoading = false, isStoreReady = false) }
            return
        }

        _plansFlow.update { it.copy(isLoading = true, statusMessage = null) }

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
                _plansFlow.update {
                    SubscriptionPlansState(
                        isLoading = false,
                        isStoreReady = false,
                        statusMessage = "Unable to load subscription plans."
                    )
                }
                return@queryProductDetailsAsync
            }

            if (queryProductDetailsResult.unfetchedProductList.isNotEmpty()) {
                Log.w(
                    TAG,
                    "Unfetched products: ${
                        queryProductDetailsResult.unfetchedProductList.joinToString {
                            "${it.productId}:${it.statusCode}"
                        }
                    }"
                )
            }

            val productDetails = queryProductDetailsResult.productDetailsList.firstOrNull {
                it.productId == BillingConstants.PRODUCT_ID_PRO
            }
            cachedProductDetails = productDetails

            if (productDetails == null) {
                _plansFlow.update {
                    SubscriptionPlansState(
                        isLoading = false,
                        isStoreReady = false,
                        statusMessage = "Subscriptions will be available once configured in Google Play Console."
                    )
                }
                return@queryProductDetailsAsync
            }

            val offers = productDetails.subscriptionOfferDetails.orEmpty()
            val monthlyPlan = extractPlanUiModel(offers, BillingConstants.BASE_PLAN_MONTHLY)
            val yearlyPlan = extractPlanUiModel(offers, BillingConstants.BASE_PLAN_YEARLY)
            val yearlySavingsPercent = calculateYearlySavingsPercent(monthlyPlan, yearlyPlan)

            _plansFlow.update {
                SubscriptionPlansState(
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
    }

    private fun calculateYearlySavingsPercent(
        monthlyPlan: PlanUiModel?,
        yearlyPlan: PlanUiModel?
    ): Int? {
        if (monthlyPlan == null || yearlyPlan == null) return null
        if (monthlyPlan.isoBillingPeriod != "P1M" || yearlyPlan.isoBillingPeriod != "P1Y") return null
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
        val introPhase = phases.firstOrNull {
            it != recurringPhase && it.priceAmountMicros in 1 until recurringPhase.priceAmountMicros
        }

        return PlanUiModel(
            basePlanId = basePlanId,
            formattedPrice = recurringPhase.formattedPrice,
            priceAmountMicros = recurringPhase.priceAmountMicros,
            priceCurrencyCode = recurringPhase.priceCurrencyCode,
            billingPeriod = formatBillingPeriod(recurringPhase.billingPeriod),
            isoBillingPeriod = recurringPhase.billingPeriod,
            hasFreeTrial = freeTrialPhase != null,
            trialPeriodText = freeTrialPhase?.let { formatTrialPeriod(it.billingPeriod) },
            introPriceText = introPhase?.let { "${it.formattedPrice}/${formatBillingPeriod(it.billingPeriod)}" },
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
        onMessage: (String) -> Unit = {}
    ) {
        val details = cachedProductDetails
        val plan = when (basePlanId) {
            BillingConstants.BASE_PLAN_MONTHLY -> _plansFlow.value.monthlyPlan
            BillingConstants.BASE_PLAN_YEARLY -> _plansFlow.value.yearlyPlan
            else -> null
        }

        if (details == null || plan == null) {
            connectIfNeeded()
            val message = "Subscriptions will be available once configured in Google Play Console."
            _events.tryEmit(BillingEvent.PurchaseError(message))
            mainHandler.post { onMessage(message) }
            return
        }

        val client = billingClient
        if (client == null || !client.isReady) {
            connectIfNeeded()
            val message = "Connecting to Google Play Store. Please try again."
            _events.tryEmit(BillingEvent.PurchaseError(message))
            mainHandler.post { onMessage(message) }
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
        if (result.responseCode == BillingClient.BillingResponseCode.OK) {
            isBillingFlowActive = true
        } else if (result.responseCode != BillingClient.BillingResponseCode.USER_CANCELED) {
            val message = result.debugMessage.ifBlank { "Unable to start purchase flow." }
            _events.tryEmit(BillingEvent.PurchaseError(message))
            mainHandler.post { onMessage(message) }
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
