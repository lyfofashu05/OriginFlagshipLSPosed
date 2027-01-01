package com.lyfofashu05.originflagship

import android.graphics.RuntimeShader
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
            }
        }
        setContent {
            OriginFlagshipExpressiveTheme {
                OriginFlagshipScreen()
            }
        }
    }
}

@Composable
fun OriginFlagshipExpressiveTheme(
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

private data class ClockPreset(
    val id: String,
    val label: String,
    val refraction: Float,
    val bevelDepth: Float,
    val dispersion: Float,
    val blur: Float,
    val rim: Float,
    val depthStrength: Float,
    val edgeSoft: Float,
    val tint: Float,
    val vibrance: Float,
    val gyro: Boolean,
    val depthEnabled: Boolean
)

private val CLOCK_PRESETS = listOf(
    ClockPreset(
        id = "crystal",
        label = "Crystal",
        refraction = 28f, bevelDepth = 24f, dispersion = 4.8f, blur = 0f,
        rim = 1.20f, depthStrength = 0.65f, edgeSoft = 2.0f, tint = 0.04f,
        vibrance = 1.28f, gyro = true, depthEnabled = true
    ),
    ClockPreset(
        id = "liquid",
        label = "Liquid",
        refraction = 34f, bevelDepth = 30f, dispersion = 6.2f, blur = 4.5f,
        rim = 1.45f, depthStrength = 0.78f, edgeSoft = 2.4f, tint = 0.07f,
        vibrance = 1.40f, gyro = true, depthEnabled = true
    ),
    ClockPreset(
        id = "frosted",
        label = "Frosted",
        refraction = 18f, bevelDepth = 18f, dispersion = 2.0f, blur = 18f,
        rim = 0.95f, depthStrength = 0.45f, edgeSoft = 3.2f, tint = 0.16f,
        vibrance = 1.18f, gyro = true, depthEnabled = true
    ),
    ClockPreset(
        id = "prism",
        label = "Prism",
        refraction = 42f, bevelDepth = 34f, dispersion = 10.5f, blur = 0f,
        rim = 1.75f, depthStrength = 0.85f, edgeSoft = 1.6f, tint = 0.03f,
        vibrance = 1.55f, gyro = true, depthEnabled = true
    )
)

// Living animated AGSL ambient liquid-glass mesh backdrop (lightweight single-pass)
private const val AMBIENT_MESH_AGSL = """
uniform float2 uSize;
uniform float uIsDark;
uniform float uPhase;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uSize, float2(1.0));
    float2 p1 = float2(0.18 + 0.06 * sin(uPhase), 0.14 + 0.05 * cos(uPhase * 0.8));
    float2 p2 = float2(0.84 - 0.07 * cos(uPhase * 0.7), 0.34 + 0.06 * sin(uPhase * 0.9));
    float2 p3 = float2(0.32 + 0.08 * sin(uPhase * 0.6), 0.82 - 0.05 * cos(uPhase));

    float d1 = length(uv - p1);
    float d2 = length(uv - p2);
    float d3 = length(uv - p3);

    half3 base = uIsDark > 0.5 ? half3(0.05, 0.06, 0.10) : half3(0.92, 0.95, 0.99);
    half3 c1   = uIsDark > 0.5 ? half3(0.10, 0.28, 0.56) : half3(0.62, 0.82, 1.00);
    half3 c2   = uIsDark > 0.5 ? half3(0.18, 0.20, 0.48) : half3(0.76, 0.80, 1.00);
    half3 c3   = uIsDark > 0.5 ? half3(0.06, 0.34, 0.44) : half3(0.68, 0.93, 0.95);

    half3 col = base;
    col = mix(col, c1, smoothstep(0.78, 0.0, d1) * 0.62);
    col = mix(col, c2, smoothstep(0.72, 0.0, d2) * 0.52);
    col = mix(col, c3, smoothstep(0.75, 0.0, d3) * 0.48);
    return half4(col, 1.0);
}
"""

@Composable
fun OriginFlagshipScreen() {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val prefs = remember { FlagshipPrefs.getAppPrefs(context) }
    val isActive = remember { ModuleStatus.isModuleActive() }

    val infiniteTransition = rememberInfiniteTransition(label = "bgMesh")
    val meshPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "meshPhase"
    )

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
                accentColor = Color(0xFF6366F1)
            ),
            PrimaryModuleItem(
                key = FlagshipPrefs.LS_CLOCK_WIDGETS_GLASS,
                title = "Lockscreen Glass",
                tag = "CLOCK & CARDS",
                icon = Icons.Rounded.Schedule,
                accentColor = Color(0xFF3B82F6)
            ),
            PrimaryModuleItem(
                key = FlagshipPrefs.LS_SHORTCUTS_GLASS,
                title = "Shortcuts Glass",
                tag = "LOCK QUICK",
                icon = Icons.Rounded.Bolt,
                accentColor = Color(0xFF0EA5E9)
            ),
            PrimaryModuleItem(
                key = FlagshipPrefs.LAUNCHER_FLAGSHIP,
                title = "Launcher Glass",
                tag = "DOCK & RECENTS",
                icon = Icons.Rounded.GridView,
                accentColor = Color(0xFF7C3AED)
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

    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }

    val enabledCount = toggleStates.values.count { it }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val shader = RuntimeShader(AMBIENT_MESH_AGSL)
                    shader.setFloatUniform("uSize", size.width, size.height)
                    shader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
                    val brush = ShaderBrush(shader)
                    onDrawBehind {
                        shader.setFloatUniform("uPhase", meshPhase)
                        drawRect(brush)
                    }
                } else {
                    val fallback = if (isDark) Color(0xFF0B0E17) else Color(0xFFEAF2FA)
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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(span = { GridItemSpan(2) }) {
                ExpressiveEntrance(visible = appeared, delayMs = 0) {
                    ExpressiveHeroBanner(
                        isDark = isDark,
                        isActive = isActive,
                        enabledCount = enabledCount,
                        totalCount = modules.size,
                        onRestartSystemUi = {
                            try {
                                Runtime.getRuntime().exec(
                                    arrayOf(
                                        "su", "-c",
                                        "am force-stop com.bbk.theme 2>/dev/null || true; " +
                                            "killall com.android.systemui 2>/dev/null || true; " +
                                            "am force-stop com.vivo.systemuiplugin 2>/dev/null || true; " +
                                            "am force-stop com.android.launcher3 2>/dev/null || true; " +
                                            "am force-stop com.bbk.launcher2 2>/dev/null || true"
                                    )
                                )
                                Toast.makeText(context, "Reloading Lockscreen, Editor & SystemUI...", Toast.LENGTH_SHORT).show()
                            } catch (t: Throwable) {
                                Toast.makeText(context, "Root restart failed: ${t.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }

            // Kyant0 Clock Lens Studio prominently right below hero banner
            item(span = { GridItemSpan(2) }) {
                ExpressiveEntrance(visible = appeared, delayMs = 60) {
                    Kyant0ClockStudioCard(isDark = isDark)
                }
            }

            item(span = { GridItemSpan(2) }) {
                ExpressiveEntrance(visible = appeared, delayMs = 110) {
                    Text(
                        text = "MODULES",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        color = if (isDark) Color(0x99CBD5E1) else Color(0xFF475569),
                        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
                    )
                }
            }

            val baseEnabled = toggleStates[FlagshipPrefs.BASE_MASTER] ?: true
            itemsIndexed(modules, key = { _, it -> it.key }) { idx, module ->
                val rawChecked = toggleStates[module.key] ?: true
                val effectiveChecked = if (module.key == FlagshipPrefs.BASE_MASTER) rawChecked else (baseEnabled && rawChecked)
                ExpressiveEntrance(visible = appeared, delayMs = 140 + idx * 35) {
                    ExpressiveModuleCard(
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
            }

            item(span = { GridItemSpan(2) }) {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ExpressiveEntrance(
    visible: Boolean,
    delayMs: Int,
    content: @Composable () -> Unit
) {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 360, delayMillis = delayMs),
        label = "entranceAlpha"
    )
    val offsetY by animateFloatAsState(
        targetValue = if (visible) 0f else 28f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "entranceOffset"
    )
    Box(
        modifier = Modifier.graphicsLayer {
            this.alpha = alpha
            this.translationY = offsetY
        }
    ) {
        content()
    }
}

@Composable
private fun ExpressiveHeroBanner(
    isDark: Boolean,
    isActive: Boolean,
    enabledCount: Int,
    totalCount: Int,
    onRestartSystemUi: () -> Unit
) {
    val cardShape = RoundedCornerShape(32.dp)
    var spinCount by remember { mutableFloatStateOf(0f) }
    val spinAngle by animateFloatAsState(
        targetValue = spinCount,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow),
        label = "applySpin"
    )
    val pulse by rememberInfiniteTransition(label = "statusPulse").animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseVal"
    )

    val glassFill = if (isDark) {
        Brush.linearGradient(listOf(Color(0x521C2942), Color(0x3611192A)))
    } else {
        Brush.linearGradient(listOf(Color(0xD9FFFFFF), Color(0x9EF0F7FF)))
    }
    val rimBorder = Brush.linearGradient(
        listOf(
            if (isDark) Color(0x80FFFFFF) else Color(0xF5FFFFFF),
            if (isDark) Color(0x18FFFFFF) else Color(0x45FFFFFF),
            if (isDark) Color(0x557CC6FF) else Color(0xA6BFE0FF)
        )
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(glassFill)
            .border(1.3.dp, rimBorder, cardShape)
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.linearGradient(listOf(Color(0xFF2B7FFF), Color(0xFF00C2FF)))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BlurOn,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Origin Flagship",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.4).sp,
                            color = if (isDark) Color.White else Color(0xFF0B172A)
                        )
                        Text(
                            text = "Kyant0 v6 Hybrid · Clock & Widgets",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isDark) Color(0xB8DCE8F8) else Color(0xFF475569)
                        )
                    }
                }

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
                            .scale(if (isActive) pulse else 1f)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = if (isActive) "LIVE" else "OFF",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = statusColor
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedContent(
                    targetState = enabledCount,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                    label = "enabledCountAnim"
                ) { count ->
                    Text(
                        text = "$count / $totalCount modules active",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDark) Color(0xCCE2EEFF) else Color(0xFF1E293B)
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                if (isDark) listOf(Color(0xFF2563EB), Color(0xFF00B4D8))
                                else listOf(Color(0xFF0F172A), Color(0xFF1E3A8A))
                            )
                        )
                        .clickable {
                            spinCount += 360f
                            onRestartSystemUi()
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .size(16.dp)
                            .rotate(spinAngle)
                    )
                    Text(
                        text = "Apply",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpressiveModuleCard(
    module: PrimaryModuleItem,
    checked: Boolean,
    isDark: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val cardScale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "modScale"
    )
    val cornerRadius by animateDpAsState(
        targetValue = when {
            isPressed -> 18.dp
            checked -> 30.dp
            else -> 22.dp
        },
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
        label = "modCorner"
    )
    val shape = RoundedCornerShape(cornerRadius)

    val bgColor by animateColorAsState(
        targetValue = if (isDark) {
            if (checked) module.accentColor.copy(alpha = 0.16f) else Color(0x2E141B29)
        } else {
            if (checked) Color(0xDBFFFFFF) else Color(0x88EDF2F8)
        },
        animationSpec = tween(240),
        label = "modBg"
    )

    val rimBrush = Brush.linearGradient(
        listOf(
            if (isDark) Color(0x70FFFFFF) else Color(0xF0FFFFFF),
            if (isDark) Color(0x14FFFFFF) else Color(0x38FFFFFF),
            if (checked) module.accentColor.copy(alpha = 0.62f) else Color(0x22FFFFFF)
        )
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(128.dp)
            .scale(cardScale)
            .clip(shape)
            .background(bgColor)
            .border(1.2.dp, rimBrush, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) { onToggle(!checked) }
            .padding(15.dp)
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
                        .size(40.dp)
                        .clip(RoundedCornerShape(if (checked) 14.dp else 20.dp))
                        .background(
                            if (checked) module.accentColor.copy(alpha = if (isDark) 0.30f else 0.16f)
                            else (if (isDark) Color(0x1FFFFFFF) else Color(0x55CBD5E1))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = module.icon,
                        contentDescription = null,
                        tint = if (checked) module.accentColor else (if (isDark) Color(0x88CBD5E1) else Color(0xFF64748B)),
                        modifier = Modifier.size(21.dp)
                    )
                }

                KyantLiquidGlassToggle(
                    checked = checked,
                    accentColor = module.accentColor,
                    isDark = isDark,
                    onCheckedChange = onToggle
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = module.tag,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.9.sp,
                    color = if (checked) module.accentColor else (if (isDark) Color(0x8094A3B8) else Color(0xFF64748B))
                )
                Text(
                    text = module.title,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isDark) Color.White else Color(0xFF0F172A)
                )
            }
        }
    }
}

