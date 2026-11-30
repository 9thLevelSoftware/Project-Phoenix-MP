import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URI
import java.util.zip.CRC32
import java.util.zip.ZipFile
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

abstract class VerifyReleaseCueResourcesTask : DefaultTask() {
    @get:InputDirectory
    abstract val rawCueDir: DirectoryProperty

    @get:Internal
    abstract val releaseApkDir: DirectoryProperty

    @get:Internal
    abstract val releaseBundleDir: DirectoryProperty

    @get:Internal
    abstract val projectRootDir: DirectoryProperty

    @TaskAction
    fun verifyCueResources() {
        data class CueFingerprint(val size: Long, val crc32: Long)

        fun File.fingerprint(): CueFingerprint {
            val crc = CRC32()
            inputStream().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    crc.update(buffer, 0, read)
                }
            }
            return CueFingerprint(length(), crc.value)
        }

        val projectRoot = projectRootDir.get().asFile
        val rawCueDirectory = rawCueDir.get().asFile
        val expectedCueFiles = rawCueDirectory.listFiles { file -> file.isFile && file.extension == "ogg" }
            ?.sortedBy { it.name }
            ?: emptyList()

        if (expectedCueFiles.isEmpty()) {
            throw GradleException("No shared Android cue resources found in ${rawCueDirectory.relativeTo(projectRoot)}.")
        }

        val expectedCueFingerprints = expectedCueFiles.groupBy { it.fingerprint() }

        val artifacts = buildList {
            val apkDirectory = releaseApkDir.get().asFile
            val bundleDirectory = releaseBundleDir.get().asFile
            if (apkDirectory.exists()) {
                addAll(apkDirectory.walkTopDown().filter { it.isFile && it.extension.equals("apk", ignoreCase = true) })
            }
            if (bundleDirectory.exists()) {
                addAll(bundleDirectory.walkTopDown().filter { it.isFile && it.extension.equals("aab", ignoreCase = true) })
            }
        }

        if (artifacts.isEmpty()) {
            throw GradleException("No Android release APK or AAB artifacts found. Run :androidApp:assembleRelease first.")
        }

        artifacts.forEach { artifact ->
            val packagedCueFingerprints = ZipFile(artifact).use { zip ->
                zip.entries()
                    .asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(".ogg") }
                    .groupingBy { CueFingerprint(it.size, it.crc) }
                    .eachCount()
            }

            val missing = expectedCueFingerprints.flatMap { (fingerprint, cueFiles) ->
                val packagedCount = packagedCueFingerprints[fingerprint] ?: 0
                if (packagedCount >= cueFiles.size) {
                    emptyList()
                } else {
                    cueFiles.drop(packagedCount).map { it.name }
                }
            }

            if (missing.isNotEmpty()) {
                throw GradleException(
                    "Release artifact ${artifact.relativeTo(projectRoot)} is missing cue resources:\n" +
                        missing.joinToString("\n") { "  - res/raw/$it" },
                )
            }

            println(
                "Verified ${expectedCueFiles.size} Android cue resources in ${artifact.relativeTo(projectRoot)} " +
                    "by packaged .ogg fingerprints.",
            )
        }
    }
}

/**
 * Runs config/ReleaseDexTypeCheck.java over the minified release APK/AAB. R8 from AGP 9.5 emitted
 * code in SyncManager.pushLocalChanges that ART rejects with VerifyError, which blocked startup on
 * Android 17 (#1365, #1368). PR CI builds debug only, so this check runs in the release workflows.
 */
abstract class VerifyReleaseDexTypesTask : DefaultTask() {
    @get:Classpath
    abstract val checkerClasspath: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val checkerSource: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val bootClasspath: ConfigurableFileCollection

    @get:Internal
    abstract val releaseApkDir: DirectoryProperty

    @get:Internal
    abstract val releaseBundleDir: DirectoryProperty

    @get:Internal
    abstract val mappingFile: RegularFileProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun verifyDexTypes() {
        execOperations.javaexec {
            classpath = checkerClasspath
            // Java source-file mode: the launcher compiles and runs the single checker file.
            mainClass.set(checkerSource.get().asFile.absolutePath)
            maxHeapSize = "2g"
            bootClasspath.files.forEach { args("--boot", it.absolutePath) }
            args("--artifacts", releaseApkDir.get().asFile.absolutePath)
            args("--artifacts", releaseBundleDir.get().asFile.absolutePath)
            args("--mapping", mappingFile.get().asFile.absolutePath)
        }
    }
}

