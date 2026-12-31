# Kotlin serialization serializers are referenced by generated code and wire DTO names
# are part of the gateway contract.
-keepattributes *Annotation*,InnerClasses,EnclosingMethod
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class **$$serializer { *; }
-keepclassmembers class **$Companion { kotlinx.serialization.KSerializer serializer(...); }

# Firebase Messaging discovers this service through the Android manifest.
-keep class com.argent.android.ArgentMessagingService { *; }

# Keep runtime-visible generic signatures used by Ktor serialization.
-keepattributes Signature
-dontwarn org.slf4j.**

# Make decompiled release code harder to follow and keep debug logs out of it.
-repackageclasses ''
-allowaccessmodification
-renamesourcefileattribute x
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# The chart page reports its first drawn frame through this WebView bridge; R8 must not strip it.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.argent.android.ChartBridge { *; }
