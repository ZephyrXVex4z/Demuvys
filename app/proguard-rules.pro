# Zephyr / MuZicBit - Reglas R8 / ProGuard completas para builds release

-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Modelos de dominio, estado de UI, ajustes y capacidades
-keep class com.example.model.** { *; }
-keep class com.example.experience.** { *; }
-keep class com.example.audio.AudioDiagnosticsReport { *; }
-keep class com.example.audio.DspLiveTelemetry { *; }
-keep class com.example.audio.OfflineLufsReport { *; }

# Room Database, entidades, DAOs e instancias generadas
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.example.data.db.** { *; }

# Koin DI
-keep class org.koin.** { *; }
-keep class com.example.di.** { *; }

# Media3 / ExoPlayer / MediaLibraryService / AudioProcessors / FFmpeg Decoder
-keep class androidx.media3.** { *; }
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keepclassmembers class androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder {
    java.nio.ByteBuffer growOutputBuffer(androidx.media3.decoder.SimpleDecoderOutputBuffer, int);
}
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-dontwarn androidx.media3.**
-keep class com.example.audio.PlaybackService { *; }
-keep class com.example.audio.AudioDeviceMonitor { *; }
-keep class com.example.audio.ZephyrDspCoordinator { *; }
-keep class com.example.audio.DsdAwareDataSource { *; }

# Coil y fetchers de carátulas
-keep class coil.** { *; }
-keep class com.example.data.coil.AudioArtRequest { *; }
-keep class com.example.data.coil.AlbumThemePalette { *; }

# DataStore Preferences
-keep class androidx.datastore.** { *; }
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# Palette & Kotlin Coroutines
-keep class androidx.palette.** { *; }
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Widgets y receptores del sistema
-keep class com.example.widget.** { *; }

# Google Cast SDK, Media3 Cast, MediaRouter y servidor HTTP local (NanoHTTPD)
-keep class com.example.cast.** { *; }
-keep class com.example.cast.ZephyrCastOptionsProvider { *; }
-keep class * implements com.google.android.gms.cast.framework.OptionsProvider {
    public <init>();
    public com.google.android.gms.cast.framework.CastOptions getCastOptions(android.content.Context);
    public java.util.List getAdditionalSessionProviders(android.content.Context);
}
-keep class com.google.android.gms.cast.** { *; }
-keep class androidx.media3.cast.** { *; }
-keep class androidx.mediarouter.** { *; }
-keep class fi.iki.elonen.** { *; }
-dontwarn com.google.android.gms.cast.**
-dontwarn androidx.mediarouter.**
-dontwarn fi.iki.elonen.**

# Evitar warnings por anotaciones opcionales de compilación
-dontwarn org.slf4j.**
-dontwarn java.lang.invoke.**
