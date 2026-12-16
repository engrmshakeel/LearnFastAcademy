package site.learnfastacademy.app.billing

/** v2.5 Google Play Billing: shared types. The real code is in src/play, an empty stand-in in src/site (website edition). */
sealed interface BuyResult {
    data class Purchased(val productId: String, val token: String) : BuyResult
    data object Pending : BuyResult
    data object Cancelled : BuyResult
    data object Unavailable : BuyResult
    data class Failed(val message: String) : BuyResult
}

/** A purchase Google knows about that our server may not have heard of yet (e.g. the phone went offline after paying). */
data class StorePurchase(val productId: String, val token: String)
