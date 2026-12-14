package com.xvsu.cyproterone

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var draft by mutableStateOf<Plan?>(null)
    private var status by mutableStateOf("尚未检查模块连接")
    private var result by mutableStateOf<JSONObject?>(null)
    private var waiting by mutableStateOf(false)
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = ConfigProvider.preferences(this)
        draft = prefs.getString("draft", null)?.let(Plan::decode) ?: Plan.draft().also { save(it) }
        contentResolver.registerContentObserver(ConfigProvider.URI, false, observer)
        refresh()
        setContent {
            CyproteroneTheme {
                val current = draft ?: return@CyproteroneTheme
                ScheduleScreen(current, status, result, waiting, ::save, ::pickDate, ::pickTime,
                    { send("apply") }, { send("probe") }, ::openClock)
            }
        }
    }

    override fun onResume() { super.onResume(); refresh() }
    override fun onDestroy() { contentResolver.unregisterContentObserver(observer); super.onDestroy() }

    private fun save(plan: Plan) {
        check(ConfigProvider.preferences(this).edit().putString("draft", plan.encode()).commit())
        draft = plan
    }

    private fun refresh() {
        val prefs = ConfigProvider.preferences(this)
        val pending = prefs.getString("request", null)
        waiting = pending != null && pending != prefs.getString("completed", null)
        result = prefs.getString("result", null)?.let(::JSONObject)
        status = if (waiting) "等待时钟响应；若长时间无响应，请在框架中启用模块并重启时钟进程。"
            else result?.getString("message") ?: "尚未连接。请先在支持 API 102 的框架中启用模块，作用域选择“时钟”。"
    }

    private fun send(command: String) {
        val current = requireNotNull(draft)
        // Android 11+ 的包可见性是双向独立的；URI 授权让时钟能发现模块 Provider。
        grantUriPermission(ConfigProvider.CLOCK_PACKAGE, ConfigProvider.URI,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val request = UUID.randomUUID().toString()
        check(ConfigProvider.preferences(this).edit().putString("request", request)
            .putString("command", command).putString("submitted", current.encode()).commit())
        refresh()
        // 正在运行时由受签名权限保护的动态接收器处理；冷启动时由 onCreate 读取待办。
        sendBroadcast(Intent(ConfigProvider.ACTION).setPackage(ConfigProvider.CLOCK_PACKAGE))
        openClock()
    }

    private fun openClock() {
        val intent = packageManager.getLaunchIntentForPackage(ConfigProvider.CLOCK_PACKAGE)
        if (intent == null) { status = "未找到 ColorOS 时钟"; return }
        try { startActivity(intent) }
        catch (error: ActivityNotFoundException) { status = "无法打开时钟：${error.message}" }
    }

    private fun pickDate() {
        val current = requireNotNull(draft)
        DatePickerDialog(this, { _, year, month, day ->
            save(current.copy(anchor = LocalDate.of(year, month + 1, day)))
        }, current.anchor.year, current.anchor.monthValue - 1, current.anchor.dayOfMonth).show()
    }

    private fun pickTime() {
        val current = requireNotNull(draft)
        TimePickerDialog(this, { _, hour, minute -> save(current.copy(hour = hour, minute = minute)) },
            current.hour, current.minute, true).show()
    }
}

private val DateLabel = DateTimeFormatter.ofPattern("M月d日 EEEE", java.util.Locale.SIMPLIFIED_CHINESE)
private val Weekday = DateTimeFormatter.ofPattern("EEEEE", java.util.Locale.SIMPLIFIED_CHINESE)

