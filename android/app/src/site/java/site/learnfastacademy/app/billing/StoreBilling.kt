package site.learnfastacademy.app.billing

import android.app.Activity
import android.content.Context

/** Website edition: no Google Play Billing (courses are paid with JazzCash / bank and approved by the academy). */
object StoreBilling {
    const val AVAILABLE = false
    suspend fun price(context: Context, productId: String): String? = null
    suspend fun buy(activity: Activity, productId: String, accountTag: String?): BuyResult = BuyResult.Unavailable
    suspend fun unfinished(context: Context): List<StorePurchase> = emptyList()
}
