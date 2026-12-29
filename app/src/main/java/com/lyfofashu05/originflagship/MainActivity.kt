package com.lyfofashu05.originflagship

import android.content.Context
import android.graphics.RuntimeShader
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            OriginFlagshipGlassTheme {
                OriginFlagshipScreen()
            }
        }
    }
}

@Composable
fun OriginFlagshipGlassTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

data class PrimaryModuleItem(
    val key: String,
    val title: String,
    val tag: String,
    val icon: ImageVector,
    val accentColor: Color
)

private data class GateToggleItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val defaultValue: Boolean
)

private data class TargetToggleItem(
    val key: String,
    val label: String
)

private data class PresetOption(
    val id: String,
    val label: String,
    val accent: Color
)

// AGSL ambient liquid-glass mesh backdrop behind the grid so cards refract live luminous gradients
private const val AMBIENT_MESH_AGSL = """
uniform float2 uSize;
uniform float uIsDark;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uSize, float2(1.0));
    float d1 = length(uv - float2(0.18, 0.15));
    float d2 = length(uv - float2(0.85, 0.35));
    float d3 = length(uv - float2(0.30, 0.82));

    half3 base = uIsDark > 0.5 ? half3(0.05, 0.07, 0.11) : half3(0.91, 0.95, 0.99);
    half3 c1   = uIsDark > 0.5 ? half3(0.08, 0.24, 0.48) : half3(0.62, 0.82, 1.00);
    half3 c2   = uIsDark > 0.5 ? half3(0.14, 0.32, 0.42) : half3(0.72, 0.92, 0.96);
    half3 c3   = uIsDark > 0.5 ? half3(0.18, 0.16, 0.38) : half3(0.80, 0.84, 0.99);

    half3 col = base;
    col = mix(col, c1, smoothstep(0.75, 0.0, d1) * 0.65);
    col = mix(col, c2, smoothstep(0.70, 0.0, d2) * 0.55);
    col = mix(col, c3, smoothstep(0.75, 0.0, d3) * 0.50);
    return half4(col, 1.0);
}
"""

private fun restartHookedProcesses(context: Context) {
    try {
        FlagshipPrefs.mirrorNow(context)
        Runtime.getRuntime().exec(
            arrayOf(
                "su", "-c",
                "killall com.android.systemui 2>/dev/null || true; am force-stop com.vivo.systemuiplugin 2>/dev/null || true; am force-stop com.android.launcher3 2>/dev/null || true; am force-stop com.bbk.launcher2 2>/dev/null || true"
            )
        )
        Toast.makeText(context, "Applying hooks & reloading SystemUI...", Toast.LENGTH_SHORT).show()
    } catch (t: Throwable) {
        Toast.makeText(context, "Root restart failed: ${t.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun qualityLabel(level: Int): String = when (level) {
    0 -> "0 · Minimal"
    1 -> "1 · Low"
    2 -> "2 · Balanced"
    3 -> "3 · High"
    else -> "4 · Ultra"
}

private fun presetLabel(id: String): String = when (id) {
    FlagshipPrefs.PRESET_ULTRA_SMOOTH -> "ULTRA SMOOTH"
    FlagshipPrefs.PRESET_BALANCED -> "BALANCED"
    FlagshipPrefs.PRESET_SMOOTH_GLASS -> "SMOOTH GLASS"
    FlagshipPrefs.PRESET_FLAGSHIP -> "FLAGSHIP"
    else -> "CUSTOM"
}

private fun readGateDiagnostics(context: Context): Pair<String, String> {
    return try {
        val summary = Settings.Global.getString(context.contentResolver, RendererTuner.KEY_GATE_SUMMARY)
            ?: "Waiting for SystemUI hook report..."
        val report = Settings.Global.getString(context.contentResolver, RendererTuner.KEY_GATE_REPORT)
            ?: "No gate hits recorded yet. Apply hooks and interact with QS, Recents, or Lockscreen."
        summary to report
    } catch (t: Throwable) {
        "Unable to read Settings.Global" to (t.message ?: "Unknown error")
    }
}

private fun probeDeviceBlurProps(): String {
    return try {
        val cmd = arrayOf(
            "sh", "-c",
            "getprop | grep -iE 'blur|vivo_blur|sfblurcache|window_blur_extension|tierlevel|product.series|lowram|spacesystem|dynamic_blur|static_blur|blurnoise|blurs_are_expensive' | sort; echo '---SF---'; dumpsys SurfaceFlinger 2>/dev/null | grep -iE 'RE GLES|RE Vulkan|GLES:|blur|supports_background' | head -n 16"
        )
        val proc = Runtime.getRuntime().exec(cmd)
        val out = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
        proc.waitFor()
        if (out.isBlank()) "No readable blur props (try granting root or run tools/inspect_vivo_blur_gates.sh via adb)." else out.trim()
    } catch (t: Throwable) {
        "Probe failed: ${t.message}"
    }
}

@Composable
fun OriginFlagshipScreen() {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val prefs = remember { FlagshipPrefs.getAppPrefs(context) }
    val isActive = remember { ModuleStatus.isModuleActive() }

    val modules = remember {
        listOf(
            PrimaryModuleItem(
                key = FlagshipPrefs.BASE_MASTER,
                title = "Flagship Base",
                tag = "SYSTEM & QS",
                icon = Icons.Rounded.AutoAwesome,
                accentColor = Color(0xFF2B7FFF)
            ),
            PrimaryModuleItem(
                key = FlagshipPrefs.BASE_ORIGIN_ISLAND,
                title = "Origin Island",
                tag = "DYNAMIC PILL",
                icon = Icons.Rounded.Adjust,
                accentColor = Color(0xFF00B4D8)
            ),
            PrimaryModuleItem(
                key = FlagshipPrefs.BASE_HEADSUP_GLASS,
                title = "Heads-Up Glass",
                tag = "BANNERS",
                icon = Icons.Rounded.NotificationsActive,
                accentColor = Color(0xFF5E60CE)
            ),
            PrimaryModuleItem(
                key = FlagshipPrefs.LS_CLOCK_WIDGETS_GLASS,
                title = "Lockscreen Glass",
                tag = "CLOCK & CARDS",
                icon = Icons.Rounded.Schedule,
                accentColor = Color(0xFF3A86FF)
            ),
            PrimaryModuleItem(
                key = FlagshipPrefs.LS_SHORTCUTS_GLASS,
                title = "Shortcuts Glass",
                tag = "LOCK QUICK",
                icon = Icons.Rounded.Bolt,
                accentColor = Color(0xFF0096C7)
            ),
            PrimaryModuleItem(
                key = FlagshipPrefs.LAUNCHER_FLAGSHIP,
                title = "Launcher Glass",
                tag = "DOCK & RECENTS",
                icon = Icons.Rounded.GridView,
                accentColor = Color(0xFF4361EE)
            )
        )
    }

    val toggleStates = remember {
        mutableStateMapOf<String, Boolean>().apply {
            modules.forEach { item ->
                put(item.key, prefs.getBoolean(item.key, true))
            }
        }
    }

    val enabledCount = toggleStates.values.count { it }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val shader = RuntimeShader(AMBIENT_MESH_AGSL).apply {
                        setFloatUniform("uSize", size.width, size.height)
                        setFloatUniform("uIsDark", if (isDark) 1f else 0f)
                    }
                    val brush = ShaderBrush(shader)
                    onDrawBehind { drawRect(brush) }
                } else {
                    val fallback = if (isDark) Color(0xFF0C1018) else Color(0xFFEAF2FA)
                    onDrawBehind { drawRect(fallback) }
                }
            }
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Matching Liquid Glass Hero Banner spanning both columns
            item(span = { GridItemSpan(2) }) {
                LiquidGlassHeroBanner(
                    isDark = isDark,
                    isActive = isActive,
                    enabledCount = enabledCount,
                    totalCount = modules.size,
                    onRestartSystemUi = { restartHookedProcesses(context) }
                )
            }

            // 2-Column Square Liquid Glass Cards (Flagship Base acts as Master Kill-Switch)
            val baseEnabled = toggleStates[FlagshipPrefs.BASE_MASTER] ?: true
            items(modules, key = { it.key }) { module ->
                val rawChecked = toggleStates[module.key] ?: true
                val effectiveChecked = if (module.key == FlagshipPrefs.BASE_MASTER) rawChecked else (baseEnabled && rawChecked)
                LiquidGlassModuleSquareCard(
                    module = module,
                    checked = effectiveChecked,
                    isDark = isDark,
                    onToggle = { newValue ->
                        if (module.key != FlagshipPrefs.BASE_MASTER && !baseEnabled && newValue) {
                            toggleStates[FlagshipPrefs.BASE_MASTER] = true
                            FlagshipPrefs.setEnabled(context, FlagshipPrefs.BASE_MASTER, true)
                        }
                        toggleStates[module.key] = newValue
                        FlagshipPrefs.setEnabled(context, module.key, newValue)
                    }
                )
            }

            // Native Blur Renderer Tuner Section
            item(span = { GridItemSpan(2) }) {
                RendererTunerSection(
                    isDark = isDark,
                    onApplyReload = { restartHookedProcesses(context) }
                )
            }

            // Live Gate Inspector & Device Props Probe Section
            item(span = { GridItemSpan(2) }) {
                GateInspectorSection(isDark = isDark)
            }
        }
    }
}

