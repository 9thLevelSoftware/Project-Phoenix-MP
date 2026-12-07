# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in the SDK tools.

# ==================== Koin ====================
-keepclassmembers class * {
    @org.koin.* <methods>;
}
-keep class org.koin.** { *; }

# ==================== Kotlin Serialization ====================
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.devil.phoenixproject.**$$serializer { *; }
-keepclassmembers class com.devil.phoenixproject.** {
    *** Companion;
}
-keepclasseswithmembers class com.devil.phoenixproject.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ==================== Coroutines ====================
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepclassmembers class kotlin.coroutines.SafeContinuation {
    volatile <fields>;
}
-dontwarn kotlinx.coroutines.flow.**

# ==================== Ktor HTTP Client (sync layer) ====================
# io.ktor.** matches client, engine, plugins, serialization, and utils.
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**

# ART rejects R8's optimized push coroutine with a String/Throwable register mismatch.
# Keep this state machine unoptimized; the rest of the sync layer can still optimize.
# :androidApp:verifyReleaseDexTypes fails release builds that contain this class of bytecode
# anywhere; drop the rule only once that check passes without it.
-keepclassmembers,allowobfuscation class com.devil.phoenixproject.data.sync.SyncManager {
    *** pushLocalChanges*(...);
}

# ==================== OkHttp (Ktor Android engine) ====================
# okhttp-android 5.3.2 consumer rules are -dontwarn only. The app does not
# load OkHttp by reflection.
-dontwarn okhttp3.**
# classifyError (PortalApiClient.kt) routes sync retries by exception simpleName
# ("Connection", "IOException", ...). Keep OkHttp's IOException names so an
# obfuscated ConnectionShutdownException still classifies as NETWORK.
-keepnames class okhttp3.** extends java.io.IOException

# ==================== SQLDelight ====================
-keep class com.devil.phoenixproject.database.** { *; }
-keep class app.cash.sqldelight.** { *; }
-keep interface app.cash.sqldelight.** { *; }
-keepclassmembers class app.cash.sqldelight.** { *; }

# ==================== Kable BLE ====================
-keep class com.juul.kable.** { *; }
-keep interface com.juul.kable.** { *; }
-dontwarn com.juul.kable.**

# ==================== Multiplatform Settings ====================
-keep class com.russhwolf.settings.** { *; }
-keep interface com.russhwolf.settings.** { *; }

# ==================== Kermit Logging ====================
# Called directly. Kermit 2.1 ships no consumer keep rules.
-dontwarn co.touchlab.kermit.**

# ==================== Compose ====================
# androidx.compose.** keeps runtime classes and their fields.
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# ==================== Lifecycle / ViewModel ====================
# AndroidViewModel extends ViewModel, so this keep covers those subclasses.
-keep class * extends androidx.lifecycle.ViewModel { *; }
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# ==================== Domain model names ====================
# kotlinx.serialization does not need these types kept; $$serializer / KSerializer
# rules above cover @Serializable models and preference documents.
# ProgramMode nested objects are matched by Kotlin simpleName to stored mode
# names ("OldSchool", "TUTBeast", ...). Enum constant names are persisted and
# parsed with Enum.name / valueOf / enumValues (settings, CSV, history).
-keepnames class com.devil.phoenixproject.domain.model.ProgramMode$*
-keepclassmembernames enum com.devil.phoenixproject.domain.model.** {
    public static <fields>;
}
# Startup diagnostics embed PreferenceMigrationFailureCode.name
# ("PREFERENCES_${code.name}"). Other preference types are not name-stable.
-keepclassmembernames enum com.devil.phoenixproject.data.preferences.PreferenceMigrationFailureCode {
    public static <fields>;
}

# ==================== Garmin Connect IQ companion SDK (#1391) ====================
# ciq-companion-app-sdk 2.4.0 ships no consumer rules. Its IQDevice / IQApp / IQMessage
# Parcelables come back from Garmin Connect by class name (Intent extras and AIDL),
# and messages are encoded with its monkeybrains serialization types. Keep the SDK's
# packages and names intact so a minified build still decodes them.
-keep class com.garmin.android.connectiq.** { *; }
-keep class com.garmin.android.apps.connectmobile.connectiq.** { *; }
-keep class com.garmin.monkeybrains.** { *; }

# ==================== Okio (used by SQLDelight) ====================
-dontwarn org.codehaus.mojo.animal_sniffer.*
-dontwarn okio.**
-keep class okio.** { *; }

# ==================== General ====================
# Keep native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep enums
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep Parcelables
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# Remove verbose/debug/info logging in release builds
# Keep Log.w and Log.e for warnings and errors
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
