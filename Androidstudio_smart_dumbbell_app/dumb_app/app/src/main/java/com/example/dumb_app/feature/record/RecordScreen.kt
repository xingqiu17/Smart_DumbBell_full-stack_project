package com.example.dumb_app.feature.record

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.dumb_app.core.model.Plan.PlanDayDto
import com.example.dumb_app.core.model.Plan.PlanItemDto
import com.example.dumb_app.core.taxonomy.exerciseNameOf
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordScreen(
    navController: NavController,
    vm: RecordViewModel = viewModel()
) {
    var isWeekView by remember { mutableStateOf(true) }
    val today = LocalDate.now()
    var selectedDate by remember { mutableStateOf(today) }

    // —— 监听：当视图或选中日期变化时，拉取【当天】详细（计划+记录），并拉取【周/月】高亮 —— //
    LaunchedEffect(isWeekView, selectedDate) {
        // 当天详细（用于下方列表）
        vm.loadPlans(selectedDate.toString())
        vm.loadLogsAll(selectedDate.toString())

        // 仅用于高亮的日期集：周 or 月
        val datesToLoad: List<LocalDate> = if (isWeekView) {
            generateWeekDates(selectedDate)      // 周一到周日共 7 天
        } else {
            daysOfMonth(selectedDate)            // 当月自然日 1..lengthOfMonth
        }
        vm.loadTrainingDates(datesToLoad)        // 只需要“那天是否有记录”的信息
    }

    // 状态收集
    val planUi by vm.planState.collectAsState()
    val logListUi by vm.logListState.collectAsState()
    val trainingRecordsDates by vm.trainingDates.collectAsState() // 有记录的日期集合（周或月）

    // BottomSheet（计划详情）
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showSheet by remember { mutableStateOf(false) }
    var currentItems by remember { mutableStateOf<List<PlanItemDto>>(emptyList()) }

    // 计划：取出 sessions（按 sessionId 升序）
    val sessions: List<PlanDayDto> = when (planUi) {
        is PlanUiState.Success -> (planUi as PlanUiState.Success).sessions
            .sortedBy { it.session.sessionId }
        else -> emptyList()
    }

    // 顶部 Plan 提示（Loading / Error / Empty）
    val planBanner: @Composable () -> Unit = {
        when (planUi) {
            PlanUiState.Loading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            is PlanUiState.Error -> Text(
                text = (planUi as PlanUiState.Error).msg,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                textAlign = TextAlign.Center
            )
            PlanUiState.Empty -> Text(
                "今日暂无训练计划",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                textAlign = TextAlign.Center
            )
            else -> Unit
        }
    }

    // 卡片风格（避免 surface 发白）
    val panel  = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f)
    val border = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        // 整页滚动
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // —— 日历头部 —— //
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${selectedDate.year} / ${selectedDate.monthValue}",
                        style = MaterialTheme.typography.titleLarge
                    )
                    IconButton(onClick = { isWeekView = !isWeekView }) {
                        Icon(Icons.Default.ArrowDropDown, contentDescription = "切换视图")
                    }
                }
            }

            // —— 周视图 or 月视图 —— //
            item {
                if (isWeekView) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        items(generateWeekDates(selectedDate)) { date ->
                            DateCell(
                                date = date,
                                isSelected = date == selectedDate,
                                isToday = date == today,
                                isTrained = trainingRecordsDates.contains(date)
                            ) { selectedDate = date }
                        }
                    }
                } else {
                    MonthGrid(
                        center = selectedDate,
                        today = today,
                        selectedDate = selectedDate,
                        trainingDates = trainingRecordsDates,
                        onSelect = { selectedDate = it }
                    )
                }
            }

            // 顶部计划状态条
            item { planBanner() }

            // —— 当日训练计划 —— //
            item {
                Text(
                    text = "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 训练计划",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 8.dp),
                    textAlign = TextAlign.Center
                )
            }
            if (sessions.isEmpty()) {
                item {
                    Text(
                        "当日暂无训练计划",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                itemsIndexed(sessions) { idx, day ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                currentItems = day.items
                                showSheet = true
                            },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = panel),
                        elevation = CardDefaults.cardElevation(0.dp),
                        border = BorderStroke(1.dp, border)
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("计划 ${idx + 1}", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "共 ${day.items.size} 组动作",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                )
                            }
                            Icon(Icons.Default.ArrowForward, contentDescription = null)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }

            // —— 当日训练记录（全部） —— //
            item {
                Text(
                    text = "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 训练记录",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 8.dp),
                    textAlign = TextAlign.Center
                )
            }
            when (logListUi) {
                LogListUiState.Loading -> {
                    item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                }
                is LogListUiState.Error -> {
                    item {
                        Text(
                            text = (logListUi as LogListUiState.Error).msg,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                LogListUiState.Empty -> {
                    item {
                        Text(
                            "当日暂无训练记录",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                is LogListUiState.Success -> {
                    val list = (logListUi as LogListUiState.Success).records
                    itemsIndexed(list) { idx, day ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.selectLog(day)
                                    navController.navigate("TrainingRecordDetail")
                                },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = panel),
                            elevation = CardDefaults.cardElevation(0.dp),
                            border = BorderStroke(1.dp, border)
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("记录 ${idx + 1}", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "共 ${day.items.size} 组动作",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                    )
                                }
                                Icon(Icons.Default.ArrowForward, contentDescription = null)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        }

        // —— 底部弹窗（计划详情） —— //
        if (showSheet) {
            ModalBottomSheet(
                onDismissRequest = { showSheet = false },
                sheetState = sheetState,
                dragHandle = null,
                modifier = Modifier.fillMaxHeight(0.75f),
                containerColor = MaterialTheme.colorScheme.background,       // 不透底
                scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f)
            ) {
                val panelSheet = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f)
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(panelSheet)
                        .padding(16.dp)
                ) {
                    Text("训练计划详情", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(currentItems) { idx, item ->

                            val actionName = exerciseNameOf (item.type)


                            Text(
                                text = "${idx + 1}. $actionName × ${item.number} 次，配重 ${item.tWeight}",
                                style = MaterialTheme.typography.bodyMedium
                            )

                            val restSec = item.rest ?: 0
                            if (restSec > 0) {
                                Text(
                                    text  = "   └ 休息 $restSec 秒",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { showSheet = false }, Modifier.align(Alignment.End)) {
                        Text("关闭")
                    }
                }
            }
        }
    }
}

/** 月视图网格（7 列 x N 行），高亮使用主题橙 */
@Composable
private fun MonthGrid(
    center: LocalDate,
    today: LocalDate,
    selectedDate: LocalDate,
    trainingDates: List<LocalDate>,  // 只包含“本月有记录”的日期
    onSelect: (LocalDate) -> Unit
) {
    // 星期标签
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        DayOfWeek.values().forEach { dow ->
            Text(
                text = dow.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
        }
    }
    Spacer(Modifier.height(4.dp))

    val monthGridDates = remember(center.year, center.monthValue) { generateMonthDates(center) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        monthGridDates.chunked(7).forEach { week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        DateCell(
                            date = date,
                            isSelected = date == selectedDate,
                            isToday = date == today,
                            isTrained = trainingDates.contains(date), // 只有本月自然日会被包含为 true
                            showWeekDay = false
                        ) { onSelect(date) }
                    }
                }
            }
        }
    }
}

