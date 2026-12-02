@file:Suppress("FunctionName")

package com.example.dumb_app.feature.profile

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 底部保存条：无 TopBar、无图标、无实验 API */
@Composable
fun SaveBar(
    enabled: Boolean,
    saving: Boolean,
    onSave: () -> Unit
) {
    Surface(tonalElevation = 2.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.End
        ) {
            Button(
                enabled = enabled && !saving,
                onClick = onSave
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp).padding(end = 8.dp),
                        strokeWidth = 2.dp
                    )
                }
                Text("保存")
            }
        }
    }
}

/** 纯数字输入（带小数）、支持校验提示；不使用 KeyboardOptions */
@Composable
fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    unitText: String,                // 单位显示在 trailingIcon
    isError: Boolean,
    supportingText: String? = null,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.matches(Regex("""\d*\.?\d*"""))) onValueChange(it) },
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        supportingText = { if (!supportingText.isNullOrBlank()) Text(supportingText!!) },
        trailingIcon = { Text(unitText) },
        modifier = modifier.fillMaxWidth()
    )
}

/** 稳定版“选项行”选择器：用 Button/OutlinedButton 实现，无实验 API */
@Composable
fun <T> OptionRowSelector(
    options: List<T>,
    optionLabel: (T) -> String,
    value: T,
    onChange: (T) -> Unit
) {
    val scroll = rememberScrollState()
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { opt ->
            val selected = (opt == value)
            if (selected) {
                Button(onClick = { onChange(opt) }) { Text(optionLabel(opt)) }
            } else {
                OutlinedButton(onClick = { onChange(opt) }) { Text(optionLabel(opt)) }
            }
        }
    }
}
