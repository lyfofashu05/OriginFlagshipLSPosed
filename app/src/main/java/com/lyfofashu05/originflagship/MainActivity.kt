package com.lyfofashu05.originflagship

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

data class FeatureItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val defaultEnabled: Boolean = true
)

data class FeatureSection(
    val id: String,
    val title: String,
    val badge: String,
    val accentIcon: ImageVector,
    val items: List<FeatureItem>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OriginFlagshipScreen() {
    val context = LocalContext.current
    val prefs = remember { FlagshipPrefs.getAppPrefs(context) }
    val isActive = remember { ModuleStatus.isModuleActive() }

    val sections = remember {
        listOf(
            FeatureSection(
                id = "base",
                title = "Flagship Base",
                badge = "CORE ENGINE",
                accentIcon = Icons.Rounded.AutoAwesome,
                items = listOf(
                    FeatureItem(
                        FlagshipPrefs.BASE_MASTER,
                        "Flagship Base Engine",
                        "Master toggle for OriginOS flagship system gates & hooks",
                        Icons.Rounded.AutoAwesome
                    ),
                    FeatureItem(
                        FlagshipPrefs.BASE_REALTIME_BLUR,
                        "Native Real-Time Blur",
                        "Unlock hardware RenderEffect & live window blur layers",
                        Icons.Rounded.BlurOn
                    ),
                    FeatureItem(
                        FlagshipPrefs.BASE_QS_GLASS,
                        "Control Center & QS Liquid Glass",
                        "Frosted QS sliders, header pills & 2x2 / 2x4 music glass",
                        Icons.Rounded.Tune
                    ),
                    FeatureItem(
                        FlagshipPrefs.BASE_ORIGIN_ISLAND,
                        "Origin Island & Dynamic Glass",
                        "Enable live capsule pills, Drag & Go & island glass hooks",
                        Icons.Rounded.Adjust
                    ),
                    FeatureItem(
                        FlagshipPrefs.BASE_HEADSUP_GLASS,
                        "Heads-Up Notification Glass",
                        "Translucent floating glass on incoming heads-up banners",
                        Icons.Rounded.NotificationsActive
                    ),
                    FeatureItem(
                        FlagshipPrefs.BASE_FLAGSHIP_SPOOF,
                        "Flagship Tier Capabilities",
                        "Spoof X-series tier, high-end Gfx & FtFeature gates",
                        Icons.Rounded.Memory
                    )
                )
            ),
            FeatureSection(
                id = "lockscreen_clock",
                title = "Lockscreen Clock + Widgets Glass",
                badge = "LOCKSCREEN",
                accentIcon = Icons.Rounded.Schedule,
                items = listOf(
                    FeatureItem(
                        FlagshipPrefs.LS_CLOCK_WIDGETS_GLASS,
                        "Clock + Widgets Liquid Glass",
                        "Real-time translucent glass & depth on lockscreen clock and widgets",
                        Icons.Rounded.LensBlur
                    ),
                    FeatureItem(
                        FlagshipPrefs.LS_CLOCK_RIM_LIGHT,
                        "Clock Specular Rim Highlights",
                        "Luminous edge refraction & highlight border around clock",
                        Icons.Rounded.Flare
                    ),
                    FeatureItem(
                        FlagshipPrefs.LS_CLOCK_FONT_WEIGHT,
                        "Custom Clock Font & Weight",
                        "Unlock variable glyph thickness & flagship clock typography",
                        Icons.Rounded.FormatBold
                    )
                )
            ),
            FeatureSection(
                id = "shortcuts",
                title = "Shortcuts Glass",
                badge = "AGSL 48DP",
                accentIcon = Icons.Rounded.TouchApp,
                items = listOf(
                    FeatureItem(
                        FlagshipPrefs.LS_SHORTCUTS_GLASS,
                        "Shortcuts Liquid Glass Discs",
                        "Replace OEM shortcuts with full 48dp AGSL liquid glass discs",
                        Icons.Rounded.TouchApp
                    ),
                    FeatureItem(
                        FlagshipPrefs.LS_SHORTCUTS_RIM_HIGHLIGHT,
                        "Dual-Corner Rim Highlights",
                        "Top-left & bottom-right specular rim lighting on shortcut discs",
                        Icons.Rounded.Flare
                    ),
                    FeatureItem(
                        FlagshipPrefs.LS_SHORTCUTS_ENLARGED_ICON,
                        "Enlarged Centered Icons & Swipe",
                        "Larger centered glyphs with smooth swipe-up finger tracking",
                        Icons.Rounded.CenterFocusStrong
                    )
                )
            ),
            FeatureSection(
                id = "launcher",
                title = "Launcher Flagship",
                badge = "HOME & RECENTS",
                accentIcon = Icons.Rounded.DashboardCustomize,
                items = listOf(
                    FeatureItem(
                        FlagshipPrefs.LAUNCHER_FLAGSHIP,
                        "Launcher & Recents Flagship Mode",
                        "Unlock flagship spring physics, recents blur & launcher flags",
                        Icons.Rounded.DashboardCustomize
                    ),
                    FeatureItem(
                        FlagshipPrefs.LAUNCHER_FOLDER_BLUR,
                        "Folder & Drawer Glass Blur",
                        "Real-time background blur for expanded folders & app drawer",
                        Icons.Rounded.FolderSpecial
                    ),
                    FeatureItem(
                        FlagshipPrefs.LAUNCHER_DOCK_BLUR,
                        "Dock & Recents Card Blur",
                        "Enable native real-time blur on launcher dock & recents stack",
                        Icons.Rounded.Dock
                    )
                )
            )
        )
    }

    val toggleStates = remember {
        mutableStateMapOf<String, Boolean>().apply {
            sections.flatMap { it.items }.forEach { item ->
                this[item.key] = prefs.getBoolean(item.key, item.defaultEnabled)
            }
        }
    }

    val activeCount = toggleStates.values.count { it }
    val totalCount = toggleStates.size

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(
                            text = "OriginFlagship",
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontWeight = FontWeight.Black,
                                letterSpacing = (-0.8).sp
                            )
                        )
                        Text(
                            text = "Material You • $activeCount of $totalCount features armed",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    FilledTonalIconButton(
                        onClick = { restartTargets(context) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Restart SystemUI & Launcher"
                        )
                    }
                },
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(key = "lsposed_banner") {
                LSPosedStatusBanner(
                    isActive = isActive,
                    activeFeatures = activeCount,
                    totalFeatures = totalCount,
                    onRestartClick = { restartTargets(context) }
                )
            }

            sections.forEach { section ->
                item(key = section.id) {
                    ExpressiveFeatureSectionCard(
                        section = section,
                        toggleStates = toggleStates,
                        onToggle = { key, newValue ->
                            toggleStates[key] = newValue
                            prefs.edit().putBoolean(key, newValue).apply()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun LSPosedStatusBanner(
    isActive: Boolean,
    activeFeatures: Int,
    totalFeatures: Int,
    onRestartClick: () -> Unit
) {
    val containerColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (isActive) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Surface(
        shape = RoundedCornerShape(32.dp),
        color = containerColor,
        tonalElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            containerColor,
                            if (isActive) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.60f)
                            else MaterialTheme.colorScheme.errorContainer
                        )
                    )
                )
                .padding(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isActive) Icons.Rounded.Verified else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onError,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isActive) "LSPosed Module Active" else "LSPosed Module Inactive",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.3).sp
                            ),
                            color = contentColor
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isActive) {
                                "Hooks injected • $activeFeatures/$totalFeatures toggles live • Wallpaper Monet synced"
                            } else {
                                "Enable OriginFlagship in LSPosed Manager & select SystemUI + Launcher"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = contentColor.copy(alpha = 0.85f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = contentColor.copy(alpha = 0.12f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Dynamic Wallpaper Colors",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = contentColor
                            )
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    FilledTonalButton(
                        onClick = onRestartClick,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Apply",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ExpressiveFeatureSectionCard(
    section: FeatureSection,
    toggleStates: Map<String, Boolean>,
    onToggle: (String, Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = section.accentIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.2).sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = section.badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            section.items.forEach { item ->
                val checked = toggleStates[item.key] ?: item.defaultEnabled
                ExpressiveToggleRow(
                    item = item,
                    checked = checked,
                    onCheckedChange = { onToggle(item.key, it) }
                )
            }
        }
    }
}

@Composable
fun ExpressiveToggleRow(
    item: FeatureItem,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val rowBg by animateColorAsState(
        targetValue = if (checked) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "rowBg"
    )

    val iconBg by animateColorAsState(
        targetValue = if (checked) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "iconBg"
    )

    val iconTint by animateColorAsState(
        targetValue = if (checked) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "iconTint"
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = rowBg,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = iconBg,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }

            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                thumbContent = if (checked) {
                    {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize)
                        )
                    }
                } else null
            )
        }
    }
}

private fun restartTargets(context: Context) {
    try {
        Runtime.getRuntime().exec(
            arrayOf(
                "su",
                "-c",
                "killall com.android.systemui com.bbk.launcher2 com.android.launcher3 2>/dev/null || true"
            )
        )
        Toast.makeText(context, "Restarting SystemUI & Launcher...", Toast.LENGTH_SHORT).show()
    } catch (t: Throwable) {
        Toast.makeText(context, "Root shell unavailable—soft-reboot in LSPosed", Toast.LENGTH_SHORT).show()
    }
}
