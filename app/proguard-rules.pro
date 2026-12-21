# ClearScanner R8 / ProGuard Rules
# Ready for Release builds (enable isMinifyEnabled = true and shrinkResources = true in Phase 5).

# --- Room Database ---
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keepclassmembers class * {
    @androidx.room.* <methods>;
}
-dontwarn androidx.room.paging.**

# --- OpenCV Android SDK ---
-keep class org.opencv.** { *; }
-dontwarn org.opencv.**

# --- CameraX ---
-keep class androidx.camera.** { *; }
-keepclassmembers class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# --- Coil ---
-keepattributes *Annotation*
-keepclassmembers class coil.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
