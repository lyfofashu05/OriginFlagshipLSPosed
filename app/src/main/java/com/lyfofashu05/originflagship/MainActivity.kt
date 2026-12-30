package com.lyfofashu05.originflagship

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

// AGSL ambient liquid-glass mesh backdrop behind the 2x2 grid so cards refract live luminous gradients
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
                    onRestartSystemUi = {
                        try {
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
                            // Auto-enable Flagship Base if user turns on a module while Base is off
                            toggleStates[FlagshipPrefs.BASE_MASTER] = true
                            FlagshipPrefs.setEnabled(context, FlagshipPrefs.BASE_MASTER, true)
                        }
                        toggleStates[module.key] = newValue
                        FlagshipPrefs.setEnabled(context, module.key, newValue)
                    }
                )
            }

            item(span = { GridItemSpan(2) }) {
                Kyant0ClockSettingsCard(isDark = isDark)
            }
        }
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
    val glassFill = if (isDark) {
        Brush.linearGradient(
            listOf(Color(0x42182234), Color(0x28101724))
        )
    } else {
        Brush.linearGradient(
            listOf(Color(0xB8FFFFFF), Color(0x78F0F7FF))
        )
    }
    val rimBorder = Brush.linearGradient(
        listOf(
            if (isDark) Color(0x70FFFFFF) else Color(0xE6FFFFFF),
            if (isDark) Color(0x18FFFFFF) else Color(0x45FFFFFF),
            if (isDark) Color(0x387CC6FF) else Color(0x90CBE4FF)
        )
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(glassFill)
            .border(width = 1.25.dp, brush = rimBorder, shape = cardShape)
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
            // Top Row: Glass Icon Badge + Kyant0-style Refractive Liquid Glass Toggle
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

            // Bottom: Module Tag + Bold Module Title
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

            // Capsule track fill
            drawRoundRect(
                color = trackColor,
                size = size,
                cornerRadius = CornerRadius(r, r)
            )

            // Subtle glass rim border on track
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

            // Liquid droplet thumb
            val pad = 3.2.dp.toPx()
            val baseThumbR = (h - pad * 2f) * 0.5f
            val thumbR = baseThumbR * thumbScale
            val minX = pad + baseThumbR
            val maxX = w - pad - baseThumbR
            val cx = minX + (maxX - minX) * thumbProgress
            val cy = h * 0.5f

            // Soft drop shadow beneath glass droplet
            drawCircle(
                color = Color.Black.copy(alpha = 0.18f),
                radius = thumbR,
                center = Offset(cx, cy + 1.2.dp.toPx())
            )

            // Translucent luminous glass droplet body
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

            // Top-left specular meniscus highlight inside droplet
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

@Composable
private fun Kyant0ClockSettingsCard(isDark: Boolean) {
    val context = LocalContext.current
    val prefs = remember { FlagshipPrefs.getAppPrefs(context) }
    val cardShape = RoundedCornerShape(28.dp)
    val accent = Color(0xFF00B4D8)
    val titleColor = if (isDark) Color.White else Color(0xFF0D1B2A)
    val subColor = if (isDark) Color(0xB3DCE8F8) else Color(0xFF415A77)

    var enabled by remember {
        mutableStateOf(prefs.getBoolean(FlagshipPrefs.KYANT_CLOCK_ENABLED, FlagshipPrefs.DEF_KYANT_CLOCK_ENABLED))
    }
    var refraction by remember {
        mutableFloatStateOf(
            (prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_REFRACTION_AMOUNT, FlagshipPrefs.DEF_KYANT_CLOCK_REFRACTION_AMOUNT) / 36f)
                .coerceIn(0f, 1f)
        )
    }
    var blurRadius by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_BLUR_RADIUS, FlagshipPrefs.DEF_KYANT_CLOCK_BLUR_RADIUS))
    }
    var rimStrength by remember {
        mutableFloatStateOf(prefs.getFloat(FlagshipPrefs.KYANT_CLOCK_RIM_INTENSITY, FlagshipPrefs.DEF_KYANT_CLOCK_RIM_INTENSITY))
    }

    fun saveBatch(vararg pairs: Pair<String, Any>) {
        val batch = HashMap<String, Any>()
        pairs.forEach { (k, v) -> batch[k] = v }
        FlagshipPrefs.commitAndMirror(context, batch)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(if (isDark) Color(0x66162238) else Color(0xB8FFFFFF))
            .border(
                width = 1.25.dp,
                brush = Brush.linearGradient(
                    listOf(
                        if (isDark) Color(0x70FFFFFF) else Color(0xE6FFFFFF),
                        if (isDark) Color(0x18FFFFFF) else Color(0x45FFFFFF),
                        if (isDark) Color(0x387CC6FF) else Color(0x90CBE4FF)
                    )
                ),
                shape = cardShape
            )
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                            .size(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF00B4D8), Color(0xFF7C3AED)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Kyant0 Clock Lens",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = titleColor
                        )
                        Text(
                            text = "Lockscreen & Editor digits only",
                            fontSize = 11.5.sp,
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

            HorizontalDivider(color = if (isDark) Color(0x1FFFFFFF) else Color(0x1A0F172A))

            KyantClockSliderRow(
                label = "Refraction Lens",
                valueText = "${(refraction * 100f).roundToInt()}%",
                value = refraction,
                range = 0f..1f,
                accent = accent,
                isDark = isDark,
                onValueChange = { refraction = it },
                onFinished = {
                    saveBatch(
                        FlagshipPrefs.KYANT_CLOCK_REFRACTION_AMOUNT to (refraction * 36f),
                        FlagshipPrefs.KYANT_CLOCK_REFRACTION_HEIGHT to (6f + refraction * 24f),
                        FlagshipPrefs.KYANT_CLOCK_CHROMATIC_ABERRATION to (refraction * 5.5f),
                        FlagshipPrefs.KYANT_CLOCK_DEPTH_EFFECT to (refraction > 0.1f)
                    )
                }
            )

            KyantClockSliderRow(
                label = "Backdrop Blur",
                valueText = "${blurRadius.roundToInt()} px",
                value = blurRadius,
                range = 0f..32f,
                accent = Color(0xFF7C3AED),
                isDark = isDark,
                onValueChange = { blurRadius = it },
                onFinished = { saveBatch(FlagshipPrefs.KYANT_CLOCK_BLUR_RADIUS to blurRadius) }
            )

            KyantClockSliderRow(
                label = "Glass & Rim",
                valueText = "${(rimStrength * 100f).roundToInt()}%",
                value = rimStrength,
                range = 0f..2f,
                accent = Color(0xFF06B6D4),
                isDark = isDark,
                onValueChange = { rimStrength = it },
                onFinished = {
                    saveBatch(
                        FlagshipPrefs.KYANT_CLOCK_RIM_INTENSITY to rimStrength,
                        FlagshipPrefs.KYANT_CLOCK_TINT_OPACITY to (0.06f + rimStrength * 0.10f).coerceIn(0f, 0.35f)
                    )
                }
            )
        }
    }
}

@Composable
private fun KyantClockSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    isDark: Boolean,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit
) {
    val titleColor = if (isDark) Color.White else Color(0xFF0D1B2A)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = titleColor)
            Text(text = valueText, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            onValueChangeFinished = onFinished,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = if (isDark) Color(0x30FFFFFF) else Color(0x330D1B2A)
            )
        )
    }
}