@Composable
private fun ScheduleScreen(
    plan: Plan, status: String, result: JSONObject?, waiting: Boolean,
    onChange: (Plan) -> Unit, pickDate: () -> Unit, pickTime: () -> Unit,
    apply: () -> Unit, probe: () -> Unit, openClock: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val upcoming = remember(plan) {
        val zone = ZoneId.systemDefault()
        var reference = Instant.now()
        List(8) {
            plan.rule.next(reference, plan.time, zone).also { reference = it }.atZone(zone)
        }
    }
    Surface(Modifier.fillMaxSize(), color = colors.surface) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Cyproterone", style = type.headlineMedium, fontWeight = FontWeight.SemiBold)
                    Text("双周有序，提醒如期", style = type.bodyLarge, color = colors.onSurfaceVariant)
                }
                Surface(shape = MaterialTheme.shapes.large, color = colors.primaryContainer) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("14 天 · 无限循环", style = type.titleLarge, color = colors.onPrimaryContainer)
                        Text("以起始日期为第 1 天，完整重复这两周的选择。跨周、跨月、跨年都不重置。",
                            color = colors.onPrimaryContainer, style = type.bodyMedium)
                    }
                }
                Row(Modifier.fillMaxWidth().toggleable(plan.enabled, role = Role.Switch,
                    onValueChange = { onChange(plan.copy(enabled = it)) }).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("启用这条提醒", style = type.titleMedium)
                        Text("更改后点击下方“应用到系统时钟”", style = type.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Switch(plan.enabled, onCheckedChange = null)
                }
                HorizontalDivider(color = colors.outlineVariant)
                Text("提醒安排", style = type.labelLarge, color = colors.primary)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(pickDate, Modifier.weight(1f)) {
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text("第 1 天", style = type.labelSmall)
                            Text(plan.anchor.toString(), style = type.titleMedium)
                        }
                    }
                    OutlinedButton(pickTime, Modifier.weight(1f)) {
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text("提醒时间", style = type.labelSmall)
                            Text(plan.time.format(DateTimeFormatter.ofPattern("HH:mm")), style = type.titleMedium)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(plan.mask == FortnightRule.EVERY_OTHER_DAY,
                        { onChange(plan.copy(mask = FortnightRule.EVERY_OTHER_DAY)) }, { Text("隔一天") })
                    FilterChip(plan.mask == 1, { onChange(plan.copy(mask = 1)) }, { Text("每两周一次") })
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(2) { week ->
                        Text("第 ${week + 1} 周", style = type.labelMedium, color = colors.onSurfaceVariant)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(7) { day ->
                                val index = week * 7 + day
                                val selected = plan.mask and (1 shl index) != 0
                                val date = plan.anchor.plusDays(index.toLong())
                                val last = selected && Integer.bitCount(plan.mask) == 1
                                Surface(modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.medium,
                                    color = if (selected) colors.primary else colors.surfaceVariant,
                                    contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant) {
                                    Column(Modifier.toggleable(selected, enabled = !last, role = Role.Checkbox,
                                        onValueChange = { onChange(plan.copy(mask = plan.mask xor (1 shl index))) })
                                        .padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(date.format(Weekday), style = type.labelMedium)
                                        Text("${index + 1}", style = type.titleMedium)
                                        Text(if (selected) "提醒" else "休息", style = type.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                    Text("数字是周期中的第几天。“隔一天”选择第 1、3、5、7、9、11、13 天，第 15 天继续提醒。",
                        style = type.bodySmall, color = colors.onSurfaceVariant)
                }
                Text("未来提醒预览", style = type.labelLarge, color = colors.primary)
                Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceVariant.copy(alpha = 0.55f)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        upcoming.take(6).forEachIndexed { index, date ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(date.format(DateLabel), style = type.bodyMedium)
                                Text(date.format(DateTimeFormatter.ofPattern("HH:mm")), style = type.bodyMedium,
                                    color = if (index == 0) colors.primary else colors.onSurfaceVariant)
                            }
                        }
                        Text("预览当前编辑的模板；实际启用状态以下方系统回执为准。", style = type.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
                }
                Button(apply, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("应用到系统时钟") }
                if (result?.optString("appliedPlan") != plan.encode()) {
                    Text("当前配置尚未应用到系统时钟", color = colors.primary, style = type.bodySmall)
                }
                HorizontalDivider(color = colors.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("模块连接", style = type.labelLarge, color = colors.primary)
                    Text(status, style = type.bodyMedium,
                        color = if (result?.optBoolean("ok") == false && !waiting) colors.error else colors.onSurfaceVariant)
                    if (!waiting && result?.optBoolean("ok") == true) {
                        val alarmId = result.optLong("alarmId")
                        Text(if (alarmId == 0L) "尚未创建模块闹钟" else
                            "系统闹钟 #$alarmId · ${if (result.optBoolean("enabled")) "已启用" else "已关闭"}", style = type.bodyMedium)
                        if (result.has("next")) Text("系统计算的下一次：" + Instant.ofEpochMilli(result.getLong("next"))
                            .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
                            style = type.bodyMedium)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(probe) { Text("检查连接") }
                        TextButton(openClock) { Text("打开系统时钟") }
                    }
                }
                Text("在支持 API 102 的 Xposed 框架中启用本模块，作用域仅选择时钟。首次启用或升级后需重启时钟进程。铃声、震动和稍后提醒可在系统时钟里调整。",
                    style = type.bodySmall, color = colors.onSurfaceVariant)
                Text("原有的按星期重复的用药闹钟需由你自行关闭，避免两条提醒同时响起。这里的模板只负责提醒，不记录是否已服药。",
                    style = type.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}
