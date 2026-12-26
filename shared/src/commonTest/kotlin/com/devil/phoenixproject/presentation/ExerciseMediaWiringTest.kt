package com.devil.phoenixproject.presentation

import com.devil.phoenixproject.testutil.readProjectFile
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Source-level drift guards for issue #1358 Phase 1 (custom-exercise photos).
 *
 * These are CONTRACT guards only (SD14): behavioral correctness is proven by
 * the real-file/real-DB tests in `ExerciseMediaStoreTest` and
 * `SqlDelightExerciseRepositoryTest`.
 */
class ExerciseMediaWiringTest {

    // T1/T2: ExerciseDemoImage stays byte-contract-identical — List<String> urls,
    // no scheme parsing, unchanged Coil .data(url) path.
    @Test
    fun demoImageKeepsStringUrlListWithoutSchemeParsing() {
        val src = readProjectFile(
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/components/ExerciseDemoImage.kt",
        )
        assertTrue(src != null, "ExerciseDemoImage.kt must exist")
        assertTrue(
            src!!.contains("imageUrls: List<String>"),
            "ExerciseDemoImage must keep its List<String> url contract (SD9: renderer byte-unchanged).",
        )
        assertTrue(
            src.contains(".data(url)"),
            "ExerciseDemoImage must keep loading through Coil .data(url) so local file paths render unchanged.",
        )
        assertFalse(
            src.contains("Uri.parse") || src.contains("startsWith(\"http") || src.contains("java.net.URL"),
            "ExerciseDemoImage must not gain scheme parsing (T1).",
        )
    }

    // T3: widened onSave (Exercise, ExerciseMediaDelta) present at BOTH entry
    // points and routed through the shared save coordinator (SD5).
    @Test
    fun widenedOnSaveIsWiredAtBothDialogEntryPoints() {
        val picker = readProjectFile(
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/components/ExercisePicker.kt",
        )
        val single = readProjectFile(
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/screen/SingleExerciseScreen.kt",
        )
        assertTrue(picker != null && single != null, "Both entry-point sources must exist")
        for ((name, src) in listOf("ExercisePicker" to picker!!, "SingleExerciseScreen" to single!!)) {
            assertTrue(
                src.contains("onSave = { exercise, _delta ->"),
                "$name must use the widened (Exercise, ExerciseMediaDelta) onSave — cannot silently revert (T3).",
            )
            assertTrue(
                src.contains("ExerciseMediaSaveCoordinator("),
                "$name must construct the shared media save coordinator (SD5).",
            )
            assertTrue(
                src.contains("mediaCoordinator.discardAll()"),
                "$name must discard only session-owned drafts on dismiss (SD2).",
            )
        }
        // Shared tail lives in the coordinator, not duplicated at call sites.
        val coordinator = readProjectFile(
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/components/ExerciseMediaSaveCoordinator.kt",
        )
        assertTrue(coordinator != null, "ExerciseMediaSaveCoordinator.kt must exist")
        assertTrue(
            coordinator!!.contains("suspend fun saveWithMedia(") &&
                coordinator.contains("suspend fun deleteExerciseWithMedia("),
            "One shared commit/rollback tail must own save AND delete for both entry points (SD5).",
        )
    }

    // T4: the media attach path emits no sync payload and writes no backup entry.
    @Test
    fun mediaPathReferencesNoSyncOrBackupBuilder() {
        val files = listOf(
            "src/phoneMain/kotlin/com/devil/phoenixproject/data/media/ExerciseMediaStore.kt",
            "src/phoneMain/kotlin/com/devil/phoenixproject/data/media/ExerciseMediaReconciler.kt",
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/components/ExerciseMediaSaveCoordinator.kt",
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/components/ExerciseMediaAttachments.kt",
        )
        for (path in files) {
            val src = readProjectFile(path)
            assertTrue(src != null, "$path must exist")
            assertFalse(
                src!!.contains("DataBackupManager") ||
                    src.contains("data.sync") ||
                    src.contains("SyncDto") ||
                    src.contains("BackupModels"),
                "$path must reference no sync/backup builder (T4/AC9): ExerciseImage is in no sync payload.",
            )
        }
    }

    // T5: ExerciseImage table definition unchanged (row id + url + cascade only).
    @Test
    fun exerciseImageTableDefinitionUnchanged() {
        val src = readProjectFile("src/commonMain/sqldelight/com/devil/phoenixproject/database/PhoenixDatabase.sq")
        assertTrue(src != null, "PhoenixDatabase.sq must exist")
        val table = src!!.substringAfter("CREATE TABLE ExerciseImage").substringBefore(";")
        assertTrue(table.contains("url TEXT NOT NULL"), "ExerciseImage.url must stay TEXT NOT NULL (T5).")
        assertTrue(table.contains("ON DELETE CASCADE"), "ExerciseImage FK must keep ON DELETE CASCADE (T5).")
        assertTrue(table.contains("sortOrder INTEGER NOT NULL"), "ExerciseImage.sortOrder must be unchanged (T5).")
    }