/**
 * Self-tests config/ReleaseDexTypeCheck.java with generated fixtures (#1368): reference-typed
 * dex must pass, a String where a Throwable is expected (the #1365/#1368 failure class) must
 * fail, and a directory without artifacts must fail closed. Runs before verifyReleaseDexTypes
 * so a checker regression can never silently pass a release build.
 */
abstract class TestReleaseDexTypesTask : DefaultTask() {
    @get:Classpath
    abstract val checkerClasspath: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val checkerSource: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val fixturesSource: RegularFileProperty

    @get:OutputDirectory
    abstract val fixturesDir: DirectoryProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun runFixtureChecks() {
        val out = fixturesDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        execOperations.javaexec {
            classpath = checkerClasspath
            // Java source-file mode, like the checker itself.
            mainClass.set(fixturesSource.get().asFile.absolutePath)
            args(out.absolutePath)
        }
        val boot = out.resolve("boot.jar").absolutePath

        val valid = runChecker("--boot", boot, "--artifacts", out.resolve("valid").absolutePath)
        check(valid.exitCode == 0) {
            "Reference-typed fixture must pass ReleaseDexTypeCheck, got exit ${valid.exitCode}:\n${valid.output}"
        }
        check(valid.output.contains("Verified reference types in 4 methods")) {
            "Reference-typed fixture must verify exactly four methods:\n${valid.output}"
        }

        val invalid = runChecker("--boot", boot, "--artifacts", out.resolve("invalid").absolutePath)
        check(invalid.exitCode == 1) {
            "String-to-Throwable fixture must fail ReleaseDexTypeCheck, got exit ${invalid.exitCode}:\n${invalid.output}"
        }
        check(
            invalid.output.contains("expected Ljava/lang/Throwable;") &&
                invalid.output.contains("->run()") && invalid.output.contains("->boom()")
        ) {
            "String-to-Throwable fixture must report both rejected methods:\n${invalid.output}"
        }

        val missing = runChecker("--boot", boot, "--artifacts", out.resolve("no-artifacts").absolutePath)
        check(missing.exitCode == 1 && missing.output.contains("No Android release APK or AAB artifacts found")) {
            "ReleaseDexTypeCheck must fail closed when no artifacts exist, got exit ${missing.exitCode}:\n${missing.output}"
        }

        logger.lifecycle(
            "ReleaseDexTypeCheck fixtures passed: valid typing accepted, "
                + "String-to-Throwable rejected, missing artifacts fail closed.",
        )
    }

    private fun runChecker(vararg checkerArgs: String): CheckerRun {
        val output = ByteArrayOutputStream()
        val result = execOperations.javaexec {
            classpath = checkerClasspath
            mainClass.set(checkerSource.get().asFile.absolutePath)
            args(*checkerArgs)
            isIgnoreExitValue = true
            standardOutput = output
            errorOutput = output
        }
        return CheckerRun(result.exitValue, output.toString())
    }

    private class CheckerRun(val exitCode: Int, val output: String)
}

abstract class VerifySupabaseRuntimeConfigTask : DefaultTask() {
    @get:Input
    abstract val configuredSupabaseUrl: Property<String>

    @TaskAction
    fun verifyRuntimeConfig() {
        val url = configuredSupabaseUrl.get()
        val uri = validateSupabaseUrl(url)
        val host = checkNotNull(uri.host).lowercase()

        if (host == "placeholder.supabase.co") {
            println("Android Supabase config using local placeholder: host=$host")
            return
        }

        val addresses = InetAddress.getAllByName(host)
        println("Android Supabase config verified: host=$host, dnsAddresses=${addresses.size}")
    }

    companion object {
        fun validateSupabaseUrl(url: String): URI {
            val uri = runCatching { URI(url) }.getOrNull()
            if (uri == null || uri.scheme != "https" || uri.host.isNullOrBlank()) {
                throw GradleException("Invalid Supabase URL '$url'. Expected a full https URL.")
            }
            return uri
        }
    }
}

// Read Supabase config from local.properties, falling back to environment variables for CI/CD
val localPropsFile = rootProject.file("local.properties")
val localPropsMap: Map<String, String> = if (localPropsFile.exists()) {
    localPropsFile.readLines()
        .filter { it.contains("=") && !it.trimStart().startsWith("#") }
        .associate { line ->
            val (key, value) = line.split("=", limit = 2)
            key.trim() to value.trim()
        }
} else {
    emptyMap()
}

