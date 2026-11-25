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

# Media3 / ExoPlayer / MediaLibraryService / AudioProcessors
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class com.example.audio.PlaybackService { *; }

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

# Evitar warnings por anotaciones opcionales de compilación
-dontwarn org.slf4j.**
-dontwarn java.lang.invoke.**
