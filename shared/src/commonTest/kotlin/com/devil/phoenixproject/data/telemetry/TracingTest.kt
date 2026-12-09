package com.devil.phoenixproject.data.telemetry

import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.presentation.manager.PhoenixWorkoutEvent
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.content.TextContent
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TracingTest {
    private val exported = mutableListOf<SpanData>()
    private var clock = 1_000L

    @BeforeTest
    fun install() {
        Tracing.now = { clock }
        Tracing.install { exported += it }
    }

    @AfterTest
    fun uninstall() {
        Tracing.install(null)
        Tracing.now = ::currentTimeMillis
    }

    @Test
    fun payloadIsOtlpJsonWithResourceSpansEventsAndErrorStatus() {
        val span = SpanData(
            name = "apple_watch.launch",
            context = SpanContext("0123456789abcdef0123456789abcdef", "0123456789abcdef"),
            parentSpanId = "fedcba9876543210",
            startMs = 1_765_000_000_000,
            endMs = 1_765_000_000_250,
            attributes = mapOf("error.code" to 6L, "automatic" to false, "attempt" to 2, "error.domain" to "com.apple.healthkit"),
            events = listOf(SpanEvent(1_765_000_000_100, "startWatchApp", mapOf("level" to "INFO"))),
            error = "startWatchApp: Unable to launch watch app",
        )

        val payload = OtlpJson.traces(mapOf("service.name" to "phoenix-ios"), listOf(span))

        val resourceSpans = payload["resourceSpans"]!!.jsonArray.single().jsonObject
        assertEquals(
            """[{"key":"service.name","value":{"stringValue":"phoenix-ios"}}]""",
            resourceSpans["resource"]!!.jsonObject["attributes"].toString(),
        )
        val scopeSpans = resourceSpans["scopeSpans"]!!.jsonArray.single().jsonObject
        assertEquals("phoenix", scopeSpans["scope"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        val encoded = scopeSpans["spans"]!!.jsonArray.single().jsonObject
        assertEquals(
            Json.parseToJsonElement(
                """
                {"traceId":"0123456789abcdef0123456789abcdef","spanId":"0123456789abcdef","parentSpanId":"fedcba9876543210",
                 "name":"apple_watch.launch","kind":1,
                 "startTimeUnixNano":"1765000000000000000","endTimeUnixNano":"1765000000250000000",
                 "attributes":[
                   {"key":"error.code","value":{"intValue":"6"}},
                   {"key":"automatic","value":{"boolValue":false}},
                   {"key":"attempt","value":{"intValue":"2"}},
                   {"key":"error.domain","value":{"stringValue":"com.apple.healthkit"}}],
                 "events":[{"timeUnixNano":"1765000000100000000","name":"startWatchApp",
                   "attributes":[{"key":"level","value":{"stringValue":"INFO"}}]}],
                 "status":{"code":2,"message":"startWatchApp: Unable to launch watch app"}}
                """,
            ),
            encoded,
        )
    }

    @Test
    fun spanWithoutParentOrErrorOmitsThoseFields() {
        val encoded = OtlpJson.traces(emptyMap(), listOf(finished(Tracing.start("root")))).firstSpan()
        assertNull(encoded["parentSpanId"])
        assertNull(encoded["status"])
        assertEquals(32, encoded["traceId"]!!.jsonPrimitive.content.length)
        assertEquals(16, encoded["spanId"]!!.jsonPrimitive.content.length)
    }

    @Test
    fun endpointAcceptsBareHostOrFullUrl() {
        assertEquals("http://vecna.example.ts.net:30318/v1/traces", OtlpTracesConfig.from(" vecna.example.ts.net:30318 ")?.url)
        assertEquals("https://otlp.example/v1/traces", OtlpTracesConfig.from("https://otlp.example/")?.url)
        assertEquals("https://otlp.example/custom", OtlpTracesConfig.from("https://otlp.example/custom")?.url)
        assertNull(OtlpTracesConfig.from(" "))
    }

    @Test
    fun exporterPostsOneJsonBatchAndDropsFailedBatches() = runTest {
        val bodies = mutableListOf<String>()
        val requests = mutableListOf<String>()
        var fail = false
        val engine = MockEngine { request ->
            bodies += (request.body as TextContent).text
            requests += "${request.method.value} ${request.url} ${request.body.contentType}"
            if (fail) respondError(HttpStatusCode.ServiceUnavailable) else respond("{}")
        }
        val exporter = OtlpHttpExporter(
            OtlpTracesConfig("http://collector:4318/v1/traces"),
            resource = mapOf("service.name" to "phoenix-ios"),
            http = HttpClient(engine),
            scope = backgroundScope,
            flushIntervalMs = Long.MAX_VALUE,
        )
        exporter.export(finished(Tracing.start("a")))
        exporter.export(finished(Tracing.start("b")))
        exporter.flush()

        assertEquals(listOf("POST http://collector:4318/v1/traces application/json"), requests)
        val spans = Json.parseToJsonElement(bodies.single()).jsonObject.spans()
        assertEquals(listOf("a", "b"), spans.map { it["name"]!!.jsonPrimitive.content })

        fail = true
        exporter.export(finished(Tracing.start("c")))
        exporter.flush()
        fail = false
        exporter.flush()
        assertEquals(2, bodies.size, "a failed batch is dropped, not retried")
    }

    @Test
    fun workoutSpanParentsEachSetAndEndsAfterRecovery() {
        val traces = WorkoutTraces()
        // The engine turns Active before it reports the set that starts the workout.
        traces.onState(WorkoutState.Active)
        traces.onEvent(PhoenixWorkoutEvent.Started(42))
        clock = 2_000
        traces.onState(WorkoutState.SetSummary(metrics = emptyList(), peakLoadKgPerCable = 20f, avgLoadKgPerCable = 18f, repCount = 10))
        traces.onState(WorkoutState.Active)
        traces.onState(WorkoutState.Idle)
        traces.onEvent(PhoenixWorkoutEvent.Recovering(42, endsAtMs = 9_000))
        clock = 9_000
        traces.onEvent(PhoenixWorkoutEvent.Ended(42))

        assertEquals(listOf("phoenix.set", "phoenix.set", "phoenix.workout"), exported.map { it.name })
        val (first, second, workout) = exported
        assertEquals(WorkoutTrace.context(42), workout.context)
        assertTrue(listOf(first, second).all { it.context.traceId == workout.context.traceId && it.parentSpanId == workout.context.spanId })
        assertEquals(listOf(1, 2), listOf(first, second).map { it.attributes["set.number"] })
        assertEquals(10, first.attributes["reps"])
        assertEquals(2, workout.attributes["sets"])
        assertEquals(9_000, workout.endMs)
        assertEquals(listOf("recovery started"), workout.events.map { it.name })
    }

    @Test
    fun aSetDuringTheRecoveryBelongsOnlyToTheWorkoutItStarts() {
        val traces = WorkoutTraces()
        traces.onEvent(PhoenixWorkoutEvent.Started(1))
        traces.onState(WorkoutState.Active)
        traces.onState(WorkoutState.Idle)
        traces.onEvent(PhoenixWorkoutEvent.Recovering(1, endsAtMs = 9_000))
        // A set during the cooldown: the engine turns Active, then ends the recovery and starts workout 2.
        traces.onState(WorkoutState.Active)
        traces.onEvent(PhoenixWorkoutEvent.Ended(1))
        traces.onEvent(PhoenixWorkoutEvent.Started(2))
        traces.onState(WorkoutState.Idle)
        traces.onEvent(PhoenixWorkoutEvent.Ended(2))

        val sets = exported.filter { it.name == "phoenix.set" }
        assertEquals(listOf(WorkoutTrace.context(1).spanId, WorkoutTrace.context(2).spanId), sets.map { it.parentSpanId })
        assertEquals(listOf(1, 1), exported.filter { it.name == "phoenix.workout" }.map { it.attributes["sets"] })
    }

    @Test
    fun recordMakesAStandaloneSpanForEventsOutsideAWorkout() {
        Tracing.record("apple_watch.log", "Apple Watch mirrored session handed off", mapOf("level" to "INFO"))
        val span = exported.single()
        assertEquals("apple_watch.log", span.name)
        assertEquals("Apple Watch mirrored session handed off", span.events.single().name)
    }

    @Test
    fun nothingIsExportedWithoutAnExporter() {
        Tracing.install(null)
        Tracing.start("orphan").end()
        assertTrue(exported.isEmpty())
    }

    private fun finished(span: Span): SpanData {
        span.end()
        return exported.removeAt(exported.lastIndex)
    }

    private fun JsonObject.spans() =
        this["resourceSpans"]!!.jsonArray.single().jsonObject["scopeSpans"]!!.jsonArray.single().jsonObject["spans"]!!.jsonArray
            .map { it.jsonObject }

    private fun JsonObject.firstSpan() = spans().single()
}
