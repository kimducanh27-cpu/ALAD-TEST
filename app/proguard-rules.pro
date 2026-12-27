# ALAD-Mobile ProGuard / R8 rules
# OkHttp 4.12 and DataStore Preferences 1.0.0 bundle consumer rules; suppress optional TLS provider warnings.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**

# Preserve DataStore Preferences protobuf fields
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# Preserve AndroidManifest entry points
-keep class com.alad.app.MainActivity { *; }
-keep class com.alad.app.TransparentCaptureActivity { *; }
-keep class com.alad.app.core.service.AudioDubbingForegroundService { *; }
-keep class com.alad.app.core.service.OverlayWidgetService { *; }
-keep class com.alad.app.core.service.YouTubeCaptionAccessibilityService { *; }

# Preserve Sherpa-ONNX JNI entry points and model config classes
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**
