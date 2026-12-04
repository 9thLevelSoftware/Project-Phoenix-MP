package com.devil.phoenixproject.presentation.preview

import com.devil.phoenixproject.domain.powerloss.PreviewScenario
import java.nio.file.Files
import java.time.Duration
import jdk.jfr.Recording
import jdk.jfr.consumer.RecordingFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Observe actual JDK writes/socket activity while driving the JVM fixture, without injecting sinks. */
class FixtureIoTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun replayDoesNotWriteFilesOrUseSockets() {
        val control = temp.newFile("recording-control").toPath()
        val trace = temp.newFile("replay.jfr").toPath()
        Recording().use { recording ->
            for (event in listOf("jdk.FileWrite", "jdk.SocketWrite", "jdk.SocketRead")) {
                recording.enable(event).withThreshold(Duration.ZERO).withStackTrace()
            }
            recording.start()
            val presenter = SimulatedSetPresenter()
            for (scenario in PreviewScenario.entries) {
                presenter.select(presenter.frames.value!!, scenario)
                repeat(5) { presenter.advance(presenter.frames.value!!) }
                assertEquals(PreviewPage.Summary, presenter.frames.value!!.page)
            }
            presenter.dispose()
            Files.write(control, byteArrayOf(1)) // Positive control: an unobserved run cannot pass.
            // A disabled socket probe must not turn absence of fixture events into a pass.
            val loopback = java.net.InetAddress.getLoopbackAddress()
            java.net.ServerSocket(0, 1, loopback).use { server ->
                java.net.Socket(loopback, server.localPort).use { sender ->
                    server.accept().use { receiver ->
                        receiver.soTimeout = 2000
                        sender.getOutputStream().write(42)
                        assertEquals(42, receiver.getInputStream().read())
                    }
                }
            }
            recording.stop()
            recording.dump(trace)
        }
        val events = RecordingFile.readAllEvents(trace)
        assertTrue("JFR missed the control write", events.any {
            it.eventType.name == "jdk.FileWrite" && it.getString("path") == control.toString()
        })
        for (name in listOf("jdk.SocketRead", "jdk.SocketWrite")) {
            assertTrue("JFR missed the $name control", events.any { event ->
                event.eventType.name == name && event.stackTrace?.frames.orEmpty().any {
                    it.method.type.name == FixtureIoTest::class.java.name
                }
            })
        }
        val fixtureEvents = events.filter { event -> event.stackTrace?.frames.orEmpty().any {
            val type = it.method.type.name
            type.startsWith("com.devil.phoenixproject.") && !type.startsWith(FixtureIoTest::class.java.name)
        } }
        assertTrue("Fixture-originated I/O: $fixtureEvents", fixtureEvents.isEmpty())
    }
}
