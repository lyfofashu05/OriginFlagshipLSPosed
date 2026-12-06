-keep class com.lyfofashu05.originflagship.OriginFlagshipHook { *; }
-keep class com.lyfofashu05.originflagship.MainActivity { *; }
-dontwarn de.robv.android.xposed.**

-keep class com.lyfofashu05.originflagship.LockscreenGlassHook { *; }

-keep class com.lyfofashu05.originflagship.HeadsUpPopupHook { *; }

# Protect DynamicIslandGlassHook from R8/ProGuard shrinking & obfuscation
-keep class com.lyfofashu05.originflagship.DynamicIslandGlassHook { *; }
-keepclassmembers class com.lyfofashu05.originflagship.DynamicIslandGlassHook { *; }
