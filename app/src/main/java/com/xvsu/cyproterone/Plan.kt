package com.xvsu.cyproterone

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

data class Plan(
    val uuid: String,
    val anchor: LocalDate,
    val mask: Int,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean,
) {
    init {
        require(uuid.matches(Regex("[0-9a-f]{32}")))
        FortnightRule(anchor, mask)
        LocalTime.of(hour, minute)
    }
    val rule get() = FortnightRule(anchor, mask)
    val time get() = LocalTime.of(hour, minute)
    fun encode(): String = JSONObject().put("uuid", uuid).put("anchor", anchor.toString())
        .put("mask", mask).put("hour", hour).put("minute", minute).put("enabled", enabled).toString()

    companion object {
        fun draft() = Plan(UUID.randomUUID().toString().replace("-", ""), LocalDate.now(),
            FortnightRule.EVERY_OTHER_DAY, 9, 0, false)
        fun decode(value: String): Plan {
            val json = JSONObject(value)
            return Plan(json.getString("uuid"), LocalDate.parse(json.getString("anchor")),
                json.getInt("mask"), json.getInt("hour"), json.getInt("minute"), json.getBoolean("enabled"))
        }
    }
}
