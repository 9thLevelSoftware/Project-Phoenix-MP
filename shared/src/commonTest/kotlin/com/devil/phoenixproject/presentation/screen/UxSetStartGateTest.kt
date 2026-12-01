package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.testutil.readProjectFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class UxSetStartGateTest {

    private val connected = ConnectionState.Connected("Vee_Test", "AA:BB")
    private val notConnected = listOf(ConnectionState.Disconnected, ConnectionState.Scanning, ConnectionState.Connecting)

    @Test
    fun `a bodyweight set is ready to start with the trainer off`() {
        (notConnected + connected).forEach { state ->
            assertTrue(machineReadyFor(requiresMachine = false, connectionState = state), "$state")
        }
    }

    @Test
    fun `a cable set still needs a connected trainer`() {
        notConnected.forEach { state ->
            assertFalse(machineReadyFor(requiresMachine = true, connectionState = state), "$state")
        }
        assertTrue(machineReadyFor(requiresMachine = true, connectionState = connected))
    }

    @Test
    fun `a bodyweight start runs without asking for a connection`() {
        val calls = mutableListOf<String>()
        SetStartLauncher().launch(requiresMachine = false, ensureConnection = { calls += "connect" }) { calls += "start" }
        assertEquals(listOf("start"), calls)
    }

    @Test
    fun `a cable start runs once the trainer connects`() {
        val calls = mutableListOf<String>()
        var onConnected: () -> Unit = {}
        SetStartLauncher().launch(requiresMachine = true, ensureConnection = { calls += "connect"; onConnected = it }) { calls += "start" }
        assertEquals(listOf("connect"), calls)

        onConnected()
        assertEquals(listOf("connect", "start"), calls)
    }

    @Test
    fun `a newer start drops the pending cable start`() {
        val launcher = SetStartLauncher()
        val started = mutableListOf<String>()
        var cableConnected: () -> Unit = {}
        launcher.launch(requiresMachine = true, ensureConnection = { cableConnected = it }) { started += "cable" }
        launcher.launch(requiresMachine = false, ensureConnection = {}) { started += "bodyweight" }

        cableConnected()
        assertEquals(listOf("bodyweight"), started)
    }

    @Test
    fun `leaving the overview drops the pending cable start`() {
        val launcher = SetStartLauncher()
        val started = mutableListOf<String>()
        var cableConnected: () -> Unit = {}
        launcher.launch(requiresMachine = true, ensureConnection = { cableConnected = it }) { started += "cable" }
        launcher.cancel()

        cableConnected()
        assertEquals(emptyList(), started)
    }

    @Test
    fun `a Start tap while the trainer connects keeps auto start from opening the first exercise`() {
        val launcher = SetStartLauncher()
        val opened = mutableListOf<Int>()
        var trainerConnected: () -> Unit = {}
        launcher.launch(requiresMachine = true, ensureConnection = { trainerConnected = it }) { opened += 2 }

        launcher.launchAutoStart { opened += 0 }
        trainerConnected()

        assertEquals(listOf(2), opened)
    }

    @Test
    fun `auto start opens the first exercise once`() {
        val launcher = SetStartLauncher()
        var opened = 0
        repeat(2) { launcher.launchAutoStart { opened++ } }
        assertEquals(1, opened)
    }

    @Test
    fun `auto start enters a bodyweight first exercise without connecting`() {
        (notConnected + connected).forEach { state ->
            assertEquals(RoutineAutoStart.ENTER_SET_READY, routineAutoStart(firstRequiresMachine = false, connectionState = state), "$state")
        }
    }

    @Test
    fun `auto start connects and waits for a cable first exercise`() {
        assertEquals(RoutineAutoStart.CONNECT, routineAutoStart(firstRequiresMachine = true, connectionState = ConnectionState.Disconnected))
        assertEquals(RoutineAutoStart.WAIT, routineAutoStart(firstRequiresMachine = true, connectionState = ConnectionState.Connecting))
        assertEquals(RoutineAutoStart.ENTER_SET_READY, routineAutoStart(firstRequiresMachine = true, connectionState = connected))
    }

    @Test
    fun `set ready and the routine overview start through the gate`() {
        val setReady = source("SetReadyScreen.kt")
        val overview = source("RoutineOverviewScreen.kt")
        listOf(
            setReady to "machineReadyFor(requiresMachine = !isBodyweight, connectionState = connectionState)",
            setReady to "setStartLauncher.launch(",
            setReady to "DisposableEffect(setReadyState.exerciseIndex, setReadyState.setIndex) {\n        onDispose { setStartLauncher.cancel() }",
            overview to "requiresMachine = !exercise.exercise.isBodyweight",
            overview to "setStartLauncher.cancel()",
            overview to "routineAutoStart(firstRequiresMachine, connectionState) == RoutineAutoStart.CONNECT",
            overview to "routineAutoStart(firstRequiresMachine, connectionState) == RoutineAutoStart.ENTER_SET_READY",
            overview to "setStartLauncher.launchAutoStart {",
        ).forEach { (src, contract) -> assertTrue(src.contains(contract), "Missing `$contract`") }
    }

    private fun source(fileName: String): String {
        val path = "src/commonMain/kotlin/com/devil/phoenixproject/presentation/screen/$fileName"
        return assertNotNull(readProjectFile(path), "Could not read $fileName")
    }
}