@Composable
private fun glassCardFill(isDark: Boolean): Brush = if (isDark) {
    Brush.linearGradient(listOf(Color(0x42182234), Color(0x28101724)))
} else {
    Brush.linearGradient(listOf(Color(0xB8FFFFFF), Color(0x78F0F7FF)))
}

@Composable
private fun glassRimBorder(isDark: Boolean): Brush = Brush.linearGradient(
    listOf(
        if (isDark) Color(0x70FFFFFF) else Color(0xE6FFFFFF),
        if (isDark) Color(0x18FFFFFF) else Color(0x45FFFFFF),
        if (isDark) Color(0x387CC6FF) else Color(0x90CBE4FF)
    )
)

@Composable
private fun RendererTunerSection(
    isDark: Boolean,
    onApplyReload: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { FlagshipPrefs.getAppPrefs(context) }
    val cardShape = RoundedCornerShape(30.dp)
    val accent = Color(0xFF2B7FFF)

    var preset by remember {
        mutableStateOf(prefs.getString(FlagshipPrefs.RENDERER_PRESET, FlagshipPrefs.PRESET_BALANCED) ?: FlagshipPrefs.PRESET_BALANCED)
    }
    var radiusScale by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.RENDERER_BLUR_RADIUS_SCALE, FlagshipPrefs.DEF_BLUR_RADIUS_SCALE))
    }
    var maxRadiusPx by remember {
        mutableIntStateOf(prefs.getInt(FlagshipPrefs.RENDERER_MAX_RADIUS_PX, FlagshipPrefs.DEF_MAX_RADIUS_PX))
    }
    var renderScale by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.RENDERER_RENDER_SCALE, FlagshipPrefs.DEF_RENDER_SCALE))
    }
    var fpsLimit by remember {
        mutableIntStateOf(prefs.getInt(FlagshipPrefs.RENDERER_FPS_LIMIT, FlagshipPrefs.DEF_FPS_LIMIT))
    }
    var qualityLevel by remember {
        mutableIntStateOf(prefs.getInt(FlagshipPrefs.RENDERER_QUALITY_LEVEL, FlagshipPrefs.DEF_QUALITY_LEVEL))
    }
    var materialAlphaCap by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.RENDERER_MATERIAL_ALPHA_CAP, FlagshipPrefs.DEF_MATERIAL_ALPHA_CAP))
    }
    var darkenCap by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.RENDERER_DARKEN_CAP, FlagshipPrefs.DEF_DARKEN_CAP))
    }

    // Advanced sliders
    var showAdvanced by remember { mutableStateOf(false) }
    var glassIntensity by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.RENDERER_GLASS_INTENSITY, FlagshipPrefs.DEF_GLASS_INTENSITY))
    }
    var rimIntensity by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.RENDERER_RIM_INTENSITY, FlagshipPrefs.DEF_RIM_INTENSITY))
    }
    var launcherCapPx by remember {
        mutableIntStateOf(prefs.getInt(FlagshipPrefs.RENDERER_LAUNCHER_CAP_PX, FlagshipPrefs.DEF_LAUNCHER_CAP_PX))
    }
    var systemUiCapPx by remember {
        mutableIntStateOf(prefs.getInt(FlagshipPrefs.RENDERER_SYSTEMUI_CAP_PX, FlagshipPrefs.DEF_SYSTEMUI_CAP_PX))
    }
    var headsUpRadiusPx by remember {
        mutableIntStateOf(prefs.getInt(FlagshipPrefs.RENDERER_HEADSUP_RADIUS_PX, FlagshipPrefs.DEF_HEADSUP_RADIUS_PX))
    }
    var shortcutSigma by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.RENDERER_SHORTCUT_BLUR_SIGMA, FlagshipPrefs.DEF_SHORTCUT_BLUR_SIGMA))
    }
    var deltaEpsilon by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.RENDERER_DELTA_EPSILON, FlagshipPrefs.DEF_DELTA_EPSILON))
    }
    var blurLevelMode by remember {
        mutableIntStateOf(prefs.getInt(FlagshipPrefs.RENDERER_BLUR_LEVEL_MODE, FlagshipPrefs.DEF_BLUR_LEVEL_MODE))
    }
    var lrFrameRateLevel by remember {
        mutableIntStateOf(prefs.getInt(FlagshipPrefs.RENDERER_LR_FRAME_RATE_LEVEL, FlagshipPrefs.DEF_LR_FRAME_RATE_LEVEL))
    }

    val gateItems = remember {
        listOf(
            GateToggleItem(FlagshipPrefs.RENDERER_STATIC_BLUR, "Static Recents & Drawer Blur", "Big smoothness boost (disables dynamic transition blur)", FlagshipPrefs.DEF_STATIC_BLUR),
            GateToggleItem(FlagshipPrefs.RENDERER_OPT_KAWASE, "Optimized Kawase (BlurGeometry)", "mOptimizedKawaseBlurEnabled in VivoBlurRender", FlagshipPrefs.DEF_OPT_KAWASE),
            GateToggleItem(FlagshipPrefs.RENDERER_DUAL_KAWASE, "Dual-Pass Kawase (HWUI)", "debug.hwui.vivo_blur_dualKawase (OFF = faster 1-pass)", FlagshipPrefs.DEF_DUAL_KAWASE),
            GateToggleItem(FlagshipPrefs.RENDERER_HWUI_BLUR_OPT, "HWUI Blur Opt", "debug.hwui.vivo_blur_opt in libhwui.so", FlagshipPrefs.DEF_HWUI_BLUR_OPT),
            GateToggleItem(FlagshipPrefs.RENDERER_DRAW_ON_UNDERLAY, "Draw Blur on HW Underlay", "debug.hwui.vivo_blur_draw_on_underlay", FlagshipPrefs.DEF_DRAW_ON_UNDERLAY),
            GateToggleItem(FlagshipPrefs.RENDERER_SF_BLUR_CACHE, "SF Blur Cache", "persist.debug.sfblurcache_supported in surfaceflinger", FlagshipPrefs.DEF_SF_BLUR_CACHE),
            GateToggleItem(FlagshipPrefs.RENDERER_WIN_BLUR_EXT, "SF Window Blur Extension", "debug.renderengine.window_blur_extension", FlagshipPrefs.DEF_WIN_BLUR_EXT),
            GateToggleItem(FlagshipPrefs.RENDERER_GPU_FREQ_BOOST, "Blur GPU Freq Boost", "Allow setSuppressedBlurGpuFreq(false) & GPU boost", FlagshipPrefs.DEF_GPU_FREQ_BOOST),
            GateToggleItem(FlagshipPrefs.RENDERER_FORCE_RECORDING, "Force LayerRecorder", "IVivoBlurRender.setForceRecording (keep OFF to save GPU)", FlagshipPrefs.DEF_FORCE_RECORDING),
            GateToggleItem(FlagshipPrefs.RENDERER_BLUR_NOISE, "Blur Noise / Dither Pass", "persist.sys.add_blurnoise_supported", FlagshipPrefs.DEF_BLUR_NOISE),
            GateToggleItem(FlagshipPrefs.RENDERER_GPU_BLUR, "GPU Blur Acceleration", "persist.blur.GPU.enable", FlagshipPrefs.DEF_GPU_BLUR),
            GateToggleItem(FlagshipPrefs.RENDERER_EXPENSIVE_GUARD, "SF Expensive Blur Guard", "Tells SurfaceFlinger blurs are heavy", FlagshipPrefs.DEF_EXPENSIVE_GUARD),
            GateToggleItem(FlagshipPrefs.RENDERER_FALLBACK_COLOR, "Window Fallback Color", "Draw flat tint if window blur skips", FlagshipPrefs.DEF_FALLBACK_COLOR),
            GateToggleItem(FlagshipPrefs.RENDERER_SHADER_BOOST, "Shader Uniform Boost Hook", "Hook RuntimeShader.setFloatUniform (Lockscreen)", FlagshipPrefs.DEF_SHADER_BOOST),
            GateToggleItem(FlagshipPrefs.RENDERER_TUNE_SYSTEMUI, "Tune SystemUI / QS Funnel", "Apply native blur caps in Control Center & Shade", FlagshipPrefs.DEF_TUNE_SYSTEMUI),
            GateToggleItem(FlagshipPrefs.RENDERER_OPT_ALGORITHM, "Optimized Blur Algorithm", "Vivo optimized blur & skip below-view invalidate", FlagshipPrefs.DEF_OPT_ALGORITHM),
            GateToggleItem(FlagshipPrefs.RENDERER_DELTA_SKIP, "Skip Micro-Delta Updates", "Suppress tiny repeated blur radius IPC calls", FlagshipPrefs.DEF_DELTA_SKIP)
        )
    }

    val gateStates = remember {
        mutableStateMapOf<String, Boolean>().apply {
            gateItems.forEach { put(it.key, prefs.getBoolean(it.key, it.defaultValue)) }
        }
    }

    val targetItems = remember {
        listOf(
            TargetToggleItem(FlagshipPrefs.RENDERER_TARGET_VIEW, "View"),
            TargetToggleItem(FlagshipPrefs.RENDERER_TARGET_RENDERNODE, "RenderNode"),
            TargetToggleItem(FlagshipPrefs.RENDERER_TARGET_SURFACECONTROL, "SurfaceControl"),
            TargetToggleItem(FlagshipPrefs.RENDERER_TARGET_WINDOW, "Window"),
            TargetToggleItem(FlagshipPrefs.RENDERER_TARGET_RENDEREFFECT, "RenderEffect"),
            TargetToggleItem(FlagshipPrefs.RENDERER_TARGET_IVIVOBLUR, "IVivoBlur")
        )
    }

    val targetStates = remember {
        mutableStateMapOf<String, Boolean>().apply {
            targetItems.forEach { put(it.key, prefs.getBoolean(it.key, true)) }
        }
    }

    val presets = remember {
        listOf(
            PresetOption(FlagshipPrefs.PRESET_ULTRA_SMOOTH, "Ultra Smooth", Color(0xFF10B981)),
            PresetOption(FlagshipPrefs.PRESET_BALANCED, "Balanced", Color(0xFF2B7FFF)),
            PresetOption(FlagshipPrefs.PRESET_SMOOTH_GLASS, "Smooth Glass", Color(0xFF00B4D8)),
            PresetOption(FlagshipPrefs.PRESET_FLAGSHIP, "Flagship", Color(0xFF5E60CE))
        )
    }

    fun applyPreset(id: String) {
        val map = RendererTuner.buildPresetMap(id)
        FlagshipPrefs.commitAndMirror(context, map)
        preset = id
        radiusScale = (map[FlagshipPrefs.RENDERER_BLUR_RADIUS_SCALE] as? Float) ?: radiusScale
        maxRadiusPx = (map[FlagshipPrefs.RENDERER_MAX_RADIUS_PX] as? Int) ?: maxRadiusPx
        renderScale = (map[FlagshipPrefs.RENDERER_RENDER_SCALE] as? Float) ?: renderScale
        fpsLimit = (map[FlagshipPrefs.RENDERER_FPS_LIMIT] as? Int) ?: fpsLimit
        qualityLevel = (map[FlagshipPrefs.RENDERER_QUALITY_LEVEL] as? Int) ?: qualityLevel
        materialAlphaCap = (map[FlagshipPrefs.RENDERER_MATERIAL_ALPHA_CAP] as? Float) ?: materialAlphaCap
        darkenCap = (map[FlagshipPrefs.RENDERER_DARKEN_CAP] as? Float) ?: darkenCap
        glassIntensity = (map[FlagshipPrefs.RENDERER_GLASS_INTENSITY] as? Float) ?: glassIntensity
        rimIntensity = (map[FlagshipPrefs.RENDERER_RIM_INTENSITY] as? Float) ?: rimIntensity
        launcherCapPx = (map[FlagshipPrefs.RENDERER_LAUNCHER_CAP_PX] as? Int) ?: launcherCapPx
        systemUiCapPx = (map[FlagshipPrefs.RENDERER_SYSTEMUI_CAP_PX] as? Int) ?: systemUiCapPx
        headsUpRadiusPx = (map[FlagshipPrefs.RENDERER_HEADSUP_RADIUS_PX] as? Int) ?: headsUpRadiusPx
        shortcutSigma = (map[FlagshipPrefs.RENDERER_SHORTCUT_BLUR_SIGMA] as? Float) ?: shortcutSigma
        deltaEpsilon = (map[FlagshipPrefs.RENDERER_DELTA_EPSILON] as? Float) ?: deltaEpsilon
        blurLevelMode = (map[FlagshipPrefs.RENDERER_BLUR_LEVEL_MODE] as? Int) ?: blurLevelMode
        lrFrameRateLevel = (map[FlagshipPrefs.RENDERER_LR_FRAME_RATE_LEVEL] as? Int) ?: lrFrameRateLevel
        gateItems.forEach { gate ->
            (map[gate.key] as? Boolean)?.let { gateStates[gate.key] = it }
        }
        targetItems.forEach { target ->
            (map[target.key] as? Boolean)?.let { targetStates[target.key] = it }
        }
        Toast.makeText(context, "Preset applied: ${presetLabel(id)}", Toast.LENGTH_SHORT).show()
    }

    fun markCustomAndSync(key: String, value: Any) {
        preset = FlagshipPrefs.PRESET_CUSTOM
        val batch = HashMap<String, Any>()
        batch[FlagshipPrefs.RENDERER_PRESET] = FlagshipPrefs.PRESET_CUSTOM
        batch[key] = value
        FlagshipPrefs.commitAndMirror(context, batch)
    }

    val titleColor = if (isDark) Color.White else Color(0xFF0D1B2A)
    val subColor = if (isDark) Color(0xB3DCE8F8) else Color(0xFF415A77)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(glassCardFill(isDark))
            .border(width = 1.25.dp, brush = glassRimBorder(isDark), shape = cardShape)
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(listOf(Color(0xFF00B4D8), Color(0xFF2B7FFF)))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Renderer Tuner",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = titleColor
                        )
                        Text(
                            text = "Tune Vivo Native Blur Gates Live",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = subColor
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = presetLabel(preset),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                }
            }

            // Preset Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { option ->
                    val selected = preset == option.id
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (selected) option.accent.copy(alpha = if (isDark) 0.34f else 0.18f)
                                else if (isDark) Color(0x20FFFFFF) else Color(0x66FFFFFF)
                            )
                            .border(
                                1.dp,
                                if (selected) option.accent else if (isDark) Color(0x33FFFFFF) else Color(0xAAFFFFFF),
                                CircleShape
                            )
                            .clickable { applyPreset(option.id) }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = option.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) option.accent else titleColor
                        )
                    }
                }
            }

            HorizontalDivider(color = if (isDark) Color(0x1FFFFFFF) else Color(0x1A0F172A))

            if (gateStates[FlagshipPrefs.RENDERER_TUNE_SYSTEMUI] == false) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x33F59E0B))
                        .border(1.dp, Color(0x88F59E0B), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SystemUI tuning is OFF — sliders won't affect Control Center/Shade.",
                        fontSize = 11.sp,
                        color = if (isDark) Color(0xFFFDE68A) else Color(0xFF92400E),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFFF59E0B))
                            .clickable {
                                gateStates[FlagshipPrefs.RENDERER_TUNE_SYSTEMUI] = true
                                markCustomAndSync(FlagshipPrefs.RENDERER_TUNE_SYSTEMUI, true)
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Enable",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.Black
                        )
                    }
                }
            }

            // Primary Sliders
            TunerSliderRow(
                label = "Blur Radius Scale",
                valueText = "${(radiusScale * 100f).roundToInt()}%",
                value = radiusScale,
                range = 0f..1f,
                accent = accent,
                isDark = isDark,
                onValueChange = { radiusScale = it },
                onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_BLUR_RADIUS_SCALE, radiusScale) }
            )

            TunerSliderRow(
                label = "Max Blur Radius Cap",
                valueText = if (maxRadiusPx == 0) "OFF (0 px)" else "$maxRadiusPx px",
                value = maxRadiusPx.toFloat(),
                range = 0f..120f,
                steps = 23,
                accent = accent,
                isDark = isDark,
                onValueChange = { maxRadiusPx = it.roundToInt() },
                onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_MAX_RADIUS_PX, maxRadiusPx) }
            )

            TunerSliderRow(
                label = "Render Scale (Resolution)",
                valueText = "${(renderScale * 100f).roundToInt()}%",
                value = renderScale,
                range = 0.05f..1f,
                accent = Color(0xFF00B4D8),
                isDark = isDark,
                onValueChange = { renderScale = it },
                onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_RENDER_SCALE, renderScale) }
            )

            TunerSliderRow(
                label = "Update Rate Limit",
                valueText = if (fpsLimit == 0) "Unlimited" else "$fpsLimit Hz",
                value = fpsLimit.toFloat(),
                range = 0f..120f,
                steps = 7,
                accent = Color(0xFF10B981),
                isDark = isDark,
                onValueChange = {
                    val snapped = when {
                        it < 8f -> 0
                        it < 22f -> 15
                        it < 27f -> 24
                        it < 38f -> 30
                        it < 53f -> 45
                        it < 75f -> 60
                        it < 105f -> 90
                        else -> 120
                    }
                    fpsLimit = snapped
                },
                onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_FPS_LIMIT, fpsLimit) }
            )

            TunerSliderRow(
                label = "Quality / Pass Level",
                valueText = qualityLabel(qualityLevel),
                value = qualityLevel.toFloat(),
                range = 0f..4f,
                steps = 3,
                accent = Color(0xFF5E60CE),
                isDark = isDark,
                onValueChange = { qualityLevel = it.roundToInt().coerceIn(0, 4) },
                onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_QUALITY_LEVEL, qualityLevel) }
            )

            TunerSliderRow(
                label = "Material Alpha Cap",
                valueText = "${(materialAlphaCap * 100f).roundToInt()}%",
                value = materialAlphaCap,
                range = 0f..1f,
                accent = accent,
                isDark = isDark,
                onValueChange = { materialAlphaCap = it },
                onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_MATERIAL_ALPHA_CAP, materialAlphaCap) }
            )

            TunerSliderRow(
                label = "Darken / Gray Overlay",
                valueText = "${(darkenCap * 100f).roundToInt()}%",
                value = darkenCap,
                range = 0f..1f,
                accent = Color(0xFF64748B),
                isDark = isDark,
                onValueChange = { darkenCap = it },
                onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_DARKEN_CAP, darkenCap) }
            )

            // Verified Vivo mBlurLevel / chooseBlurIteration Mode Chips
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "VIVO BLUR LEVEL (mBlurLevel)",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    color = subColor
                )
                val levelModes = listOf(
                    -1 to "Stock",
                    8 to "0.10x Mosaic",
                    0 to "0.125x Kawase",
                    12 to "0.50x Gaussian"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    levelModes.forEach { (modeVal, label) ->
                        val selected = blurLevelMode == modeVal
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (selected) accent.copy(alpha = if (isDark) 0.34f else 0.18f)
                                    else if (isDark) Color(0x20FFFFFF) else Color(0x66FFFFFF)
                                )
                                .border(
                                    1.dp,
                                    if (selected) accent else if (isDark) Color(0x33FFFFFF) else Color(0xAAFFFFFF),
                                    CircleShape
                                )
                                .clickable {
                                    blurLevelMode = modeVal
                                    markCustomAndSync(FlagshipPrefs.RENDERER_BLUR_LEVEL_MODE, modeVal)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) accent else titleColor
                            )
                        }
                    }
                }
            }

            TunerSliderRow(
                label = "LayerRecorder FPS Level",
                valueText = when (lrFrameRateLevel) {
                    -1 -> "Stock"
                    0 -> "0 · Uncapped"
                    1 -> "1 · High"
                    2 -> "2 · Throttled"
                    else -> "3 · Lowest"
                },
                value = lrFrameRateLevel.toFloat(),
                range = -1f..3f,
                steps = 3,
                accent = Color(0xFF10B981),
                isDark = isDark,
                onValueChange = { lrFrameRateLevel = it.roundToInt().coerceIn(-1, 3) },
                onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_LR_FRAME_RATE_LEVEL, lrFrameRateLevel) }
            )

            // Expandable Advanced Section
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isDark) Color(0x1CFFFFFF) else Color(0x55FFFFFF))
                    .clickable { showAdvanced = !showAdvanced }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Advanced & Per-Target Gates",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor
                )
                Icon(
                    imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = titleColor
                )
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TunerSliderRow(
                        label = "Glass Effect Intensity",
                        valueText = "${(glassIntensity * 100f).roundToInt()}%",
                        value = glassIntensity,
                        range = 0f..2f,
                        accent = Color(0xFF3A86FF),
                        isDark = isDark,
                        onValueChange = { glassIntensity = it },
                        onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_GLASS_INTENSITY, glassIntensity) }
                    )

                    TunerSliderRow(
                        label = "Rim Light Intensity",
                        valueText = "${(rimIntensity * 100f).roundToInt()}%",
                        value = rimIntensity,
                        range = 0f..2f,
                        accent = Color(0xFF0096C7),
                        isDark = isDark,
                        onValueChange = { rimIntensity = it },
                        onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_RIM_INTENSITY, rimIntensity) }
                    )

                    TunerSliderRow(
                        label = "Launcher & Recents Cap",
                        valueText = "$launcherCapPx px",
                        value = launcherCapPx.toFloat(),
                        range = 0f..80f,
                        steps = 15,
                        accent = Color(0xFF4361EE),
                        isDark = isDark,
                        onValueChange = { launcherCapPx = it.roundToInt() },
                        onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_LAUNCHER_CAP_PX, launcherCapPx) }
                    )

                    TunerSliderRow(
                        label = "SystemUI & QS Cap",
                        valueText = "$systemUiCapPx px",
                        value = systemUiCapPx.toFloat(),
                        range = 0f..100f,
                        steps = 19,
                        accent = accent,
                        isDark = isDark,
                        onValueChange = { systemUiCapPx = it.roundToInt() },
                        onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_SYSTEMUI_CAP_PX, systemUiCapPx) }
                    )

                    TunerSliderRow(
                        label = "Heads-Up Banner Radius",
                        valueText = "$headsUpRadiusPx px",
                        value = headsUpRadiusPx.toFloat(),
                        range = 0f..80f,
                        steps = 15,
                        accent = Color(0xFF5E60CE),
                        isDark = isDark,
                        onValueChange = { headsUpRadiusPx = it.roundToInt() },
                        onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_HEADSUP_RADIUS_PX, headsUpRadiusPx) }
                    )

                    TunerSliderRow(
                        label = "Lockscreen Shortcut Blur",
                        valueText = String.format(Locale.US, "%.1f σ", shortcutSigma),
                        value = shortcutSigma,
                        range = 0f..16f,
                        accent = Color(0xFF0096C7),
                        isDark = isDark,
                        onValueChange = { shortcutSigma = it },
                        onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_SHORTCUT_BLUR_SIGMA, shortcutSigma) }
                    )

                    TunerSliderRow(
                        label = "Delta Skip Threshold",
                        valueText = String.format(Locale.US, "%.1f px", deltaEpsilon),
                        value = deltaEpsilon,
                        range = 0f..6f,
                        accent = Color(0xFF10B981),
                        isDark = isDark,
                        onValueChange = { deltaEpsilon = it },
                        onFinished = { markCustomAndSync(FlagshipPrefs.RENDERER_DELTA_EPSILON, deltaEpsilon) }
                    )

                    HorizontalDivider(color = if (isDark) Color(0x1FFFFFFF) else Color(0x1A0F172A))

                    Text(
                        text = "FEATURE GATES",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = subColor
                    )

                    gateItems.forEach { item ->
                        val checked = gateStates[item.key] ?: item.defaultValue
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val next = !checked
                                    gateStates[item.key] = next
                                    markCustomAndSync(item.key, next)
                                }
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = item.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = titleColor
                                )
                                Text(
                                    text = item.subtitle,
                                    fontSize = 11.sp,
                                    color = subColor,
                                    lineHeight = 14.sp
                                )
                            }
                            KyantLiquidGlassToggle(
                                checked = checked,
                                accentColor = accent,
                                isDark = isDark,
                                onCheckedChange = { next ->
                                    gateStates[item.key] = next
                                    markCustomAndSync(item.key, next)
                                }
                            )
                        }
                    }

                    HorizontalDivider(color = if (isDark) Color(0x1FFFFFFF) else Color(0x1A0F172A))

                    Text(
                        text = "NATIVE BLUR TARGETS (TAP TO MUTE)",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = subColor
                    )

                    // 2-column chip rows for the 6 targets
                    targetItems.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { target ->
                                val enabled = targetStates[target.key] ?: true
                                val chipAccent = if (enabled) Color(0xFF10B981) else Color(0xFFEF4444)
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(chipAccent.copy(alpha = if (isDark) 0.20f else 0.12f))
                                        .border(1.dp, chipAccent.copy(alpha = 0.50f), RoundedCornerShape(14.dp))
                                        .clickable {
                                            val next = !enabled
                                            targetStates[target.key] = next
                                            markCustomAndSync(target.key, next)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = target.label,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = titleColor
                                    )
                                    Text(
                                        text = if (enabled) "ON" else "OFF",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = chipAccent
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (isDark) Color(0x22FFFFFF) else Color(0x88FFFFFF))
                        .border(1.dp, if (isDark) Color(0x44FFFFFF) else Color(0xFFFFFFFF), CircleShape)
                        .clickable { applyPreset(FlagshipPrefs.PRESET_BALANCED) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Reset",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = titleColor
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1.4f)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(Color(0xFF2B7FFF), Color(0xFF00B4D8)))
                        )
                        .clickable { onApplyReload() }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Apply & Reload",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            Text(
                text = "Sliders sync live (~1s). Tap Apply after toggling Static/Noise/GPU gates.",
                fontSize = 11.sp,
                color = subColor
            )
        }
    }
}

