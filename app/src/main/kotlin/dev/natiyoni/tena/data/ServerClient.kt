package dev.natiyoni.tena.data

import dev.natiyoni.tena.core.AuthException
import dev.natiyoni.tena.core.PullResponse
import dev.natiyoni.tena.core.PushRequest
import dev.natiyoni.tena.core.PushResponse
import dev.natiyoni.tena.core.Source
import dev.natiyoni.tena.core.SyncApi
import dev.natiyoni.tena.core.TransportException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
data class CitedPassage(val id: String, val title: String, val text: String, val page: Int? = null, val source: Source)

sealed interface AskEvent {
    data object Danger : AskEvent
    data class Text(val text: String) : AskEvent
    data class Done(val passages: List<CitedPassage>) : AskEvent
    /** Any text shown so far must be cleared: it was cut off or had no source behind it. */
    data class Extracts(val passages: List<CitedPassage>) : AskEvent
    data object NotCovered : AskEvent
}

class ServerClient(private val baseUrl: String, private val code: String) : SyncApi {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    override suspend fun push(request: PushRequest): PushResponse =
        json.decode(call(post("v1/sync/push", json.encodeToString(request))))

    override suspend fun pull(cursor: Long): PullResponse =
        json.decode(call(request("v1/sync/pull?cursor=$cursor").build()))

    fun ask(question: String, language: String): Flow<AskEvent> = flow {
        val body = json.encodeToString(mapOf("question" to question, "language" to language))
        open(post("v1/ask", body)).use { response ->
            val source = response.body.source()
            var event = ""
            try {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = source.readUtf8Line() ?: break
                    when {
                        line.startsWith("event: ") -> event = line.removePrefix("event: ")
                        line.startsWith("data: ") -> parse(event, line.removePrefix("data: "))?.let { emit(it) }
                    }
                }
            } catch (e: IOException) {
                throw TransportException("Connection lost", e)
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun parse(event: String, data: String): AskEvent? = when (event) {
        "danger" -> AskEvent.Danger
        "text" -> AskEvent.Text(json.decode<Map<String, String>>(data).getValue("text"))
        "done" -> AskEvent.Done(json.decode<Passages>(data).passages)
        "extracts" -> AskEvent.Extracts(json.decode<Passages>(data).passages)
        "not_covered" -> AskEvent.NotCovered
        else -> null
    }

    @Serializable
    private data class Passages(val passages: List<CitedPassage>)

    private fun request(path: String): Request.Builder {
        val url = "${baseUrl.trimEnd('/')}/$path".toHttpUrlOrNull() ?: throw TransportException("Bad server address")
        return Request.Builder().url(url).header("Authorization", "Bearer $code")
    }

    private fun post(path: String, body: String) =
        request(path).post(body.toRequestBody("application/json".toMediaType())).build()

    private suspend fun call(request: Request): String = withContext(Dispatchers.IO) {
        try {
            open(request).use { it.body.string() }
        } catch (e: IOException) {
            throw TransportException("Connection lost", e)
        }
    }

    private fun open(request: Request): Response {
        val response = try {
            http.newCall(request).execute()
        } catch (e: IOException) {
            throw TransportException("No connection", e)
        }
        if (response.isSuccessful) return response
        response.close()
        throw if (response.code == 401) AuthException() else TransportException("Server replied ${response.code}")
    }

    private inline fun <reified T> kotlinx.serialization.json.Json.decode(text: String): T = try {
        decodeFromString(text)
    } catch (e: SerializationException) {
        throw TransportException("Unreadable reply", e)
    }
}
