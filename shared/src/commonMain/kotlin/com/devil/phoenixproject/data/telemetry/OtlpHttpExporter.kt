package com.devil.phoenixproject.data.telemetry

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Where traces go: an OTLP/HTTP traces URL. */
data class OtlpTracesConfig(val url: String) {
    companion object {
        /**
         * Accepts a full URL or a bare `host:port` (xcconfig treats `//` as a comment). A bare host gets
         * `http://`, as OTLP/HTTP collectors listen in plain HTTP, and a URL without a path gets `/v1/traces`.
         */
        fun from(endpoint: String): OtlpTracesConfig? {
            val trimmed = endpoint.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
            val hasPath = withScheme.substringAfter("://").contains('/')
            return OtlpTracesConfig(if (hasPath) withScheme else "$withScheme/v1/traces")
        }
    }
}

/**
 * Batches finished spans and POSTs them as OTLP/HTTP JSON every [flushIntervalMs], off the caller's
 * thread. A batch that fails to send is dropped, and so are the oldest spans once [capacity] are waiting.
 */
class OtlpHttpExporter(
    private val config: OtlpTracesConfig,
    private val resource: Map<String, Any>,
    private val http: HttpClient = HttpClient {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 20_000
        }
    },
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val flushIntervalMs: Long = 5_000,
    private val maxBatch: Int = 256,
    capacity: Int = 2_048,
) : SpanExporter {
    private val log = Logger.withTag("Tracing")
    private val queue = Channel<SpanData>(capacity, BufferOverflow.DROP_OLDEST)

    init {
        scope.launch {
            while (true) {
                delay(flushIntervalMs)
                flush()
            }
        }
    }

    override fun export(span: SpanData) {
        queue.trySend(span)
    }

    internal suspend fun flush() {
        while (true) {
            val batch = generateSequence { queue.tryReceive().getOrNull() }.take(maxBatch).toList()
            if (batch.isEmpty()) return
            post(batch)
        }
    }

    private suspend fun post(batch: List<SpanData>) {
        try {
            val response = http.post(config.url) {
                contentType(ContentType.Application.Json)
                setBody(OtlpJson.traces(resource, batch).toString())
            }
            if (!response.status.isSuccess()) log.w { "Dropped ${batch.size} spans: collector returned ${response.status.value}" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w { "Dropped ${batch.size} spans: ${e.message}" }
        }
    }
}

/** The OTLP/HTTP JSON encoding of `ExportTraceServiceRequest`. */
internal object OtlpJson {
    private const val SPAN_KIND_INTERNAL = 1
    private const val STATUS_CODE_ERROR = 2

    fun traces(resource: Map<String, Any>, spans: List<SpanData>): JsonObject = buildJsonObject {
        putJsonArray("resourceSpans") {
            addJsonObject {
                putJsonObject("resource") { put("attributes", attributes(resource)) }
                putJsonArray("scopeSpans") {
                    addJsonObject {
                        putJsonObject("scope") { put("name", "phoenix") }
                        putJsonArray("spans") { spans.forEach { add(span(it)) } }
                    }
                }
            }
        }
    }

    private fun span(span: SpanData): JsonObject = buildJsonObject {
        put("traceId", span.context.traceId)
        put("spanId", span.context.spanId)
        span.parentSpanId?.let { put("parentSpanId", it) }
        put("name", span.name)
        put("kind", SPAN_KIND_INTERNAL)
        put("startTimeUnixNano", nanos(span.startMs))
        put("endTimeUnixNano", nanos(span.endMs))
        put("attributes", attributes(span.attributes))
        putJsonArray("events") {
            span.events.forEach { event ->
                addJsonObject {
                    put("timeUnixNano", nanos(event.timeMs))
                    put("name", event.name)
                    put("attributes", attributes(event.attributes))
                }
            }
        }
        span.error?.let { message ->
            putJsonObject("status") {
                put("code", STATUS_CODE_ERROR)
                put("message", message)
            }
        }
    }

    private fun attributes(values: Map<String, Any>): JsonArray = buildJsonArray {
        values.forEach { (key, value) ->
            addJsonObject {
                put("key", key)
                putJsonObject("value") {
                    when (value) {
                        is Boolean -> put("boolValue", value)
                        // OTLP JSON encodes 64-bit integers as strings.
                        is Int, is Long -> put("intValue", value.toString())
                        is Double -> put("doubleValue", value)
                        is Float -> put("doubleValue", value.toDouble())
                        else -> put("stringValue", value.toString())
                    }
                }
            }
        }
    }

    private fun nanos(ms: Long) = JsonPrimitive((ms * 1_000_000).toString())
}
