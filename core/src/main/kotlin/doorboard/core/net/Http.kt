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
import java.io.InputStream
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

/** The outcome of a streamed download: the value [StreamFetcher.stream]'s reader produced, or why not. */
sealed interface StreamResult<out T> {
    data class Ok<T>(val code: Int, val value: T, val rateLimitRemaining: Int? = null) : StreamResult<T>
    data class HttpError(val code: Int, val rateLimitRemaining: Int? = null) : StreamResult<Nothing>
    data class NetworkError(val message: String) : StreamResult<Nothing>
}

/** Downloads a (possibly large, binary) body and hands it to [read] as a stream, never as one string. */
interface StreamFetcher {
    suspend fun <T> stream(request: HttpRequest, read: (InputStream) -> T): StreamResult<T>
}

/** OkHttp-backed streaming download, on [dispatcher]. Cancelling the coroutine cancels the call. */
class OkHttpStreamFetcher(
    private val client: OkHttpClient,
    private val log: NetLog,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : StreamFetcher {
    override suspend fun <T> stream(request: HttpRequest, read: (InputStream) -> T): StreamResult<T> = withContext(dispatcher) {
        val call = client.newCall(Request.Builder().url(request.url).apply { request.headers.forEach { (k, v) -> header(k, v) } }.build())
        coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        val result: StreamResult<T> = try {
            call.execute().use { r ->
                val remaining = r.header("RateLimit-Remaining")?.trim()?.toIntOrNull()
                if (r.isSuccessful) StreamResult.Ok(r.code, read(r.body!!.byteStream()), remaining)
                else StreamResult.HttpError(r.code, remaining)
            }
        } catch (e: IOException) {
            StreamResult.NetworkError(e.javaClass.simpleName)
        }
        log.log(request.source, when (result) {
            is StreamResult.Ok -> "HTTP ${result.code} streamed" + (result.rateLimitRemaining?.let { " remaining $it" } ?: "")
            is StreamResult.HttpError -> "HTTP ${result.code}"
            is StreamResult.NetworkError -> "network error ${result.message}"
        })
        result
    }
}
