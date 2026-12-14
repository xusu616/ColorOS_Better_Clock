package com.xvsu.cyproterone

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import org.json.JSONObject
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Calendar
import java.util.concurrent.Executors

class ClockModule : XposedModule() {
    @Volatile private var plan: Plan? = null
    @Volatile private var probePlan: Plan? = null
    private lateinit var native: NativeClock
    private lateinit var storage: SharedPreferences
    private val worker = Executors.newSingleThreadExecutor()
    private var mainProcess = false
    private var supported = false

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        mainProcess = param.processName == ConfigProvider.CLOCK_PACKAGE
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (!mainProcess || param.packageName != ConfigProvider.CLOCK_PACKAGE) return
        native = NativeClock(param.classLoader)
        installScheduleHooks()
        // U/V 等短方法可能已被 ART 内联到续订调用方；只对已确认的调度类取消优化。
        val stateManager = param.classLoader.loadClass("com.oplus.alarmclock.alarmclock.AlarmStateManager")
        for (method in stateManager.declaredMethods + native.utils.declaredMethods.filter {
            it.name in setOf("U", "X", "E", "C", "X0", "Y0", "A0", "R", "N", "M")
        }) {
            check(deoptimize(method)) { "无法取消调度调用方的内联优化：${method.name}" }
        }
        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        hook(attach).intercept { chain ->
            val result = chain.proceed()
            val context = chain.thisObject as Application
            storage = context.createDeviceProtectedStorageContext()
                .getSharedPreferences("cyproterone_hook", Context.MODE_PRIVATE)
            supported = context.packageManager.getPackageInfo(ConfigProvider.CLOCK_PACKAGE, 0).longVersionCode == 16008028L
            if (supported) plan = storage.getString("plan", null)?.let(Plan::decode)
            result
        }
        val appClass = param.classLoader.loadClass("com.oplus.alarmclock.AlarmClockApplication")
        hook(appClass.getDeclaredMethod("onCreate")).intercept { chain ->
            val result = chain.proceed()
            val context = chain.thisObject as Application
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val pending = goAsync()
                    worker.execute { try { handleRequest(context) } finally { pending.finish() } }
                }
            }
            val filter = IntentFilter(ConfigProvider.ACTION)
            ContextCompat.registerReceiver(context, receiver, filter, ConfigProvider.PERMISSION,
                null, ContextCompat.RECEIVER_EXPORTED)
            worker.execute { handleRequest(context) }
            Log.i(TAG, "API 102 hooks installed; local recurrence loaded")
            result
        }
    }

    private fun owned(alarm: Any): Plan? {
        if (!supported) return null
        val uuid = native.get(alarm, "y")
        return plan?.takeIf { uuid == it.uuid } ?: probePlan?.takeIf { uuid == it.uuid }
    }

    private fun next(alarm: Any, reference: Calendar, honorSkip: Boolean, cancellingNow: Boolean = false): Calendar {
        val current = requireNotNull(owned(alarm))
        val time = LocalTime.of(native.get(alarm, "j") as Int, native.get(alarm, "o") as Int)
        val skipMillis = native.get(alarm, "D") as Long
        val after = Instant.ofEpochMilli(reference.timeInMillis)
        val zone = reference.timeZone.toZoneId()
        val skip = if (honorSkip && skipMillis > 0) Instant.ofEpochMilli(skipMillis)
            else if (cancellingNow) current.rule.next(after, time, zone) else null
        return (reference.clone() as Calendar).apply {
            timeInMillis = current.rule.next(after, time, zone, skip).toEpochMilli()
        }
    }

    private fun installScheduleHooks() {
        for (method in listOf(native.next, native.nextWithSkip)) {
            hook(method).intercept { chain ->
                val alarm = chain.getArg(0)!!
                if (owned(alarm) == null) chain.proceed()
                else next(alarm, chain.getArg(1) as Calendar, method == native.nextWithSkip)
            }
        }
        hook(native.skipNext).intercept { chain ->
            val alarm = chain.getArg(0)!!
            if (owned(alarm) == null) chain.proceed()
            else next(alarm, chain.getArg(1) as Calendar? ?: Calendar.getInstance(), true, cancellingNow = true)
        }
        hook(native.previous).intercept { chain ->
            val alarm = chain.getArg(0)!!
            val current = owned(alarm)
            if (current == null) chain.proceed() else {
                val time = LocalTime.of(native.get(alarm, "j") as Int, native.get(alarm, "o") as Int)
                current.rule.previous(Instant.ofEpochMilli(chain.getArg(1) as Long), time,
                    ZoneId.systemDefault(), respectStart = false)!!.toEpochMilli()
            }
        }
        for (method in listOf(native.isRepeated, native.continues)) {
            hook(method).intercept { chain ->
                if (owned(chain.thisObject!!) != null) true else chain.proceed()
            }
        }
        hook(native.description).intercept { chain ->
            val current = owned(chain.getArg(5)!!)
            if (current == null) chain.proceed() else if (current.mask == FortnightRule.EVERY_OTHER_DAY)
                "隔一天 · 每 14 天循环" else "每 14 天循环 · ${Integer.bitCount(current.mask)} 天"
        }
    }

    private fun handleRequest(context: Context) {
        var request: String? = null
        try {
            val pending = context.contentResolver.call(ConfigProvider.URI, "pending", null, null) ?: return
            request = pending.getString("request") ?: return
            if (request == storage.getString("handled", null)) return
            val version = context.packageManager.getPackageInfo(ConfigProvider.CLOCK_PACKAGE, 0).longVersionCode
            check(version == 16008028L) { "当前时钟版本未适配：$version（仅验证 16.8.28）" }
            val command = pending.getString("command")
            if (command == "apply") {
                val desired = Plan.decode(requireNotNull(pending.getString("plan")))
                val old = plan
                check(old == null || old.uuid == desired.uuid) { "已有周期配置，请先恢复原配置，避免重复创建" }
                check(storage.edit().putString("plan", desired.encode()).commit()) { "周期配置无法持久保存" }
                plan = desired
                native.apply(context, desired)
            } else {
                check(command == "probe") { "不支持的命令：$command" }
            }
            val current = plan
            val alarm = current?.let { native.find(context, it.uuid) }
            val diagnostic = verifyHooks(current ?: Plan.draft())
            val result = JSONObject().put("ok", true).put("version", "16.8.28")
                .put("message", diagnostic).put("alarmId", alarm?.let { native.get(it, "k") } ?: 0L)
                .put("enabled", alarm?.let { native.get(it, "S") } ?: false)
                .put("appliedPlan", current?.encode())
                .put("request", request)
            if (alarm != null && native.get(alarm, "S") == true) {
                val next = NativeClock.invoke(native.nextWithSkip, null, alarm, Calendar.getInstance(), TAG) as Calendar
                result.put("next", next.timeInMillis)
            }
            report(context, request, result.toString())
            check(storage.edit().putString("handled", request).commit())
        } catch (error: Exception) {
            // 跨进程 I/O、厂商版本、反射和数据库是信任边界；失败明确返回界面，不假报已应用。
            Log.e(TAG, "Clock command failed", error)
            if (request != null) {
                try {
                    report(context, request, JSONObject().put("ok", false)
                        .put("message", "应用未完成：${error.message}").put("request", request).toString())
                } catch (reportError: Exception) { Log.e(TAG, "Unable to report command failure", reportError) }
            }
        }
    }

    private fun report(context: Context, request: String, result: String) {
        context.contentResolver.call(ConfigProvider.URI, "report", null, Bundle().apply {
            putString("request", request); putString("result", result)
        })
    }

    /** 只构造内存模型，不创建数据库行，也不安排真实响铃。 */
    private fun verifyHooks(base: Plan): String {
        val probe = base.copy(uuid = "0000000000000000000000000000c102", mask = FortnightRule.EVERY_OTHER_DAY)
        try {
            probePlan = probe
            val alarm = native.model(probe)
            check(NativeClock.invoke(native.isRepeated, alarm) == true)
            check(NativeClock.invoke(native.continues, alarm, Calendar.getInstance()) == true)
            val zone = ZoneId.systemDefault()
            var reference = probe.anchor.atTime(probe.time).atZone(zone).toInstant().minusSeconds(1)
            repeat(400) {
                val calendar = Calendar.getInstance().apply { timeInMillis = reference.toEpochMilli() }
                val expected = probe.rule.next(reference, probe.time, zone)
                val actual = NativeClock.invoke(native.next, null, alarm, calendar, TAG) as Calendar
                check(actual.timeInMillis == expected.toEpochMilli()) { "原生下一次时间与双周模板不一致" }
                reference = expected
            }
            return "Hook 已连接 · 400 次连续周期计算通过"
        } finally { probePlan = null }
    }

    companion object { private const val TAG = "Cyproterone" }
}