/** 单个日期格子：选中/今日浅底橙；有记录=主题橙徽标 */
@Composable
private fun DateCell(
    date: LocalDate,
    isSelected: Boolean,
    isToday: Boolean,
    isTrained: Boolean,
    showWeekDay: Boolean = true,
    onClick: () -> Unit
) {
    val now = LocalDate.now()
    val textColor = when {
        date.isBefore(now) -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
        date.isAfter(now)  -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
        else               -> MaterialTheme.colorScheme.onSurface
    }
    val circleBg = if (isToday || isSelected)
        MaterialTheme.colorScheme.primary.copy(alpha = 0.20f) else Color.Transparent

    val trainedBg   = if (isTrained) MaterialTheme.colorScheme.primary else Color.Transparent
    val trainedText = if (isTrained) MaterialTheme.colorScheme.onPrimary else textColor

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        if (showWeekDay) {
            Text(
                text = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                style = MaterialTheme.typography.bodySmall,
                color = textColor
            )
            Spacer(Modifier.height(4.dp))
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(circleBg),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(trainedBg)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = trainedText
                )
            }
        }
    }
}

// —— 工具方法 ——

// 周一开始的一周（7 天）
private fun generateWeekDates(center: LocalDate): List<LocalDate> {
    val first = center.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    return (0..6).map { first.plusDays(it.toLong()) }
}

/** 月视图的网格：从当月第一天前推到周一开始，到月末后推到周日结束（用于月视图布局） */
private fun generateMonthDates(center: LocalDate): List<LocalDate> {
    val firstOfMonth = center.withDayOfMonth(1)
    val lastOfMonth  = center.withDayOfMonth(center.lengthOfMonth())
    val start = firstOfMonth.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val end   = lastOfMonth.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
    val days  = ChronoUnit.DAYS.between(start, end).toInt() + 1
    return (0 until days).map { start.plusDays(it.toLong()) }
}

/** 当月自然日（仅 1..lengthOfMonth，用于“月视图”高亮加载） */
private fun daysOfMonth(center: LocalDate): List<LocalDate> {
    val first = center.withDayOfMonth(1)
    val len = center.lengthOfMonth()
    return (0 until len).map { first.plusDays(it.toLong()) }
}