@Composable
private fun TunerSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    isDark: Boolean,
    steps: Int = 0,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit
) {
    val titleColor = if (isDark) Color.White else Color(0xFF0D1B2A)
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = titleColor
            )
            Text(
                text = valueText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = accent
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = accent,
                inactiveTrackColor = if (isDark) Color(0x33FFFFFF) else Color(0x4464748B)
            )
        )
    }
}

@Composable
private fun GateInspectorSection(isDark: Boolean) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val cardShape = RoundedCornerShape(30.dp)
    val titleColor = if (isDark) Color.White else Color(0xFF0D1B2A)
    val subColor = if (isDark) Color(0xB3DCE8F8) else Color(0xFF415A77)

    var expanded by remember { mutableStateOf(false) }
    var gateSummary by remember { mutableStateOf("Tap Refresh to read live renderer gates") }
    var gateReport by remember { mutableStateOf("") }
    var propsReport by remember { mutableStateOf("") }

    LaunchedEffect(expanded) {
        if (expanded && gateReport.isEmpty()) {
            val pair = readGateDiagnostics(context)
            gateSummary = pair.first
            gateReport = pair.second
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(glassCardFill(isDark))
            .border(width = 1.25.dp, brush = glassRimBorder(isDark), shape = cardShape)
            .padding(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BugReport,
                        contentDescription = null,
                        tint = Color(0xFF00B4D8),
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Gate Inspector",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = titleColor
                        )
                        Text(
                            text = gateSummary,
                            fontSize = 11.sp,
                            color = subColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = titleColor
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SmallGlassButton("Refresh", isDark, Modifier.weight(1f)) {
                            val pair = readGateDiagnostics(context)
                            gateSummary = pair.first
                            gateReport = pair.second
                        }
                        SmallGlassButton("Probe Props", isDark, Modifier.weight(1f)) {
                            propsReport = "Probing device blur properties..."
                            Thread {
                                val out = probeDeviceBlurProps()
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    propsReport = out
                                }
                            }.start()
                        }
                        SmallGlassButton("Copy", isDark, Modifier.weight(0.8f)) {
                            val combined = buildString {
                                appendLine(gateSummary)
                                appendLine(gateReport)
                                if (propsReport.isNotBlank()) {
                                    appendLine("\n--- DEVICE PROPS ---")
                                    appendLine(propsReport)
                                }
                            }
                            clipboard.setText(AnnotatedString(combined))
                            Toast.makeText(context, "Gate report copied", Toast.LENGTH_SHORT).show()
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isDark) Color(0x55060B14) else Color(0xAAFFFFFF))
                            .border(1.dp, if (isDark) Color(0x28FFFFFF) else Color(0x330F172A), RoundedCornerShape(14.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = buildString {
                                append(gateReport.ifBlank { "No report yet." })
                                if (propsReport.isNotBlank()) {
                                    append("\n\n--- DEVICE BLUR PROPS ---\n")
                                    append(propsReport)
                                }
                            },
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 14.sp,
                            color = if (isDark) Color(0xFFD6E4FF) else Color(0xFF1E293B)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallGlassButton(
    label: String,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (isDark) Color(0x28FFFFFF) else Color(0xCCFFFFFF))
            .border(1.dp, if (isDark) Color(0x44FFFFFF) else Color(0xFFFFFFFF), CircleShape)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = if (isDark) Color.White else Color(0xFF0D1B2A)
        )
    }
}

