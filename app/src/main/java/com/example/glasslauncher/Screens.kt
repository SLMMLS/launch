package com.example.glasslauncher

import android.app.Notification
import android.content.Intent
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*

val Accent = Color(0xFFC7BFFF)
val OnAccent = Color(0xFF211A5E)

// Девятиугольное «печенье» из Material 3 Expressive
val Cookie = GenericShape { s, _ ->
    for (i in 0..120) {
        val a = i * 2 * PI.toFloat() / 120
        val r = s.width / 2 * (0.94f + 0.06f * cos(9 * a))
        val x = s.width / 2 + r * cos(a)
        val y = s.height / 2 + r * sin(a)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}
val shapes: List<Pair<String, Shape>> = listOf(
    "Круг" to CircleShape, "Сквиркл" to RoundedCornerShape(34), "Cookie" to Cookie, "Квадрат" to RoundedCornerShape(16)
)
val Mono = ColorFilter.colorMatrix(ColorMatrix(
    (listOf(45f to 230f, 38f to 224f, 95f to 255f).flatMap { (lo, hi) ->
        val d = (hi - lo) / 255f
        listOf(.3f * d, .59f * d, .11f * d, 0f, lo)
    } + listOf(0f, 0f, 0f, 1f, 0f)).toFloatArray()
))

fun time(pattern: String, d: Date = Date()): String = SimpleDateFormat(pattern, Locale.getDefault()).format(d)

/** Liquid glass: размытые обои под панелью с лёгким увеличением (линза), тонировка и блик по краю. */
@Composable
fun Modifier.glass(m: MainActivity, radius: Dp = 28.dp): Modifier {
    var pos by remember { mutableStateOf(Offset.Zero) }
    var root by remember { mutableStateOf(IntSize.Zero) }
    val shape = RoundedCornerShape(radius)
    return onGloballyPositioned { pos = it.positionInRoot(); root = it.findRootCoordinates().size }
        .clip(shape)
        .drawBehind {
            m.wall?.let { w ->
                scale(1.08f) { drawImage(w.second, dstOffset = IntOffset(-pos.x.toInt(), -pos.y.toInt()), dstSize = root) }
            }
            drawRect(Color.White.copy(alpha = m.tint))
        }
        .border(1.dp, Brush.linearGradient(listOf(
            Color.White.copy(.7f), Color.White.copy(.05f), Color.White.copy(.35f))), shape)
}

fun Modifier.swipe(up: () -> Unit = {}, down: () -> Unit = {}) = pointerInput(Unit) {
    var y = 0f
    detectVerticalDragGestures(
        onDragStart = { y = 0f },
        onDragEnd = { if (y < -80) up() else if (y > 80) down() }
    ) { _, d -> y += d }
}

@Composable
fun Handle(up: () -> Unit = {}, down: () -> Unit = {}) {
    Box(Modifier.fillMaxWidth().height(32.dp).swipe(up, down), Alignment.Center) {
        Box(Modifier.size(40.dp, 5.dp).background(Color.White.copy(.6f), CircleShape))
    }
}

@Composable
fun Launcher(m: MainActivity) {
    MaterialTheme(darkColorScheme(primary = Accent, onPrimary = OnAccent)) {
        BackHandler { m.screen = Screen.HOME }
        Box(Modifier.fillMaxSize()) {
            m.wall?.let { Image(it.first, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            if (m.screen == Screen.HOME) Home(m)
            AnimatedVisibility(m.screen == Screen.DRAWER,
                enter = slideInVertically { it }, exit = slideOutVertically { it }) { Drawer(m) }
            AnimatedVisibility(m.screen == Screen.SHADE,
                enter = slideInVertically { -it }, exit = slideOutVertically { -it }) { Shade(m) }
            AnimatedVisibility(m.screen == Screen.SETTINGS, enter = fadeIn(), exit = fadeOut()) { SettingsScreen(m) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppIcon(m: MainActivity, a: App, label: Boolean = true) {
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier.combinedClickable(onClick = { m.launch(a) }, onLongClick = { menu = true }).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(a.icon, a.label, Modifier.size(56.dp).clip(shapes[m.shape].second),
            colorFilter = if (m.themed) Mono else null)
        if (label) Text(a.label, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        DropdownMenu(menu, { menu = false }) {
            val on = a.pkg in m.pinned
            DropdownMenuItem({ Text(if (on) "Убрать с главного экрана" else "На главный экран") }, {
                m.pinned = if (on) m.pinned - a.pkg else m.pinned + a.pkg; m.save(); menu = false
            })
            DropdownMenuItem({ Text("О приложении") }, {
                menu = false; m.go(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, a.pkg)
            })
            DropdownMenuItem({ Text("Удалить") }, { menu = false; m.go(Intent.ACTION_DELETE, a.pkg) })
        }
    }
}

@Composable
fun Home(m: MainActivity) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(1000) } }
    Column(
        Modifier.fillMaxSize().swipe(up = { m.screen = Screen.DRAWER }, down = { m.screen = Screen.SHADE })
            .systemBarsPadding().padding(16.dp)
    ) {
        Text(time("HH:mm", now), color = Color.White, fontSize = 80.sp, fontWeight = FontWeight.Black)
        Text(time("EEEE, d MMMM", now), color = Color.White, fontSize = 18.sp)
        Spacer(Modifier.height(32.dp))
        LazyVerticalGrid(GridCells.Fixed(m.cols), Modifier.weight(1f), userScrollEnabled = false) {
            items(m.apps.filter { it.pkg in m.pinned }) { AppIcon(m, it) }
        }
        Row(Modifier.fillMaxWidth().glass(m, 36.dp).padding(8.dp), Arrangement.SpaceEvenly) {
            m.dock.forEach { AppIcon(m, it, false) }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().glass(m, 32.dp).clickable { m.screen = Screen.DRAWER }.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, null, tint = Color.White)
            Text("Поиск приложений", Modifier.weight(1f).padding(start = 12.dp), color = Color.White)
            Icon(Icons.Rounded.Tune, "Настройки", Modifier.clickable { m.screen = Screen.SETTINGS }, Color.White)
        }
    }
}

@Composable
fun Drawer(m: MainActivity) {
    var q by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().glass(m, 0.dp).background(Color.Black.copy(.25f)).systemBarsPadding()
        .padding(horizontal = 16.dp)) {
        Handle(down = { m.screen = Screen.HOME })
        TextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
            placeholder = { Text("Поиск") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
        LazyVerticalGrid(GridCells.Fixed(m.cols), contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(m.apps.filter { it.label.contains(q, true) }) { AppIcon(m, it) }
        }
    }
}

data class Tile(val name: String, val icon: ImageVector, val on: Boolean = false, val tap: () -> Unit)

@Composable
fun TileView(t: Tile, mod: Modifier) {
    val fg = if (t.on) OnAccent else Color.White
    Row(
        mod.height(72.dp).clip(RoundedCornerShape(if (t.on) 22.dp else 36.dp))
            .background(if (t.on) Accent else Color.White.copy(.18f)).clickable(onClick = t.tap)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(t.icon, null, tint = fg)
        Text(t.name, Modifier.padding(start = 12.dp), color = fg, fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp, maxLines = 2)
    }
}

@Composable
fun Level(icon: ImageVector, value: Float, change: (Float) -> Unit, done: () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.padding(end = 12.dp), Color.White)
        Slider(value, change, onValueChangeFinished = done)
    }
}

@Composable
fun Shade(m: MainActivity) {
    val cr = m.contentResolver
    val audio = remember { m.getSystemService(AudioManager::class.java) }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
    var volume by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max) }
    var light by remember { mutableFloatStateOf(Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f) }
    var rotate by remember { mutableStateOf(Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0) == 1) }
    val battery = remember {
        m.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }
    val listening = Settings.Secure.getString(cr, "enabled_notification_listeners")?.contains(m.packageName) == true
    val tiles = listOf(
        Tile("Интернет", Icons.Rounded.Wifi) { m.go(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) },
        Tile("Bluetooth", Icons.Rounded.Bluetooth) { m.go(Settings.ACTION_BLUETOOTH_SETTINGS) },
        Tile("Фонарик", Icons.Rounded.FlashlightOn, m.torch) { m.toggleTorch() },
        Tile("Автоповорот", Icons.Rounded.ScreenRotation, rotate) {
            if (m.canWrite()) {
                rotate = !rotate
                Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, if (rotate) 1 else 0)
            }
        },
        Tile("Не беспокоить", Icons.Rounded.DoNotDisturbOn) { m.go("android.settings.ZEN_MODE_SETTINGS") },
        Tile("Экономия заряда", Icons.Rounded.BatterySaver) { m.go(Settings.ACTION_BATTERY_SAVER_SETTINGS) },
        Tile("Режим полёта", Icons.Rounded.AirplanemodeActive) { m.go(Settings.ACTION_AIRPLANE_MODE_SETTINGS) },
        Tile("Геоданные", Icons.Rounded.LocationOn) { m.go(Settings.ACTION_LOCATION_SOURCE_SETTINGS) },
    )
    Column(Modifier.fillMaxSize().glass(m, 0.dp).background(Color.Black.copy(.3f)).systemBarsPadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(time("HH:mm"), color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                        Text("${time("EE, d MMMM")}, заряд $battery%", color = Color.White)
                    }
                    IconButton({ m.screen = Screen.SETTINGS }) {
                        Icon(Icons.Rounded.Settings, "Настройки", tint = Color.White)
                    }
                }
            }
            item {
                Level(Icons.Rounded.LightMode, light, { light = it }) {
                    if (m.canWrite()) {
                        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (light * 255).toInt().coerceAtLeast(1))
                    }
                }
                Level(Icons.Rounded.VolumeUp, volume, {
                    volume = it
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * max).toInt(), 0)
                })
            }
            items(tiles.chunked(2)) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { TileView(it, Modifier.weight(1f)) }
                }
            }
            if (!listening) item {
                TextButton({ m.go(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) {
                    Text("Разрешить показ уведомлений")
                }
            }
            items(Notes.items) { n ->
                val x = n.notification.extras
                Row(Modifier.fillMaxWidth().glass(m, 24.dp).clickable {
                    runCatching { n.notification.contentIntent?.send() }
                    m.screen = Screen.HOME
                }.padding(16.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(x.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: n.packageName,
                            color = Color.White, fontWeight = FontWeight.Bold)
                        Text(x.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: "",
                            color = Color.White.copy(.85f), maxLines = 3)
                    }
                    Icon(Icons.Rounded.Close, "Убрать", Modifier.clickable { Notes.live?.cancelNotification(n.key) },
                        Color.White)
                }
            }
        }
        Handle(up = { m.screen = Screen.HOME })
    }
}