// Priority: local.properties > environment variables
val rawSupabaseUrl: String = localPropsMap["supabase.url"]?.takeIf { it.isNotBlank() }
    ?: System.getenv("SUPABASE_URL")
    ?: ""
val rawSupabaseAnonKey: String = localPropsMap["supabase.anon.key"]?.takeIf { it.isNotBlank() }
    ?: System.getenv("SUPABASE_ANON_KEY")
    ?: ""

val routineFeedRepo = localPropsMap["routine.feed.repo"]?.takeIf { it.isNotBlank() }
    ?: System.getenv("ROUTINE_FEED_REPO") ?: ""
val routineFeedPath = localPropsMap["routine.feed.path"]?.takeIf { it.isNotBlank() }
    ?: System.getenv("ROUTINE_FEED_PATH") ?: ""
val routineFeedToken = localPropsMap["routine.feed.token"]?.takeIf { it.isNotBlank() }
    ?: System.getenv("ROUTINE_FEED_TOKEN") ?: ""

val fitnessHubHost = localPropsMap["fitness.hub.host"]?.takeIf { it.isNotBlank() }
    ?: System.getenv("FITNESS_HUB_HOST") ?: ""
val fitnessHubToken = localPropsMap["fitness.hub.token"]?.takeIf { it.isNotBlank() }
    ?: System.getenv("FITNESS_HUB_TOKEN") ?: ""

fun buildConfigString(value: String): String = "\"" + value
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
    .replace("\n", "\\n")
    .replace("\r", "\\r") + "\""

// Fall back to placeholder credentials for local debug builds and Gradle Sync if missing
val supabaseUrl: String = rawSupabaseUrl.ifBlank { "https://placeholder.supabase.co" }
val supabaseAnonKey: String = rawSupabaseAnonKey.ifBlank { "placeholder-anon-key" }

// Validate Supabase URL format unless explicitly skipped
val skipSupabaseCheck = providers.gradleProperty("skip.supabase.check").orNull?.toBoolean() ?: false
if (!skipSupabaseCheck && supabaseUrl.isNotBlank()) {
    VerifySupabaseRuntimeConfigTask.validateSupabaseUrl(supabaseUrl)
}

tasks.register<VerifySupabaseRuntimeConfigTask>("verifySupabaseRuntimeConfig") {
    group = "verification"
    description = "Validates the Android runtime Supabase URL and logs a non-secret host summary."
    configuredSupabaseUrl.set(supabaseUrl)
}

val injectedVersionCode = providers.gradleProperty("version.code").orNull?.let { raw ->
    val parsed = raw.toIntOrNull()
        ?: throw GradleException(
            "Invalid -Pversion.code='$raw'. Expected an integer between 1 and 2100000000.",
        )

    if (parsed !in 1..2_100_000_000) {
        throw GradleException(
            "Invalid -Pversion.code='$raw'. Expected an integer between 1 and 2100000000.",
        )
    }

    parsed
}