    // T6: Phase 1 adds NO migration. Two guards, both history-aware (SD14):
    // (a) the migration set must not grow past the implementation base's latest
    //     (64.sqm at 6f95247) — bump this ratchet only when a real migration lands
    //     (65: issue #1400 metric-unit x10; 66: retire direct outbound sync tables;
    //     67: record the workout completion for portal sync;
    //     68: deduplicate RpgAttributes and enforce unique profile index;
    //     69: add missing FK/lookup/retention indexes;
    //     70: persist the calculation method for rep power;
    //     71/72: issue #1392 power-loss companions and per-exercise configuration;
    //     73: issue #1514 local routine effort ratings).
    // (b) the only migration allowed to mention ExerciseImage is 43.sqm, the
    //     historical migration that CREATED the table; nothing may ALTER/DROP it.
    @Test
    fun noMigrationTouchesExerciseImage() {
        val mentions = mutableListOf<String>()
        var maxSeen = 0
        for (n in 1..100) {
            val src = readProjectFile(
                "src/commonMain/sqldelight/com/devil/phoenixproject/database/migrations/$n.sqm",
            ) ?: continue
            maxSeen = maxOf(maxSeen, n)
            if (src.contains("ExerciseImage")) mentions.add("$n.sqm")
        }
        // Unrelated schema migrations advance the baseline; media's own schema remains
        // separately pinned to 43.sqm below.
        assertTrue(
            maxSeen <= 73,
            "Phase 1 adds no schema migration — found $maxSeen.sqm beyond the base 73.sqm (T6/AC13).",
        )
        assertTrue(
            mentions == listOf("43.sqm"),
            "Only 43.sqm (the ExerciseImage creator) may mention ExerciseImage; found $mentions (T6/AC13).",
        )
        val creator = readProjectFile(
            "src/commonMain/sqldelight/com/devil/phoenixproject/database/migrations/43.sqm",
        )!!
        assertTrue(
            creator.contains("CREATE TABLE ExerciseImage"),
            "43.sqm must remain the table creator (T6).",
        )
        assertFalse(
            creator.contains("ALTER TABLE ExerciseImage") || creator.contains("DROP TABLE ExerciseImage"),
            "43.sqm must not ALTER/DROP ExerciseImage (T6/AC13).",
        )
    }

    // T7: tvOS stays media-free — no picker, store, or sweep stub (SD8).
    @Test
    fun tvosMainReferencesNoMediaTypes() {
        val src = readProjectFile("src/tvosMain/kotlin/com/devil/phoenixproject/di/PlatformModule.tvos.kt")
        assertTrue(src != null, "PlatformModule.tvos.kt must exist")
        assertFalse(
            src!!.contains("ExerciseMedia") || src.contains("MediaPicker") || src.contains("MediaStore"),
            "tvosMain must reference no media type at all — no expect sweep, no tvOS stub (T7/SD8).",
        )
    }

    // T8: ExerciseRepository stays row-only and file-free (F1/SD4).
    @Test
    fun exerciseRepositoryStaysFileFree() {
        val src = readProjectFile("src/commonMain/kotlin/com/devil/phoenixproject/data/repository/ExerciseRepository.kt")
        assertTrue(src != null, "ExerciseRepository.kt must exist")
        assertFalse(
            src!!.contains("java.io") ||
                src.contains("InputStream") ||
                src.contains("platform.Foundation") ||
                src.contains("File(") ||
                src.contains("filePath"),
            "ExerciseRepository must stay file-free: row-level methods only (T8/F1).",
        )
        assertTrue(
            src.contains("applyMediaDelta(") && src.contains("removeImage(imageId: Long)"),
            "ExerciseRepository must expose the SD3/SD4 row API.",
        )
    }

    // SD1: the concrete multi-select picker contracts cannot silently regress.
    @Test
    fun pickerContractsMatchBindingDecisionSd1() {
        val android = readProjectFile("src/androidMain/kotlin/com/devil/phoenixproject/util/MediaPicker.android.kt")
        assertTrue(android != null, "MediaPicker.android.kt must exist")
        assertTrue(
            android!!.contains("ActivityResultContracts.OpenMultipleDocuments()"),
            "Android picker must stay on OpenMultipleDocuments (SD1).",
        )
        // Absence checks run on comment-stripped code: doc comments legitimately
        // name the banned contracts ("NOT PickVisualMedia"), and a drift guard
        // must not trip on its own prose (SD1 stays about the code).
        val androidCode = stripKotlinComments(android)
        assertFalse(
            androidCode.contains("PickVisualMedia") || androidCode.contains("OpenDocument()"),
            "Android picker must not fall back to single-select contracts (SD1).",
        )

        val ios = readProjectFile("src/iosMain/kotlin/com/devil/phoenixproject/util/MediaPicker.ios.kt")
        assertTrue(ios != null, "MediaPicker.ios.kt must exist")
        assertTrue(
            ios!!.contains("PHPickerViewController"),
            "iOS picker must stay on PHPickerViewController (SD1).",
        )
        assertTrue(
            ios.contains("selectionLimit = 0"),
            "iOS picker must keep unlimited multi-select (SD1).",
        )
    }

