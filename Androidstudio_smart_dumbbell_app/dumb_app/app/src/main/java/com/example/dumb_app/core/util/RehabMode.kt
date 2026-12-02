package com.example.dumb_app.core.util

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** 康复模式全局状态（内存+本地持久化） */
object RehabMode {
    private val _enabled = MutableStateFlow(false)
    val enabledFlow: StateFlow<Boolean> = _enabled

    val enabled: Boolean get() = _enabled.value

    // 用于内部持久化操作
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var inited = false

    /** 在应用生命周期里初始化一次（建议在 App 根或任一首屏调用一次即可） */
    fun init(context: Context) {
        if (inited) return
        inited = true
        scope.launch {
            AppPrefs.rehabModeFlow(context).collect { _enabled.value = it }
        }
    }

    /** 同步设置 + 持久化（suspend 版本） */
    suspend fun set(context: Context, value: Boolean) {
        _enabled.value = value
        AppPrefs.setRehabMode(context, value)
    }

    /** 非阻塞便捷写入（UI 里直接用这个） */
    fun setAsync(context: Context, value: Boolean) {
        scope.launch { set(context, value) }
    }

    fun toggleAsync(context: Context) = setAsync(context, !enabled)
}
