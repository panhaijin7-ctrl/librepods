// SPDX-License-Identifier: GPL-3.0-or-later
package me.kavishdevar.librepods.guard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.service.voice.VoiceInteractionService
import android.util.Log
import me.kavishdevar.librepods.services.AirPodsService

/** Personal build. Only route a physical long press to the already active Muse assistant. */
class MuseShortcut(private val service: AirPodsService) {
    private val prefs = service.getSharedPreferences("guard_private", Context.MODE_PRIVATE)
    private val assistant = ComponentName("com.facebook.aura","com.facebook.aura.assist.HatchVoiceInteractionService")
    private val entry = ComponentName("com.gvoice.air","com.gvoice.air.QuickTriggerActivity")
    private var lastRequest = -5000L
    @Volatile var status = ""
        private set
    val enabled get() = prefs.getBoolean("muse_right", true)

    fun unavailable(): String? = try {
        val activity = service.packageManager.getActivityInfo(entry, 0)
        when {
            !activity.exported || !activity.enabled || !activity.applicationInfo.enabled -> "GVoice Air 快捷入口不可用"
            !VoiceInteractionService.isActiveService(service, assistant) -> "Muse 不是当前助手，已保留原操作"
            else -> null
        }
    } catch (_: Exception) { "无法使用 GVoice Air 快捷入口" }

    fun setRight(value: Boolean) {
        prefs.edit().putBoolean("muse_right",value).apply()
        val sent = runCatching { service.setupStemActions() }.getOrDefault(false)
        status = when {
            !sent -> "已保存，连接耳机后生效"
            value -> unavailable() ?: "已发送配置，请长按右耳试试"
            else -> "已发送原来的长按配置"
        }
    }

    // Called on the main thread. No mic, notification access or assistant settings writes.
    fun trigger(fromStem: Boolean): Boolean {
        if (fromStem && (!enabled || !service.guard.online || service.guard.dead)) return false
        val blocked = unavailable()
        if (blocked != null) {
            status = blocked
            return false
        }
        if (service.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) {
            status = "正在通话或使用语音，暂不唤醒"
            return true
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastRequest < 1500L) return true
        return try {
            val request = Intent("com.gvoice.air.ACTION_TRIGGER_TARGET")
                .setComponent(entry).putExtra("target_id", "muse_voice")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            service.startActivity(request)
            lastRequest = now
            status = if (fromStem) "收到右耳长按，已请求唤醒" else "已请求唤醒 Muse"
            Log.i("LPMuse", if (fromStem) "right-request" else "button-request")
            true
        } catch (_: RuntimeException) {
            status = "唤醒受限，请解锁后重试"
            Log.w("LPMuse", "request-blocked")
            false
        }
    }
}
