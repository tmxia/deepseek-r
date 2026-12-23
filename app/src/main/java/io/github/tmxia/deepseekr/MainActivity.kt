package io.github.tmxia.deepseekr

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.annotation.SuppressLint
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.tmxia.deepseekr.data.ChatStore
import io.github.tmxia.deepseekr.data.CrashLog
import io.github.tmxia.deepseekr.data.SettingsStore
import io.github.tmxia.deepseekr.ui.App
import io.github.tmxia.deepseekr.ui.DrawerGestureBus
import io.github.tmxia.deepseekr.ui.input.importToDraft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    lateinit var settings: SettingsStore
    lateinit var chatStore: ChatStore
    private val registeredReceivers = mutableListOf<BroadcastReceiver>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.exceptionHandler)

    
    
    private val debugInput = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            
            if (intent.getBooleanExtra("newchat", false)) chatStore.newChat()
            val greeting = intent.getIntExtra("greeting", -1)
            if (greeting >= 0) io.github.tmxia.deepseekr.theme.Strings.GreetingDebug.index = greeting
            val text = intent.getStringExtra("text") ?: return
            val sessionId = intent.getStringExtra("session") ?: chatStore.activeId.value
            chatStore.setDraft(sessionId, text)
            if (intent.getBooleanExtra("send", false)) {
                ioScope.launch { chatStore.sendMessage(sessionId) }
            }
        }
    }

    
    
    private val debugVoice = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val vi = io.github.tmxia.deepseekr.ui.input.VoiceInput
            val mode = intent.getIntExtra("mode", 0)
            if (mode < 0) vi.cancel() else {
                vi.debugOverlayMode = mode
                vi.start(applicationContext)
            }
        }
    }

    private fun shareStreamUris(intent: Intent): List<Uri> {
        val uris = ArrayList<Uri>()
        val streamUri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        streamUri?.let { uris.add(it) }
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { uris.add(it) }
            }
        }
        return uris
    }

    private fun handleShareIntent(intent: Intent?) {
        intent ?: return
        if (intent.action != Intent.ACTION_SEND) return
        // 外部分享落到新会话草稿，避免污染当前历史会话。
        chatStore.newChat()
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!text.isNullOrBlank()) {
            chatStore.setDraft(null, text.trim())
        }
        val uris = shareStreamUris(intent)
        if (uris.isNotEmpty()) {
            ioScope.launch {
                val items = uris.mapNotNull {
                    runCatching { importToDraft(this@MainActivity, it) }.getOrNull()
                }
                if (items.isNotEmpty()) chatStore.addDraftAttachments(null, items)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        io.github.tmxia.deepseekr.data.DebugLog.log(
            "lifecycle", "onCreate savedInstanceState=${savedInstanceState != null} " +
                "pid=${android.os.Process.myPid()} " +
                "build=${BuildConfig.BUILD_GIT_HASH}@${BuildConfig.BUILD_TIME}")
        enableEdgeToEdge()
        
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        val app = application as? DeepSeekApp
        if (app != null) {
            settings = app.settings
            chatStore = app.chatStore
        } else {
            io.github.tmxia.deepseekr.api.ApiOrigin.init(applicationContext)
            settings = SettingsStore()
            chatStore = ChatStore(applicationContext, settings, CoroutineScope(SupervisorJob() + Dispatchers.Main + CrashLog.exceptionHandler))
        }
        if (BuildConfig.DEBUG) {
            
            
            val entries = listOf(
                debugInput to IntentFilter("$packageName.DEBUG_INPUT"),
                debugVoice to IntentFilter("$packageName.DEBUG_VOICE"),
                DebugApiOriginReceiver() to IntentFilter("$packageName.DEBUG_API_ORIGIN"),
            )
            entries.forEach { (receiver, filter) ->
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(receiver, filter, RECEIVER_EXPORTED)
                } else {
                    registerReceiver(receiver, filter)
                }
                registeredReceivers.add(receiver)
            }
        }
        setContent {
            App(settings, chatStore)
        }
        handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    @SuppressLint("MissingSuperCall")
    override fun onSaveInstanceState(outState: Bundle) {
        // 不调用 super：会话/草稿/消息/附件均由 ChatStore 落盘持久化，界面折叠/滚动/预览态不依赖实例状态恢复。
        // 跳过 View 层次与 Compose saveable 状态收集，从根上避免长文本、输入撤销栈等大对象随 stop 事务
        // 撑爆 Binder 单事务上限（TransactionTooLargeException）。configChanges 已覆盖配置变更不重建。
    }

    override fun onStop() {
        super.onStop()
        // 退到后台/即将销毁前同步兜底落盘：异步 persist 来不及完成时，结束态与流式渐进内容不丢。
        if (::chatStore.isInitialized) chatStore.persistAllBlocking()
        if (!isChangingConfigurations &&
            io.github.tmxia.deepseekr.ui.input.VoiceInput.status.value ==
            io.github.tmxia.deepseekr.ui.input.VoiceInput.Status.RECORDING
        ) {
            io.github.tmxia.deepseekr.ui.input.VoiceInput.cancel()
        }
    }

    override fun onDestroy() {
        registeredReceivers.forEach { receiver ->
            try {
                unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
        }
        registeredReceivers.clear()
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        DrawerGestureBus.dispatch(ev)
        // 抽屉手势已接管：后续 MOVE/UP/CANCEL 不再下发下层 Compose，
        // 避免聊天列表被带动滚动、条目按压高亮残留或误触发点击。
        if (DrawerGestureBus.isConsuming() &&
            ev.actionMasked != android.view.MotionEvent.ACTION_DOWN
        ) {
            return true
        }
        return super.dispatchTouchEvent(ev)
    }
}
