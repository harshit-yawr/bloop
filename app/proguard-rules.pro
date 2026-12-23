# Keep Kotlinx Serialization models & generated serializers
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.bloop.core.data.** { *; }
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.bloop.core.data.**$$serializer { *; }
-keepclassmembers class com.bloop.core.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn kotlinx.serialization.**

# Keep AndroidManifest entry points (services, receivers, overlay activities)
-keep class com.bloop.overlay.BloopAccessibilityService { *; }
-keep class com.bloop.overlay.OverlayForegroundService { *; }
-keep class com.bloop.overlay.InlineReplyActivity { *; }
-keep class com.bloop.overlay.SummonBloopTileService { *; }
-keep class com.bloop.core.system.BloopNotificationListener { *; }
-keep class com.bloop.core.system.AlarmReceiver { *; }
