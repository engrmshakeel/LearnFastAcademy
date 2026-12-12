package site.learnfastacademy.app.core.network

/** Every failure the UI can show, already translated into plain language. */
sealed class AppError(open val message: String) {
    data object NoInternet : AppError("You're offline. Check your internet connection — downloaded lessons still work.")
    data object Timeout : AppError("learnfastacademy.site is taking too long to respond. Please try again.")
    data object ServerUnreachable : AppError("Can't reach learnfastacademy.site right now. Please try again shortly.")
    data class Unauthorized(override val message: String = "Your session has expired. Please sign in again.") : AppError(message)
    data class Forbidden(override val message: String = "You don't have permission to do this.") : AppError(message)
    data class NotFound(override val message: String = "This item was not found. It may have been deleted.") : AppError(message)
    data class RateLimited(override val message: String = "Too many attempts. Please wait a minute and try again.") : AppError(message)
    data class Conflict(val code: String, override val message: String) : AppError(message)
    data class Validation(override val message: String, val fields: Map<String, String>) : AppError(message)
    data class Server(val status: Int, override val message: String = "Something went wrong on learnfastacademy.site. Please try again.") : AppError(message)
    data class Storage(override val message: String) : AppError(message)
    data class Unknown(override val message: String = "Something unexpected happened.") : AppError(message)

    val isRetryable: Boolean
        get() = this is NoInternet || this is Timeout || this is ServerUnreachable || this is RateLimited || (this is Server && status >= 500)
}

class AppException(val error: AppError) : Exception(error.message)

sealed interface Outcome<out T> {
    data class Success<T>(val value: T) : Outcome<T>
    data class Failure(val error: AppError) : Outcome<Nothing>
}

inline fun <T, R> Outcome<T>.map(f: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Success -> Outcome.Success(f(value))
    is Outcome.Failure -> this
}

fun <T> Outcome<T>.getOrNull(): T? = (this as? Outcome.Success)?.value
