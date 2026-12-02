// app/src/main/java/com/example/dumb_app/feature/record/TrainingRecordDetailScreen.kt
package com.example.dumb_app.feature.record

import android.graphics.Paint
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.example.dumb_app.core.model.Log.LogDayDto
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.example.dumb_app.core.util.LogAnalysisSession
import androidx.compose.foundation.layout.RowScope
// === 新增：AI 接入（原逻辑保留） ===
import com.example.dumb_app.core.ai.AiPromptBuilder
import com.example.dumb_app.core.ai.AiReportRepository
import com.example.dumb_app.core.ai.ZhipuGlmRepository
import com.example.dumb_app.core.ai.AiConfig
import com.example.dumb_app.core.taxonomy.exerciseNameOf
import com.example.dumb_app.core.taxonomy.PerformanceLabels
import com.example.dumb_app.core.advice.ExerciseAdvice
import com.example.dumb_app.core.advice.AdviceItem
import androidx.compose.material.icons.filled.Favorite

// 明细评分内部结构（增加 performance）
private data class ActionRecord(val score: Int, val performance: Int?)

// 组视图模型（带上真实次数与配重）
private data class GroupRecord(
    val groupNumber: Int,
    val groupId: Int?,
    val type: Int,
    val actionName: String,
    val actualReps: Int,
    val weightKg: Float,
    val avgScoreFromItem: Int,
    val actionRecords: List<ActionRecord>
) {
    val averageScore: Float =
        if (actionRecords.isEmpty()) avgScoreFromItem.toFloat()
        else actionRecords.map { it.score }.average().toFloat()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingRecordDetailScreen(
    navController: NavController
) {
    val currentEntry by navController.currentBackStackEntryAsState()
    val recordEntry = remember(currentEntry) { navController.getBackStackEntry("record") }
    val vm: RecordViewModel = viewModel(recordEntry)

    val selectedLog by vm.selectedLog.collectAsState()
    val log: LogDayDto? = selectedLog

    val worksMap by vm.worksMap.collectAsState()

    LaunchedEffect(log?.session?.recordId) {
        val groupIds = log?.items?.mapNotNull { it.groupId } ?: emptyList()
        if (groupIds.isNotEmpty()) vm.loadWorksFor(groupIds)
    }

    // 颜色：更克制的图表色
    val axisColor       = MaterialTheme.colorScheme.outline
    val chartLineColor  = MaterialTheme.colorScheme.secondary.copy(alpha = 0.75f)
    val perfColorStandard = Color(0xFF2E7D32) // 标准 -> 绿色
    val perfColorSmall    = MaterialTheme.colorScheme.tertiary
    val perfColorCheat    = MaterialTheme.colorScheme.error
    val perfColorDefault  = MaterialTheme.colorScheme.onSurfaceVariant

    // 面板色与描边（解决卡片发白）
    val panelColor  = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f)
    val panelColor2 = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.04f) // 次级面板（图表底）
    val panelBorder = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)

    // ========= AI 报告状态 =========
    data class AiUiState(
        val running: Boolean = false,
        val text: String = "",
        val error: String? = null,
        val started: Boolean = false // 控制按钮隐藏
    )
    var aiState by remember { mutableStateOf(AiUiState()) }
    val scope = rememberCoroutineScope()
    val aiRepo: AiReportRepository = remember { ZhipuGlmRepository(apiKey = AiConfig.ZHIPU_API_KEY) }



    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("训练详情") },
                    navigationIcon = {
                        IconButton(onClick = {
                            navController.popBackStack()
                            vm.clearSelectedLog()
                        }) { Icon(Icons.Default.ArrowBack, contentDescription = "返回") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        navigationIconContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            }
        ) { inner ->
            if (log == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(inner),
                    contentAlignment = Alignment.Center
                ) { Text("无训练记录详情", style = MaterialTheme.typography.bodyLarge) }
            } else {
                // 实际次数 = 明细条数（有则用），否则回退 item.num
                val groups = log.items
                    .sortedBy { it.tOrder }
                    .mapIndexed { idx, item ->
                        val works = item.groupId?.let { worksMap[it] }.orEmpty()
                        val actualReps = if (works.isNotEmpty()) works.size else item.num
                        GroupRecord(
                            groupNumber       = idx + 1,
                            groupId           = item.groupId,
                            type              = item.type,
                            actionName        = exerciseNameOf(item.type),
                            actualReps        = actualReps,
                            weightKg          = item.tWeight,
                            avgScoreFromItem  = item.avgScore,
                            actionRecords     = works.map { ActionRecord(score = it.score, performance = it.performance) }
                        )
                    }

                // 顶部总览
                val sessionTotalKcal = remember(groups) {
                    groups.sumOf {
                        EnergyEstimator.estimateSet(it.weightKg, max(it.actualReps, 0)).kcalTotal.toDouble()
                    }.toFloat()
                }
                val sessionFirstWeight = remember(groups) { groups.firstOrNull()?.weightKg ?: 0f }
                val avgHrBpm: Int? = log.session?.hra

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(inner)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // —— 顶部双列统计 —— //
                    item {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StatCard(
                                title = "总消耗 (kcal)",
                                value = sessionTotalKcal.format1(),
                                panel = panelColor,
                                border = panelBorder
                            )
                            StatCard(
                                title = "训练配重 (kg)",
                                value = sessionFirstWeight.format1(),
                                panel = panelColor,
                                border = panelBorder
                            )
                        }
                    }

                    item {
                        AvgHrCard(
                            hr = avgHrBpm,
                            panel = panelColor,
                            border = panelBorder
                        )
                    }

                    // —— 分组卡片 —— //
                    items(groups) { group ->
                        GroupCard(
                            group = group,
                            axisColor = axisColor,
                            chartLineColor = chartLineColor,
                            perfColorStandard = perfColorStandard,
                            perfColorSmall = perfColorSmall,
                            perfColorCheat = perfColorCheat,
                            perfColorDefault = perfColorDefault,
                            panel = panelColor,
                            border = panelBorder,
                            chartPanel = panelColor2
                        )
                    }

                    // ====== 底部：AI 实时生成分析报告 ====== //
                    if (!aiState.started) {
                        item {
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    aiState = AiUiState(running = true, started = true)

                                    val prompt = buildScreenPrompt(log, groups)
                                    LogAnalysisSession.recordId = log.session?.recordId?.toString()
                                    LogAnalysisSession.builtPrompt = prompt
                                    LogAnalysisSession.resultText = null

                                    scope.launch {
                                        try {
                                            aiRepo.streamTrainingAnalysis(
                                                prompt = prompt,
                                                model = "glm-4.5",
                                                thinkingType = "enabled"
                                            ).collectLatest { delta ->
                                                aiState = aiState.copy(
                                                    text = aiState.text + delta,
                                                    running = true,
                                                    error = null
                                                )
                                            }
                                            LogAnalysisSession.resultText = aiState.text
                                            aiState = aiState.copy(running = false)
                                        } catch (e: Throwable) {
                                            aiState = aiState.copy(
                                                running = false,
                                                error = e.message ?: "生成失败"
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary
                                )
                            ) { Text("AI 实时生成分析报告", color = MaterialTheme.colorScheme.onPrimary) }
                        }
                    }

                    if (aiState.started) {
                        item {
                            if (aiState.running) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }

                    if (aiState.started) {
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = panelColor),
                                elevation = CardDefaults.cardElevation(0.dp),
                                border = BorderStroke(1.dp, panelBorder)
                            ) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(
                                        "AI 分析报告",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    if (aiState.text.isNotBlank()) {
                                        Text(aiState.text, style = MaterialTheme.typography.bodyMedium)
                                    } else if (aiState.running) {
                                        Text(
                                            "正在生成中…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    aiState.error?.let { err ->
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            "生成失败：$err",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Row(
                                            horizontalArrangement = Arrangement.End,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            TextButton(onClick = {
                                                aiState = AiUiState(running = true, started = true)

                                                val prompt = buildScreenPrompt(log, groups)
                                                LogAnalysisSession.recordId = log.session?.recordId?.toString()
                                                LogAnalysisSession.builtPrompt = prompt
                                                LogAnalysisSession.resultText = null

                                                scope.launch {
                                                    try {
                                                        aiRepo.streamTrainingAnalysis(
                                                            prompt = prompt,
                                                            model = "glm-4.5",
                                                            thinkingType = "enabled"
                                                        ).collectLatest { delta ->
                                                            aiState = aiState.copy(
                                                                text = aiState.text + delta,
                                                                running = true,
                                                                error = null
                                                            )
                                                        }
                                                        LogAnalysisSession.resultText = aiState.text
                                                        aiState = aiState.copy(running = false)
                                                    } catch (e: Throwable) {
                                                        aiState = aiState.copy(
                                                            running = false,
                                                            error = e.message ?: "生成失败"
                                                        )
                                                    }
                                                }
                                            }) { Text("重试") }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }
}

/* === 顶部统计小卡 === */
@Composable
private fun RowScope.StatCard(
    title: String,
    value: String,
    panel: Color,
    border: Color
) {
    Card(
        modifier = Modifier
            .weight(1f)               // ✅ 现在在 RowScope 内使用没问题
            .heightIn(min = 76.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = panel),
        elevation = CardDefaults.cardElevation(0.dp),
        border = BorderStroke(1.dp, border)
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}


@Composable
private fun AvgHrCard(
    hr: Int?,
    panel: Color,
    border: Color
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 84.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = panel),
        elevation = CardDefaults.cardElevation(0.dp),
        border = BorderStroke(1.dp, border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧图标
            Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(12.dp))

            // 文案 + 数值
            Column(Modifier.weight(1f)) {
                Text(
                    text = "平均心率",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (hr != 0) "$hr bpm" else "--",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}



/* === 子组件：每组卡片（仅 UI 强化；逻辑未改） === */
@Composable
private fun GroupCard(
    group: GroupRecord,
    axisColor: Color,
    chartLineColor: Color,
    perfColorStandard: Color,
    perfColorSmall: Color,
    perfColorCheat: Color,
    perfColorDefault: Color,
    panel: Color,
    border: Color,
    chartPanel: Color
) {
    var expanded by remember { mutableStateOf(false) }
    var chartKind by remember { mutableStateOf(ChartKind.LINE) }

    val calc = remember(group) {
        EnergyEstimator.estimateSet(weightKg = group.weightKg, reps = max(group.actualReps, 0))
    }

    val statusTexts = remember(group.actionRecords, group.type) {
        group.actionRecords.map { PerformanceLabels.name(group.type, it.performance) }
    }

    val statusColors = remember(group.actionRecords, group.type, perfColorSmall, perfColorCheat, perfColorDefault) {
        group.actionRecords.map { ar ->
            colorForPerformanceRaw(
                performance = ar.performance,
                cStandard = perfColorStandard,
                cSmall = perfColorSmall,
                cCheat = perfColorCheat,
                cDefault = perfColorDefault
            )
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = panel),
        elevation = CardDefaults.cardElevation(0.dp),
        border = BorderStroke(1.dp, border)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "第${group.groupNumber}组：${group.actionName}  ${group.actualReps} 次",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "收起" else "展开"
                    )
                }
            }
            Text(
                text = "卡路里：≈ ${calc.kcalTotal.format1()} kcal（%1RM≈${calc.percent1Rm.roundToInt()}%）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 6.dp)
            )
            Text(
                text = "平均分：" + (if (group.actionRecords.isEmpty())
                    group.avgScoreFromItem.toString() else group.averageScore.toInt().toString()),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 8.dp)
            )

            if (expanded) {
                // 表头
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("序号", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    Text("完成情况", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1.2f), textAlign = TextAlign.Center)
                    Text("评分", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(4.dp))

                // 明细行
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.actionRecords.forEachIndexed { i, rec ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${i + 1}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                            Text(
                                statusTexts.getOrNull(i) ?: "--",
                                style = MaterialTheme.typography.bodyMedium,
                                color = statusColors.getOrNull(i) ?: perfColorDefault,
                                modifier = Modifier.weight(1.2f),
                                textAlign = TextAlign.Center
                            )
                            Text("${rec.score}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // === 图表容器（统一次级面板） ===
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(chartPanel, RoundedCornerShape(12.dp))
                        .padding(top = 8.dp, bottom = 8.dp)
                ) {
                    when (chartKind) {
                        ChartKind.LINE -> {
                            ScoreChart(
                                scores = group.actionRecords.map { it.score.toFloat() },
                                perfs = group.actionRecords.map { it.performance },
                                axisColor = axisColor,
                                chartLineColor = chartLineColor,
                                perfColorStandard = perfColorStandard,
                                perfColorSmall = perfColorSmall,
                                perfColorCheat = perfColorCheat,
                                perfColorDefault = perfColorDefault,
                                statusTexts = statusTexts,
                                panel = panel,
                                border = border
                            )
                        }
                        ChartKind.HIST -> {
                            ScoreHistogramChart(
                                scores = group.actionRecords.map { it.score.toFloat() },
                                barColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                axisColor = axisColor,
                                labelColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                            )
                        }
                        ChartKind.PERF -> {
                            PerformanceDonutChart(
                                perfs = group.actionRecords.map { it.performance },
                                cStandard = perfColorStandard,
                                cSmall = perfColorSmall,
                                cCheat = perfColorCheat,
                                cOther = perfColorDefault
                            )
                        }
                    }
                }

                // === 图表下方：切换控件（TabRow） ===
                Spacer(Modifier.height(6.dp))
                TabRow(
                    selectedTabIndex = chartKind.ordinal,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    divider = {}
                ) {
                    Tab(selected = chartKind == ChartKind.LINE, onClick = { chartKind = ChartKind.LINE }, text = { Text("折线") })
                    Tab(selected = chartKind == ChartKind.HIST, onClick = { chartKind = ChartKind.HIST }, text = { Text("直方") })
                    Tab(selected = chartKind == ChartKind.PERF, onClick = { chartKind = ChartKind.PERF }, text = { Text("完成情况") })
                }

                AdviceSection(type = group.type)
            }
        }
    }
}


@Composable
private fun ScoreChart(
    scores: List<Float>,
    perfs: List<Int?>,
    axisColor: Color,
    chartLineColor: Color,
    perfColorStandard: Color,
    perfColorSmall: Color,
    perfColorCheat: Color,
    perfColorDefault: Color,
    statusTexts: List<String>,
    panel: Color,
    border: Color
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    val density = LocalDensity.current
    val hitRadiusPx = with(density) { 16.dp.toPx() }
    val axisLabelColorInt = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f).toArgb()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(260.dp)
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .pointerInput(scores) {
                detectTapGestures { offset ->
                    val count = scores.size
                    if (count == 0 || canvasSize.width == 0) {
                        selectedIndex = null
                        return@detectTapGestures
                    }
                    val w = canvasSize.width.toFloat()
                    val h = canvasSize.height.toFloat()
                    val dx = if (count > 1) w / (count - 1) else w
                    val approxIndex = ((offset.x / dx).roundToInt()).coerceIn(0, count - 1)
                    val px = approxIndex * dx
                    val py = h * (1f - scores[approxIndex] / 100f)
                    val dist = kotlin.math.sqrt((offset.x - px) * (offset.x - px) + (offset.y - py) * (offset.y - py))
                    selectedIndex = if (dist <= hitRadiusPx) approxIndex else null
                }
            }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size -> canvasSize = size }
        ) {
            val count = scores.size
            if (count >= 1) {
                val w = size.width.toFloat()
                val h = size.height.toFloat()
                val dx = if (count > 1) w / (count - 1) else w
                val tick = 4.dp.toPx()
                val labelSize = 12.dp.toPx()
                val paint = Paint().apply {
                    color = axisLabelColorInt
                    textSize = labelSize
                    isAntiAlias = true
                    textAlign = Paint.Align.CENTER
                }

                // 轴
                drawLine(axisColor, Offset(0f, h), Offset(w, h), 2f)
                drawLine(axisColor, Offset(0f, 0f), Offset(0f, h), 2f)

                // X 轴刻度
                scores.forEachIndexed { i, _ ->
                    val x = i * dx
                    drawLine(axisColor, Offset(x, h), Offset(x, h - tick), 1f)
                    drawContext.canvas.nativeCanvas.drawText(
                        "${i + 1}", x, h + labelSize + 4.dp.toPx(), paint
                    )
                }
                // Y 轴刻度
                listOf(0f, 25f, 50f, 75f, 100f).forEach { v ->
                    val y = h * (1f - v / 100f)
                    drawLine(axisColor, Offset(0f, y), Offset(tick, y), 1f)
                    drawContext.canvas.nativeCanvas.drawText(
                        "${v.toInt()}",
                        -labelSize,
                        y + labelSize / 2,
                        paint.apply { textAlign = Paint.Align.RIGHT }
                    )
                }

                // 折线
                if (count >= 2) {
                    val path = Path().apply {
                        scores.forEachIndexed { i, s ->
                            val x = i * dx
                            val y = h * (1f - s / 100f)
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                    }
                    drawPath(
                        path,
                        chartLineColor,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // 点
                scores.forEachIndexed { i, s ->
                    val x = i * dx
                    val y = h * (1f - s / 100f)
                    val pointColor = colorForPerformanceRaw(
                        performance = perfs.getOrNull(i),
                        cStandard = perfColorStandard,
                        cSmall = perfColorSmall,
                        cCheat = perfColorCheat,
                        cDefault = perfColorDefault
                    )
                    drawCircle(pointColor, radius = 5.dp.toPx(), center = Offset(x, y))
                }

                // 选中辅助线/圈
                selectedIndex?.let { sel ->
                    val sx = sel * dx
                    val sy = h * (1f - scores[sel] / 100f)
                    drawLine(
                        axisColor.copy(alpha = 0.5f),
                        Offset(sx, 0f),
                        Offset(sx, h),
                        strokeWidth = 1.5.dp.toPx()
                    )
                    drawLine(
                        axisColor.copy(alpha = 0.5f),
                        Offset(0f, sy),
                        Offset(w, sy),
                        strokeWidth = 1.5.dp.toPx()
                    )
                    drawCircle(
                        color = chartLineColor,
                        radius = 8.dp.toPx(),
                        center = Offset(sx, sy),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }

        // Tooltip（用面板色，避免白底）
        selectedIndex?.let { sel ->
            val count = scores.size
            if (count > 0 && canvasSize.width > 0 && canvasSize.height > 0) {
                val w = canvasSize.width.toFloat()
                val h = canvasSize.height.toFloat()
                val dx = if (count > 1) w / (count - 1) else w
                val sx = sel * dx
                val sy = h * (1f - scores[sel] / 100f)

                val tooltipWidth = 180.dp
                val tooltipHeight = 72.dp

                val sxDp = with(density) { sx.toDp() }
                val syDp = with(density) { sy.toDp() }
                val boxWdp = with(density) { canvasSize.width.toDp() }
                val boxHdp = with(density) { canvasSize.height.toDp() }

                val preferRight = sx <= w * 0.66f
                val preferAbove = sy >= h * 0.33f
                val rawX = if (preferRight) sxDp + 8.dp else sxDp - tooltipWidth - 8.dp
                val rawY = if (preferAbove) syDp - tooltipHeight - 8.dp else syDp + 8.dp
                val offsetX = rawX.coerceIn(0.dp, boxWdp - tooltipWidth)
                val offsetY = rawY.coerceIn(0.dp, boxHdp - tooltipHeight)

                Box(modifier = Modifier.offset(x = offsetX, y = offsetY)) {
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = panel),
                        elevation = CardDefaults.cardElevation(0.dp),
                        border = BorderStroke(1.dp, border)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                "序号：${sel + 1}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "完成情况：${statusTexts.getOrNull(sel) ?: "--"}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "评分：${scores[sel].toInt()}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreHistogramChart(
    scores: List<Float>,
    barColor: Color,
    axisColor: Color,
    labelColor: Color
) {
    // 0..100 分，10 桶（0-9,10-19,...,90-100）
    val bins = remember(scores) {
        val arr = IntArray(10)
        scores.forEach { sRaw ->
            val s = sRaw.coerceIn(0f, 100f)
            val idx = if (s >= 100f) 9 else (s / 10f).toInt()
            arr[idx] = arr[idx] + 1
        }
        arr.toList()
    }
    val maxCnt = (bins.maxOrNull() ?: 1).coerceAtLeast(1)

    val labelColorInt = labelColor.toArgb()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val barGap = 6.dp.toPx()
            val barW = (w - barGap * (bins.size + 1)) / bins.size
            val axisStroke = 2.dp.toPx()

            // —— 动态字体大小：8dp ~ 12dp，随柱宽缩放 —— //
            val textSizePx = (barW * 0.4f)
                .coerceAtMost(12.dp.toPx())
                .coerceAtLeast(8.dp.toPx())

            val paint = Paint().apply {
                color = labelColorInt
                textSize = textSizePx
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }

            // 坐标轴（只画底部轴线）
            drawLine(axisColor, Offset(0f, h - axisStroke), Offset(w, h - axisStroke), axisStroke)

            // —— 计算标签显示模式，避免重叠 —— //
            // 以最长的 "90-100" 作为宽度基准
            val sampleWidth = paint.measureText("90-100")
            val spacingFull  = barW                             // 每个桶的中心间距
            val spacingEven  = (barW + barGap) * 2f             // 隔一个显示一个的中心间距
            // 预留一些富余系数，避免边缘触碰

            val mode = when {
                sampleWidth <= spacingFull  * 0.92f -> LabelMode.ALL
                sampleWidth <= spacingEven * 0.92f -> LabelMode.EVEN
                else                                -> LabelMode.MAJOR
            }

            // 画柱 + X 轴标签
            bins.forEachIndexed { i, c ->
                val x0 = barGap + i * (barW + barGap)
                val barH = if (maxCnt == 0) 0f else (c.toFloat() / maxCnt) * (h * 0.72f)
                val y0 = h - axisStroke - barH
                drawRect(
                    color = barColor,
                    topLeft = Offset(x0, y0),
                    size = androidx.compose.ui.geometry.Size(barW, barH)
                )
            }

            // 画 X 轴标签（根据模式选择）
            fun centerX(binIndex: Int): Float =
                barGap + binIndex * (barW + barGap) + barW / 2f

            when (mode) {
                LabelMode.ALL -> {
                    bins.indices.forEach { i ->
                        val label = if (i < 9) "${i * 10}-${i * 10 + 9}" else "90-100"
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            centerX(i),
                            h - 4.dp.toPx(),
                            paint
                        )
                    }
                }
                LabelMode.EVEN -> {
                    bins.indices.filter { it % 2 == 0 }.forEach { i ->
                        val label = if (i < 9) "${i * 10}-${i * 10 + 9}" else "90-100"
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            centerX(i),
                            h - 4.dp.toPx(),
                            paint
                        )
                    }
                }
                LabelMode.MAJOR -> {
                    // 主刻度：0、20、40、60、80、100
                    val majors = listOf(0 to "0", 2 to "20", 4 to "40", 6 to "60", 8 to "80", 9 to "100")
                    majors.forEach { (idx, text) ->
                        drawContext.canvas.nativeCanvas.drawText(
                            text,
                            centerX(idx),
                            h - 4.dp.toPx(),
                            paint
                        )
                    }
                }
            }
        }
    }
}




@Composable
private fun PerformanceDonutChart(
    perfs: List<Int?>,
    cStandard: Color,
    cSmall: Color,
    cCheat: Color,
    cOther: Color
) {
    // 聚合：0=标准；1=幅度小；2/3=借力/甩动；其他/空=其他
    val counts = remember(perfs) {
        val std = perfs.count { it == 0 }
        val small = perfs.count { it == 1 }
        val cheat = perfs.count { it == 2 || it == 3 }
        val other = perfs.size - (std + small + cheat)
        listOf(
            "标准" to std,
            "幅度小" to small,
            "借力/甩动" to cheat,
            "其他" to other
        )
    }
    val total = counts.sumOf { it.second }.coerceAtLeast(1)
    val colors = listOf(cStandard, cSmall, cCheat, cOther)

    val ringStroke = 18.dp
    val label = "${counts[0].second * 100 / total}% 标准"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 220.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val strokePx = ringStroke.toPx()
                val rect = androidx.compose.ui.geometry.Rect(0f, 0f, w, h)
                var start = -90f
                counts.forEachIndexed { idx, (_, c) ->
                    val sweep = 360f * (c.toFloat() / total.toFloat())
                    if (sweep > 0.5f) {
                        drawArc(
                            color = colors[idx],
                            startAngle = start,
                            sweepAngle = sweep,
                            useCenter = false,
                            style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                            size = rect.size,
                            topLeft = rect.topLeft
                        )
                    }
                    start += sweep
                }
            }
            // 中心文字
            Text(label, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }

        Spacer(Modifier.height(8.dp))

        // 图例
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.Start
        ) {
            counts.forEachIndexed { idx, (name, c) ->
                val pct = (c * 100f / total).roundToInt()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colors[idx], RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(6.dp))
                    Text("$name：$c（$pct%）", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}




// ================== UI 区块渲染 ==================
@Composable
private fun AdviceSection(type: Int) {
    val list: List<AdviceItem> = remember(type) { ExerciseAdvice.listFor(type) }
    if (list.isEmpty()) return

    Spacer(Modifier.height(12.dp))
    Divider()
    Spacer(Modifier.height(8.dp))

    Text(
        "常见问题与建议",
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp)
    )

    Spacer(Modifier.height(6.dp))

    Column(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        list.forEach { a ->
            Text(a.problemWithExplain, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(1.dp))
            Text(
                "解决方法：${a.solution}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}


/** 非 Composable 的颜色选择函数 */
private fun colorForPerformanceRaw(
    performance: Int?,
    cStandard: Color,
    cSmall: Color,
    cCheat: Color,
    cDefault: Color
): Color = when (performance) {
    0 -> cStandard
    1 -> cSmall
    2, 3 -> cCheat
    else -> cDefault
}

/* ====================== 估算器：统一用“重量×次数” ====================== */
private object EnergyEstimator {
    private const val TEMPO_SEC_PER_REP: Float = 3f  // 3 秒/次

    data class EstimationResult(
        val kcalTotal: Float,
        val percent1Rm: Float
    )

    fun estimateSet(
        weightKg: Float,
        reps: Int,
        tempoSecPerRep: Float = TEMPO_SEC_PER_REP
    ): EstimationResult {
        if (weightKg <= 0f || reps <= 0) return EstimationResult(kcalTotal = 0f, percent1Rm = 0f)
        val oneRm = estimate1RmEpley(weightKg, reps)
        val pct1Rm = if (oneRm > 0f) (weightKg / oneRm * 100f) else 0f
        val rateKcalPerMin = energyRateKcalPerMin(pct1Rm)
        val workMin = reps * tempoSecPerRep / 60f
        val kcal = rateKcalPerMin * workMin
        return EstimationResult(kcalTotal = kcal, percent1Rm = pct1Rm)
    }

    // 这里你原来的实现看起来像是占位；我保持一致不动逻辑
    fun estimate1RmEpley(weightKg: Float, reps: Int): Float {
        return 10 * (1f + reps / 30f)
    }

    fun energyRateKcalPerMin(percent1Rm: Float): Float {
        val p = percent1Rm.coerceIn(20f, 80f)
        return 1.716f + 0.085f * p
    }
}

/* 小工具 */
private fun Float.format1(): String = String.format("%.1f", this)

// 用当前页面的数据构建更完整的 Prompt（包含逐组评分与完成情况统计）
private fun buildScreenPrompt(log: LogDayDto, groups: List<GroupRecord>): String {


    val sb = StringBuilder()
    sb.appendLine("你是一名专业健身教练与运动数据分析师。请对以下一次训练进行专业分析，并给出可执行的改进建议。")
    sb.appendLine("要求：")
    sb.appendLine("1) 先给出整体总结（强项/薄弱项/风险点）")
    sb.appendLine("2) 按动作逐组分析（代表性评分、完成情况标签统计、幅度/节奏/稳定性）")
    sb.appendLine("3) 给出下一次训练的具体建议（重量、次数、休息时间、技术要点）")
    sb.appendLine("4) 语言简洁、分点列出，字数控制在 300~500 字")
    sb.appendLine()
    sb.appendLine("【思考模式】thinking.type=enabled（请在内部完成分步推理，不要输出思考过程）")
    sb.appendLine()

    // 顶部元信息
    sb.appendLine("【基本信息】")
    sb.appendLine("日期：${log.session?.date ?: "--"}")
    sb.appendLine("记录ID：${log.session?.recordId ?: "--"}")
    sb.appendLine()

    // 逐组明细
    sb.appendLine("【逐组明细】")
    groups.forEach { g ->
        val scores = g.actionRecords.map { it.score }
        val perfs  = g.actionRecords.map { it.performance }
        val perfStat = perfs.groupBy { it }.mapValues { it.value.size }

        sb.appendLine("第${g.groupNumber}组：${g.actionName}")
        sb.appendLine("- 配重：${g.weightKg.format1()} kg，实际次数：${g.actualReps}，平均分（四舍五入）：${g.averageScore.toInt()}")
        if (scores.isNotEmpty()) sb.appendLine("- 逐次评分：${scores.joinToString(", ")}")
        if (perfs.isNotEmpty()) {
            val perfText = perfStat.entries.joinToString("，") { (k, cnt) ->
                // 用全局映射；"--" 视为“其他”
                val name = PerformanceLabels.name(g.type, k).let { if (it == "--") "其他" else it }
                "$name×$cnt"
            }
            sb.appendLine("- 完成情况统计：$perfText")
        }
        sb.appendLine()
    }

    // 原计划参数
    if (log.items.isNotEmpty()) {
        sb.appendLine("【计划参数（原始设定）】")
        log.items.sortedBy { it.tOrder }.forEachIndexed { idx, item ->
            sb.appendLine("第${idx + 1}组｜type=${item.type} target_reps=${item.num} weight=${item.tWeight}kg avgScore=${item.avgScore}")
        }
        sb.appendLine()
    }

    sb.appendLine("请综合【逐组明细】与【计划参数】，提出实用改进建议，并说明理由。")
    return sb.toString()
}


private enum class ChartKind { LINE, HIST, PERF }
enum class LabelMode { ALL, EVEN, MAJOR }