@Composable
private fun Kyant0ClockStudioCard(isDark: Boolean) {
    val context = LocalContext.current
    val prefs = remember { FlagshipPrefs.getAppPrefs(context) }
    val cardShape = RoundedCornerShape(32.dp)
    val titleColor = if (isDark) Color.White else Color(0xFF0B172A)
    val subColor = if (isDark) Color(0xB3DCE8F8) else Color(0xFF475569)

    // Accordion state: null = all collapsed, or "clock" / "widget" / "shortcut"
    var openSection by remember { mutableStateOf<String?>(null) }

    fun saveBatch(vararg pairs: Pair<String, Any>) {
        val batch = HashMap<String, Any>()
        pairs.forEach { (k, v) -> batch[k] = v }
        FlagshipPrefs.commitAndMirror(context, batch)
    }

    // ── CLOCK STATE ──
    var cEnabled by remember { mutableStateOf(prefs.getBoolean(FlagshipPrefs.KYANT_CLOCK_ENABLED, FlagshipPrefs.DEF_KYANT_CLOCK_ENABLED)) }
    var cRefraction by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_REFRACTION_AMOUNT, FlagshipPrefs.DEF_KYANT_CLOCK_REFRACTION_AMOUNT)) }
    var cBevel by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_REFRACTION_HEIGHT, FlagshipPrefs.DEF_KYANT_CLOCK_REFRACTION_HEIGHT)) }
    var cDisp by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_CHROMATIC_ABERRATION, FlagshipPrefs.DEF_KYANT_CLOCK_CHROMATIC_ABERRATION)) }
    var cBlur by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_BLUR_RADIUS, FlagshipPrefs.DEF_KYANT_CLOCK_BLUR_RADIUS)) }
    var cRim by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_RIM_INTENSITY, FlagshipPrefs.DEF_KYANT_CLOCK_RIM_INTENSITY)) }
    var cDepthOn by remember { mutableStateOf(prefs.getBoolean(FlagshipPrefs.KYANT_CLOCK_DEPTH_EFFECT, FlagshipPrefs.DEF_KYANT_CLOCK_DEPTH_EFFECT)) }
    var cDepth by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_DEPTH_STRENGTH, FlagshipPrefs.DEF_KYANT_CLOCK_DEPTH_STRENGTH)) }
    var cEdge by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_EDGE_SOFTNESS, FlagshipPrefs.DEF_KYANT_CLOCK_EDGE_SOFTNESS)) }
    var cTint by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_TINT_OPACITY, FlagshipPrefs.DEF_KYANT_CLOCK_TINT_OPACITY)) }
    var cVib by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_VIBRANCE, FlagshipPrefs.DEF_KYANT_CLOCK_VIBRANCE)) }
    var cGyro by remember { mutableStateOf(prefs.getBoolean(FlagshipPrefs.KYANT_CLOCK_GYRO_LIGHT, FlagshipPrefs.DEF_KYANT_CLOCK_GYRO_LIGHT)) }

    // ── WIDGET STATE (pub.dev liquid_glass_widgets / sdegenaar port) ──
    var wEnabled by remember { mutableStateOf(prefs.getBoolean(FlagshipPrefs.LGW_ENABLED, FlagshipPrefs.DEF_LGW_ENABLED)) }
    var wPreset by remember { mutableStateOf(prefs.getString(FlagshipPrefs.LGW_PRESET, FlagshipPrefs.DEF_LGW_PRESET) ?: FlagshipPrefs.DEF_LGW_PRESET) }
    var wBodyMode by remember { mutableIntStateOf(prefs.getInt(FlagshipPrefs.LGW_BODY_MODE, FlagshipPrefs.DEF_LGW_BODY_MODE)) }
    var wThickness by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_THICKNESS, FlagshipPrefs.DEF_LGW_THICKNESS)) }
    var wIor by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_REFRACTIVE_INDEX, FlagshipPrefs.DEF_LGW_REFRACTIVE_INDEX)) }
    var wChroma by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_CHROMATIC_ABERRATION, FlagshipPrefs.DEF_LGW_CHROMATIC_ABERRATION)) }
    var wBlur by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_BLUR, FlagshipPrefs.DEF_LGW_BLUR)) }
    var wLightAngle by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_LIGHT_ANGLE, FlagshipPrefs.DEF_LGW_LIGHT_ANGLE)) }
    var wLightInt by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_LIGHT_INTENSITY, FlagshipPrefs.DEF_LGW_LIGHT_INTENSITY)) }
    var wAmbient by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_AMBIENT_STRENGTH, FlagshipPrefs.DEF_LGW_AMBIENT_STRENGTH)) }
    var wFresnel by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_FRESNEL_STRENGTH, FlagshipPrefs.DEF_LGW_FRESNEL_STRENGTH)) }
    var wEdgeAbsorb by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_EDGE_ABSORPTION, FlagshipPrefs.DEF_LGW_EDGE_ABSORPTION)) }
    var wSat by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_SATURATION, FlagshipPrefs.DEF_LGW_SATURATION)) }
    var wTint by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_TINT_OPACITY, FlagshipPrefs.DEF_LGW_TINT_OPACITY)) }
    var wSpecSharp by remember { mutableIntStateOf(prefs.getInt(FlagshipPrefs.LGW_SPECULAR_SHARPNESS, FlagshipPrefs.DEF_LGW_SPECULAR_SHARPNESS)) }
    var wGlow by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_GLOW_INTENSITY, FlagshipPrefs.DEF_LGW_GLOW_INTENSITY)) }
    var wStretchOn by remember { mutableStateOf(prefs.getBoolean(FlagshipPrefs.LGW_STRETCH_ENABLED, FlagshipPrefs.DEF_LGW_STRETCH_ENABLED)) }
    var wStretchInt by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_STRETCH_INTENSITY, FlagshipPrefs.DEF_LGW_STRETCH_INTENSITY)) }
    var wSquash by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_SQUASH_FACTOR, FlagshipPrefs.DEF_LGW_SQUASH_FACTOR)) }
    var wTxDamp by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_TRANSLATION_DAMPING, FlagshipPrefs.DEF_LGW_TRANSLATION_DAMPING)) }
    var wBounce by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.LGW_BOUNCINESS, FlagshipPrefs.DEF_LGW_BOUNCINESS)) }

    // ── SHORTCUT STATE ──
    var sEnabled by remember { mutableStateOf(prefs.getBoolean(FlagshipPrefs.KYANT_SHORTCUT_ENABLED, FlagshipPrefs.DEF_KYANT_SHORTCUT_ENABLED)) }
    var sRefraction by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_SHORTCUT_REFRACTION_AMOUNT, FlagshipPrefs.DEF_KYANT_SHORTCUT_REFRACTION_AMOUNT)) }
    var sBevel by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_SHORTCUT_REFRACTION_HEIGHT, FlagshipPrefs.DEF_KYANT_SHORTCUT_REFRACTION_HEIGHT)) }
    var sDisp by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_SHORTCUT_CHROMATIC_ABERRATION, FlagshipPrefs.DEF_KYANT_SHORTCUT_CHROMATIC_ABERRATION)) }
    var sBlur by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_SHORTCUT_BLUR_RADIUS, FlagshipPrefs.DEF_KYANT_SHORTCUT_BLUR_RADIUS)) }
    var sRim by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_SHORTCUT_RIM_INTENSITY, FlagshipPrefs.DEF_KYANT_SHORTCUT_RIM_INTENSITY)) }
    var sDepth by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_SHORTCUT_DEPTH_STRENGTH, FlagshipPrefs.DEF_KYANT_SHORTCUT_DEPTH_STRENGTH)) }
    var sEdge by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_SHORTCUT_EDGE_SOFTNESS, FlagshipPrefs.DEF_KYANT_SHORTCUT_EDGE_SOFTNESS)) }
    var sTint by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_SHORTCUT_TINT_OPACITY, FlagshipPrefs.DEF_KYANT_SHORTCUT_TINT_OPACITY)) }
    var sVib by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_SHORTCUT_VIBRANCE, FlagshipPrefs.DEF_KYANT_SHORTCUT_VIBRANCE)) }

    // ── NOTIFICATION & COLLAPSED PILL STATE ──
    var nEnabled by remember { mutableStateOf(prefs.getBoolean(FlagshipPrefs.KYANT_NOTIF_ENABLED, FlagshipPrefs.DEF_KYANT_NOTIF_ENABLED)) }
    var nRefraction by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_NOTIF_REFRACTION_AMOUNT, FlagshipPrefs.DEF_KYANT_NOTIF_REFRACTION_AMOUNT)) }
    var nBevel by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_NOTIF_REFRACTION_HEIGHT, FlagshipPrefs.DEF_KYANT_NOTIF_REFRACTION_HEIGHT)) }
    var nDisp by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_NOTIF_CHROMATIC_ABERRATION, FlagshipPrefs.DEF_KYANT_NOTIF_CHROMATIC_ABERRATION)) }
    var nBlur by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_NOTIF_BLUR_RADIUS, FlagshipPrefs.DEF_KYANT_NOTIF_BLUR_RADIUS)) }
    var nRim by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_NOTIF_RIM_INTENSITY, FlagshipPrefs.DEF_KYANT_NOTIF_RIM_INTENSITY)) }
    var nDepth by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_NOTIF_DEPTH_STRENGTH, FlagshipPrefs.DEF_KYANT_NOTIF_DEPTH_STRENGTH)) }
    var nEdge by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_NOTIF_EDGE_SOFTNESS, FlagshipPrefs.DEF_KYANT_NOTIF_EDGE_SOFTNESS)) }
    var nTint by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_NOTIF_TINT_OPACITY, FlagshipPrefs.DEF_KYANT_NOTIF_TINT_OPACITY)) }
    var nVib by remember { mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_NOTIF_VIBRANCE, FlagshipPrefs.DEF_KYANT_NOTIF_VIBRANCE)) }

    fun applyClockPreset(p: ClockPreset) {
        cRefraction = p.refraction
        cBevel = p.bevelDepth
        cDisp = p.dispersion
        cBlur = p.blur
        cRim = p.rim
        cDepth = p.depthStrength
        cEdge = p.edgeSoft
        cTint = p.tint
        cVib = p.vibrance
        cGyro = p.gyro
        cDepthOn = p.depthEnabled
        cEnabled = true
        saveBatch(
            FlagshipPrefs.KYANT_CLOCK_ENABLED to true,
            FlagshipPrefs.KYANT_CLOCK_REFRACTION_AMOUNT to p.refraction,
            FlagshipPrefs.KYANT_CLOCK_REFRACTION_HEIGHT to p.bevelDepth,
            FlagshipPrefs.KYANT_CLOCK_CHROMATIC_ABERRATION to p.dispersion,
            FlagshipPrefs.KYANT_CLOCK_BLUR_RADIUS to p.blur,
            FlagshipPrefs.KYANT_CLOCK_RIM_INTENSITY to p.rim,
            FlagshipPrefs.KYANT_CLOCK_DEPTH_STRENGTH to p.depthStrength,
            FlagshipPrefs.KYANT_CLOCK_EDGE_SOFTNESS to p.edgeSoft,
            FlagshipPrefs.KYANT_CLOCK_TINT_OPACITY to p.tint,
            FlagshipPrefs.KYANT_CLOCK_VIBRANCE to p.vibrance,
            FlagshipPrefs.KYANT_CLOCK_GYRO_LIGHT to p.gyro,
            FlagshipPrefs.KYANT_CLOCK_DEPTH_EFFECT to p.depthEnabled
        )
    }

    fun applyWidgetPreset(id: String, bodyMode: Int, thickness: Float, ior: Float, chroma: Float, blur: Float,
                          lightAngle: Float, lightInt: Float, ambient: Float, fresnel: Float, edgeAbsorb: Float,
                          sat: Float, tint: Float, specSharp: Int, glow: Float) {
        wPreset = id
        wBodyMode = bodyMode
        wThickness = thickness
        wIor = ior
        wChroma = chroma
        wBlur = blur
        wLightAngle = lightAngle
        wLightInt = lightInt
        wAmbient = ambient
        wFresnel = fresnel
        wEdgeAbsorb = edgeAbsorb
        wSat = sat
        wTint = tint
        wSpecSharp = specSharp
        wGlow = glow
        saveBatch(
            FlagshipPrefs.LGW_PRESET to id,
            FlagshipPrefs.LGW_BODY_MODE to bodyMode,
            FlagshipPrefs.LGW_THICKNESS to thickness,
            FlagshipPrefs.LGW_REFRACTIVE_INDEX to ior,
            FlagshipPrefs.LGW_CHROMATIC_ABERRATION to chroma,
            FlagshipPrefs.LGW_BLUR to blur,
            FlagshipPrefs.LGW_LIGHT_ANGLE to lightAngle,
            FlagshipPrefs.LGW_LIGHT_INTENSITY to lightInt,
            FlagshipPrefs.LGW_AMBIENT_STRENGTH to ambient,
            FlagshipPrefs.LGW_FRESNEL_STRENGTH to fresnel,
            FlagshipPrefs.LGW_EDGE_ABSORPTION to edgeAbsorb,
            FlagshipPrefs.LGW_SATURATION to sat,
            FlagshipPrefs.LGW_TINT_OPACITY to tint,
            FlagshipPrefs.LGW_SPECULAR_SHARPNESS to specSharp,
            FlagshipPrefs.LGW_GLOW_INTENSITY to glow
        )
    }

    fun resetWidgetDefaults() {
        wEnabled = FlagshipPrefs.DEF_LGW_ENABLED
        wStretchOn = FlagshipPrefs.DEF_LGW_STRETCH_ENABLED
        wStretchInt = FlagshipPrefs.DEF_LGW_STRETCH_INTENSITY
        wSquash = FlagshipPrefs.DEF_LGW_SQUASH_FACTOR
        wTxDamp = FlagshipPrefs.DEF_LGW_TRANSLATION_DAMPING
        wBounce = FlagshipPrefs.DEF_LGW_BOUNCINESS
        saveBatch(
            FlagshipPrefs.LGW_ENABLED to wEnabled,
            FlagshipPrefs.LGW_STRETCH_ENABLED to wStretchOn,
            FlagshipPrefs.LGW_STRETCH_INTENSITY to wStretchInt,
            FlagshipPrefs.LGW_SQUASH_FACTOR to wSquash,
            FlagshipPrefs.LGW_TRANSLATION_DAMPING to wTxDamp,
            FlagshipPrefs.LGW_BOUNCINESS to wBounce
        )
        applyWidgetPreset(
            id = FlagshipPrefs.DEF_LGW_PRESET,
            bodyMode = FlagshipPrefs.DEF_LGW_BODY_MODE,
            thickness = FlagshipPrefs.DEF_LGW_THICKNESS,
            ior = FlagshipPrefs.DEF_LGW_REFRACTIVE_INDEX,
            chroma = FlagshipPrefs.DEF_LGW_CHROMATIC_ABERRATION,
            blur = FlagshipPrefs.DEF_LGW_BLUR,
            lightAngle = FlagshipPrefs.DEF_LGW_LIGHT_ANGLE,
            lightInt = FlagshipPrefs.DEF_LGW_LIGHT_INTENSITY,
            ambient = FlagshipPrefs.DEF_LGW_AMBIENT_STRENGTH,
            fresnel = FlagshipPrefs.DEF_LGW_FRESNEL_STRENGTH,
            edgeAbsorb = FlagshipPrefs.DEF_LGW_EDGE_ABSORPTION,
            sat = FlagshipPrefs.DEF_LGW_SATURATION,
            tint = FlagshipPrefs.DEF_LGW_TINT_OPACITY,
            specSharp = FlagshipPrefs.DEF_LGW_SPECULAR_SHARPNESS,
            glow = FlagshipPrefs.DEF_LGW_GLOW_INTENSITY
        )
    }

    fun resetShortcutDefaults() {
        sEnabled = FlagshipPrefs.DEF_KYANT_SHORTCUT_ENABLED
        sRefraction = FlagshipPrefs.DEF_KYANT_SHORTCUT_REFRACTION_AMOUNT
        sBevel = FlagshipPrefs.DEF_KYANT_SHORTCUT_REFRACTION_HEIGHT
        sDisp = FlagshipPrefs.DEF_KYANT_SHORTCUT_CHROMATIC_ABERRATION
        sBlur = FlagshipPrefs.DEF_KYANT_SHORTCUT_BLUR_RADIUS
        sRim = FlagshipPrefs.DEF_KYANT_SHORTCUT_RIM_INTENSITY
        sDepth = FlagshipPrefs.DEF_KYANT_SHORTCUT_DEPTH_STRENGTH
        sEdge = FlagshipPrefs.DEF_KYANT_SHORTCUT_EDGE_SOFTNESS
        sTint = FlagshipPrefs.DEF_KYANT_SHORTCUT_TINT_OPACITY
        sVib = FlagshipPrefs.DEF_KYANT_SHORTCUT_VIBRANCE
        saveBatch(
            FlagshipPrefs.KYANT_SHORTCUT_ENABLED to sEnabled,
            FlagshipPrefs.KYANT_SHORTCUT_REFRACTION_AMOUNT to sRefraction,
            FlagshipPrefs.KYANT_SHORTCUT_REFRACTION_HEIGHT to sBevel,
            FlagshipPrefs.KYANT_SHORTCUT_CHROMATIC_ABERRATION to sDisp,
            FlagshipPrefs.KYANT_SHORTCUT_BLUR_RADIUS to sBlur,
            FlagshipPrefs.KYANT_SHORTCUT_RIM_INTENSITY to sRim,
            FlagshipPrefs.KYANT_SHORTCUT_DEPTH_STRENGTH to sDepth,
            FlagshipPrefs.KYANT_SHORTCUT_EDGE_SOFTNESS to sEdge,
            FlagshipPrefs.KYANT_SHORTCUT_TINT_OPACITY to sTint,
            FlagshipPrefs.KYANT_SHORTCUT_VIBRANCE to sVib
        )
    }

    fun resetNotifDefaults() {
        nEnabled = FlagshipPrefs.DEF_KYANT_NOTIF_ENABLED
        nRefraction = FlagshipPrefs.DEF_KYANT_NOTIF_REFRACTION_AMOUNT
        nBevel = FlagshipPrefs.DEF_KYANT_NOTIF_REFRACTION_HEIGHT
        nDisp = FlagshipPrefs.DEF_KYANT_NOTIF_CHROMATIC_ABERRATION
        nBlur = FlagshipPrefs.DEF_KYANT_NOTIF_BLUR_RADIUS
        nRim = FlagshipPrefs.DEF_KYANT_NOTIF_RIM_INTENSITY
        nDepth = FlagshipPrefs.DEF_KYANT_NOTIF_DEPTH_STRENGTH
        nEdge = FlagshipPrefs.DEF_KYANT_NOTIF_EDGE_SOFTNESS
        nTint = FlagshipPrefs.DEF_KYANT_NOTIF_TINT_OPACITY
        nVib = FlagshipPrefs.DEF_KYANT_NOTIF_VIBRANCE
        saveBatch(
            FlagshipPrefs.KYANT_NOTIF_ENABLED to nEnabled,
            FlagshipPrefs.KYANT_NOTIF_REFRACTION_AMOUNT to nRefraction,
            FlagshipPrefs.KYANT_NOTIF_REFRACTION_HEIGHT to nBevel,
            FlagshipPrefs.KYANT_NOTIF_CHROMATIC_ABERRATION to nDisp,
            FlagshipPrefs.KYANT_NOTIF_BLUR_RADIUS to nBlur,
            FlagshipPrefs.KYANT_NOTIF_RIM_INTENSITY to nRim,
            FlagshipPrefs.KYANT_NOTIF_DEPTH_STRENGTH to nDepth,
            FlagshipPrefs.KYANT_NOTIF_EDGE_SOFTNESS to nEdge,
            FlagshipPrefs.KYANT_NOTIF_TINT_OPACITY to nTint,
            FlagshipPrefs.KYANT_NOTIF_VIBRANCE to nVib
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(
                Brush.linearGradient(
                    if (isDark) listOf(Color(0x6616223A), Color(0x48101829))
                    else listOf(Color(0xE0FFFFFF), Color(0xB8F1F7FF))
                )
            )
            .border(
                width = 1.3.dp,
                brush = Brush.linearGradient(
                    listOf(
                        if (isDark) Color(0x7AFFFFFF) else Color(0xF5FFFFFF),
                        if (isDark) Color(0x18FFFFFF) else Color(0x48FFFFFF),
                        if (isDark) Color(0x5200B4D8) else Color(0x9999E6F7)
                    )
                ),
                shape = cardShape
            )
            .padding(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Card Title
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF00B4D8), Color(0xFF7C3AED)))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(23.dp)
                    )
                }
                Column {
                    Text(
                        text = "Kyant0 Glass Studio",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = titleColor
                    )
                    Text(
                        text = "Clock · Widgets · Shortcuts · Notifs",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = subColor
                    )
                }
            }

            // 1) CLOCK ACCORDION
            StudioAccordionSection(
                title = "Lockscreen Clock",
                subtitle = "${((cRefraction / 48f) * 100f).roundToInt()}% refr · ${cBlur.roundToInt()}px blur",
                icon = Icons.Rounded.Schedule,
                accent = Color(0xFF00B4D8),
                enabled = cEnabled,
                expanded = openSection == "clock",
                isDark = isDark,
                onToggleExpand = { openSection = if (openSection == "clock") null else "clock" },
                onEnabledChange = {
                    cEnabled = it
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_ENABLED to it)
                }
            ) {
                LiveGlassClockPreview(
                    enabled = cEnabled,
                    blurPx = cBlur,
                    rimStrength = cRim,
                    tintOpacity = cTint,
                    dispersion = cDisp,
                    refraction = cRefraction
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CLOCK_PRESETS.forEach { preset ->
                        val isSel = cEnabled
                            && kotlin.math.abs(cBlur - preset.blur) < 1.2f
                            && kotlin.math.abs(cRefraction - preset.refraction) < 2.5f
                        val bg by animateColorAsState(
                            targetValue = if (isSel) Color(0xFF00B4D8) else (if (isDark) Color(0x28FFFFFF) else Color(0xCCFFFFFF)),
                            animationSpec = tween(200),
                            label = "cPresetBg"
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(bg)
                                .clickable { applyClockPreset(preset) }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = preset.label,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSel) Color.White else titleColor
                            )
                        }
                    }
                }
                ExpressivePillSlider("Refraction Lens", "${((cRefraction / 48f) * 100f).roundToInt()}%", cRefraction, 0f..48f, Color(0xFF00B4D8), isDark, { cRefraction = it }) {
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_REFRACTION_AMOUNT to cRefraction)
                }
                ExpressivePillSlider("Frost Blur", "${cBlur.roundToInt()} px", cBlur, 0f..32f, Color(0xFF7C3AED), isDark, { cBlur = it.roundToInt().toFloat() }) {
                    val exact = cBlur.roundToInt().toFloat(); cBlur = exact
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_BLUR_RADIUS to exact)
                }
                ExpressivePillSlider("Specular Rim", "${(cRim * 100f).roundToInt()}%", cRim, 0f..2.2f, Color(0xFF06B6D4), isDark, { cRim = it }) {
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_RIM_INTENSITY to cRim)
                }
                ExpressivePillSlider("Lens Bevel Depth", "${(((cBevel - 2f) / 38f) * 100f).roundToInt().coerceIn(0, 100)}%", cBevel, 2f..40f, Color(0xFF0EA5E9), isDark, { cBevel = it }) {
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_REFRACTION_HEIGHT to cBevel)
                }
                ExpressivePillSlider("Chromatic Dispersion", "${((cDisp / 12f) * 100f).roundToInt()}%", cDisp, 0f..12f, Color(0xFFEC4899), isDark, { cDisp = it }) {
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_CHROMATIC_ABERRATION to cDisp)
                }
                ExpressivePillSlider("3D Inner Depth", "${(cDepth * 100f).roundToInt()}%", cDepth, 0f..1f, Color(0xFF6366F1), isDark, { cDepth = it }) {
                    cDepthOn = cDepth > 0.02f
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_DEPTH_STRENGTH to cDepth, FlagshipPrefs.KYANT_CLOCK_DEPTH_EFFECT to cDepthOn)
                }
                ExpressivePillSlider("Edge Softness", String.format(java.util.Locale.US, "%.1f", cEdge), cEdge, 0.5f..6.0f, Color(0xFF14B8A6), isDark, { cEdge = it }) {
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_EDGE_SOFTNESS to cEdge)
                }
                ExpressivePillSlider("Glass Tint Veil", "${(cTint * 100f).roundToInt()}%", cTint, 0f..0.45f, Color(0xFF64748B), isDark, { cTint = it }) {
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_TINT_OPACITY to cTint)
                }
                ExpressivePillSlider("Color Vibrance", "${(cVib * 100f).roundToInt()}%", cVib, 0.8f..2.0f, Color(0xFFF59E0B), isDark, { cVib = it }) {
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_VIBRANCE to cVib)
                }
                ExpressiveOptionToggleRow(Icons.Rounded.ScreenRotation, "Gyroscope Caustics", "Live tilt specular light", cGyro, Color(0xFF00B4D8), isDark) {
                    cGyro = it; saveBatch(FlagshipPrefs.KYANT_CLOCK_GYRO_LIGHT to it)
                }
                ExpressiveOptionToggleRow(Icons.Rounded.ViewInAr, "3D Depth Shading", "Opposite bevel shadow", cDepthOn, Color(0xFF6366F1), isDark) {
                    cDepthOn = it; saveBatch(FlagshipPrefs.KYANT_CLOCK_DEPTH_EFFECT to it)
                }
                StudioResetButton("Reset Clock Defaults", isDark, titleColor) { applyClockPreset(CLOCK_PRESETS.first()) }
            }

            // 2) WIDGET ACCORDION (liquid_glass_widgets / pub.dev port)
            StudioAccordionSection(
                title = "Lockscreen Widgets (LGW)",
                subtitle = "liquid_glass_widgets · th=${wThickness.roundToInt()} · IOR ${String.format(java.util.Locale.US, "%.2f", wIor)} · ${wBlur.roundToInt()}px${if (wStretchOn) " · Stretch" else ""}",
                icon = Icons.Rounded.GridView,
                accent = Color(0xFF7C3AED),
                enabled = wEnabled,
                expanded = openSection == "widget",
                isDark = isDark,
                onToggleExpand = { openSection = if (openSection == "widget") null else "widget" },
                onEnabledChange = {
                    wEnabled = it
                    saveBatch(FlagshipPrefs.LGW_ENABLED to it)
                }
            ) {
                Text(
                    text = "Presets (sdegenaar/liquid_glass_widgets)",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isDark) Color(0xFFB8C0D0) else Color(0xFF475569),
                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val pList = listOf(
                        "classic_light" to "Classic L",
                        "classic_dark" to "Classic D",
                        "ios26_light" to "iOS 26 L"
                    )
                    pList.forEach { (id, label) ->
                        val active = wPreset == id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Color(0xFF7C3AED) else (if (isDark) Color(0xFF1F2430) else Color(0xFFE2E8F0)))
                                .clickable {
                                    when (id) {
                                        "classic_light" -> applyWidgetPreset(id, 0, 12f, 1.20f, 0.02f, 5f, 135f, 0.85f, 0.15f, 1.0f, 0.04f, 1.20f, 0.12f, 1, 0.75f)
                                        "classic_dark" -> applyWidgetPreset(id, 0, 10f, 1.20f, 0.01f, 4f, 135f, 0.70f, 0.00f, 1.0f, 0.05f, 1.20f, 0.08f, 1, 0.75f)
                                        "ios26_light" -> applyWidgetPreset(id, 0, 32f, 1.24f, 0.00f, 3f, 90f, 0.55f, 0.04f, 0.45f, 0.02f, 2.00f, 0.28f, 0, 0.65f)
                                    }
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (active) Color.White else titleColor)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val pList2 = listOf(
                        "ios26_dark" to "iOS 26 D",
                        "ios27_light" to "iOS 27 L",
                        "clear_glass" to "Clear"
                    )
                    pList2.forEach { (id, label) ->
                        val active = wPreset == id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Color(0xFF7C3AED) else (if (isDark) Color(0xFF1F2430) else Color(0xFFE2E8F0)))
                                .clickable {
                                    when (id) {
                                        "ios26_dark" -> applyWidgetPreset(id, 0, 32f, 1.24f, 0.00f, 3f, 135f, 0.30f, 0.05f, 0.30f, 0.035f, 1.40f, 0.10f, 1, 0.75f)
                                        "ios27_light" -> applyWidgetPreset(id, 0, 32f, 1.24f, 0.00f, 8f, 90f, 0.60f, 0.06f, 0.55f, 0.035f, 2.10f, 0.22f, 0, 0.70f)
                                        "clear_glass" -> applyWidgetPreset(id, 1, 24f, 1.32f, 0.35f, 0f, 135f, 0.95f, 0.02f, 1.15f, 0.02f, 1.30f, 0.04f, 2, 0.85f)
                                    }
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (active) Color.White else titleColor)
                        }
                    }
                }

                // Body Mode (GlassBodyMode.adaptive / .clear)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Adaptive (.regular)", 1 to "Clear (.clear)").forEach { (mode, label) ->
                        val active = wBodyMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Color(0xFF0EA5E9) else (if (isDark) Color(0xFF1F2430) else Color(0xFFE2E8F0)))
                                .clickable {
                                    wBodyMode = mode
                                    saveBatch(FlagshipPrefs.LGW_BODY_MODE to mode)
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (active) Color.White else titleColor)
                        }
                    }
                }

                // Specular Sharpness (soft / medium / sharp)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Soft (n=8)", 1 to "Medium (n=16)", 2 to "Sharp (n=32)").forEach { (sp, label) ->
                        val active = wSpecSharp == sp
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Color(0xFF06B6D4) else (if (isDark) Color(0xFF1F2430) else Color(0xFFE2E8F0)))
                                .clickable {
                                    wSpecSharp = sp
                                    saveBatch(FlagshipPrefs.LGW_SPECULAR_SHARPNESS to sp)
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (active) Color.White else titleColor)
                        }
                    }
                }

                ExpressivePillSlider("Thickness", "${wThickness.roundToInt()} px", wThickness, 0f..40f, Color(0xFF7C3AED), isDark, { wThickness = it }) {
                    saveBatch(FlagshipPrefs.LGW_THICKNESS to wThickness)
                }
                ExpressivePillSlider("Refractive Index (IOR)", String.format(java.util.Locale.US, "%.2f", wIor), wIor, 1.0f..2.0f, Color(0xFF0EA5E9), isDark, { wIor = it }) {
                    saveBatch(FlagshipPrefs.LGW_REFRACTIVE_INDEX to wIor)
                }
                ExpressivePillSlider("Chromatic Aberration", String.format(java.util.Locale.US, "%.2f", wChroma), wChroma, 0f..2.0f, Color(0xFFEC4899), isDark, { wChroma = it }) {
                    saveBatch(FlagshipPrefs.LGW_CHROMATIC_ABERRATION to wChroma)
                }
                ExpressivePillSlider("Frost Blur", "${wBlur.roundToInt()} px", wBlur, 0f..32f, Color(0xFF6366F1), isDark, { wBlur = it.roundToInt().toFloat() }) {
                    val exact = wBlur.roundToInt().toFloat(); wBlur = exact
                    saveBatch(FlagshipPrefs.LGW_BLUR to exact)
                }
                ExpressivePillSlider("Light Angle", "${wLightAngle.roundToInt()}°", wLightAngle, 0f..360f, Color(0xFFF59E0B), isDark, { wLightAngle = it }) {
                    saveBatch(FlagshipPrefs.LGW_LIGHT_ANGLE to wLightAngle)
                }
                ExpressivePillSlider("Light Intensity", "${(wLightInt * 100f).roundToInt()}%", wLightInt, 0f..1.5f, Color(0xFF06B6D4), isDark, { wLightInt = it }) {
                    saveBatch(FlagshipPrefs.LGW_LIGHT_INTENSITY to wLightInt)
                }
                ExpressivePillSlider("Ambient Strength", "${(wAmbient * 100f).roundToInt()}%", wAmbient, 0f..1.0f, Color(0xFF64748B), isDark, { wAmbient = it }) {
                    saveBatch(FlagshipPrefs.LGW_AMBIENT_STRENGTH to wAmbient)
                }
                ExpressivePillSlider("Fresnel Strength", "${(wFresnel * 100f).roundToInt()}%", wFresnel, 0f..2.0f, Color(0xFF14B8A6), isDark, { wFresnel = it }) {
                    saveBatch(FlagshipPrefs.LGW_FRESNEL_STRENGTH to wFresnel)
                }
                ExpressivePillSlider("Edge Absorption", "${(wEdgeAbsorb * 100f).roundToInt()}%", wEdgeAbsorb, 0f..0.5f, Color(0xFF8B5CF6), isDark, { wEdgeAbsorb = it }) {
                    saveBatch(FlagshipPrefs.LGW_EDGE_ABSORPTION to wEdgeAbsorb)
                }
                ExpressivePillSlider("Saturation", "${(wSat * 100f).roundToInt()}%", wSat, 0.5f..2.2f, Color(0xFFF97316), isDark, { wSat = it }) {
                    saveBatch(FlagshipPrefs.LGW_SATURATION to wSat)
                }
                ExpressivePillSlider("Glass Tint Veil", "${(wTint * 100f).roundToInt()}%", wTint, 0f..0.60f, Color(0xFF94A3B8), isDark, { wTint = it }) {
                    saveBatch(FlagshipPrefs.LGW_TINT_OPACITY to wTint)
                }
                ExpressivePillSlider("Touch Glow Intensity", "${(wGlow * 100f).roundToInt()}%", wGlow, 0f..1.5f, Color(0xFFEAB308), isDark, { wGlow = it }) {
                    saveBatch(FlagshipPrefs.LGW_GLOW_INTENSITY to wGlow)
                }

                // AnchorStretchSettings (LiquidStretch animation config)
                ExpressiveOptionToggleRow(Icons.Rounded.Bolt, "LiquidStretch Animation", "Anchor stretch, squash & spring release", wStretchOn, Color(0xFF7C3AED), isDark) {
                    wStretchOn = it; saveBatch(FlagshipPrefs.LGW_STRETCH_ENABLED to it)
                }
                ExpressivePillSlider("Stretch Intensity", "${(wStretchInt * 100f).roundToInt()}%", wStretchInt, 0f..1.0f, Color(0xFF7C3AED), isDark, { wStretchInt = it }) {
                    saveBatch(FlagshipPrefs.LGW_STRETCH_INTENSITY to wStretchInt)
                }
                ExpressivePillSlider("Squash Factor", "${(wSquash * 100f).roundToInt()}%", wSquash, 0f..1.0f, Color(0xFFEC4899), isDark, { wSquash = it }) {
                    saveBatch(FlagshipPrefs.LGW_SQUASH_FACTOR to wSquash)
                }
                ExpressivePillSlider("Translation Damping", "${(wTxDamp * 100f).roundToInt()}%", wTxDamp, 0f..0.5f, Color(0xFF0EA5E9), isDark, { wTxDamp = it }) {
                    saveBatch(FlagshipPrefs.LGW_TRANSLATION_DAMPING to wTxDamp)
                }
                ExpressivePillSlider("Release Bounciness", "${(wBounce * 100f).roundToInt()}%", wBounce, 0f..0.5f, Color(0xFF10B981), isDark, { wBounce = it }) {
                    saveBatch(FlagshipPrefs.LGW_BOUNCINESS to wBounce)
                }
                StudioResetButton("Reset liquid_glass_widgets Defaults", isDark, titleColor) { resetWidgetDefaults() }
            }

            // 3) SHORTCUT ACCORDION
            StudioAccordionSection(
                title = "Lockscreen Shortcuts",
                subtitle = "${((sRefraction / 28f) * 100f).roundToInt()}% refr · ${sBlur.roundToInt()}px blur · Kyant0",
                icon = Icons.Rounded.Adjust,
                accent = Color(0xFF14B8A6),
                enabled = sEnabled,
                expanded = openSection == "shortcut",
                isDark = isDark,
                onToggleExpand = { openSection = if (openSection == "shortcut") null else "shortcut" },
                onEnabledChange = {
                    sEnabled = it
                    saveBatch(FlagshipPrefs.KYANT_SHORTCUT_ENABLED to it)
                }
            ) {
                ExpressivePillSlider("Refraction Lens", "${((sRefraction / 28f) * 100f).roundToInt()}%", sRefraction, 0f..56f, Color(0xFF14B8A6), isDark, { sRefraction = it }) {
                    saveBatch(FlagshipPrefs.KYANT_SHORTCUT_REFRACTION_AMOUNT to sRefraction)
                }
                ExpressivePillSlider("Frost Blur", "${sBlur.roundToInt()} px", sBlur, 0f..32f, Color(0xFF06B6D4), isDark, { sBlur = it.roundToInt().toFloat() }) {
                    val exact = sBlur.roundToInt().toFloat(); sBlur = exact
                    saveBatch(FlagshipPrefs.KYANT_SHORTCUT_BLUR_RADIUS to exact)
                }
                ExpressivePillSlider("Specular Rim", "${(sRim * 100f).roundToInt()}%", sRim, 0f..2.2f, Color(0xFF0EA5E9), isDark, { sRim = it }) {
                    saveBatch(FlagshipPrefs.KYANT_SHORTCUT_RIM_INTENSITY to sRim)
                }
                ExpressivePillSlider("Lens Bevel Depth", "${(((sBevel - 2f) / 38f) * 100f).roundToInt().coerceIn(0, 100)}%", sBevel, 2f..40f, Color(0xFF00B4D8), isDark, { sBevel = it }) {
                    saveBatch(FlagshipPrefs.KYANT_SHORTCUT_REFRACTION_HEIGHT to sBevel)
                }
                ExpressivePillSlider("Chromatic Dispersion", "${((sDisp / 12f) * 100f).roundToInt()}%", sDisp, 0f..12f, Color(0xFFEC4899), isDark, { sDisp = it }) {
                    saveBatch(FlagshipPrefs.KYANT_SHORTCUT_CHROMATIC_ABERRATION to sDisp)
                }
                ExpressivePillSlider("3D Inner Depth", "${(sDepth * 100f).roundToInt()}%", sDepth, 0f..1f, Color(0xFF6366F1), isDark, { sDepth = it }) {
                    saveBatch(FlagshipPrefs.KYANT_SHORTCUT_DEPTH_STRENGTH to sDepth)
                }
                ExpressivePillSlider("Edge Softness", String.format(java.util.Locale.US, "%.1f", sEdge), sEdge, 0.5f..6.0f, Color(0xFF10B981), isDark, { sEdge = it }) {
                    saveBatch(FlagshipPrefs.KYANT_SHORTCUT_EDGE_SOFTNESS to sEdge)
                }
                ExpressivePillSlider("Glass Tint Veil", "${(sTint * 100f).roundToInt()}%", sTint, 0f..0.45f, Color(0xFF64748B), isDark, { sTint = it }) {
                    saveBatch(FlagshipPrefs.KYANT_SHORTCUT_TINT_OPACITY to sTint)
                }
                ExpressivePillSlider("Color Vibrance", "${(sVib * 100f).roundToInt()}%", sVib, 0.8f..2.0f, Color(0xFFF59E0B), isDark, { sVib = it }) {
                    saveBatch(FlagshipPrefs.KYANT_SHORTCUT_VIBRANCE to sVib)
                }
                StudioResetButton("Reset Shortcut Defaults", isDark, titleColor) { resetShortcutDefaults() }
            }

            // 4) NOTIFICATIONS & COLLAPSED PILL ACCORDION
            StudioAccordionSection(
                title = "Notifications & Pill",
                subtitle = "${((nRefraction / 28f) * 100f).roundToInt()}% refr · ${nBlur.roundToInt()}px blur · Cards + Pill",
                icon = Icons.Rounded.NotificationsActive,
                accent = Color(0xFF0EA5E9),
                enabled = nEnabled,
                expanded = openSection == "notif",
                isDark = isDark,
                onToggleExpand = { openSection = if (openSection == "notif") null else "notif" },
                onEnabledChange = {
                    nEnabled = it
                    saveBatch(FlagshipPrefs.KYANT_NOTIF_ENABLED to it)
                }
            ) {
                ExpressivePillSlider("Refraction Lens", "${((nRefraction / 28f) * 100f).roundToInt()}%", nRefraction, 0f..56f, Color(0xFF0EA5E9), isDark, { nRefraction = it }) {
                    saveBatch(FlagshipPrefs.KYANT_NOTIF_REFRACTION_AMOUNT to nRefraction)
                }
                ExpressivePillSlider("Frost Blur", "${nBlur.roundToInt()} px", nBlur, 0f..32f, Color(0xFF6366F1), isDark, { nBlur = it.roundToInt().toFloat() }) {
                    val exact = nBlur.roundToInt().toFloat(); nBlur = exact
                    saveBatch(FlagshipPrefs.KYANT_NOTIF_BLUR_RADIUS to exact)
                }
                ExpressivePillSlider("Specular Rim", "${(nRim * 100f).roundToInt()}%", nRim, 0f..2.2f, Color(0xFF06B6D4), isDark, { nRim = it }) {
                    saveBatch(FlagshipPrefs.KYANT_NOTIF_RIM_INTENSITY to nRim)
                }
                ExpressivePillSlider("Lens Bevel Depth", "${(((nBevel - 2f) / 38f) * 100f).roundToInt().coerceIn(0, 100)}%", nBevel, 2f..40f, Color(0xFF00B4D8), isDark, { nBevel = it }) {
                    saveBatch(FlagshipPrefs.KYANT_NOTIF_REFRACTION_HEIGHT to nBevel)
                }
                ExpressivePillSlider("Chromatic Dispersion", "${((nDisp / 12f) * 100f).roundToInt()}%", nDisp, 0f..12f, Color(0xFFEC4899), isDark, { nDisp = it }) {
                    saveBatch(FlagshipPrefs.KYANT_NOTIF_CHROMATIC_ABERRATION to nDisp)
                }
                ExpressivePillSlider("3D Inner Depth", "${(nDepth * 100f).roundToInt()}%", nDepth, 0f..1f, Color(0xFF8B5CF6), isDark, { nDepth = it }) {
                    saveBatch(FlagshipPrefs.KYANT_NOTIF_DEPTH_STRENGTH to nDepth)
                }
                ExpressivePillSlider("Edge Softness", String.format(java.util.Locale.US, "%.1f", nEdge), nEdge, 0.5f..6.0f, Color(0xFF14B8A6), isDark, { nEdge = it }) {
                    saveBatch(FlagshipPrefs.KYANT_NOTIF_EDGE_SOFTNESS to nEdge)
                }
                ExpressivePillSlider("Glass Tint Veil", "${(nTint * 100f).roundToInt()}%", nTint, 0f..0.45f, Color(0xFF64748B), isDark, { nTint = it }) {
                    saveBatch(FlagshipPrefs.KYANT_NOTIF_TINT_OPACITY to nTint)
                }
                ExpressivePillSlider("Color Vibrance", "${(nVib * 100f).roundToInt()}%", nVib, 0.8f..2.0f, Color(0xFFF59E0B), isDark, { nVib = it }) {
                    saveBatch(FlagshipPrefs.KYANT_NOTIF_VIBRANCE to nVib)
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0EA5E9).copy(alpha = if (isDark) 0.22f else 0.14f))
                        .border(1.dp, Color(0xFF0EA5E9).copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .clickable { sendExpandableTestNotification(context) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = Color(0xFF0EA5E9),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Send Expandable Test Notification",
                            color = if (isDark) Color(0xFFE0F2FE) else Color(0xFF0369A1),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                StudioResetButton("Reset Notification Defaults", isDark, titleColor) { resetNotifDefaults() }
            }
        }
    }
}

