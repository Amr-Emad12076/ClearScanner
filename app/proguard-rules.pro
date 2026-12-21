# ClearScanner R8 / ProGuard Rules
# Ready for Release builds (enable isMinifyEnabled = true and shrinkResources = true in Phase 4).

# --- Room Database ---
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keepclassmembers class * {
    @androidx.room.* <methods>;
}
-dontwarn androidx.room.paging.**

# --- Google ML Kit Document Scanner & Play Services ---
-keep class com.google.mlkit.vision.documentscanner.** { *; }
-keep class com.google.android.gms.common.** { *; }
-keep class com.google.android.gms.tasks.** { *; }
-dontwarn com.google.mlkit.**

# --- Coil ---
-keepattributes *Annotation*
-keepclassmembers class coil.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
