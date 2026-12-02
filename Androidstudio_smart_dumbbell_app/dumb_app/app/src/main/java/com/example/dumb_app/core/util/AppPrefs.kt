package com.example.dumb_app.core.util

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// 顶层扩展：Context.dataStore（文件名：app_settings）
val Context.appDataStore by preferencesDataStore(name = "app_settings")

object AppPrefs {
    private val KEY_REHAB_MODE = booleanPreferencesKey("rehab_mode")

    /** 读取康复模式（默认为 false） */
    fun rehabModeFlow(context: Context): Flow<Boolean> =
        context.appDataStore.data.map { it[KEY_REHAB_MODE] ?: false }

    /** 写入康复模式 */
    suspend fun setRehabMode(context: Context, enabled: Boolean) {
        context.appDataStore.edit { it[KEY_REHAB_MODE] = enabled }
    }
}
