package com.devil.phoenixproject.data.telemetry

import com.devil.phoenixproject.domain.model.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlin.random.Random

/** W3C trace context: 32 hex chars of trace id, 16 of span id. */
data class SpanContext(val traceId: String, val spanId: String)

data class SpanEvent(val timeMs: Long, val name: String, val attributes: Map<String, Any>)

/** A finished span, ready to export. Attribute values are String, Long, Int, Double or Boolean. */
data class SpanData(
    val name: String,
    val context: SpanContext,
    val parentSpanId: String?,
    val startMs: Long,
    val endMs: Long,
    val attributes: Map<String, Any>,
    val events: List<SpanEvent>,
    val error: String?,
)

fun interface SpanExporter {
    /** Never blocks or throws; a span it cannot send is dropped. */
    fun export(span: SpanData)
}

/** An open span. Not thread-safe: use each span from one thread. Ending it hands it to the exporter. */
class Span internal constructor(
    val name: String,
    val context: SpanContext,
    private val parentSpanId: String?,
    private val startMs: Long,
    private val now: () -> Long,
) {
    private val attributes = mutableMapOf<String, Any>()
    private val events = mutableListOf<SpanEvent>()
    private var error: String? = null
    private var ended = false

    fun set(key: String, value: Any?): Span {
        if (value != null) attributes[key] = value
        return this
    }

    fun event(name: String, attributes: Map<String, Any?> = emptyMap()) {
        if (ended) return
        events += SpanEvent(now(), name, attributes.compact())
    }

    /** Marks the span failed; the message becomes its status message. */
    fun fail(message: String): Span {
        error = message
        return this
    }

    fun end() {
        if (ended) return
        ended = true
        Tracing.exporter?.export(SpanData(name, context, parentSpanId, startMs, now(), attributes.toMap(), events.toList(), error))
    }
}

/**
 * Spans go nowhere until [install] sets an exporter, so instrumented code never checks whether tracing
 * is configured.
 */
object Tracing {
    @Volatile
    internal var exporter: SpanExporter? = null
        private set

    internal var now: () -> Long = ::currentTimeMillis

    fun install(exporter: SpanExporter?) {
        this.exporter = exporter
    }

    /** Starts a span under [parent], or a new trace when there is none. [context] overrides the generated one. */
    fun start(
        name: String,
        parent: SpanContext? = null,
        attributes: Map<String, Any?> = emptyMap(),
        context: SpanContext = SpanContext(parent?.traceId ?: randomHex(16), randomHex(8)),
    ): Span {
        val span = Span(name, context, parent?.spanId, now(), now)
        attributes.forEach { (key, value) -> span.set(key, value) }
        return span
    }

    /** A zero-length span holding one event, for something that happened outside any open span. */
    fun record(name: String, event: String, attributes: Map<String, Any?> = emptyMap(), parent: SpanContext? = null) {
        val span = start(name, parent)
        span.event(event, attributes)
        span.end()
    }

    internal fun randomHex(bytes: Int): String = Random.nextBytes(bytes).toHex()
}

/**
 * Every span of a Phoenix workout shares one trace, derived from the workout id, so the workout, its sets
 * and the Apple Watch can each start their spans without handing a context around. The per-process salt
 * keeps ids unique across launches and devices.
 */
object WorkoutTrace {
    private val salt = Tracing.randomHex(8)

    fun context(workoutId: Long): SpanContext {
        val id = workoutId.toString(16).padStart(16, '0')
        return SpanContext(traceId = salt + id, spanId = id)
    }
}

private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

private fun Map<String, Any?>.compact(): Map<String, Any> = buildMap {
    this@compact.forEach { (key, value) -> if (value != null) put(key, value) }
}