private fun sendExpandableTestNotification(context: android.content.Context) {
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(context, "Please allow Notification permission first", Toast.LENGTH_SHORT).show()
            return
        }
        val nm = context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            ?: return
        val channelId = "kyant_glass_test"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = android.app.NotificationChannel(
                channelId,
                "Liquid Glass Test Notifications",
                android.app.NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Expandable lockscreen notification preview for Kyant0 Liquid Glass"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(ch)
        }
        val bigText = "Convex iOS 27 Liquid Glass preview — lock your phone to check BOTH collapsed and expanded cards!\n\n" +
            "• Center dome refraction bends the wallpaper visibly\n" +
            "• Smooth curved bevel meniscus & opposite-corner Fresnel rim\n" +
            "• Zero mid-card collapsed seam when expanded\n" +
            "• Ultra-light 1-tap interior shader on Adreno 613"
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(context, channelId)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(context)
        }
        val notif = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Kyant0 Liquid Glass · Test Card")
            .setContentText("Lock screen & expand me to inspect full convex lens glass")
            .setStyle(
                android.app.Notification.BigTextStyle()
                    .setBigContentTitle("Kyant0 Liquid Glass · Expanded Preview")
                    .bigText(bigText)
                    .setSummaryText("iOS 27 Convex Lens")
            )
            .setVisibility(android.app.Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .build()
        nm.notify(7027, notif)
        Toast.makeText(context, "Expandable test notification sent! Lock screen to preview.", Toast.LENGTH_SHORT).show()
    } catch (t: Throwable) {
        Toast.makeText(context, "Notification failed: ${t.message}", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun StudioAccordionSection(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    enabled: Boolean,
    expanded: Boolean,
    isDark: Boolean,
    onToggleExpand: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    content: @Composable () -> Unit
) {
    val titleColor = if (isDark) Color.White else Color(0xFF0B172A)
    val subColor = if (isDark) Color(0xB3DCE8F8) else Color(0xFF475569)
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "secChevron_$title"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (isDark) Color(0x24FFFFFF) else Color(0x88E8F0FA))
            .border(
                width = 1.dp,
                color = if (expanded) accent.copy(alpha = 0.55f) else (if (isDark) Color(0x22FFFFFF) else Color(0x180F172A)),
                shape = RoundedCornerShape(22.dp)
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleExpand() },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(accent.copy(alpha = if (enabled) 0.24f else 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (enabled) accent else subColor,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Column {
                    Text(
                        text = title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = titleColor
                    )
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = subColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                KyantLiquidGlassToggle(
                    checked = enabled,
                    accentColor = accent,
                    isDark = isDark,
                    onCheckedChange = onEnabledChange
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = subColor,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(chevronRot)
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
            exit = shrinkVertically(tween(220)) + fadeOut(tween(150))
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                HorizontalDivider(color = if (isDark) Color(0x1CFFFFFF) else Color(0x140F172A))
                content()
            }
        }
    }
}

@Composable
private fun StudioResetButton(
    label: String,
    isDark: Boolean,
    titleColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(if (isDark) Color(0x28FFFFFF) else Color(0xCCFFFFFF))
            .border(
                1.dp,
                if (isDark) Color(0x30FFFFFF) else Color(0x220F172A),
                CircleShape
            )
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.RestartAlt,
            contentDescription = null,
            tint = titleColor,
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = titleColor
        )
    }
}

