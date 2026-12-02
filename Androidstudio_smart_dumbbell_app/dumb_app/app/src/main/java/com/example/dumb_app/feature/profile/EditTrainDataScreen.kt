// app/src/main/java/com/example/dumb_app/feature/profile/EditTrainDataScreen.kt
package com.example.dumb_app.feature.profile

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.dumb_app.core.util.UserSession
import androidx.compose.runtime.saveable.rememberSaveable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditTrainDataScreen(navController: NavController) {
    val user = UserSession.currentUser
    val aimOptions = listOf(0 to "无目标", 1 to "手臂", 2 to "肩部", 3 to "胸部", 4 to "背部", 5 to "腿部")

    var aim by rememberSaveable {
        mutableStateOf(aimOptions.firstOrNull { it.first == (user?.aim ?: 0) } ?: aimOptions.first())
    }
    var weightInput by rememberSaveable { mutableStateOf(user?.hwWeight?.takeIf { it > 0f }?.toString().orEmpty()) }

    val viewModel: EditTrainDataViewModel = remember { EditTrainDataViewModel() }
    val ui by viewModel.uiState.collectAsState()

    val w = weightInput.toFloatOrNull()
    val weightErr = w == null || w !in 2.5f..100f
    val canSave = (aim.first != (user?.aim ?: 0)) || ((w ?: 0f) != (user?.hwWeight ?: 0f))

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("训练数据") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.ArrowBack, null)
                    }
                }
            )
        },
        bottomBar = {
            SaveBar(
                enabled = canSave && !weightErr,
                saving = ui is TrainUiState.Loading
            ) {
                viewModel.submit(aim.first, w ?: 0f)
            }
        }
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("训练目标", style = MaterialTheme.typography.titleSmall)
            OptionRowSelector(
                options = aimOptions,
                optionLabel = { it.second },
                value = aim,
                onChange = { aim = it }
            )

            NumberField(
                value = weightInput,
                onValueChange = { weightInput = it },
                label = "训练配重",
                unitText = "kg",
                isError = weightErr,
                supportingText = if (weightErr) "建议范围 2.5–100.0（可带小数）" else null
            )

            // 快捷建议（用普通按钮，避免 Chips/实验 API）
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("2.5","5","7.5").forEach { v ->
                    OutlinedButton(onClick = { weightInput = v }) { Text("${v}kg") }
                }
            }
        }
    }

    LaunchedEffect(ui) {
        if (ui is TrainUiState.Success) {
            navController.previousBackStackEntry?.savedStateHandle?.apply {
                set("aim", aim.first)
                set("trainWeight", w ?: 0f)
            }
            navController.popBackStack()
        }
    }
}


/* 把中文目标映射为后端枚举 Int */
private fun targetToCode(t: String): Int = when (t) {
    "手臂" -> 1; "肩部" -> 2; "胸部" -> 3; "背部" -> 4; "腿部" -> 5
    else   -> 0
}

/* aim Int → 中文，用于初始化 */
private fun aimIntToStr(code: Int): String = when (code) {
    1 -> "手臂"; 2 -> "肩部"; 3 -> "胸部"; 4 -> "背部"; 5 -> "腿部"
    else -> "无目标"
}