    // SD11: the exact 10,000,000-byte decimal cap cannot silently drift.
    @Test
    fun byteCapIsExactlyTenMillionBytes() {
        val src = readProjectFile("src/phoneMain/kotlin/com/devil/phoenixproject/data/media/ExerciseMediaStore.kt")
        assertTrue(src != null, "ExerciseMediaStore.kt must exist")
        assertTrue(
            src!!.contains("MAX_PHOTO_BYTES: Long = 10_000_000L"),
            "The photo byte cap must stay exactly 10,000,000 bytes (SD11 — decimal MB, not 10 MiB).",
        )
        assertTrue(
            src.contains("MAX_PHOTOS_PER_EXERCISE = 6"),
            "The photo count cap must stay 6 (SD11).",
        )
    }

    // Merge-gate findings B/C/D/E wiring (issue #1358 rework): the sweep
    // coordinates with real live sessions, missing staged picks are never
    // silently pruned, imports run off the main dispatcher with Save disabled
    // while copying, and iOS stream reads distinguish errors from EOF. Source
    // guards so the fixes cannot silently revert (SD14).
    @Test
    fun mergeGateFixWiringStaysInPlace() {
        val coordinator = readProjectFile(
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/components/ExerciseMediaSaveCoordinator.kt",
        )
        assertTrue(coordinator != null, "ExerciseMediaSaveCoordinator.kt must exist")
        assertTrue(
            coordinator!!.contains("withActiveSession(sessionId)") &&
                coordinator.contains("withActiveCommit(sessionId, exerciseId)") &&
                coordinator.contains("sessionRegistry.releaseSession(sessionId)"),
            "Staging/commit must stay coordinated with the cleanup sweep via the session registry (finding B).",
        )
        assertTrue(
            coordinator.contains("Dispatchers.Default") || coordinator.contains("Dispatchers.IO"),
            "Import I/O must run on a background dispatcher (finding D).",
        )
        assertFalse(
            coordinator.contains("stagedAdditions.removeAll { !mediaStore.stagedCopyExists"),
            "Missing staged picks must never be silently pruned (finding C).",
        )
        val reconciler = readProjectFile(
            "src/phoneMain/kotlin/com/devil/phoenixproject/data/media/ExerciseMediaReconciler.kt",
        )
        assertTrue(reconciler != null, "ExerciseMediaReconciler.kt must exist")
        assertTrue(
            reconciler!!.contains("withSweep"),
            "The startup sweep must serialize with live import/commit sessions (finding B).",
        )
        val dialog = readProjectFile(
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/components/CreateExerciseDialog.kt",
        )
        assertTrue(dialog != null, "CreateExerciseDialog.kt must exist")
        assertTrue(
            dialog!!.contains("!is MediaPhase.Copying"),
            "Dialog Save must disable while photos are copying (finding D).",
        )
        val iosStore = readProjectFile(
            "src/iosMain/kotlin/com/devil/phoenixproject/data/media/ExerciseMediaStore.ios.kt",
        )
        assertTrue(iosStore != null, "ExerciseMediaStore.ios.kt must exist")
        assertTrue(
            iosStore!!.contains("MediaStreamPump(") && iosStore.contains("readHeaderStrict"),
            "iOS staging must route through the strict stream pump (finding E: negative reads are errors).",
        )
        assertFalse(
            iosStore.contains("if (read <= 0) break"),
            "iOS reads must never conflate stream errors with EOF (finding E).",
        )
    }

