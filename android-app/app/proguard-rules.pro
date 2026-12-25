# ProGuard / R8 rules for Clip Saver v2.0.0

# OkHttp optional TLS providers not bundled on Android
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**

# Keep Kotlin metadata and coroutines internals safely
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class kotlinx.coroutines.internal.** { *; }

# Keep youtubedl-android & Jackson reflection models intact
-keep class com.yausername.** { *; }
-dontwarn com.yausername.**
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**

# Keep Apache Commons Compress & IO used by youtubedl-android to extract Python/FFmpeg archives
-keep class org.apache.commons.compress.** { *; }
-dontwarn org.apache.commons.compress.**
-keep class org.apache.commons.io.** { *; }
-dontwarn org.apache.commons.io.**

# Keep Coil image loader components
-dontwarn coil.**
-keep class coil.** { *; }

# Keep Android app entry points
-keep class com.clipsaver.app.MainActivity { *; }
-keep class com.clipsaver.app.ShareOverlayActivity { *; }
-keep class com.clipsaver.app.service.DownloadForegroundService { *; }
