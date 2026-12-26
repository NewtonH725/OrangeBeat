# Project-specific ProGuard / R8 rules for OrangeBeat.

# Media3 Transformer / Effect / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# ML Kit Pose Detection
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# App models
-keep class com.example.crossreel.VideoMetadata { *; }
-keep class com.example.crossreel.EditClipPlan { *; }
