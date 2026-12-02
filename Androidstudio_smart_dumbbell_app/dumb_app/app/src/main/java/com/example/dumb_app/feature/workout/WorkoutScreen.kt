package com.example.dumb_app.feature.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material3.*
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.dumb_app.core.connectivity.wifi.WifiScanViewModel
import com.example.dumb_app.feature.record.PlanUiState
import com.example.dumb_app.feature.record.RecordViewModel
import com.example.dumb_app.core.model.Plan.PlanDayDto
import com.example.dumb_app.core.model.Plan.PlanItemDto
import com.example.dumb_app.core.util.TrainingSession
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.ripple.rememberRipple
import com.example.dumb_app.ui.common.*  // RingProgress / GlassCard / ParticleBackground / NeonButton / NeonGradient
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.example.dumb_app.core.taxonomy.exerciseNameOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutScreen(
    nav: NavController,
    vm: RecordViewModel = viewModel(),
    wifiVm: WifiScanViewModel = viewModel()
) {
    // —— 自动重连（若已连接/已配对，就不再重连）
    LaunchedEffect(Unit) {
        val alreadyConnected = when (wifiVm.wsEvents.value) {
            WifiScanViewModel.WsEvent.Connected     -> true
            WifiScanViewModel.WsEvent.Paired        -> true
            is WifiScanViewModel.WsEvent.Error      -> false
            else                                    -> false
        }
        if (!alreadyConnected) {
            wifiVm.getLastHost()?.let { host ->
                wifiVm.connectToDevice(host)
            }
        }
    }


    // —— 供设备下发的 JSON（原逻辑不变）
    fun buildStartTrainingJson(sid: Int, items: List<PlanItemDto>): String {
        return JSONObject().apply {
            put("event", "start_training")
            put("sessionId", sid)
            put("sets", items.size)
            put("items", JSONArray().also { arr ->
                items.forEach { it ->
                    arr.put(JSONObject().apply {
                        put("type", it.type)
                        put("reps", it.number)
                        put("weight", it.tWeight)
                        put("rest", it.rest)
                    })
                }
            })
        }.toString()
    }

    // —— 连接状态（原逻辑不变）
    val wsEvent by wifiVm.wsEvents.collectAsState()
    val connStatus = when (wsEvent) {
        WifiScanViewModel.WsEvent.Connected     -> "已连接设备"
        WifiScanViewModel.WsEvent.Paired        -> "配对完成"
        WifiScanViewModel.WsEvent.PairRequested -> "等待配对确认"
        is WifiScanViewModel.WsEvent.Error      -> "连接失败"
        else                                    -> "未连接设备"
    }

    // —— 计划相关状态（保持原结构）
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showSheet by remember { mutableStateOf(false) }
    var showDetail by remember { mutableStateOf(false) }
    var currentItems by remember { mutableStateOf<List<PlanItemDto>>(emptyList()) }
    val today = LocalDate.now()


    // ② 新增（只读）：进入页面时拉一次计划，用于“今日完成度”环
    LaunchedEffect(Unit) { vm.loadPlans(today.toString()) }

    val planState by vm.planState.collectAsState()
    val sessionsAll: List<PlanDayDto> =
        (planState as? PlanUiState.Success)?.sessions ?: emptyList()

    // —— 今日完成度（0..1）：总数 vs complete==true
    val progressToday: Float = remember(sessionsAll) {
        val total = sessionsAll.size
        if (total == 0) 0f else {
            val done = sessionsAll.count { it.session.complete }
            (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
    }

    // 底部列表里仍旧只展示“未完成的计划”（你的原逻辑）
    val sessions: List<PlanDayDto> =
        (planState as? PlanUiState.Success)
            ?.sessions
            ?.filter { !it.session.complete }
            ?.sortedBy { it.session.sessionId }
            ?: emptyList()

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            topBar = {
                // 渐变头带 + 右上角进入设备连接（保留导航逻辑）
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(NeonGradient)
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                "动起来 · 今天也要元气满满",
                                color = MaterialTheme.colorScheme.onPrimary,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    shadow = Shadow(
                                        color = Color.Black.copy(alpha = 0.35f),
                                        offset = Offset(0f, 1.5f),
                                        blurRadius = 4f
                                    )
                                )
                            )

                            Text(
                                connStatus,
                                color = MaterialTheme.colorScheme.onPrimary,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    shadow = Shadow(
                                        color = Color.Black.copy(alpha = 0.25f),
                                        offset = Offset(0f, 1f),
                                        blurRadius = 3f
                                    )
                                )
                            )
                        }
                        IconButton(onClick = { nav.navigate("wifiConnect") }) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = "添加设备",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            },
            contentWindowInsets = WindowInsets(0)
        ) { inner ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(inner),
                contentAlignment = Alignment.TopCenter
            ) {
                // 背景粒子
                ParticleBackground(Modifier.matchParentSize())

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    item {
                        Spacer(Modifier.height(16.dp))

                        // —— 中心入口：环形表示“今日计划完成度”
                        Box(
                            modifier = Modifier
                                .size(240.dp)
                                .offset(y = 96.dp)                 // 你原来的下移
                                .clip(CircleShape)                 // 裁剪 ripple 为圆形
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = rememberRipple(
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                                        bounded = true,
                                        radius = 140.dp
                                    )
                                ) { showSheet = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(Modifier.size(240.dp)) {
                                RingProgress(
                                    progress = progressToday,
                                    modifier = Modifier.fillMaxSize(),
                                    strokeWidth = 28.dp    // ← 想更厚就再加，比如 32.dp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(180.dp)
                                    .clip(CircleShape)
                                    .glass(backgroundAlpha = 0.14f, radius = 90)
                                    .neonBorder(90),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                    Icon(
                                        Icons.Default.FitnessCenter,
                                        contentDescription = null,
                                        modifier = Modifier.size(72.dp).rotate(135f),
                                        tint = MaterialTheme.colorScheme.onBackground
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text("开始运动", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        // —— 你要求：去掉底部“AI 建议 / 设备连接”卡片
                    }
                }

                // —— 底部计划选择：容器设为不透明，避免透底
                if (showSheet) {
                    ModalBottomSheet(
                        onDismissRequest = { showSheet = false },
                        sheetState = sheetState,
                        dragHandle = null,
                        modifier = Modifier.fillMaxHeight(0.75f),
                        // 关键：把容器色设为不透明（不要用 theme.surface 的 10% 透明）
                        containerColor = MaterialTheme.colorScheme.background,
                        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f)
                    ) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .padding(16.dp)
                        ) {
                            Text(
                                "选择训练计划",
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(12.dp))

                            when (planState) {
                                PlanUiState.Loading -> {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                                is PlanUiState.Error -> {
                                    Text(
                                        text = (planState as PlanUiState.Error).msg,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(8.dp),
                                        textAlign = TextAlign.Center
                                    )
                                }
                                PlanUiState.Empty -> {
                                    Text(
                                        "今日暂无未完成的训练计划",
                                        style = MaterialTheme.typography.bodyLarge,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(8.dp)
                                    )
                                }
                                is PlanUiState.Success -> {
                                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        itemsIndexed(sessions) { idx, day ->
                                            GlassCard(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        currentItems = day.items
                                                        showDetail = true
                                                    }
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text("计划 ${idx + 1}", style = MaterialTheme.typography.titleMedium)
                                                        Text(
                                                            "共 ${day.items.size} 组动作",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                                                        )
                                                    }
                                                    Button(onClick = {
                                                        showSheet = false

                                                        // A) 保存当前选择（原逻辑）
                                                        val sid = day.session.sessionId ?: return@Button
                                                        TrainingSession.update(
                                                            sessionId = sid,
                                                            items = day.items,
                                                            title = "计划 ${idx + 1}"
                                                        )

                                                        // B) 下发 JSON 给设备（原逻辑）
                                                        val payload = buildStartTrainingJson(sid, day.items)
                                                        wifiVm.sendMessage(payload)

                                                        // C) 跳转到训练界面（原逻辑）
                                                        nav.navigate("training")
                                                    }) {
                                                        Text("开始训练")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(16.dp))
                            NeonButton(
                                text = "创建训练计划",
                                onClick = {
                                    showSheet = false
                                    nav.navigate("createPlan")
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // —— 计划详情（颜色/排版微调，逻辑不变）
                if (showDetail) {
                    AlertDialog(
                        onDismissRequest = { showDetail = false },
                        title = { Text("训练计划详情") },
                        text = {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                itemsIndexed(currentItems) { idx, item ->
                                    val actionName = exerciseNameOf(item.type)
                                    Text(
                                        "${idx + 1}. $actionName × ${item.number} 次，配重 ${item.tWeight}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val restSec = item.rest ?: 0
                                    if (restSec > 0) {
                                        Text(
                                            "   └ 休息 $restSec 秒",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showDetail = false }) { Text("关闭") } }
                    )
                }
            }
        }
    }
}
