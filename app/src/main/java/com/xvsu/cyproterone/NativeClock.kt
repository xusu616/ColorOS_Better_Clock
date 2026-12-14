package com.xvsu.cyproterone

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.Calendar

/** 仅适配从 c.apk 验证过的 ColorOS 时钟 16.8.28。所有反射签名在写入前解析。 */
internal class NativeClock(loader: ClassLoader) {
    val alarmClass: Class<*> = loader.loadClass("u5.s0")
    val utils: Class<*> = loader.loadClass("u5.q2")
    val repeat: Class<*> = loader.loadClass("u5.o3")
    private val getters = listOf("y", "j", "o", "k", "S", "C", "D").associateWith { alarmClass.getDeclaredMethod(it) }
    private val constructor = alarmClass.getDeclaredConstructor()
    private val setUuid = alarmClass.getDeclaredMethod("t0", String::class.java)
    private val setHour = alarmClass.getDeclaredMethod("f0", Int::class.javaPrimitiveType)
    private val setMinute = alarmClass.getDeclaredMethod("j0", Int::class.javaPrimitiveType)
    private val setLabel = alarmClass.getDeclaredMethod("h0", String::class.java)
    private val setEnabled = alarmClass.getDeclaredMethod("d0", Boolean::class.javaPrimitiveType)
    private val setVolume = alarmClass.getDeclaredMethod("v0", Int::class.javaPrimitiveType)
    private val list = utils.getDeclaredMethod("c0", Context::class.java)
    private val add = utils.getDeclaredMethod("i", Context::class.java, alarmClass, Boolean::class.javaPrimitiveType)
    private val values = utils.getDeclaredMethod("D", Context::class.java, alarmClass, java.lang.Boolean::class.java)
    private val enable = utils.getDeclaredMethod("L", Context::class.java, alarmClass, Boolean::class.javaPrimitiveType)
    private val disable = utils.getDeclaredMethod("I", Context::class.java, Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
    val next = utils.getDeclaredMethod("V", alarmClass, Calendar::class.java, String::class.java)
    val nextWithSkip = utils.getDeclaredMethod("W", alarmClass, Calendar::class.java, String::class.java)
    val skipNext = utils.getDeclaredMethod("d0", alarmClass, Calendar::class.java)
    val previous = utils.getDeclaredMethod("p0", alarmClass, Long::class.javaPrimitiveType, String::class.java)
    val isRepeated = alarmClass.getDeclaredMethod("U")
    val continues = alarmClass.getDeclaredMethod("V", Calendar::class.java)
    val description = repeat.getDeclaredMethod("b", Context::class.java, Int::class.javaPrimitiveType,
        Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
        alarmClass, Boolean::class.javaPrimitiveType)

    fun get(alarm: Any, name: String): Any = invoke(requireNotNull(getters[name]), alarm)!!
    fun find(context: Context, uuid: String): Any? {
        val matches = (invoke(list, null, context) as List<*>).filterNotNull().filter { get(it, "y") == uuid }
        check(matches.size <= 1) { "发现重复 UUID，已停止写入以避免误操作" }
        return matches.singleOrNull()
    }

    fun model(plan: Plan): Any = constructor.newInstance().also {
        invoke(setUuid, it, plan.uuid)
        invoke(setHour, it, plan.hour)
        invoke(setMinute, it, plan.minute)
        invoke(setLabel, it, "Cyproterone")
        invoke(setEnabled, it, false)
        invoke(setVolume, it, 5)
    }

    fun apply(context: Context, plan: Plan): Any {
        var alarm = find(context, plan.uuid)
        if (alarm == null) {
            alarm = model(plan)
            // 创建时保持关闭；周期配置已落盘后，才允许建立真实调度。
            check((invoke(add, null, context, alarm, false) as Long) > 0) { "系统时钟未能创建闹钟" }
        }
        val id = get(alarm, "k") as Long
        // 只更新模块自己拥有的 UUID；铃声、震动等用户在原生时钟设置的属性保留。
        invoke(setHour, alarm, plan.hour)
        invoke(setMinute, alarm, plan.minute)
        invoke(setEnabled, alarm, plan.enabled)
        val content = invoke(values, null, context, alarm, false) as ContentValues
        content.put("daysofweek", 0)
        content.put("workdaySwitch", 0)
        content.put("holidaySwitch", 0)
        content.put("specialAlarmDays", "#")
        content.put("loopSwitch", 0)
        content.put("garbSwitch", 0)
        content.put("deleteAfterUse", 0)
        content.put("closeOnceNextTime", 0L)
        content.put("closeOncePreviousTime", 0L)
        val uri = Uri.parse("content://com.coloros.alarmclock.alarmclock/alarm/$id")
        check(context.contentResolver.update(uri, content, null, null) == 1) { "系统闹钟写入失败" }
        // 从数据库重新读取，确保重置的原生重复/跳过字段也同步到模型。
        val saved = requireNotNull(find(context, plan.uuid))
        val succeeded = if (plan.enabled) invoke(enable, null, context, saved, true)
            else invoke(disable, null, context, id, false)
        check(succeeded == true) { "系统时钟未能更新调度" }
        return saved
    }

    companion object {
        fun invoke(method: Method, receiver: Any?, vararg args: Any?): Any? {
            try {
                return method.invoke(receiver, *args)
            } catch (error: InvocationTargetException) {
                throw error.targetException
            }
        }
    }
}
