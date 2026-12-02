package com.example.dumb_app.feature.workout

import android.app.DatePickerDialog
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.EditText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.dumb_app.core.network.NetworkModule
import com.example.dumb_app.core.repository.TrainingRepository
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.SmallTopAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold


/* ================= 工具 ================= */

/** 仅保留数字的 TextWatcher */
private fun numWatcher(onChanged: (String) -> Unit) = object : TextWatcher {
    override fun afterTextChanged(s: Editable?) =
        onChanged(s?.toString()?.filter { it.isDigit() } ?: "")
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
}

/** 显示用顺序号（只对 ActionRow 计数） */
private fun actionOrder(idx: Int, rows: List<PlanRow>): Int =
    rows.take(idx + 1).count { it is PlanRow.ActionRow }

/** 可选的动作列表（你后续可以对齐 taxonomy） */
private val ACTION_OPTIONS = listOf("哑铃弯举", "侧平举", "哑铃锤式弯举","哑铃三头弯举臂屈伸")

/* ================================================================= */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreatePlanScreen(nav: NavController) {
    /* -------- ViewModel -------- */
    val repo = remember { TrainingRepository(NetworkModule.apiService) }
    val vm: CreatePlanViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(clz: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return CreatePlanViewModel(repo) as T
            }
        }
    )
    val ui by vm.uiState.collectAsState()

    /* -------- 生命周期副作用 -------- */
    LaunchedEffect(Unit) { vm.loadExistingPlan() }
    LaunchedEffect(ui.savedSessionId) {
        if (ui.savedSessionId != null) nav.popBackStack()
    }

    /* -------- 日期选择 -------- */
    val ctx = LocalContext.current
    val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    val picker = remember {
        DatePickerDialog(
            ctx,
            { _, y, m, d -> vm.onDateSelected(LocalDate.of(y, m + 1, d)) },
            ui.date.year, ui.date.monthValue - 1, ui.date.dayOfMonth
        )
    }

    /* —— 首个动作行的下标（用于禁删） —— */
    val firstActionIndex = remember(ui.rows) { ui.rows.indexOfFirst { it is PlanRow.ActionRow } }
    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = { Text("新建训练计划") },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            // 告诉 workout 打开弹窗（自定义一个 key）
                            nav.previousBackStackEntry
                                ?.savedStateHandle
                                ?.set("openWorkoutSheet", true)

                            // 回到 workout（如中间有多级栈，这样能直接回到它）
                            nav.popBackStack("workout", inclusive = false)
                        }
                    ) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        /* ================= 整体布局 ================= */
        Column(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)   // ✅ 顶部栏的内边距
                .padding(16.dp)          // ✅ 你原来的 16dp
        ) {
            /* ---- 日期卡片 ---- */
            ElevatedCard(
                Modifier
                    .fillMaxWidth()
                    .clickable { picker.show() }
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("训练日期", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        ui.date.format(fmt),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            /* ================= 列表 ================= */
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                /* —— 列标题：吸顶 —— */
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        tonalElevation = 0.dp
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "顺序",
                                Modifier.weight(0.9f),
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                "动作 / 休息",
                                Modifier.weight(3f),
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                "数量 / 秒",
                                Modifier.weight(1.8f),
                                style = MaterialTheme.typography.labelLarge
                            )
                            Spacer(Modifier.width(40.dp))
                        }
                    }
                    Divider()
                }

                /* —— 行项 —— */
                itemsIndexed(ui.rows) { idx, row ->
                    when (row) {
                        is PlanRow.ActionRow -> {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                /* 顺序号 */
                                Text(
                                    "${actionOrder(idx, ui.rows)}",
                                    Modifier.weight(0.9f),
                                    style = MaterialTheme.typography.titleMedium
                                )

                                /* 动作下拉 */
                                var exp by remember { mutableStateOf(false) }
                                ExposedDropdownMenuBox(
                                    expanded = exp,
                                    onExpandedChange = { exp = !exp },
                                    modifier = Modifier.weight(3f)
                                ) {
                                    OutlinedTextField(
                                        value = row.action,
                                        onValueChange = {},
                                        readOnly = true,
                                        placeholder = { Text("请选择动作") },
                                        trailingIcon = {
                                            ExposedDropdownMenuDefaults.TrailingIcon(
                                                exp
                                            )
                                        },
                                        modifier = Modifier
                                            .menuAnchor()
                                            .fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(
                                        expanded = exp,
                                        onDismissRequest = { exp = false }
                                    ) {
                                        ACTION_OPTIONS.forEach { act ->
                                            DropdownMenuItem(
                                                text = { Text(act) },
                                                onClick = {
                                                    vm.updateActionRow(idx, action = act)
                                                    exp = false
                                                }
                                            )
                                        }
                                    }
                                }

                                /* 数量输入（仍用 EditText 规避 KeyboardOptions 问题） */
                                AndroidView(
                                    factory = { c ->
                                        EditText(c).apply {
                                            inputType = InputType.TYPE_CLASS_NUMBER
                                        }
                                    },
                                    update = { et ->
                                        if (et.tag != true) {
                                            et.tag = true
                                            et.addTextChangedListener(numWatcher { txt ->
                                                vm.updateActionRow(idx, quantity = txt)
                                            })
                                        }
                                        if (et.text.toString() != row.quantity) {
                                            et.setText(row.quantity)
                                            et.setSelection(row.quantity.length)
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1.8f)
                                        .height(56.dp)
                                )

                                /* 删除（第一个动作禁删） */
                                val isFirstAction =
                                    idx == firstActionIndex && firstActionIndex != -1
                                IconButton(
                                    onClick = { if (!isFirstAction) vm.removeRow(idx) },
                                    enabled = !isFirstAction
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = if (isFirstAction) "首个动作不可删除" else "删除动作",
                                        tint = if (isFirstAction)
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                        else
                                            LocalContentColor.current
                                    )
                                }
                            }
                            Divider()
                        }

                        is PlanRow.RestRow -> {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Spacer(Modifier.weight(0.9f))
                                Text(
                                    "休息（秒）",
                                    Modifier.weight(3f),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                AndroidView(
                                    factory = { c ->
                                        EditText(c).apply {
                                            inputType = InputType.TYPE_CLASS_NUMBER
                                        }
                                    },
                                    update = { et ->
                                        if (et.tag != true) {
                                            et.tag = true
                                            et.addTextChangedListener(numWatcher { txt ->
                                                vm.updateRestRow(idx, txt)
                                            })
                                        }
                                        if (et.text.toString() != row.restSeconds) {
                                            et.setText(row.restSeconds)
                                            et.setSelection(row.restSeconds.length)
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1.8f)
                                        .height(56.dp)
                                )
                                Spacer(Modifier.width(40.dp))
                            }
                            Divider()
                        }
                    }
                }
            }

            /* ---- 添加动作 ---- */
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { vm.addRow() },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("添加动作")
            }

            Spacer(Modifier.height(12.dp))

            /* ---- 保存按钮 ---- */
            val actionRows = ui.rows.filterIsInstance<PlanRow.ActionRow>()
            val canSave = actionRows.isNotEmpty() &&
                    actionRows.all { it.action.isNotBlank() && it.quantity.isNotBlank() }

            Button(
                onClick = { vm.savePlan() },
                enabled = canSave && !ui.isLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (ui.isLoading) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("保存训练计划")
            }

            /* ---- 错误提示 ---- */
            ui.error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