@Composable
private fun LiveGlassClockPreview(
    enabled: Boolean,
    blurPx: Float,
    rimStrength: Float,
    tintOpacity: Float,
    dispersion: Float,
    refraction: Float
) {
    val previewShape = RoundedCornerShape(24.dp)
    val drift by rememberInfiniteTransition(label = "previewDrift").animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(7000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "driftX"
    )
    val blurDp = (blurPx * 0.28f).dp
    val caShift = (dispersion * 0.22f).dp
    val refrGlow = (refraction / 48f).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(106.dp)
            .clip(previewShape)
            .border(1.dp, Color.White.copy(alpha = 0.45f), previewShape),
        contentAlignment = Alignment.Center
    ) {
        // Mini sky + mountain ridge wallpaper reacting to Blur slider
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(if (enabled && blurPx > 0.4f) Modifier.blur(blurDp) else Modifier)
        ) {
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(Color(0xFF4F8CD9), Color(0xFF9AC5F4), Color(0xFFEAF3FF))
                )
            )
            val w = size.width
            val h = size.height
            val shift = drift * w * 0.04f
            val farHill = Path().apply {
                moveTo(0f, h)
                lineTo(0f, h * 0.62f)
                quadraticTo(w * 0.30f + shift, h * 0.28f, w * 0.62f + shift, h * 0.66f)
                quadraticTo(w * 0.85f, h * 0.50f, w, h * 0.60f)
                lineTo(w, h)
                close()
            }
            drawPath(farHill, color = Color(0xFF6B93C8))

            val nearHill = Path().apply {
                moveTo(0f, h)
                lineTo(0f, h * 0.78f)
                quadraticTo(w * 0.48f - shift, h * 0.36f, w * 0.88f - shift, h * 0.74f)
                lineTo(w, h * 0.68f)
                lineTo(w, h)
                close()
            }
            drawPath(
                nearHill,
                brush = Brush.verticalGradient(listOf(Color(0xFF6FA02A), Color(0xFF284711)))
            )
        }

        // Crisp chromatic prism ghost layers matching dispersion slider
        if (enabled && dispersion > 0.4f) {
            Text(
                text = "17:23",
                fontSize = 54.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
                color = Color(0xFFFF4D6D).copy(alpha = (0.28f * (dispersion / 12f)).coerceIn(0f, 0.35f)),
                modifier = Modifier.graphicsLayer { translationX = -caShift.toPx() }
            )
            Text(
                text = "17:23",
                fontSize = 54.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
                color = Color(0xFF00E5FF).copy(alpha = (0.28f * (dispersion / 12f)).coerceIn(0f, 0.35f)),
                modifier = Modifier.graphicsLayer { translationX = caShift.toPx() }
            )
        }

        // Main preview clock digits with live rim, tint & clarity feedback
        val mainStyle = if (enabled) {
            TextStyle(
                fontSize = 54.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = (0.38f + tintOpacity * 0.85f + rimStrength * 0.14f).coerceIn(0.28f, 0.96f)),
                        Color(0xFFBDE0FE).copy(alpha = (0.26f + tintOpacity * 0.8f + refrGlow * 0.2f).coerceIn(0.20f, 0.90f)),
                        Color.White.copy(alpha = (0.45f + rimStrength * 0.16f).coerceIn(0.32f, 0.98f))
                    )
                )
            )
        } else {
            TextStyle(
                fontSize = 54.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
                color = Color.White.copy(alpha = 0.88f)
            )
        }
        Text(text = "17:23", style = mainStyle)

        // Subtle live badge
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.30f))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                text = if (!enabled) "STOCK" else if (blurPx <= 0.5f) "CRYSTAL" else "${blurPx.roundToInt()}px FROST",
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp,
                color = Color.White
            )
        }
    }
}

