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
    val accent = Color(0xFF00B4D8)
    val titleColor = if (isDark) Color.White else Color(0xFF0B172A)
    val subColor = if (isDark) Color(0xB3DCE8F8) else Color(0xFF475569)

    var enabled by remember {
        mutableStateOf(prefs.getBoolean(FlagshipPrefs.KYANT_CLOCK_ENABLED, FlagshipPrefs.DEF_KYANT_CLOCK_ENABLED))
    }
    var refraction by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_REFRACTION_AMOUNT, FlagshipPrefs.DEF_KYANT_CLOCK_REFRACTION_AMOUNT))
    }
    var bevelDepth by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_REFRACTION_HEIGHT, FlagshipPrefs.DEF_KYANT_CLOCK_REFRACTION_HEIGHT))
    }
    var dispersion by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_CHROMATIC_ABERRATION, FlagshipPrefs.DEF_KYANT_CLOCK_CHROMATIC_ABERRATION))
    }
    var blurRadius by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_BLUR_RADIUS, FlagshipPrefs.DEF_KYANT_CLOCK_BLUR_RADIUS))
    }
    var rimStrength by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_RIM_INTENSITY, FlagshipPrefs.DEF_KYANT_CLOCK_RIM_INTENSITY))
    }
    var depthEnabled by remember {
        mutableStateOf(prefs.getBoolean(FlagshipPrefs.KYANT_CLOCK_DEPTH_EFFECT, FlagshipPrefs.DEF_KYANT_CLOCK_DEPTH_EFFECT))
    }
    var depthStrength by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_DEPTH_STRENGTH, FlagshipPrefs.DEF_KYANT_CLOCK_DEPTH_STRENGTH))
    }
    var edgeSoft by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_EDGE_SOFTNESS, FlagshipPrefs.DEF_KYANT_CLOCK_EDGE_SOFTNESS))
    }
    var tintOpacity by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_TINT_OPACITY, FlagshipPrefs.DEF_KYANT_CLOCK_TINT_OPACITY))
    }
    var vibrance by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_VIBRANCE, FlagshipPrefs.DEF_KYANT_CLOCK_VIBRANCE))
    }
    var gyroEnabled by remember {
        mutableStateOf(prefs.getBoolean(FlagshipPrefs.KYANT_CLOCK_GYRO_LIGHT, FlagshipPrefs.DEF_KYANT_CLOCK_GYRO_LIGHT))
    }

    var expanded by remember { mutableStateOf(false) }
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "chevronRot"
    )

    fun saveBatch(vararg pairs: Pair<String, Any>) {
        val batch = HashMap<String, Any>()
        pairs.forEach { (k, v) -> batch[k] = v }
        FlagshipPrefs.commitAndMirror(context, batch)
    }

    fun applyPreset(p: ClockPreset) {
        refraction = p.refraction
        bevelDepth = p.bevelDepth
        dispersion = p.dispersion
        blurRadius = p.blur
        rimStrength = p.rim
        depthStrength = p.depthStrength
        edgeSoft = p.edgeSoft
        tintOpacity = p.tint
        vibrance = p.vibrance
        gyroEnabled = p.gyro
        depthEnabled = p.depthEnabled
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
        enabled = true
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
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF00B4D8), Color(0xFF7C3AED)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Kyant0 Clock Studio",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = titleColor
                        )
                        Text(
                            text = "HW pyramid blur · Clock & Widgets",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = subColor
                        )
                    }
                }
                KyantLiquidGlassToggle(
                    checked = enabled,
                    accentColor = accent,
                    isDark = isDark,
                    onCheckedChange = {
                        enabled = it
                        saveBatch(FlagshipPrefs.KYANT_CLOCK_ENABLED to it)
                    }
                )
            }

            // Live Interactive Preview
            LiveGlassClockPreview(
                enabled = enabled,
                blurPx = blurRadius,
                rimStrength = rimStrength,
                tintOpacity = tintOpacity,
                dispersion = dispersion,
                refraction = refraction
            )

            // 1-Tap Expressive Presets
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CLOCK_PRESETS.forEach { preset ->
                    val isSelected = enabled
                        && kotlin.math.abs(blurRadius - preset.blur) < 1.2f
                        && kotlin.math.abs(refraction - preset.refraction) < 2.5f
                        && kotlin.math.abs(dispersion - preset.dispersion) < 1.0f
                    val chipScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.04f else 1f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "chipScale"
                    )
                    val chipBg by animateColorAsState(
                        targetValue = if (isSelected) accent else (if (isDark) Color(0x28FFFFFF) else Color(0xCCFFFFFF)),
                        animationSpec = tween(200),
                        label = "chipBg"
                    )
                    Box(
                        modifier = Modifier
                            .scale(chipScale)
                            .clip(CircleShape)
                            .background(chipBg)
                            .border(
                                1.dp,
                                if (isSelected) Color.White.copy(alpha = 0.6f)
                                else (if (isDark) Color(0x30FFFFFF) else Color(0x1F0F172A)),
                                CircleShape
                            )
                            .clickable { applyPreset(preset) }
                            .padding(horizontal = 15.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = preset.label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) Color.White else titleColor
                        )
                    }
                }
            }

            HorizontalDivider(color = if (isDark) Color(0x1CFFFFFF) else Color(0x140F172A))

            // Primary 3 sliders (always visible)
            ExpressivePillSlider(
                label = "Refraction Lens",
                valueText = "${((refraction / 48f) * 100f).roundToInt()}%",
                value = refraction,
                range = 0f..48f,
                accent = Color(0xFF00B4D8),
                isDark = isDark,
                onValueChange = { refraction = it },
                onFinished = { saveBatch(FlagshipPrefs.KYANT_CLOCK_REFRACTION_AMOUNT to refraction) }
            )

            ExpressivePillSlider(
                label = "Frost Blur",
                valueText = "${blurRadius.roundToInt()} px",
                value = blurRadius,
                range = 0f..32f,
                accent = Color(0xFF7C3AED),
                isDark = isDark,
                onValueChange = { blurRadius = it.roundToInt().toFloat() },
                onFinished = {
                    val exactPx = blurRadius.roundToInt().toFloat()
                    blurRadius = exactPx
                    saveBatch(FlagshipPrefs.KYANT_CLOCK_BLUR_RADIUS to exactPx)
                }
            )

            ExpressivePillSlider(
                label = "Specular Rim",
                valueText = "${(rimStrength * 100f).roundToInt()}%",
                value = rimStrength,
                range = 0f..2.2f,
                accent = Color(0xFF06B6D4),
                isDark = isDark,
                onValueChange = { rimStrength = it },
                onFinished = { saveBatch(FlagshipPrefs.KYANT_CLOCK_RIM_INTENSITY to rimStrength) }
            )

            // Expandable All Optics drawer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (isDark) Color(0x22FFFFFF) else Color(0x70E2EBF6))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "All Library Optics (8 controls)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = titleColor
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = subColor,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(chevronRot)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                exit = shrinkVertically(tween(220)) + fadeOut(tween(150))
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    ExpressivePillSlider(
                        label = "Lens Bevel Depth",
                        valueText = "${(((bevelDepth - 2f) / 38f) * 100f).roundToInt().coerceIn(0, 100)}%",
                        value = bevelDepth,
                        range = 2f..40f,
                        accent = Color(0xFF0EA5E9),
                        isDark = isDark,
                        onValueChange = { bevelDepth = it },
                        onFinished = { saveBatch(FlagshipPrefs.KYANT_CLOCK_REFRACTION_HEIGHT to bevelDepth) }
                    )

                    ExpressivePillSlider(
                        label = "Chromatic Dispersion",
                        valueText = "${((dispersion / 12f) * 100f).roundToInt()}%",
                        value = dispersion,
                        range = 0f..12f,
                        accent = Color(0xFFEC4899),
                        isDark = isDark,
                        onValueChange = { dispersion = it },
                        onFinished = { saveBatch(FlagshipPrefs.KYANT_CLOCK_CHROMATIC_ABERRATION to dispersion) }
                    )

                    ExpressivePillSlider(
                        label = "3D Inner Depth",
                        valueText = "${(depthStrength * 100f).roundToInt()}%",
                        value = depthStrength,
                        range = 0f..1f,
                        accent = Color(0xFF6366F1),
                        isDark = isDark,
                        onValueChange = { depthStrength = it },
                        onFinished = {
                            saveBatch(
                                FlagshipPrefs.KYANT_CLOCK_DEPTH_STRENGTH to depthStrength,
                                FlagshipPrefs.KYANT_CLOCK_DEPTH_EFFECT to (depthStrength > 0.02f)
                            )
                            depthEnabled = depthStrength > 0.02f
                        }
                    )

                    ExpressivePillSlider(
                        label = "Edge Softness",
                        valueText = String.format(java.util.Locale.US, "%.1f", edgeSoft),
                        value = edgeSoft,
                        range = 0.5f..6.0f,
                        accent = Color(0xFF14B8A6),
                        isDark = isDark,
                        onValueChange = { edgeSoft = it },
                        onFinished = { saveBatch(FlagshipPrefs.KYANT_CLOCK_EDGE_SOFTNESS to edgeSoft) }
                    )

                    ExpressivePillSlider(
                        label = "Glass Tint Veil",
                        valueText = "${(tintOpacity * 100f).roundToInt()}%",
                        value = tintOpacity,
                        range = 0f..0.45f,
                        accent = Color(0xFF64748B),
                        isDark = isDark,
                        onValueChange = { tintOpacity = it },
                        onFinished = { saveBatch(FlagshipPrefs.KYANT_CLOCK_TINT_OPACITY to tintOpacity) }
                    )

                    ExpressivePillSlider(
                        label = "Color Vibrance",
                        valueText = "${(vibrance * 100f).roundToInt()}%",
                        value = vibrance,
                        range = 0.8f..2.0f,
                        accent = Color(0xFFF59E0B),
                        isDark = isDark,
                        onValueChange = { vibrance = it },
                        onFinished = { saveBatch(FlagshipPrefs.KYANT_CLOCK_VIBRANCE to vibrance) }
                    )

                    HorizontalDivider(color = if (isDark) Color(0x18FFFFFF) else Color(0x120F172A))

                    ExpressiveOptionToggleRow(
                        icon = Icons.Rounded.ScreenRotation,
                        label = "Gyroscope Caustics",
                        sub = "Live tilt specular light",
                        checked = gyroEnabled,
                        accent = Color(0xFF00B4D8),
                        isDark = isDark,
                        onCheckedChange = {
                            gyroEnabled = it
                            saveBatch(FlagshipPrefs.KYANT_CLOCK_GYRO_LIGHT to it)
                        }
                    )

                    ExpressiveOptionToggleRow(
                        icon = Icons.Rounded.ViewInAr,
                        label = "3D Depth Shading",
                        sub = "Opposite bevel shadow",
                        checked = depthEnabled,
                        accent = Color(0xFF6366F1),
                        isDark = isDark,
                        onCheckedChange = {
                            depthEnabled = it
                            saveBatch(FlagshipPrefs.KYANT_CLOCK_DEPTH_EFFECT to it)
                        }
                    )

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
                            .clickable { applyPreset(CLOCK_PRESETS.first()) }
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
                            text = "Reset to Crystal Defaults",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = titleColor
                        )
                    }
                }
            }
        }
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
