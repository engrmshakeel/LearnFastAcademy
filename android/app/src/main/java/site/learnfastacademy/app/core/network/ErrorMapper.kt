package site.learnfastacademy.app.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Maps HTTP / IO exceptions to [AppError] using the server's {error:{code,message,fields}} envelope. */
object ErrorMapper {
    private val json = Json { ignoreUnknownKeys = true }

    fun fromHttp(status: Int, body: String?): AppError {
        val envelope = runCatching { json.parseToJsonElement(body.orEmpty()).jsonObject["error"]?.jsonObject }.getOrNull()
        val code = envelope?.get("code")?.jsonPrimitive?.content.orEmpty()
        val msg = envelope?.get("message")?.jsonPrimitive?.content
        val fields = (envelope?.get("fields") as? JsonObject)?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
        return when (status) {
            401 -> if (msg != null) AppError.Unauthorized(msg) else AppError.Unauthorized()
            403 -> if (msg != null) AppError.Forbidden(msg) else AppError.Forbidden()
            404 -> if (msg != null) AppError.NotFound(msg) else AppError.NotFound()
            409, 410 -> AppError.Conflict(code, msg ?: "This action conflicts with the current state.")
            400, 413, 415, 422 -> AppError.Validation(msg ?: "Please check your input.", fields)
            429 -> if (msg != null) AppError.RateLimited(msg) else AppError.RateLimited()
            in 500..599 -> if ((status == 502 || status == 503) && msg != null) AppError.Server(status, msg) else AppError.Server(status)
            else -> AppError.Unknown(msg ?: "Unexpected response ($status).")
        }
    }

    fun from(t: Throwable): AppError = when (t) {
        is AppException -> t.error
        is HttpException -> fromHttp(t.code(), t.response()?.errorBody()?.string())
        is UnknownHostException -> AppError.NoInternet
        is SocketTimeoutException -> AppError.Timeout
        is ConnectException -> AppError.ServerUnreachable
        is SSLException -> AppError.Server(0, "Secure connection to learnfastacademy.site failed. Check your date/time settings.")
        is InterruptedIOException -> AppError.Timeout
        is IOException -> AppError.ServerUnreachable
        is SerializationException -> AppError.Unknown("The server sent an unexpected response. Please update the app.")
        else -> AppError.Unknown(t.message ?: "Something unexpected happened.")
    }
}

/** Wrap any suspend call into an [Outcome]. Cancellation is never swallowed. */
suspend inline fun <T> safeCall(crossinline block: suspend () -> T): Outcome<T> = try {
    Outcome.Success(block())
} catch (c: CancellationException) {
    throw c
} catch (t: Throwable) {
    Outcome.Failure(ErrorMapper.from(t))
}
