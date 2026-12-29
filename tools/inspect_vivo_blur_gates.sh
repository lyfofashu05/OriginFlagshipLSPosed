#!/usr/bin/env bash
# Read-only inspector for Vivo OriginOS native blur renderer gates.
# Run via `adb shell sh <script>` or inside Termux (`su -c sh tools/inspect_vivo_blur_gates.sh`).
set -u

echo "=== 1. Vivo / Android Blur System Properties ==="
getprop | grep -iE 'blur|tierlevel|product\.series|lowram|spacesystem|dynamic_blur|static_blur|blurnoise|blurs_are_expensive|graphics|vulkan|skiavk' | sort || true

echo ""
echo "=== 2. SurfaceFlinger Blur Support & Composition ==="
dumpsys SurfaceFlinger 2>/dev/null | grep -iE 'blur|supports_background|GLES|Vulkan|RenderEngine' | head -n 25 || true

echo ""
echo "=== 3. Active OriginFlagship Module Gate Report ==="
settings get global origin_flagship_gate_summary 2>/dev/null || echo "(no summary yet)"
echo "---"
settings get global origin_flagship_gate_report 2>/dev/null || echo "(no report yet)"

echo ""
echo "=== 4. Current Mirrored Tuner Prefs ==="
if [ -r /data/local/tmp/origin_flagship_prefs.properties ]; then
    cat /data/local/tmp/origin_flagship_prefs.properties
else
    echo "(/data/local/tmp/origin_flagship_prefs.properties not found or unreadable)"
fi

echo ""
echo "=== 5. Recent RendererTuner / Blur Hook Logs ==="
logcat -d -t 300 2>/dev/null | grep -iE 'RendererTuner|OriginFlagshipHook|OriginLauncherLiquidGlass|LockscreenGlassHook|HeadsUpPopupHook|OriginIslandGlass' | tail -n 30 || true
