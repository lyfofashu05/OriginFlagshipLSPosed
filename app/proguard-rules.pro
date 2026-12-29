-keep class com.lyfofashu05.originflagship.OriginFlagshipHook { *; }
-keep class com.lyfofashu05.originflagship.MainActivity { *; }
-dontwarn de.robv.android.xposed.**

-keep class com.lyfofashu05.originflagship.LockscreenGlassHook { *; }

-keep class com.lyfofashu05.originflagship.HeadsUpPopupHook { *; }

# Protect DynamicIslandGlassHook from R8/ProGuard shrinking & obfuscation
-keep class com.lyfofashu05.originflagship.DynamicIslandGlassHook { *; }
-keepclassmembers class com.lyfofashu05.originflagship.DynamicIslandGlassHook { *; }

# Keep Xposed entry points from R8 shrinking/obfuscation
-keepclassmembers class * implements de.robv.android.xposed.IXposedHookLoadPackage {
    public <init>();
    public void handleLoadPackage(de.robv.android.xposed.callbacks.XC_LoadPackage$LoadPackageParam);
}
-keep class com.lyfofashu05.originflagship.LockscreenShortcutGlassHook { *; }

# Keep Xposed entrypoints and hooks intact under R8
-keep class com.lyfofashu05.originflagship.LauncherRecentsFlagshipHook { *; }
-keep class com.lyfofashu05.originflagship.LockscreenShortcutGlassHook { *; }
-keep class * implements de.robv.android.xposed.IXposedHookLoadPackage { *; }
-keepclassmembers class com.lyfofashu05.originflagship.** { *; }
-dontwarn de.robv.android.xposed.**
-keep class com.lyfofashu05.originflagship.ModuleStatus { *; }
-keep class com.lyfofashu05.originflagship.ModuleStatus { *; }
-keep class com.lyfofashu05.originflagship.FlagshipPrefs { *; }
-keep class com.lyfofashu05.originflagship.RendererTuner { *; }
-keep class com.lyfofashu05.originflagship.RendererTuner$* { *; }
-keep class com.lyfofashu05.originflagship.*Hook { *; }
