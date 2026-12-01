package doorboard.core.net

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.time.Clock
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume

object Body {
    /** 511 has been known to start JSON bodies with a UTF-8 byte-order mark; parsers choke on it. */
    fun stripBom(s: String): String = s.removePrefix("﻿")
}

/**
 * @property source short name used in logs ("511", "bart", "weather"…). The URL itself is
 * never logged, because its query string can hold the API key, stop IDs or coordinates.
 */
data class HttpRequest(val url: String, val source: String, val headers: Map<String, String> = emptyMap())

sealed interface HttpResult {
    /** [rateLimitRemaining] is the `RateLimit-Remaining` header when the server sends one (511 does). */
    data class Ok(val code: Int, val body: String, val rateLimitRemaining: Int? = null) : HttpResult

    /** The server answered with a non-2xx status. */
    data class HttpError(val code: Int, val rateLimitRemaining: Int? = null) : HttpResult

    /** No response at all (offline, DNS, timeout). The request never reached the server's counter. */
    data class NetworkError(val message: String) : HttpResult
}

fun interface HttpFetcher {
    suspend fun get(request: HttpRequest): HttpResult
}

fun interface NetLog {
    fun log(source: String, message: String)
}

/** OkHttp-backed fetcher. Cancelling the coroutine (screen off) cancels the in-flight call. */
class OkHttpFetcher(
    private val client: OkHttpClient,
    private val log: NetLog,
    private val clock: Clock,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : HttpFetcher {
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss'Z'").withZone(ZoneOffset.UTC)

    override suspend fun get(request: HttpRequest): HttpResult = withContext(dispatcher) {
        val call = client.newCall(
            Request.Builder().url(request.url).apply { request.headers.forEach { (k, v) -> header(k, v) } }.build(),
        )
        val result = suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    cont.resume(HttpResult.NetworkError(e.javaClass.simpleName))
                }

                override fun onResponse(call: Call, response: Response) {
                    val r = try {
                        response.use {
                            val remaining = it.header("RateLimit-Remaining")?.trim()?.toIntOrNull()
                            if (it.isSuccessful) HttpResult.Ok(it.code, Body.stripBom(it.body?.string().orEmpty()), remaining)
                            else HttpResult.HttpError(it.code, remaining)
                        }
                    } catch (e: IOException) {
                        HttpResult.NetworkError(e.javaClass.simpleName)
                    }
                    cont.resume(r)
                }
            })
        }
        val outcome = when (result) {
            is HttpResult.Ok -> "HTTP ${result.code} ${result.body.length} chars" + (result.rateLimitRemaining?.let { " remaining $it" } ?: "")
            is HttpResult.HttpError -> "HTTP ${result.code}" + (result.rateLimitRemaining?.let { " remaining $it" } ?: "")
            is HttpResult.NetworkError -> "network error ${result.message}"
        }
        log.log(request.source, "$outcome at ${timeFormat.format(clock.instant())}")
        result
    }
}
