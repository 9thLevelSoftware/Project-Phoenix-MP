package com.devil.phoenixproject.data.integration.fitnesshub

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.parameter
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException

enum class FitnessHubFailure(val message: String) {
    REJECTED("Hub rejected the token"),
    UNREACHABLE("Hub unreachable (is Tailscale on?)"),
    SERVER("Hub returned an error"),
}

class FitnessHubException(val failure: FitnessHubFailure) : Exception(failure.message)

class FitnessHubClient(httpClientEngine: HttpClientEngine? = null) {
    private val http: HttpClient

    init {
        val configure: HttpClientConfig<*>.() -> Unit = {
            followRedirects = false
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 30_000
                requestTimeoutMillis = 60_000
            }
        }
        http = if (httpClientEngine == null) HttpClient(configure) else HttpClient(httpClientEngine, configure)
    }

    /** POSTs a Strong-format CSV in lb. Throws [FitnessHubException] on any non-2xx or transport failure. */
    suspend fun importWorkouts(config: FitnessHubConfig, csv: String) {
        val status = try {
            http.post("${config.baseUrl}/api/import/workouts") {
                parameter("source", "phoenix")
                parameter("unit", "lb")
                header("Authorization", "Bearer ${config.token}")
                contentType(ContentType.Text.CSV)
                setBody(csv)
            }.status
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw FitnessHubException(FitnessHubFailure.UNREACHABLE)
        }
        if (status.isSuccess()) return
        throw FitnessHubException(
            if (status.value == 401 || status.value == 403) FitnessHubFailure.REJECTED else FitnessHubFailure.SERVER,
        )
    }

    fun close() = http.close()
}