@Composable
private fun ExpressiveOptionToggleRow(
    icon: ImageVector,
    label: String,
    sub: String,
    checked: Boolean,
    accent: Color,
    isDark: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (isDark) Color(0x1BFFFFFF) else Color(0x88FFFFFF))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) accent else (if (isDark) Color(0x8894A3B8) else Color(0xFF64748B)),
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) Color.White else Color(0xFF0F172A)
                )
                Text(
                    text = sub,
                    fontSize = 10.5.sp,
                    color = if (isDark) Color(0x99CBD5E1) else Color(0xFF64748B)
                )
            }
        }
        KyantLiquidGlassToggle(
            checked = checked,
            accentColor = accent,
            isDark = isDark,
            onCheckedChange = onCheckedChange
        )
    }
}

/**
 * Custom MD3 Expressive thick-pill animated slider:
 * - Track smoothly expands on touch/drag
 * - Animated pill thumb with crisp meniscus indicator
 * - Zero experimental Material3 API dependency
 */
@Composable
private fun ExpressivePillSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    isDark: Boolean,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit
) {
    var dragging by remember { mutableStateOf(false) }
    val trackHeight by animateDpAsState(
        targetValue = if (dragging) 20.dp else 14.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "trackH"
    )
    val badgeScale by animateFloatAsState(
        targetValue = if (dragging) 1.08f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "badgeS"
    )
    val fraction = ((value - range.start) / (range.endInclusive - range.start).coerceAtLeast(1e-4f))
        .coerceIn(0f, 1f)

    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onFinished)

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isDark) Color(0xFFE2E8F0) else Color(0xFF1E293B)
            )
            Box(
                modifier = Modifier
                    .scale(badgeScale)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = if (dragging) 0.28f else 0.16f))
                    .padding(horizontal = 9.dp, vertical = 2.dp)
            ) {
                Text(
                    text = valueText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = accent
                )
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp),
            contentAlignment = Alignment.Center
        ) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val trackBg = if (isDark) Color(0x28FFFFFF) else Color(0x3364748B)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(range) {
                        detectTapGestures { offset ->
                            val f = (offset.x / widthPx).coerceIn(0f, 1f)
                            latestOnChange(range.start + f * (range.endInclusive - range.start))
                            latestOnFinished()
                        }
                    }
                    .pointerInput(range) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                dragging = true
                                val f = (offset.x / widthPx).coerceIn(0f, 1f)
                                latestOnChange(range.start + f * (range.endInclusive - range.start))
                            },
                            onDragEnd = {
                                dragging = false
                                latestOnFinished()
                            },
                            onDragCancel = {
                                dragging = false
                                latestOnFinished()
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val f = (change.position.x / widthPx).coerceIn(0f, 1f)
                                latestOnChange(range.start + f * (range.endInclusive - range.start))
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(trackHeight)
                ) {
                    val h = size.height
                    val r = h * 0.5f
                    // Base pill track
                    drawRoundRect(
                        color = trackBg,
                        size = size,
                        cornerRadius = CornerRadius(r, r)
                    )
                    // Active expressive fill
                    val fillW = (size.width * fraction).coerceAtLeast(h)
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(accent.copy(alpha = 0.78f), accent)
                        ),
                        size = Size(fillW, h),
                        cornerRadius = CornerRadius(r, r)
                    )
                    // Expressive vertical pill handle at active end
                    val handleW = 5.dp.toPx()
                    val handleH = h + 6.dp.toPx()
                    val hx = (size.width * fraction).coerceIn(handleW, size.width - handleW)
                    drawLine(
                        color = Color.White,
                        start = Offset(hx, (h - handleH) * 0.5f),
                        end = Offset(hx, (h + handleH) * 0.5f),
                        strokeWidth = handleW,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

/**
 * Kyant0-inspired Liquid Glass Capsule Switch with bouncy spring droplet thumb.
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
            accentColor.copy(alpha = if (isDark) 0.78f else 0.88f)
        } else {
            if (isDark) Color(0x33FFFFFF) else Color(0x66CBD5E1)
        },
        label = "kyantTrackColor"
    )

    Box(
        modifier = Modifier
            .width(50.dp)
            .height(29.dp)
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
                        Color.White.copy(alpha = if (isDark) 0.44f else 0.85f),
                        Color.White.copy(alpha = 0.10f)
                    )
                ),
                size = size,
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = 1.2.dp.toPx())
            )

            val pad = 3.dp.toPx()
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
                        Color(0xFFF1F7FF).copy(alpha = 0.88f),
                        Color(0xFFDCEBFF).copy(alpha = 0.80f)
                    ),
                    center = Offset(cx - thumbR * 0.25f, cy - thumbR * 0.25f),
                    radius = thumbR * 1.35f
                ),
                radius = thumbR,
                center = Offset(cx, cy)
            )
            drawCircle(
                brush = Brush.linearGradient(
                    listOf(Color.White, Color.White.copy(alpha = 0.0f)),
                    start = Offset(cx - thumbR, cy - thumbR),
                    end = Offset(cx + thumbR * 0.4f, cy + thumbR * 0.4f)
                ),
                radius = thumbR - 0.6.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 1.2.dp.toPx())
            )
        }
    }
}
