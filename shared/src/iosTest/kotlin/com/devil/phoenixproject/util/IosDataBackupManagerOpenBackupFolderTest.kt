@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.devil.phoenixproject.util

import com.devil.phoenixproject.data.preferences.InMemoryPendingProfileDeletionStore
import com.devil.phoenixproject.data.sync.PortalTokenStorage
import com.devil.phoenixproject.data.repository.SqlDelightProfilePreferencesRepository
import com.devil.phoenixproject.testutil.FakeBackupDestinationResolver
import com.devil.phoenixproject.testutil.FakePreferencesManager
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.testutil.createTestDatabase
import com.devil.phoenixproject.testutil.extractFunctionBody
import com.devil.phoenixproject.testutil.readProjectFile
import com.russhwolf.settings.MapSettings
import app.cash.sqldelight.driver.native.inMemoryDriver
import com.devil.phoenixproject.database.PhoenixDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.Foundation.NSURL
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/**
 * Issue #1423 regression tests for [IosDataBackupManager.openBackupFolder].
 *
 * Tapping "Open Backup Folder" used to present a share sheet over the backup
 * directory URL, which always fails for a folder. The fix hands the folder to
 * the Files app via a `shareddocuments://` URL and falls back to a folder
 * document-picker browse — never a share sheet.
 *
 * A recorder [IosFolderOpener] seam observes every system side effect; the
 * URL building stays production code ([filesHandoffUrl]) so assertions see the
 * same percent-encoded URLs the system would receive. The resolver is the
 * shared [FakeBackupDestinationResolver].
 */
class IosDataBackupManagerOpenBackupFolderTest {

    @Test
    fun customDestinationStatsCountItsJsonFiles() = runTest {
        val dir = "${NSTemporaryDirectory()}backup-stats-${NSUUID().UUIDString}"
        val files = NSFileManager.defaultManager
        assertTrue(files.createDirectoryAtPath(dir, true, null, null))
        try {
            assertTrue(NSString.create(string = "12345").writeToFile("$dir/one.json", true, NSUTF8StringEncoding, null))
            assertTrue(NSString.create(string = "ignored").writeToFile("$dir/note.txt", true, NSUTF8StringEncoding, null))
            setCustomDestination()
            resolver.resolveFolderPathResult = dir
            val stats = buildManager(RecordingFolderOpener()).getBackupStats()
            assertEquals(1, stats.fileCount)
            assertEquals(5L, stats.totalBytes)
        } finally {
            files.removeItemAtPath(dir, null)
        }
    }

    /** Records handoff/browse calls and replays queued handoff results. */
    private class RecordingFolderOpener : IosFolderOpener() {
        val handoffRequests = mutableListOf<NSURL>()
        val browseRequests = mutableListOf<NSURL>()
        val handoffResults = ArrayDeque<Boolean>()

        override fun openFolderInFiles(handoffUrl: NSURL, onResult: (Boolean) -> Unit) {
            handoffRequests.add(handoffUrl)
            onResult(handoffResults.removeFirstOrNull() ?: true)
        }

        override fun presentFolderBrowse(directoryUrl: NSURL) {
            browseRequests.add(directoryUrl)
        }
    }

    private val resolver = FakeBackupDestinationResolver()
    private val preferencesManager = FakePreferencesManager()
    private val locationStore = MapSettings()

