package com.stevenwilliams.firefightersfitnesstest

import android.app.Activity
import android.content.Context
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
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/** The 99p "Remove ads" purchase through Google Play. */
class Store(context: Context, private val onChange: () -> Unit) {
    private val prefs = context.getSharedPreferences("store", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var details: ProductDetails? = null
    private var restoring = false

    var adsRemoved: Boolean = prefs.getBoolean("adsRemoved", false)
        private set
    var price: String? = null
        private set
    var busy = false
        private set
    /** A message to show the user, then clear. */
    var message: String? = null

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener { result, purchases -> ui { onPurchases(result, purchases) } }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    fun connect() {
        if (client.isReady) { refresh(); return }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) ui { refresh() }
            }

            override fun onBillingServiceDisconnected() {}
        })
    }

    fun end() { client.endConnection() }

    private fun refresh() {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()
        client.queryProductDetailsAsync(params) { _, result ->
            val list = result.productDetailsList
            ui {
                details = list.firstOrNull { it.productId == PRODUCT_ID }
                price = details?.oneTimePurchaseOfferDetails?.formattedPrice
                onChange()
            }
        }
        checkOwned()
    }

    private fun checkOwned() {
        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        ) { result, purchases ->
            ui {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    val owned = purchases.filter { PRODUCT_ID in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED }
                    owned.forEach { acknowledge(it) }
                    if (owned.isNotEmpty()) setRemoved(true)
                    else if (restoring) message = "No previous purchase was found for this Google account."
                } else if (restoring) {
                    message = "Couldn't check your purchases. Check your connection and try again."
                }
                restoring = false
                busy = false
                onChange()
            }
        }
    }

    fun buy(activity: Activity) {
        val d = details
        if (!client.isReady || d == null) {
            message = "The store isn't available right now. Check your connection and try again."
            connect()
            onChange()
            return
        }
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build())
            )
            .build()
        busy = true
        onChange()
        val result = client.launchBillingFlow(activity, params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            busy = false
            if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) checkOwned()
            onChange()
        }
    }

    fun restore() {
        if (!client.isReady) {
            message = "The store isn't available right now. Check your connection and try again."
            connect()
            onChange()
            return
        }
        restoring = true
        busy = true
        onChange()
        checkOwned()
    }

    private fun onPurchases(result: BillingResult, purchases: List<Purchase>?) {
        busy = false
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> purchases.orEmpty().forEach { p ->
                if (PRODUCT_ID in p.products) {
                    when (p.purchaseState) {
                        Purchase.PurchaseState.PURCHASED -> { acknowledge(p); setRemoved(true); message = "Ads removed. Thank you!" }
                        Purchase.PurchaseState.PENDING -> message = "Your payment is pending. Ads will be removed once it goes through."
                        else -> {}
                    }
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> checkOwned()
            BillingClient.BillingResponseCode.USER_CANCELED -> {}
            else -> message = "The purchase didn't go through. Please try again."
        }
        onChange()
    }

    private fun acknowledge(p: Purchase) {
        if (p.isAcknowledged) return
        client.acknowledgePurchase(
            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()
        ) { _ -> }
    }

    private fun setRemoved(v: Boolean) {
        adsRemoved = v
        prefs.edit().putBoolean("adsRemoved", v).apply()
    }

    private fun ui(block: () -> Unit) { main.post(block) }

    companion object {
        const val PRODUCT_ID = "removeads"
    }
}
