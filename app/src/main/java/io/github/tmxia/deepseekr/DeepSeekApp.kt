package io.github.tmxia.deepseekr

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.app.Application.ActivityLifecycleCallbacks
import io.github.tmxia.deepseekr.api.ApiOrigin
import io.github.tmxia.deepseekr.data.ChatStore
import io.github.tmxia.deepseekr.data.MemoryStore
import io.github.tmxia.deepseekr.data.RoleStore
import io.github.tmxia.deepseekr.data.SettingsStore
import io.github.tmxia.deepseekr.theme.preloadVectorIcons
import io.github.tmxia.deepseekr.ui.session.prewarmMarkdownParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DeepSeekApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main + io.github.tmxia.deepseekr.data.CrashLog.exceptionHandler)
    lateinit var settings: SettingsStore
        private set
    lateinit var chatStore: ChatStore
        private set

    private var activeActivityCount = 0
    private var enteredBackground = false

    override fun onCreate() {
        super.onCreate()
        io.github.tmxia.deepseekr.data.CrashLog.install(this)
        io.github.tmxia.deepseekr.data.MainThreadWatchdog.start()
        ApiOrigin.init(applicationContext)
        io.github.tmxia.deepseekr.api.ApiBase.originProvider = { ApiOrigin.get() }
        io.github.tmxia.deepseekr.data.ReadAloud.init(applicationContext)
        com.tencent.mmkv.MMKV.initialize(applicationContext)
        io.github.tmxia.deepseekr.shared.platform.Platform.attachContext(applicationContext)
        io.github.tmxia.deepseekr.data.KvMigrator.migrateLegacySp(applicationContext)
        settings = SettingsStore()
        MemoryStore.init()
        RoleStore.init()
        io.github.tmxia.deepseekr.data.DebugLog.enabled = settings.debugMode.value
        chatStore = ChatStore(applicationContext, settings, appScope)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                activeActivityCount++
                io.github.tmxia.deepseekr.data.MainThreadWatchdog.visible = true
                // 从后台回到前台：恢复本地中断、可续写的流式回复。
                if (enteredBackground && activeActivityCount > 0) {
                    enteredBackground = false
                    if (::chatStore.isInitialized) chatStore.recoverInterruptedStreams()
                }
            }

            override fun onActivityStopped(activity: Activity) {
                activeActivityCount--
                if (activeActivityCount <= 0) {
                    activeActivityCount = 0
                    enteredBackground = true
                    io.github.tmxia.deepseekr.data.MainThreadWatchdog.visible = false
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        // 后台预热一条到 API 原点的连接，前置冷建连成本；失败静默，不阻塞首帧。
        appScope.launch(Dispatchers.IO) {
            io.github.tmxia.deepseekr.api.warmUpConnection(settings.apiKey.value)
        }
        appScope.launch(Dispatchers.Default) {
            prewarmMarkdownParser()
            preloadVectorIcons(
                applicationContext,
                R.drawable.ic_chevron_right,
                R.drawable.ic_data,
                R.drawable.ic_usage_outline_20,
                R.drawable.ic_globe_lang,
                R.drawable.ic_light,
                R.drawable.ic_moon,
                R.drawable.ic_font_size,
                R.drawable.ic_wand,
                R.drawable.ic_sound,
                R.drawable.ic_sound_muted,
                R.drawable.ic_info_circle,
                R.drawable.ic_doc_edit,
                R.drawable.ic_copy,
                R.drawable.ic_thumb_up,
                R.drawable.ic_thumb_up_filled,
                R.drawable.ic_thumb_down,
                R.drawable.ic_thumb_down_filled,
                R.drawable.ic_speaker,
                R.drawable.ic_refresh,
                R.drawable.ic_share,
                R.drawable.ic_ellipsis,
                R.drawable.ic_sidebar_panel,
                R.drawable.ic_new_chat,
                R.drawable.ic_close,
                R.drawable.ic_search,
                R.drawable.ic_select_chats,
                R.drawable.ic_pin,
                R.drawable.ic_trash,
                R.drawable.ic_chat_item,
                R.drawable.ic_warning,
                R.drawable.ic_think,
                R.drawable.ic_globe,
                R.drawable.ic_add_circle,
                R.drawable.ic_voice_circle,
                R.drawable.ic_send,
                R.drawable.ic_stop,
                R.drawable.whale,
            )
        }
    }
}
