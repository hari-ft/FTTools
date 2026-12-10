package com.pdns.switcher

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Tool(val title: String, val icon: ImageVector, val accent: ToolAccent) {
    PrivateDns("Private DNS", Icons.Rounded.Dns, ToolAccent.Dns),
    ScreenTime("Screen time", Icons.Rounded.Insights, ToolAccent.ScreenTime),
    WhatsAppChat("WhatsApp Chat", Icons.AutoMirrored.Rounded.Chat, ToolAccent.Chat),
    StatusSaver("Status saver", Icons.Rounded.SaveAlt, ToolAccent.Status),
    CallRecordings("Call recordings", Icons.Rounded.RecordVoiceOver, ToolAccent.CallRecordings),
    VideoSplitter("Video splitter", Icons.Rounded.ContentCut, ToolAccent.Splitter),
    ScreenTimeout("Screen timeout", Icons.Rounded.LockClock, ToolAccent.Timeout),
    QrScanner("QR scanner", Icons.Rounded.QrCodeScanner, ToolAccent.Qr),
    ImageClean("Image resize", Icons.Rounded.PhotoSizeSelectLarge, ToolAccent.ImageClean),
    ImagesToPdf("Images to PDF", Icons.Rounded.PictureAsPdf, ToolAccent.Pdf),
    NotificationHistory("Notification history", Icons.Rounded.NotificationsActive, ToolAccent.Notifications),
    AppManager("App manager", Icons.Rounded.Apps, ToolAccent.AppManager),
    BatteryHealth("Battery health", Icons.Rounded.BatteryChargingFull, ToolAccent.Battery),
    DeviceInfo("Device info", Icons.Rounded.PhoneAndroid, ToolAccent.DeviceInfo),
    StorageCleanup("Storage cleanup", Icons.Rounded.CleaningServices, ToolAccent.StorageCleanup),
}

@Composable
fun IconBadge(tool: Tool, size: Dp = 44.dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(tool.accent.brush),
        contentAlignment = Alignment.Center,
    ) {
        Icon(tool.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
fun BrandMark(size: Dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val gap = this.size.width * 0.12f
        val cell = (this.size.width - gap) / 2
        val radius = CornerRadius(cell * 0.3f)
        drawRoundRect(color, Offset.Zero, Size(cell, cell), radius)
        drawRoundRect(color.copy(alpha = 0.75f), Offset(cell + gap, 0f), Size(cell, cell), radius)
        drawRoundRect(color.copy(alpha = 0.75f), Offset(0f, cell + gap), Size(cell, cell), radius)
        drawCircle(color.copy(alpha = 0.5f), cell / 2, Offset(cell * 1.5f + gap, cell * 1.5f + gap))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    tool: Tool? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (tool != null) {
                            IconBadge(tool, 34.dp)
                            Spacer(Modifier.width(12.dp))
                        }
                        Text(title, style = MaterialTheme.typography.titleLarge)
                    }
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        floatingActionButton = floatingActionButton,
        content = content,
    )
}

@Composable
fun StatusCard(title: String, detail: String) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.padding(top = 2.dp).size(22.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
fun SecureGrantCard(startExpanded: Boolean = false) {
    val ctx = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(startExpanded) }
    Card(
        Modifier.fillMaxWidth().clickable { expanded = !expanded },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text("One-time setup needed", style = MaterialTheme.typography.titleMedium)
                    Text("Private DNS needs a permission granted from a computer.", style = MaterialTheme.typography.bodySmall)
                }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = if (expanded) "Hide steps" else "Show steps")
            }
            AnimatedVisibility(expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Android only lets apps change protected settings after this permission is granted. " +
                            "Connect the phone with USB debugging on and run:",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Text(
                            Grants.SECURE_GRANT_COMMAND,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                    FilledTonalButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("adb", Grants.SECURE_GRANT_COMMAND))
                        Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Copy command")
                    }
                }
            }
        }
    }
}
