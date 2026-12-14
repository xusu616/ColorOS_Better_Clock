package com.xvsu.cyproterone

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process

/** 仅模块自身可提交命令；只有模块自身和时钟进程可读结果、交换命令。 */
class ConfigProvider : ContentProvider() {
    override fun onCreate() = true

    @Synchronized
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val context = requireNotNull(context)
        val ownUid = Binder.getCallingUid() == Process.myUid()
        val clockUid = context.packageManager.getPackageUid(CLOCK_PACKAGE, 0)
        check(ownUid || Binder.getCallingUid() == clockUid) { "不允许访问提醒配置" }
        val prefs = preferences(context)
        return when (method) {
            "pending" -> Bundle().apply {
                putString("request", prefs.getString("request", null))
                putString("command", prefs.getString("command", null))
                putString("plan", prefs.getString("submitted", null))
            }
            "report" -> {
                val report = requireNotNull(extras)
                check(prefs.edit().putString("result", report.getString("result"))
                    .putString("completed", report.getString("request")).commit())
                context.contentResolver.notifyChange(URI, null)
                Bundle.EMPTY
            }
            else -> error("未知的配置操作: $method")
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.cyproterone.config"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    companion object {
        const val CLOCK_PACKAGE = "com.coloros.alarmclock"
        const val ACTION = "com.xvsu.cyproterone.APPLY"
        const val PERMISSION = "com.xvsu.cyproterone.CONFIGURE"
        val URI: Uri = Uri.parse("content://com.xvsu.cyproterone.config")
        fun preferences(context: Context) = context.createDeviceProtectedStorageContext()
            .getSharedPreferences("cyproterone_ui", Context.MODE_PRIVATE)
    }
}
