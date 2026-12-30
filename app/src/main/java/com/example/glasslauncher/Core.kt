package com.example.glasslauncher

import android.Manifest
import android.app.WallpaperManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.renderscript.*
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlin.concurrent.thread

data class App(val label: String, val pkg: String, val cls: String, val icon: ImageBitmap)
enum class Screen { HOME, DRAWER, SHADE, SETTINGS }

class MainActivity : ComponentActivity() {
    var screen by mutableStateOf(Screen.HOME)
    var apps by mutableStateOf(emptyList<App>())
    var dock by mutableStateOf(emptyList<App>())
    var wall by mutableStateOf<Pair<ImageBitmap, ImageBitmap>?>(null) // обои и их размытая копия
    var shape by mutableIntStateOf(2)
    var themed by mutableStateOf(false)
    var cols by mutableIntStateOf(4)
    var tint by mutableFloatStateOf(0.16f)
    var pinned by mutableStateOf(emptySet<String>())
    var torch by mutableStateOf(false)
    private val prefs by lazy { getSharedPreferences("launcher", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        shape = prefs.getInt("shape", 2)
        themed = prefs.getBoolean("themed", false)
        cols = prefs.getInt("cols", 4)
        tint = prefs.getFloat("tint", 0.16f)
        pinned = prefs.getStringSet("pinned", null)?.toSet() ?: emptySet()
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 1)
        setContent { Launcher(this) }
    }

    override fun onResume() {
        super.onResume()
        val size = windowManager.currentWindowMetrics.bounds
        thread {
            val list = loadApps()
            val paper = loadWall(size.width(), size.height())
            val defaults = listOf(
                Intent(Intent.ACTION_DIAL), Intent(Intent.ACTION_VIEW, Uri.parse("sms:")),
                Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
                Intent("android.media.action.STILL_IMAGE_CAMERA")
            ).mapNotNull { packageManager.resolveActivity(it, 0)?.activityInfo?.packageName }
            val bottom = defaults.mapNotNull { p -> list.find { it.pkg == p } }.ifEmpty { list.take(4) }
            runOnUiThread {
                apps = list; dock = bottom; wall = paper
                if (!prefs.contains("pinned")) {
                    pinned = list.filter { it !in bottom }.take(8).map { it.pkg }.toSet()
                    save()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        screen = Screen.HOME
    }

    fun save() = prefs.edit().putInt("shape", shape).putBoolean("themed", themed).putInt("cols", cols)
        .putFloat("tint", tint).putStringSet("pinned", pinned).apply()

    fun go(intent: Intent) {
        try { startActivity(intent) } catch (e: Exception) {
            Toast.makeText(this, "Недоступно на этом устройстве", Toast.LENGTH_SHORT).show()
        }
    }

    fun go(action: String, pkg: String? = null) {
        val i = Intent(action)
        if (pkg != null) i.data = Uri.parse("package:$pkg")
        go(i)
    }

    fun launch(a: App) {
        screen = Screen.HOME
        go(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(a.pkg, a.cls)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
    }

    fun toggleTorch() {
        try {
            val cm = getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.first {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            cm.setTorchMode(id, !torch)
            torch = !torch
        } catch (e: Exception) {
            Toast.makeText(this, "Фонарик недоступен", Toast.LENGTH_SHORT).show()
        }
    }

    /** true, если можно менять системные настройки; иначе открывает экран выдачи доступа. */
    fun canWrite(): Boolean {
        val ok = Settings.System.canWrite(this)
        if (!ok) go(Settings.ACTION_MANAGE_WRITE_SETTINGS, packageName)
        return ok
    }

    private fun loadApps(): List<App> = packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .filter { it.activityInfo.packageName != packageName }
        .map {
            App(it.loadLabel(packageManager).toString(), it.activityInfo.packageName,
                it.activityInfo.name, render(it.loadIcon(packageManager)))
        }
        .sortedBy { it.label.lowercase() }

    // Адаптивные иконки рисуются без системной маски: форму задаёт лаунчер.
    private fun render(d: Drawable): ImageBitmap {
        val s = 168
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        if (d is AdaptiveIconDrawable) {
            listOfNotNull(d.background, d.foreground).forEach {
                it.setBounds(-s / 4, -s / 4, s + s / 4, s + s / 4); it.draw(c)
            }
        } else {
            c.drawColor(Color.WHITE)
            d.setBounds(s / 8, s / 8, s - s / 8, s - s / 8); d.draw(c)
        }
        return b.asImageBitmap()
    }

    private fun loadWall(w: Int, h: Int): Pair<ImageBitmap, ImageBitmap> {
        val src = try { WallpaperManager.getInstance(this).drawable?.toBitmap() } catch (e: Exception) { null }
        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(full)
        if (src != null) {
            val k = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
            val dw = src.width * k
            val dh = src.height * k
            c.drawBitmap(src, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2),
                Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val p = Paint()
            p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(0xFF10163A.toInt(), 0xFF3B3486.toInt(), 0xFF12616B.toInt()), null, Shader.TileMode.CLAMP)
            c.drawPaint(p)
            listOf(Triple(.1f, .25f, 0xCC38BDF8), Triple(.95f, .5f, 0xCCF27BA5), Triple(.2f, .85f, 0xCC8B6CF6))
                .forEach { (x, y, color) ->
                    p.shader = RadialGradient(w * x, h * y, w * .65f, color.toInt(), 0, Shader.TileMode.CLAMP)
                    c.drawPaint(p)
                }
        }
        // На Android 11 нет RenderEffect, поэтому размываем уменьшенную копию через RenderScript.
        val small = Bitmap.createScaledBitmap(full, w / 8, h / 8, true)
        val blurred = small.copy(Bitmap.Config.ARGB_8888, true)
        val rs = RenderScript.create(this)
        val input = Allocation.createFromBitmap(rs, small)
        val output = Allocation.createFromBitmap(rs, blurred)
        ScriptIntrinsicBlur.create(rs, Element.U8_4(rs)).apply { setRadius(16f); setInput(input); forEach(output) }
        output.copyTo(blurred)
        rs.destroy()
        return full.asImageBitmap() to blurred.asImageBitmap()
    }
}

class Notes : NotificationListenerService() {
    companion object {
        val items = mutableStateListOf<StatusBarNotification>()
        var live: Notes? = null
    }

    private fun refresh() {
        val now = activeNotifications?.filter { it.isClearable } ?: return
        items.clear(); items.addAll(now)
    }

    override fun onListenerConnected() { live = this; refresh() }
    override fun onListenerDisconnected() { live = null }
    override fun onNotificationPosted(sbn: StatusBarNotification?) { refresh() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { refresh() }
}
