package io.github.tmxia.deepseekr

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.tmxia.deepseekr.api.ApiOrigin





class DebugApiOriginReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val origin = intent.getStringExtra("origin")?.trim().orEmpty()
        if (origin.isEmpty()) return
        ApiOrigin.init(context.applicationContext)
        ApiOrigin.setOverride(origin)
    }
}