@Composable
private fun LiquidGlassHeroBanner(
    isDark: Boolean,
    isActive: Boolean,
    enabledCount: Int,
    totalCount: Int,
    onRestartSystemUi: () -> Unit
) {
    val cardShape = RoundedCornerShape(30.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(glassCardFill(isDark))
            .border(width = 1.25.dp, brush = glassRimBorder(isDark), shape = cardShape)
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF2B7FFF), Color(0xFF00B4D8))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BlurOn,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    Column {
                        Text(
                            text = "Origin Flagship",
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) Color.White else Color(0xFF0D1B2A)
                        )
                        Text(
                            text = "Liquid Glass Hook Engine",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isDark) Color(0xB3DCE8F8) else Color(0xFF415A77)
                        )
                    }
                }

                // Status Pill
                val statusColor = if (isActive) Color(0xFF10B981) else Color(0xFFEF4444)
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(statusColor.copy(alpha = 0.16f))
                        .border(1.dp, statusColor.copy(alpha = 0.45f), CircleShape)
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = if (isActive) "ACTIVE" else "INACTIVE",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$enabledCount of $totalCount Modules Enabled",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isDark) Color(0xCCE2EEFF) else Color(0xFF1B263B)
                )

                // Glass Apply / Reload Button
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (isDark) Color(0x33FFFFFF) else Color(0xCCFFFFFF)
                        )
                        .border(
                            1.dp,
                            if (isDark) Color(0x55FFFFFF) else Color(0xFFFFFFFF),
                            CircleShape
                        )
                        .clickable(onClick = onRestartSystemUi)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = if (isDark) Color.White else Color(0xFF0D1B2A),
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Apply",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) Color.White else Color(0xFF0D1B2A)
                    )
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassModuleSquareCard(
    module: PrimaryModuleItem,
    checked: Boolean,
    isDark: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val cardShape = RoundedCornerShape(28.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val cardScale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
        label = "cardScale"
    )

    val cardFill = if (isDark) {
        if (checked) {
            Brush.linearGradient(listOf(Color(0x481E2B42), Color(0x2A121B2B)))
        } else {
            Brush.linearGradient(listOf(Color(0x2E141B29), Color(0x1E0D121C)))
        }
    } else {
        if (checked) {
            Brush.linearGradient(listOf(Color(0xC8FFFFFF), Color(0x88F2F8FF)))
        } else {
            Brush.linearGradient(listOf(Color(0x88FFFFFF), Color(0x58EBF2FA)))
        }
    }

    val rimBrush = Brush.linearGradient(
        listOf(
            if (isDark) Color(0x75FFFFFF) else Color(0xF2FFFFFF),
            if (isDark) Color(0x18FFFFFF) else Color(0x40FFFFFF),
            if (checked) module.accentColor.copy(alpha = 0.55f) else Color(0x25FFFFFF)
        )
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .scale(cardScale)
            .clip(cardShape)
            .background(cardFill)
            .border(width = 1.25.dp, brush = rimBrush, shape = cardShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) { onToggle(!checked) }
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (checked) module.accentColor.copy(alpha = if (isDark) 0.28f else 0.16f)
                            else (if (isDark) Color(0x22FFFFFF) else Color(0x55DCE6F2))
                        )
                        .border(
                            1.dp,
                            if (checked) module.accentColor.copy(alpha = 0.55f)
                            else (if (isDark) Color(0x26FFFFFF) else Color(0x99FFFFFF)),
                            RoundedCornerShape(14.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = module.icon,
                        contentDescription = null,
                        tint = if (checked) module.accentColor else (if (isDark) Color(0x99CBD5E1) else Color(0xFF64748B)),
                        modifier = Modifier.size(22.dp)
                    )
                }

                KyantLiquidGlassToggle(
                    checked = checked,
                    accentColor = module.accentColor,
                    isDark = isDark,
                    onCheckedChange = onToggle
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = module.tag,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    color = if (checked) module.accentColor else (if (isDark) Color(0x8894A3B8) else Color(0xFF64748B))
                )
                Text(
                    text = module.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 20.sp,
                    color = if (isDark) Color.White else Color(0xFF0F172A)
                )
            }
        }
    }
}