data class Item(val title: String, val sub: String, val icon: ImageVector, val color: Long, val tap: () -> Unit)

// Сгруппированный список как в настройках Android 16
@Composable
fun Group(title: String, rows: List<Item>) {
    Text(title, Modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp), color = Accent)
    rows.forEachIndexed { i, r ->
        val top = if (i == 0) 24.dp else 4.dp
        val bottom = if (i == rows.lastIndex) 24.dp else 4.dp
        Row(
            Modifier.padding(bottom = 2.dp).fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
                .background(Color.White.copy(.15f)).clickable(onClick = r.tap).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(40.dp).background(Color(r.color), CircleShape), Alignment.Center) {
                Icon(r.icon, null, tint = Color.Black.copy(.7f))
            }
            Column(Modifier.padding(start = 16.dp)) {
                Text(r.title, color = Color.White, fontSize = 16.sp)
                Text(r.sub, color = Color.White.copy(.75f), fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun SettingsScreen(m: MainActivity) {
    Column(Modifier.fillMaxSize().glass(m, 0.dp).background(Color.Black.copy(.35f)).systemBarsPadding()
        .verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Настройки", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
        Group("Лаунчер", listOf(
            Item("Форма иконок", shapes[m.shape].first, Icons.Rounded.Category, 0xFFC7BFFF) {
                m.shape = (m.shape + 1) % shapes.size; m.save() },
            Item("Тематические иконки", if (m.themed) "Включены" else "Выключены", Icons.Rounded.Palette, 0xFFFFB4A8) {
                m.themed = !m.themed; m.save() },
            Item("Сетка", "Колонок: ${m.cols}", Icons.Rounded.GridView, 0xFFA8DAB5) {
                m.cols = if (m.cols == 4) 5 else 4; m.save() },
            Item("Стекло", "Матовость ${(m.tint * 100).roundToInt()}%", Icons.Rounded.BlurOn, 0xFF9ED8F0) {
                m.tint = if (m.tint > .3f) .08f else m.tint + .08f; m.save() },
            Item("Лаунчер по умолчанию", "Выбрать главный экран", Icons.Rounded.Home, 0xFFFDD663) {
                m.go(Settings.ACTION_HOME_SETTINGS) },
        ))
        Group("Система", listOf(
            Item("Сеть и интернет", "Wi-Fi, мобильная сеть", Icons.Rounded.Wifi, 0xFF8AB4F8) {
                m.go(Settings.ACTION_WIRELESS_SETTINGS) },
            Item("Подключённые устройства", "Bluetooth", Icons.Rounded.Bluetooth, 0xFF81C995) {
                m.go(Settings.ACTION_BLUETOOTH_SETTINGS) },
            Item("Приложения", "Установленные и по умолчанию", Icons.Rounded.Apps, 0xFFFCAD70) {
                m.go(Settings.ACTION_APPLICATION_SETTINGS) },
            Item("Батарея", "Расход заряда", Icons.Rounded.BatteryFull, 0xFFCCFF90) {
                m.go(Intent.ACTION_POWER_USAGE_SUMMARY) },
            Item("Экран", "Яркость, тема, спящий режим", Icons.Rounded.LightMode, 0xFFD7AEFB) {
                m.go(Settings.ACTION_DISPLAY_SETTINGS) },
            Item("Звук", "Громкость и вибрация", Icons.Rounded.VolumeUp, 0xFFFF8BCB) {
                m.go(Settings.ACTION_SOUND_SETTINGS) },
        ))
    }
}