android {
    namespace = "com.devil.phoenixproject"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.devil.phoenixproject"
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Fail fast if CI injects an invalid version code instead of silently shipping a default.
        versionCode = injectedVersionCode ?: 14
        versionName = "1.1.0"

        // Supabase config injected from local.properties
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
        buildConfigField("String", "ROUTINE_FEED_REPO", buildConfigString(routineFeedRepo))
        buildConfigField("String", "ROUTINE_FEED_PATH", buildConfigString(routineFeedPath))
        buildConfigField("String", "ROUTINE_FEED_TOKEN", buildConfigString(routineFeedToken))
        buildConfigField("String", "FITNESS_HUB_HOST", buildConfigString(fitnessHubHost))
        buildConfigField("String", "FITNESS_HUB_TOKEN", buildConfigString(fitnessHubToken))
    }

    buildTypes {
        release {
            // Release signing is handled by CI (GitHub Actions) via keystore secrets.
            // A local release build is unsigned (not debug-signed).
            // See .github/workflows/ for the production signing pipeline.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            ndk {
                debugSymbolLevel = "FULL"
            }
        }
        debug {
            isDebuggable = true
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-DEBUG"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Fail fast when a release APK or app bundle would be packaged without an injected
// version code. The defaultConfig fallback is fine for debug, but a release artifact
// with that versionCode cannot upgrade a Play install. AGP 9.2 writes those artifacts
// from the tasks below; compile, lint, and resource tasks stay runnable.
val releasePackagingTaskNames = setOf(
    "assembleRelease",
    "packageRelease",
    "bundleRelease",
    "packageReleaseBundle",
    "signReleaseBundle",
    "packageReleaseUniversalApk",
    "makeApkFromBundleForRelease",
    "zipApksForRelease",
)
tasks.configureEach {
    if (name in releasePackagingTaskNames) {
        if (injectedVersionCode == null) {
            doFirst {
                throw GradleException(
                    "version.code property must be set for release builds. " +
                        "Pass -Pversion.code=<int> (e.g., ./gradlew assembleRelease -Pversion.code=42).",
                )
            }
        }
        if (rawSupabaseUrl.isBlank() || rawSupabaseAnonKey.isBlank()) {
            doFirst {
                throw GradleException(
                    "Supabase credentials (supabase.url and supabase.anon.key) must be provided " +
                        "via local.properties or environment variables (SUPABASE_URL, SUPABASE_ANON_KEY) for release builds.",
                )
            }
        }
    }
}

tasks.register<VerifyReleaseCueResourcesTask>("verifyReleaseCueResources") {
    group = "verification"
    description = "Fails if Android release artifacts are missing packaged workout cue audio resources."

    mustRunAfter("assembleRelease", "bundleRelease")

    rawCueDir.set(rootProject.layout.projectDirectory.dir("shared/src/androidMain/res/raw"))
    releaseApkDir.set(layout.buildDirectory.dir("outputs/apk/release"))
    releaseBundleDir.set(layout.buildDirectory.dir("outputs/bundle/release"))
    projectRootDir.set(rootProject.layout.projectDirectory)
}

val releaseDexTypeCheckClasspath = configurations.create("releaseDexTypeCheckClasspath") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    add(releaseDexTypeCheckClasspath.name, libs.smali.dexlib2)
}

tasks.register<VerifyReleaseDexTypesTask>("verifyReleaseDexTypes") {
    group = "verification"
    description = "Fails if minified release artifacts contain bytecode that ART's verifier rejects (#1365, #1368)."

    mustRunAfter("assembleRelease", "bundleRelease")

    // The release check is only trustworthy while its fixtures pass (#1368).
    dependsOn("testReleaseDexTypes")

    checkerClasspath.from(releaseDexTypeCheckClasspath)
    checkerSource.set(layout.projectDirectory.file("config/ReleaseDexTypeCheck.java"))
    bootClasspath.from(androidComponents.sdkComponents.bootClasspath)
    releaseApkDir.set(layout.buildDirectory.dir("outputs/apk/release"))
    releaseBundleDir.set(layout.buildDirectory.dir("outputs/bundle/release"))
    mappingFile.set(layout.buildDirectory.file("outputs/mapping/release/mapping.txt"))
}

tasks.register<TestReleaseDexTypesTask>("testReleaseDexTypes") {
    group = "verification"
    description = "Self-tests config/ReleaseDexTypeCheck.java with generated valid and invalid fixtures (#1368)."

    checkerClasspath.from(releaseDexTypeCheckClasspath)
    checkerSource.set(layout.projectDirectory.file("config/ReleaseDexTypeCheck.java"))
    fixturesSource.set(layout.projectDirectory.file("config/ReleaseDexTypeCheckFixtures.java"))
    fixturesDir.set(layout.buildDirectory.dir("release-dex-type-check-fixtures"))
}

dependencies {
    // Shared module
    implementation(project(":shared"))

    // Core Android
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    // Koin DI
    implementation(libs.koin.android)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Logging
    implementation(libs.kermit)

    // Image Loading - Coil 3.
    // The OkHttp engine is already on the runtime classpath via :shared
    // (META-INF/services/io.ktor.client.HttpClientEngineContainer).
    implementation(libs.coil.compose)
    implementation(libs.coil.network.ktor)

    // Testing - Unit Tests
    testImplementation(libs.junit)
    // mockk and coroutines-test are only referenced from src/testDebug.
    testDebugImplementation(libs.mockk)
    testDebugImplementation(libs.kotlinx.coroutines.test)
    // QaBlockingPortalApiClientTest in src/testDebug is the only androidApp user.
    // MapSettings comes from multiplatform-settings-test, not the main settings artifact.
    testDebugImplementation(libs.ktor.client.mock)
    testDebugImplementation(libs.multiplatform.settings)
    testDebugImplementation(libs.multiplatform.settings.test)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.security.crypto)
    androidTestImplementation(libs.multiplatform.settings)
}
