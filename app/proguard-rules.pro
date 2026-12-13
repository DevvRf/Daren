# CubeReactor release-only R8 rules.
# The native library resolves these JNI methods by name.
-keep class com.gamespace.app.SensitivityNative { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep Android-instantiated component entry points and their public constructors.
-keep public class * extends android.app.Application
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider

# Shizuku binder/provider integration uses reflection and manifest metadata.
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

# Retain runtime metadata used by Kotlin, reflection and AndroidX.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn javax.annotation.**