/**
 * Kyant0-inspired Liquid Glass Capsule Switch:
 * - Spring-animated glass droplet thumb with internal specular meniscus & rim highlight
 * - Translucent track with refractive edge border
 */
@Composable
private fun KyantLiquidGlassToggle(
    checked: Boolean,
    accentColor: Color,
    isDark: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val thumbProgress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "kyantToggleProgress"
    )
    val thumbScale by animateFloatAsState(
        targetValue = if (checked) 1.06f else 0.94f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "kyantThumbScale"
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) {
            accentColor.copy(alpha = if (isDark) 0.72f else 0.85f)
        } else {
            if (isDark) Color(0x33FFFFFF) else Color(0x66CBD5E1)
        },
        label = "kyantTrackColor"
    )

    Box(
        modifier = Modifier
            .width(52.dp)
            .height(30.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onCheckedChange(!checked) }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val r = h * 0.5f

            drawRoundRect(
                color = trackColor,
                size = size,
                cornerRadius = CornerRadius(r, r)
            )

            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (isDark) 0.42f else 0.85f),
                        Color.White.copy(alpha = 0.10f)
                    )
                ),
                size = size,
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = 1.2.dp.toPx())
            )

            val pad = 3.2.dp.toPx()
            val baseThumbR = (h - pad * 2f) * 0.5f
            val thumbR = baseThumbR * thumbScale
            val minX = pad + baseThumbR
            val maxX = w - pad - baseThumbR
            val cx = minX + (maxX - minX) * thumbProgress
            val cy = h * 0.5f

            drawCircle(
                color = Color.Black.copy(alpha = 0.18f),
                radius = thumbR,
                center = Offset(cx, cy + 1.2.dp.toPx())
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.96f),
                        Color(0xFFF1F7FF).copy(alpha = 0.86f),
                        Color(0xFFDCEBFF).copy(alpha = 0.78f)
                    ),
                    center = Offset(cx - thumbR * 0.25f, cy - thumbR * 0.25f),
                    radius = thumbR * 1.35f
                ),
                radius = thumbR,
                center = Offset(cx, cy)
            )

            drawCircle(
                brush = Brush.linearGradient(
                    listOf(
                        Color.White,
                        Color.White.copy(alpha = 0.0f)
                    ),
                    start = Offset(cx - thumbR, cy - thumbR),
                    end = Offset(cx + thumbR * 0.4f, cy + thumbR * 0.4f)
                ),
                radius = thumbR - 0.6.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 1.3.dp.toPx())
            )
        }
    }
}
