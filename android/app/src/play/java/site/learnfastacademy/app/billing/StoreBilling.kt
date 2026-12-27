package site.learnfastacademy.app.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * v2.5 Google Play edition: paid courses are bought with Google Play Billing (one-time products, one per course; the
 * product ID is set by the admin on the course). The app never unlocks anything itself — it hands the purchase token to
 * our server, which confirms it with Google, unlocks the course and consumes the purchase.
 */
object StoreBilling {
    const val AVAILABLE = true
    private var client: BillingClient? = null
    private var waiting: CompletableDeferred<BuyResult>? = null
    private val connectLock = Mutex()

    private suspend fun ready(context: Context): BillingClient? = connectLock.withLock {
        val c = client ?: BillingClient.newBuilder(context.applicationContext)
            .setListener { result, purchases -> onUpdated(result, purchases) }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build().also { client = it }
        if (c.isReady) return@withLock c
        val ok = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { cont ->
                c.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(r: BillingResult) { if (cont.isActive) cont.resume(r.responseCode == BillingClient.BillingResponseCode.OK) }
                    override fun onBillingServiceDisconnected() { if (cont.isActive) cont.resume(false) }
                })
            }
        } ?: false
        if (ok) c else null
    }

    private suspend fun details(context: Context, productId: String): ProductDetails? {
        val c = ready(context) ?: return null
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(
            QueryProductDetailsParams.Product.newBuilder().setProductId(productId).setProductType(BillingClient.ProductType.INAPP).build())).build()
        return c.queryProductDetails(params).productDetailsList?.firstOrNull()
    }

    /** The price as Google shows it to this user (their currency), or null if the product is not available. */
    suspend fun price(context: Context, productId: String): String? = details(context, productId)?.oneTimePurchaseOfferDetails?.formattedPrice

    suspend fun buy(activity: Activity, productId: String, accountTag: String?): BuyResult {
        val d = details(activity, productId) ?: return BuyResult.Failed("This course is not available on Google Play yet. Please try again later or contact the academy.")
        val c = client ?: return BuyResult.Failed("Google Play is not available on this phone.")
        val flow = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build()))
            .apply { if (!accountTag.isNullOrBlank()) setObfuscatedAccountId(accountTag) }
            .build()
        val done = CompletableDeferred<BuyResult>().also { waiting = it }
        val launch = c.launchBillingFlow(activity, flow)
        if (launch.responseCode != BillingClient.BillingResponseCode.OK) {
            waiting = null
            return if (launch.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
                unfinished(activity).firstOrNull { it.productId == productId }?.let { BuyResult.Purchased(it.productId, it.token) }
                    ?: BuyResult.Failed("You already own this course. Open it again in a moment.")
            } else BuyResult.Failed(launch.debugMessage.ifBlank { "Google Play could not start the purchase." })
        }
        return done.await()
    }

    private fun onUpdated(result: BillingResult, purchases: List<Purchase>?) {
        val w = waiting ?: return
        waiting = null
        val p = purchases?.firstOrNull()
        w.complete(when {
            result.responseCode == BillingClient.BillingResponseCode.USER_CANCELED -> BuyResult.Cancelled
            result.responseCode != BillingClient.BillingResponseCode.OK || p == null -> BuyResult.Failed(result.debugMessage.ifBlank { "The purchase did not complete." })
            p.purchaseState == Purchase.PurchaseState.PENDING -> BuyResult.Pending
            else -> BuyResult.Purchased(p.products.first(), p.purchaseToken)
        })
    }

    /** Paid purchases Google still holds (not consumed yet): the app reports them to the server again. */
    suspend fun unfinished(context: Context): List<StorePurchase> {
        val c = ready(context) ?: return emptyList()
        val r = c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build())
        return r.purchasesList.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
            .flatMap { p -> p.products.map { StorePurchase(it, p.purchaseToken) } }
    }
}