    @Test
    fun actualWritesDriveReceiptsStatsAndReopenedFolder() = runTest {
        val root = "${NSTemporaryDirectory()}backup-routing-${NSUUID().UUIDString}"
        val custom = "$root/custom"
        val local = "$root/default"
        val files = NSFileManager.defaultManager
        val driver = inMemoryDriver(schema = PhoenixDatabase.Schema)
        try {
            driver.execute(null, "INSERT INTO WorkoutSession(id,timestamp,mode,targetReps,weightPerCableKg,totalReps,routineSessionId,profile_id) VALUES ('s',1000,'Echo',1,1,1,'r','default')", 0)
            val db = PhoenixDatabase(driver)
            assertTrue(files.createDirectoryAtPath(custom, true, null, null))
            resolver.resolveFolderPathResult = custom
            val stagedPaths = mutableListOf<String>()
            val diskResolver = object : BackupDestinationResolver by resolver {
                override suspend fun writeFile(destination: BackupDestination.Custom, fileName: String, tempFilePath: String): Result<String> {
                    val path = "$custom/$fileName"
                    stagedPaths.add(tempFilePath)
                    return runCatching {
                        writeStagedIosBackup(tempFilePath, path)
                        path
                    }
                }
            }
            val opener = RecordingFolderOpener()
            fun reopen() = buildManager(opener, db, diskResolver, local)
            suspend fun verify(path: String, dir: String, count: Int, expectedIds: List<String> = listOf("s")) {
                assertEquals(dir, path.substringBeforeLast('/'))
                assertTrue(files.fileExistsAtPath(path))
                val text = assertNotNull(NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null))
                val data = Json.parseToJsonElement(text).jsonObject.getValue("data").jsonObject
                val ids = data.getValue("workoutSessions").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }
                assertEquals(expectedIds.sorted(), ids.sorted())
                val manager = reopen()
                val stats = manager.getBackupStats()
                assertEquals(count, stats.fileCount)
                val size = files.contentsOfDirectoryAtPath(dir, null).orEmpty().filterIsInstance<String>()
                    .filter { it.endsWith(".json") }.sumOf {
                        (files.attributesOfItemAtPath("$dir/$it", null)?.get(NSFileSize) as NSNumber).longValue
                    }
                assertEquals(size, stats.totalBytes)
                assertTrue(size > 0)
                manager.openBackupFolder()
                assertEquals(dir, opener.handoffRequests.last().path)
            }
            val session = reopen().exportSession("s").getOrThrow()
            verify(session, local, 1)
            val manual = reopen().exportToFile().getOrThrow()
            assertTrue(Regex("phoenix_backup_[0-9]{8}_[0-9]{6}\\.json").matches(manual.substringAfterLast('/')))
            verify(manual, local, 2)
            setCustomDestination()
            driver.execute(null, "INSERT INTO WorkoutSession(id,timestamp,mode,targetReps,weightPerCableKg,totalReps,routineSessionId,profile_id) VALUES ('s2',2000,'Echo',1,1,1,'r','default')", 0)
            verify(reopen().exportRoutine("r").getOrThrow(), custom, 1, listOf("s", "s2"))
            // A directory at the target filename rejects atomic replacement, but the
            // custom directory itself is readable, writable, and holds a real backup.
            val collision = "$custom/${session.substringAfterLast('/')}"
            assertTrue(files.createDirectoryAtPath(collision, true, null, null))
            assertTrue(NSString.create(string = "keep").writeToFile("$collision/keep", true, NSUTF8StringEncoding, null))
            verify(reopen().exportSession("s").getOrThrow(), local, 2)
            assertTrue(files.fileExistsAtPath("$collision/keep"))
            assertTrue(files.removeItemAtPath(collision, null))
            verify(reopen().exportSession("s").getOrThrow(), custom, 2)
            assertTrue(files.removeItemAtPath(collision, null))
            assertTrue(files.createDirectoryAtPath(collision, true, null, null))
            assertTrue(NSString.create(string = "keep").writeToFile("$collision/keep", true, NSUTF8StringEncoding, null))
            assertTrue(files.removeItemAtPath(local, null))
            assertTrue(NSString.create(string = "not a directory").writeToFile(local, true, NSUTF8StringEncoding, null))
            assertTrue(reopen().exportSession("s").isFailure)
            opener.handoffRequests.clear()
            reopen().openBackupFolder()
            assertEquals(custom, opener.handoffRequests.single().path, "no fallback receipt when both writes fail")
            resolver.isAccessibleResult = false
            assertTrue(reopen().exportToFile().isFailure)
            assertTrue(files.removeItemAtPath(local, null))
            verify(reopen().exportToFile().getOrThrow(), local, 1, listOf("s", "s2"))
            resolver.isAccessibleResult = true
            assertTrue(files.removeItemAtPath(collision, null))
            verify(reopen().exportToFile().getOrThrow(), custom, 2, listOf("s", "s2"))
            assertEquals(stagedPaths.size, stagedPaths.toSet().size, "each export owns its staging file")
            assertTrue(stagedPaths.none { files.fileExistsAtPath(it) }, "all staging files were cleaned up")
        } finally {
            driver.close()
            files.removeItemAtPath(root, null)
        }
    }

    /** Mirrors getSessionBackupDirectory(): <app Documents>/PhoenixBackups. */
    private val defaultBackupDir: String = run {
        val paths = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true)
        "${paths.firstOrNull() as? String ?: ""}/PhoenixBackups"
    }

    private fun buildManager(
        opener: RecordingFolderOpener,
        database: PhoenixDatabase = createTestDatabase(),
        destinationResolver: BackupDestinationResolver = resolver,
        defaultDirectory: String = defaultBackupDir,
    ): IosDataBackupManager {
        return IosDataBackupManager(
            database = database,
            preferencesManager = preferencesManager,
            destinationResolver = destinationResolver,
            defaultDirectory = defaultDirectory,
            locationStore = locationStore,
            profilePreferencesRepository = SqlDelightProfilePreferencesRepository(database),
            userProfileRepository = FakeUserProfileRepository(),
            portalTokenStorage = PortalTokenStorage(MapSettings()),
            pendingProfileDeletionStore = InMemoryPendingProfileDeletionStore(),
            folderOpener = opener,
            // Unconfined runs the bookmark resolution inline so each test's
            // assertions observe the completed fallback chain deterministically.
            uiScope = CoroutineScope(Dispatchers.Unconfined),
        )
    }

    private fun setCustomDestination() {
        preferencesManager.setPreferences(
            preferencesManager.preferencesFlow.value.copy(
                backupDestination = BackupDestination.Custom(
                    uri = "file:///backups/My%20Backups",
                    displayName = "My Backups",
                    bookmarkData = "ZmFrZS1ib29rbWFyaw==",
                ),
            ),
        )
    }

    // ---- AC1: default destination -> one shareddocuments handoff, no share sheet ----

    @Test
    fun defaultDestinationOpensDefaultFolderHandoffWithoutShareSheet() {
        val opener = RecordingFolderOpener()
        val manager = buildManager(opener)

        manager.openBackupFolder()

        val expectedDir = defaultBackupDir
        assertEquals(1, opener.handoffRequests.size, "exactly one Files handoff")
        val url = opener.handoffRequests.single()
        assertEquals("shareddocuments", url.scheme, "the handoff targets the Files app")
        assertEquals(expectedDir, url.path, "the handoff targets the default backup folder")
        assertTrue(opener.browseRequests.isEmpty(), "no browse fallback when the handoff is accepted")
        assertTrue(resolver.resolvedFolderPaths.isEmpty(), "the default destination needs no bookmark")
    }

    // ---- AC2: accessible custom destination -> resolved path, percent-encoded ----

    @Test
    fun customDestinationHandsOffTheResolvedFolderPathWithSpacesEncoded() {
        val opener = RecordingFolderOpener()
        val manager = buildManager(opener)
        setCustomDestination()
        resolver.resolveFolderPathResult = "/Users/tester/Library/Mobile Documents/My Backups"

        manager.openBackupFolder()

        assertEquals(1, opener.handoffRequests.size, "exactly one Files handoff")
        val url = opener.handoffRequests.single()
        assertEquals("shareddocuments", url.scheme)
        val absolute = assertNotNull(url.absoluteString)
        assertTrue(absolute.contains("My%20Backups"), "the space is percent-encoded: $absolute")
        assertTrue(absolute.contains("Mobile%20Documents"), "every space is percent-encoded: $absolute")
        assertFalse(absolute.contains(" "), "the handoff URL has no raw spaces: $absolute")
        assertEquals("/Users/tester/Library/Mobile Documents/My Backups", url.path, "the path decodes back")
        assertTrue(opener.browseRequests.isEmpty())
    }

    @Test
    fun filesHandoffUrlPercentEncodesFolderPathSegments() {
        val url = assertNotNull(filesHandoffUrl("/tmp/My Backups/Sub Folder"))
        assertEquals("shareddocuments", url.scheme)
        val absolute = assertNotNull(url.absoluteString)
        assertTrue(absolute.contains("My%20Backups"), "space in a segment is encoded: $absolute")
        assertTrue(absolute.contains("Sub%20Folder"), "space in a later segment is encoded: $absolute")
        assertFalse(absolute.contains(" "), "no raw spaces survive NSURLComponents: $absolute")
        assertEquals("/tmp/My Backups/Sub Folder", url.path, "path round-trips through the URL")
    }

    // ---- AC3: unresolvable custom bookmark or failed custom handoff -> default handoff ----

    @Test
    fun unresolvableCustomBookmarkFallsBackToDefaultFolderHandoff() {
        val opener = RecordingFolderOpener()
        val manager = buildManager(opener)
        setCustomDestination()
        resolver.resolveFolderPathResult = null

        manager.openBackupFolder()

        val expectedDir = defaultBackupDir
        assertEquals(1, opener.handoffRequests.size, "the default folder is handed off once")
        assertEquals(expectedDir, opener.handoffRequests.single().path)
        assertTrue(opener.browseRequests.isEmpty())
        assertEquals(1, resolver.resolvedFolderPaths.size, "the bookmark was consulted")
    }

    @Test
    fun rejectedCustomHandoffFallsBackToDefaultFolderHandoff() {
        val opener = RecordingFolderOpener()
        val manager = buildManager(opener)
        setCustomDestination()
        resolver.resolveFolderPathResult = "/tmp/My Backups"
        opener.handoffResults.add(false)
        opener.handoffResults.add(true)

        manager.openBackupFolder()

        assertEquals(2, opener.handoffRequests.size, "custom handoff then default handoff")
        assertEquals("/tmp/My Backups", opener.handoffRequests[0].path, "the custom folder is tried first")
        val expectedDir = defaultBackupDir
        assertEquals(expectedDir, opener.handoffRequests[1].path, "the default folder is the fallback")
        assertTrue(opener.browseRequests.isEmpty(), "no browse when the default handoff is accepted")
    }

    // ---- AC4: all handoffs fail -> document-picker browse of the target, never a share sheet ----

    @Test
    fun rejectedDefaultHandoffPresentsFolderBrowseOfDefaultFolder() {
        val opener = RecordingFolderOpener()
        val manager = buildManager(opener)
        opener.handoffResults.add(false)

        manager.openBackupFolder()

        val expectedDir = defaultBackupDir
        assertEquals(1, opener.handoffRequests.size)
        assertEquals(1, opener.browseRequests.size, "the browse fallback is presented")
        assertEquals(expectedDir, opener.browseRequests.single().path, "browse opens the target folder")
        assertTrue(opener.browseRequests.single().fileURL, "browse opens a filesystem folder")
    }

    @Test
    fun allHandoffsFailedForCustomDestinationBrowseTheResolvedTarget() {
        val opener = RecordingFolderOpener()
        val manager = buildManager(opener)
        setCustomDestination()
        resolver.resolveFolderPathResult = "/tmp/My Backups"
        opener.handoffResults.add(false)
        opener.handoffResults.add(false)

        manager.openBackupFolder()

        assertEquals(2, opener.handoffRequests.size, "custom then default handoff were both attempted")
        assertEquals(1, opener.browseRequests.size, "the browse fallback is presented")
        assertEquals("/tmp/My Backups", opener.browseRequests.single().path, "browse opens the active target")
    }

    // ---- Regression guard: presentShareSheet(dirURL) must never come back ----

    @Test
    fun openBackupFolderSourceNeverUsesAShareSheet() {
        val source = requireNotNull(
            readProjectFile("src/iosMain/kotlin/com/devil/phoenixproject/util/DataBackupManager.ios.kt"),
        ) { "DataBackupManager.ios.kt not found" }
        val body = extractFunctionBody(source, "override fun openBackupFolder")
        assertFalse(body.contains("presentShareSheet"), "the share sheet is never the folder opener (issue #1423)")
        assertFalse(body.contains("UIActivityViewController"), "no activity view controller for folders")
        assertTrue(body.contains("handoffOrBrowse"), "the fixed handoff fallback chain drives the button")
    }

    @Test
    fun folderOpenerSourceUsesFilesHandoffAndPickerBrowseOnly() {
        val source = requireNotNull(
            readProjectFile("src/iosMain/kotlin/com/devil/phoenixproject/util/IosFolderOpener.kt"),
        ) { "IosFolderOpener.kt not found" }
        assertTrue(source.contains("NSURLComponents"), "the handoff URL is built via NSURLComponents")
        assertTrue(source.contains("\"shareddocuments\""), "the handoff targets the Files app")
        assertFalse(source.contains("presentShareSheet"), "the opener never presents a share sheet")
        assertTrue(source.contains("UTTypeFolder"), "the browse fallback opens folders")
        assertTrue(source.contains("presentDocumentPicker"), "the browse fallback uses the shared presenter")
        assertTrue(source.contains("directoryURL"), "the browse fallback starts at the target folder")
    }
}
