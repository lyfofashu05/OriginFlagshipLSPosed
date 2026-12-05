-keep class com.lyfofashu05.originflagship.OriginFlagshipHook { *; }
-keep class com.lyfofashu05.originflagship.MainActivity { *; }
-dontwarn de.robv.android.xposed.**

-keep class com.lyfofashu05.originflagship.LockscreenGlassHook { *; }

-keep class com.lyfofashu05.originflagship.HeadsUpPopupHook { *; }

# Keep all Xposed entry classes from being stripped/renamed by R8
-keep class * implements de.robv.android.xposed.IXposedHookLoadPackage { *; }
-keep class com.lyfofashu05.originflagship.FlagshipWallpaperHook { *; }

# OriginFlagship ThirdClockFontHook (do not obfuscate)
-keep class com.lyfofashu05.originflagship.ThirdClockFontHook { *; }
-keep class com.lyfofashu05.originflagship.ThirdClockFontHook$* { *; }