    // Round-2 merge-gate R1/R2/R3 wiring (issue #1358 picker lifecycle rework):
    // the busy state is owned from picker launch to terminal result and guarded
    // at BOTH UI and coordinator boundaries, Android provider metadata I/O runs
    // off-main under the owned lifecycle, and the iOS picker owns its temp
    // copies with cleanup on failure/cancel/disposal. Source guards so the
    // fixes cannot silently revert (SD14).
    @Test
    fun pickerLifecycleFixWiringStaysInPlace() {
        val coordinator = readProjectFile(
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/components/ExerciseMediaSaveCoordinator.kt",
        )
        assertTrue(coordinator != null, "ExerciseMediaSaveCoordinator.kt must exist")
        assertTrue(
            coordinator!!.contains("fun onPickerLaunched(") &&
                coordinator.contains("phase = MediaPhase.Picking"),
            "The coordinator must enter MediaPhase.Picking at picker launch (R1 — it was never assigned).",
        )
        assertTrue(
            coordinator.contains("phase is MediaPhase.Picking") &&
                coordinator.contains("pickerBusyMessage()"),
            "saveWithMedia must refuse a save across the owned picker/staging window at the coordinator boundary (R1).",
        )
        assertTrue(
            coordinator.contains("pendingPicks.forEach(releasePickerHandle)") &&
                coordinator.contains("if (disposed)"),
            "A disposed/cancelled session must release picks staging never consumed and ignore late results (R3).",
        )

        val dialog = readProjectFile(
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/components/CreateExerciseDialog.kt",
        )
        assertTrue(dialog != null, "CreateExerciseDialog.kt must exist")
        assertTrue(
            dialog!!.contains("mediaCoordinator.onPickerLaunched()") && dialog.contains("!showMediaPicker"),
            "The dialog must enter the busy state at picker launch and guard Save in the UI too (R1).",
        )
        assertTrue(
            dialog.contains("!is MediaPhase.Picking"),
            "Dialog Save must disable for the whole picker-loading window (R1).",
        )

        val android = readProjectFile("src/androidMain/kotlin/com/devil/phoenixproject/util/MediaPicker.android.kt")
        assertTrue(android != null, "MediaPicker.android.kt must exist")
        assertTrue(
            android!!.contains("AndroidPickerBatch(") && android.contains("Dispatchers.IO"),
            "Android provider metadata resolution must run off-main under the owned lifecycle (R2).",
        )
        assertTrue(
            android.contains("actual fun releasePickerOwnedHandle"),
            "Android must implement the shared picker-handle release contract (R3).",
        )

        val ios = readProjectFile("src/iosMain/kotlin/com/devil/phoenixproject/util/MediaPicker.ios.kt")
        assertTrue(ios != null, "MediaPicker.ios.kt must exist")
        assertTrue(
            ios!!.contains("ownedTemps") && ios.contains("delegate.dispose()") && ios.contains("DisposableEffect"),
            "The iOS picker must own its temp copies and clean them on failure/cancel/disposal (R3).",
        )
        assertTrue(
            ios.contains("actual fun releasePickerOwnedHandle"),
            "iOS must implement the shared picker-handle release contract (R3).",
        )
    }

    /**
     * Round-4 P1 drift guard (SUPPLEMENT to the behavioral tests in
     * `ExercisePickerDialogPhotoAttachForwardingTest`, which render the real
     * dialog and fail under the P1 mutation):
     * the attach gate must be its own parameter fed by the user's Exercise Demos
     * preference at BOTH picker hosts that can open the custom-exercise dialog,
     * never re-coupled to the host's list-thumbnail flag.
     */
    @Test
    fun photoAttachGateIsDecoupledFromListThumbnailFlagAtBothHosts() {
        val picker = readProjectFile(
            "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/components/ExercisePicker.kt",
        )
        assertTrue(picker != null, "ExercisePicker.kt must exist")
        val pickerSrc = stripKotlinComments(picker!!)
        assertTrue(
            pickerSrc.contains("enablePhotoAttach = enablePhotoAttach,"),
            "ExercisePickerDialog must forward its own enablePhotoAttach to CreateExerciseDialog (round-4 P1).",
        )
        assertFalse(
            pickerSrc.contains("enablePhotoAttach = enableVideoPlayback"),
            "The attach gate must never be re-coupled to the host's list-thumbnail flag (round-4 P1).",
        )
        for ((name, path) in listOf(
            "RoutineEditorScreen" to
                "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/screen/RoutineEditorScreen.kt",
            "WorkoutTab" to
                "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/screen/WorkoutTab.kt",
        )) {
            val host = readProjectFile(path)
            assertTrue(host != null, "$path must exist")
            val hostSrc = stripKotlinComments(host!!)
            assertTrue(
                hostSrc.contains("enablePhotoAttach = enableVideoPlayback,"),
                "$name must feed enablePhotoAttach from the " +
                    "user's Exercise Demos preference (round-4 P1).",
            )
        }
    }

    /** Strip `//` line comments and `/* */` block comments before absence checks. */
    private fun stripKotlinComments(src: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < src.length) {
            val c = src[i]
            when {
                c == '/' && i + 1 < src.length && src[i + 1] == '/' -> {
                    while (i < src.length && src[i] != '\n') i++
                }
                c == '/' && i + 1 < src.length && src[i + 1] == '*' -> {
                    i += 2
                    while (i + 1 < src.length && !(src[i] == '*' && src[i + 1] == '/')) i++
                    i += 2
                }
                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }
}
