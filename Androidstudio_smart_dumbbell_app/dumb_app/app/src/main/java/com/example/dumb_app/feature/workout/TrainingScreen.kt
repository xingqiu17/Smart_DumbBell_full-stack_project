// app/src/main/java/com/example/dumb_app/feature/workout/TrainingScreen.kt
package com.example.dumb_app.feature.workout

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.dumb_app.core.connectivity.wifi.WifiScanViewModel
import com.example.dumb_app.core.connectivity.wifi.WifiScanViewModel.WsEvent
import com.example.dumb_app.core.network.NetworkModule
import com.example.dumb_app.core.repository.TrainingRepository
import com.example.dumb_app.core.util.TrainingSession
import com.example.dumb_app.core.util.UserSession
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material.icons.outlined.HelpOutline
import coil.compose.AsyncImage
import androidx.compose.ui.text.font.FontWeight
import com.example.dumb_app.R
import android.os.Build
import android.graphics.drawable.Animatable
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import com.example.dumb_app.core.taxonomy.exerciseNameOf
import com.example.dumb_app.core.taxonomy.PerformanceLabels as Perf
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.dumb_app.core.network.score.ScoreNetworkModule
import androidx.compose.material3.ColorScheme
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.StrokeCap


private const val TAG_TS = "TrainingScreen"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TrainingScreen(
    navController: NavController,
    wifiVm: WifiScanViewModel
) {
    val repo = remember { TrainingRepository(NetworkModule.apiService) }
    val vm: TrainingViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(clz: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return TrainingViewModel(repo) as T
            }
        }
    )

    val scope = rememberCoroutineScope()
    // —— 基础 —— //
    val cachedSid = TrainingSession.sessionId
    val items = TrainingSession.items
    val totalSets = items.size
    Log.d(TAG_TS, "compose start: totalSets=$totalSets, cachedSid=$cachedSid")

    LaunchedEffect(TrainingSession.sessionId) { vm.initFromSession() }
    val pendingItems by vm.pendingItems.collectAsState()

    // —— UI/业务状态 —— //
    var currentSetIndex by rememberSaveable { mutableStateOf(0) }
    var startedThisSet by rememberSaveable { mutableStateOf(false) }
    var finishTriggered by rememberSaveable { mutableStateOf(false) }

    // 心率数据实时更新//
    val hrUi by wifiVm.hrState.collectAsState(initial = null)

    // 左右滑页（两页：0=组内明细，1=当前动作占比）
    val pagerState = rememberPagerState(pageCount = { 2 })

    // 最近一次动作的各类别占比（来自 /api/last）
    var lastProb by remember { mutableStateOf<Map<String, Double>?>(null) }


    // 休息内嵌倒计时
    var inRest by rememberSaveable { mutableStateOf(false) }
    var restTotal by rememberSaveable { mutableStateOf(0) }
    var secondsRemaining by rememberSaveable { mutableStateOf(0) }

    // 训练已全部完成，但选择“返回”留在页面
    var trainingCompleted by rememberSaveable { mutableStateOf(false) }

    // 去重/组首闸门
    var lastEventKey by rememberSaveable { mutableStateOf<Triple<Int, Int, Int>?>(null) }
    var mustSeeFirstRep by rememberSaveable { mutableStateOf(true) }

    // 弹窗
    var showFinishDialog by rememberSaveable { mutableStateOf(false) }
    var hasSubmitted by rememberSaveable { mutableStateOf(false) }
    var showExitDialog by rememberSaveable { mutableStateOf(false) }

    val currentItem = items.getOrNull(currentSetIndex)
    val initialType = currentItem?.type ?: 0
    val initialTarget = currentItem?.number ?: 0

    var exerciseName by rememberSaveable { mutableStateOf(exerciseNameOf(initialType)) }
    var currentRep by rememberSaveable { mutableStateOf(0) }
    var totalRep by rememberSaveable { mutableStateOf(initialTarget) }
    var score by rememberSaveable { mutableStateOf<Double?>(null) }
    var currentExLabel by rememberSaveable { mutableStateOf<Int?>(null) }

    var showTipsDialog by rememberSaveable { mutableStateOf(false) }

    // —— 硬件事件 —— //
    val wsEvent by wifiVm.wsEvents.collectAsState(initial = null)
    LaunchedEffect(wsEvent) {
        when (val e = wsEvent) {
            is WsEvent.TrainingExited -> {
                Log.d(TAG_TS, "Device requested to exit training.")
                vm.savePartialTraining(UserSession.uid)
                TrainingSession.clear()
                navController.popBackStack("workout", false)
                wifiVm.clearEvent()
            }
            is WifiScanViewModel.WsEvent.RestSkipped -> {
                Log.d(TAG_TS, "Received skip rest from device.")
                inRest = false
                advanceToNextSet(
                    totalSets = totalSets,
                    curIdx = currentSetIndex,
                    onIdx = { currentSetIndex = it },
                    onResetSetState = {
                        mustSeeFirstRep = true
                        lastEventKey = null
                        startedThisSet = false
                    },
                    onExitAllDone = {
                        handleAllDone(vm) { showFinishDialog = true; hasSubmitted = true }
                    }
                )
                wifiVm.clearEvent()
            }
            is WsEvent.ExerciseData -> {
                if (inRest || trainingCompleted) return@LaunchedEffect
                val cur = currentItem ?: return@LaunchedEffect
                if (e.exercise != cur.type) return@LaunchedEffect

                val eventKey = Triple(e.exercise, e.rep, currentSetIndex)
                if (lastEventKey == eventKey) return@LaunchedEffect

                if (mustSeeFirstRep) {
                    if (e.rep != 1) {
                        lastEventKey = eventKey
                        return@LaunchedEffect
                    }
                    mustSeeFirstRep = false
                    startedThisSet = true
                }

                // 拉取最近一次评分（含 prob/prob_canon）
                scope.launch {
                    runCatching { ScoreNetworkModule.api.getLast() }
                        .onSuccess { resp ->
                            lastProb = resp.result?.prob_canon ?: resp.result?.prob
                        }
                        .onFailure { e -> Log.w(TAG_TS, "getLast() failed", e) }
                }


                vm.applyExerciseData(
                    setIndex = currentSetIndex,
                    expectedType = cur.type,
                    rep = e.rep,
                    score = e.score,
                    exLabel = e.exLabel
                )

                currentRep = e.rep.coerceAtMost(cur.number)
                score = e.score
                totalRep = cur.number
                exerciseName = exerciseNameOf(e.exercise)
                currentExLabel = e.exLabel

                lastEventKey = eventKey
            }
            else -> Unit
        }
    }

    // —— 切组重置 —— //
    LaunchedEffect(currentSetIndex) {
        finishTriggered = false
        startedThisSet = false
        mustSeeFirstRep = true
        lastEventKey = null
        exerciseName = exerciseNameOf(currentItem?.type ?: 0)
        totalRep = currentItem?.number ?: 0
        currentRep = 0
        score = null
        currentExLabel = null
        inRest = false
        trainingCompleted = false
    }

    // —— 完成判定 —— //
    LaunchedEffect(currentRep, totalRep) {
        if (inRest || !startedThisSet || trainingCompleted) return@LaunchedEffect
        if (!finishTriggered && totalRep > 0 && currentRep >= totalRep) {
            finishTriggered = true
            if (currentSetIndex < totalSets - 1) {
                // 启动内嵌休息
                val restTime = items.getOrNull(currentSetIndex)?.rest ?: 60
                restTotal = restTime
                secondsRemaining = restTime
                inRest = true
            } else {
                if (!hasSubmitted) {
                    handleAllDone(vm) { showFinishDialog = true; hasSubmitted = true }
                }
            }
        }
    }

    // —— 休息倒计时 —— //
    LaunchedEffect(inRest) {
        if (!inRest) return@LaunchedEffect
        while (inRest && secondsRemaining > 0) {
            delay(1000L)
            secondsRemaining--
        }
        if (inRest && secondsRemaining <= 0) {
            advanceToNextSet(
                totalSets = totalSets,
                curIdx = currentSetIndex,
                onIdx = { currentSetIndex = it },
                onResetSetState = {
                    mustSeeFirstRep = true
                    lastEventKey = null
                    startedThisSet = false
                },
                onExitAllDone = {
                    handleAllDone(vm) { showFinishDialog = true; hasSubmitted = true }
                }
            )
            inRest = false
        }
    }

    // —— 返回键 —— //
    BackHandler {
        if (showFinishDialog) {
            showFinishDialog = false
            trainingCompleted = true
            return@BackHandler
        }
        TrainingSession.clear()
        navController.popBackStack("training", false)
    }

    if (cachedSid == null) {
        Scaffold(
            topBar = {
                SmallTopAppBar(
                    title = { Text("训练中") },
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                        }
                    }
                )
            }
        ) { inner ->
            Box(
                modifier = Modifier.fillMaxSize().padding(inner),
                contentAlignment = Alignment.Center
            ) { Text("未找到训练会话，请重新选择计划。") }
        }
        return
    }

    // —— UI —— //
    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = { Text(if (inRest) "休息中" else (TrainingSession.title ?: "训练中")) },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (showFinishDialog) {
                                showFinishDialog = false
                                trainingCompleted = true
                            } else {
                                TrainingSession.clear()
                                navController.popBackStack()
                            }
                        }
                    ) { Icon(Icons.Default.ArrowBack, contentDescription = "返回") }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp, shadowElevation = 8.dp) {
                Box(Modifier.fillMaxWidth().padding(16.dp)) {

                    // 明确是 BtnCfg，避免任何泛型/lambda 推断问题
                    val btn: BtnCfg = when {
                        trainingCompleted -> BtnCfg(
                            text = "完成训练",
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            TrainingSession.clear()
                            navController.popBackStack("workout", false)
                        }

                        inRest -> BtnCfg(
                            text = "跳过休息",
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            wifiVm.sendSkipRest()
                            inRest = false
                            advanceToNextSet(
                                totalSets = totalSets,
                                curIdx = currentSetIndex,
                                onIdx = { currentSetIndex = it },
                                onResetSetState = {
                                    mustSeeFirstRep = true
                                    lastEventKey = null
                                    startedThisSet = false
                                },
                                onExitAllDone = {
                                    handleAllDone(vm) { showFinishDialog = true; hasSubmitted = true }
                                }
                            )
                        }

                        else -> BtnCfg(
                            text = "退出训练",
                            color = Color.Red
                        ) {
                            showExitDialog = true
                        }
                    }

                    Button(
                        onClick = btn.onClick,
                        colors = ButtonDefaults.buttonColors(containerColor = btn.color),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(btn.text, color = Color.White)
                    }
                }
            }
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val header = when {
                trainingCompleted -> "训练已完成"
                inRest -> "休息"
                else -> exerciseName
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = header,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!inRest && !trainingCompleted) {
                    FilledTonalIconButton(
                        onClick = { showTipsDialog = true },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.HelpOutline,
                            contentDescription = "动作要领提示"
                        )
                    }
                }
            }


            Spacer(Modifier.height(12.dp))

            if (inRest) {
                val progress by animateFloatAsState(
                    targetValue = if (restTotal > 0) secondsRemaining / restTotal.toFloat() else 0f,
                    animationSpec = tween(durationMillis = 400, easing = LinearEasing)
                )
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(
                                progress = progress,
                                strokeWidth = 8.dp,
                                modifier = Modifier.size(160.dp)
                            )
                            Text(
                                text = secondsRemaining.toString(),
                                style = MaterialTheme.typography.headlineLarge
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "休息倒计时",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {


                HeartRateCard(
                    hr = hrUi,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                // 统计卡片：已完成/预计
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("已完成", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("$currentRep", style = MaterialTheme.typography.displaySmall)
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp).height(44.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        )
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("预计", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("$totalRep", style = MaterialTheme.typography.displaySmall)
                        }
                    }
                }

                // 评分
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "评分：${score?.let { String.format("%.1f", it) } ?: "--"}",
                        style = MaterialTheme.typography.headlineSmall
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // ——— 可左右滑动的容器：Page0=组内明细；Page1=当前动作占比 ———
            Text(
                text = if (pagerState.currentPage == 0) "已完成明细（当前组）" else "当前动作 · 判定类别占比",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Start)
            )
            //Spacer(Modifier.height(8.dp))

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f) // 占满剩余高度
            ) { page ->
                when (page) {
                    0 -> {
                        // ======= Page 0：已完成明细（保持你的原有实现，仅调整测量） =======
                        Column(Modifier.fillMaxSize()) {
                            ElevatedCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("个数", modifier = Modifier.weight(0.3f), style = MaterialTheme.typography.labelLarge)
                                    Text("评分", modifier = Modifier.weight(0.35f), style = MaterialTheme.typography.labelLarge)
                                    Text("完成状况", modifier = Modifier.weight(0.35f), style = MaterialTheme.typography.labelLarge)
                                }
                            }

                            Spacer(Modifier.height(6.dp))

                            val curPi = pendingItems.getOrNull(currentSetIndex)
                            val curType = curPi?.type ?: 0
                            val rows = curPi?.works?.map { w ->
                                CompletedRow(
                                    count = w.acOrder,
                                    scoreText = String.format("%.1f", w.score.toDouble()),
                                    labelName = Perf.name(curType, w.exLabel),
                                    exLabel = w.exLabel
                                )
                            } ?: emptyList()
                            val listState = rememberLazyListState()

                            if (rows.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),              // ✅ 用 weight 撑满剩余高度
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("暂无已完成记录", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),              // ✅ 别用 fillMaxSize，改成 weight(1f)
                                    contentPadding = PaddingValues(bottom = 12.dp)
                                ) {
                                    items(items = rows, key = { it.count }) { r ->
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(r.count.toString(), modifier = Modifier.weight(0.3f), style = MaterialTheme.typography.bodyLarge)
                                            Text(r.scoreText, modifier = Modifier.weight(0.35f), style = MaterialTheme.typography.bodyLarge)
                                            Text(
                                                r.labelName,
                                                modifier = Modifier.weight(0.35f),
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = labelTextColor(r.exLabel)
                                            )
                                        }
                                        Divider()
                                    }
                                }

                                LaunchedEffect(rows.size, currentSetIndex, inRest) {
                                    if (!inRest && rows.isNotEmpty()) listState.scrollToItem(rows.size - 1)
                                }
                            }
                        }
                    }

                    1 -> {
                        // ======= Page 1：当前动作的类别占比（左文右环图） =======
                        ProbDonutPanel(
                            prob = lastProb,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = if (pagerState.currentPage == 0) "← 左滑查看当前动作的类别占比" else "→ 右滑返回组内明细",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

        }
    }

    // 退出训练对话框
    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("退出训练") },
            text = { Text("确定要退出训练吗？未完成动作将记为0分。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        //val ok = vm.savePartialTrainingSync(UserSession.uid) // ← suspend，在这里调用
                        // 可选：根据 ok 给个 Toast/日志
                        wifiVm.sendExitTraining()
                        TrainingSession.clear()
                        navController.popBackStack("workout", false)
                    }
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showExitDialog = false }) { Text("取消") } }
        )
    }

    // 训练完成对话框（退出 / 返回）
    if (showFinishDialog) {
        AlertDialog(
            onDismissRequest = { /* 不可点击空白取消 */ },
            title = { Text("训练完成") },
            text = { Text("恭喜你完成训练！") },
            confirmButton = {
                TextButton(
                    onClick = {
                        TrainingSession.clear()
                        navController.popBackStack("workout", false)
                    }
                ) { Text("退出") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showFinishDialog = false
                        trainingCompleted = true
                    }
                ) { Text("返回") }
            }
        )
    }
    run {
        val curType = currentItem?.type ?: 0
        TipsDialog(
            show = showTipsDialog,
            onDismiss = { showTipsDialog = false },
            exerciseTitle = exerciseNameOf(curType),
            tipsText = tipsOf(curType),
            gifModels = gifModelsOf(curType)
        )
    }

}

@Composable
private fun rememberGifImageLoader(): ImageLoader {
    val ctx = LocalContext.current
    return remember(ctx) {
        ImageLoader.Builder(ctx)
            .components {
                if (Build.VERSION.SDK_INT >= 28) {
                    add(ImageDecoderDecoder.Factory()) // API 28+ 用系统 ImageDecoder，能播动图
                } else {
                    add(GifDecoder.Factory())          // 低版本用 GIF 解码器
                }
            }
            .build()
    }
}


// —— 公共逻辑 —— //
private fun advanceToNextSet(
    totalSets: Int,
    curIdx: Int,
    onIdx: (Int) -> Unit,
    onResetSetState: () -> Unit,
    onExitAllDone: () -> Unit
) {
    val next = curIdx + 1
    if (next < totalSets) {
        onResetSetState()
        onIdx(next)
    } else {
        onExitAllDone()
    }
}

private fun handleAllDone(
    vm: TrainingViewModel,
    showDialog: () -> Unit
) {
    vm.fillMissingZeros()
    val dateStr = LocalDate.now().format(DateTimeFormatter.ISO_DATE)
    val _req = vm.buildLogDayCreateReq(
        userId = UserSession.uid,
        date = dateStr
    )
    // vm.saveLog(_req)
    // vm.markPlanComplete()
    showDialog()
}

@Composable
private fun TipsDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    exerciseTitle: String,
    tipsText: String,
    gifModels: List<Any> // 资源ID(Int) 或 资产路径(String)
) {
    if (!show) return

    AlertDialog(
        onDismissRequest = onDismiss,
        // 标题留空，用自定义排版
        title = null,
        text = {
            Column {
                // 行1：动作名
                Text(
                    text = exerciseTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))

                // 行2：两张 GIF（有几张就显示几张，最多两张）
                if (gifModels.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val ctx = LocalContext.current
                        val imageLoader = rememberGifImageLoader()

                        gifModels.take(2).forEach { model ->
                            AsyncImage(
                                model = ImageRequest.Builder(ctx)
                                    .data(model)           // 支持 R.drawable.xxx 或 "file:///android_asset/..."
                                    .crossfade(true)
                                    .listener(
                                        onSuccess = { _, result ->
                                            // 如果是可动画的 Drawable，显式启动（保险起见）
                                            (result.drawable as? Animatable)?.start()
                                            Log.d(TAG_TS, "GIF loaded: ${result.drawable::class.java.name}")
                                        },
                                        onError = { _, e ->
                                            Log.e(TAG_TS, "GIF load error for $model", e.throwable)
                                        }
                                    )
                                    .build(),
                                imageLoader = imageLoader,   // ✅ 强制使用带 GIF 解码器的 Loader
                                contentDescription = null,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 120.dp, max = 200.dp)
                            )
                        }
                        // 若只有一张，保证左右留白对齐
                        if (gifModels.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    Text("（暂无动作示意图）", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Spacer(Modifier.height(8.dp))

                // 行3：要领文字
                Text(tipsText, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了") }
        }
    )
}


@Composable
private fun HeartRateCard(
    hr: WifiScanViewModel.HeartRateUiState?,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        modifier = modifier,
        shape = MaterialTheme.shapes.large
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            // 当前心率
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("当前心率", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val curText = hr?.bpmShow?.let { "${it.toInt()} bpm" } ?: "--"
                Text(curText, style = MaterialTheme.typography.displaySmall)
            }
            Box(
                modifier = Modifier
                    .width(1.dp).height(44.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            )
            // 平均心率
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("平均心率", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val avgText = hr?.bpmAvg?.let { "${it.toInt()} bpm" } ?: "--"
                Text(avgText, style = MaterialTheme.typography.displaySmall)
            }
        }
    }
}

// 要领文字
private fun tipsOf(type: Int): String = when (type) {
    1 -> "要领：肘部贴近身体，上臂不摆；上举与下放全程可控，避免借力甩动；顶点短暂停留，下降同样要慢。"
    2 -> "要领：身体微前倾，肘略弯；向侧前方抬至肩高，避免耸肩与肩内旋；下降要慢，核心稳定。"
    3 -> "要领：中立握姿（锤式），肘贴近身体；避免摆动；上举与下放都要可控。"
    4 -> "要领：髋主导，背直；向腰侧拉至肩胛夹紧；全程核心稳定。"
    5 -> "要领：脊柱中立、膝盖对准脚尖；重心脚中部；下蹲至大腿接近平行，起身避免膝内扣。"
    else -> "要领：保持全程可控，避免摆动和代偿。"
}

// GIF 列表（两种存放方案：res 或 assets）——按你的文件命名改这里
private fun gifModelsOf(type: Int): List<Any> {


    val resBased: Map<Int, List<Int>> = mapOf(
        1 to listOf(R.drawable.curl1, R.drawable.curl2),
        2 to listOf(R.drawable.lateral1, R.drawable.lateral2),
        3 to listOf(R.drawable.hammer1, R.drawable.hammer2),
        4 to emptyList(),
        5 to emptyList()
    )

    return resBased[type]?.map { it as Any } ?: emptyList()
}

@Composable
private fun labelTextColor(exLabel: Int?): Color = when (exLabel) {
    0 -> MaterialTheme.colorScheme.primary
    1 -> MaterialTheme.colorScheme.tertiary
    2, 3 -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

private data class CompletedRow(
    val count: Int,
    val scoreText: String,
    val labelName: String,
    val exLabel: Int?
)

private data class BtnCfg(
    val text: String,
    val color: Color,
    val onClick: () -> Unit
)


@Composable
private fun ProbDonutPanel(
    prob: Map<String, Double>?,
    modifier: Modifier = Modifier
) {
    if (prob == null || prob.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("暂无占比数据", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val scheme = MaterialTheme.colorScheme
    val order = listOf("GOOD","ROM_SHORT","SWING","ASYM","TEMPO","JERK")
    val data = order.mapNotNull { k -> prob[k]?.let { k to it } }

    Row(
        modifier = modifier.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            data.forEach { (k, v) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .background(colorForClass(k, scheme), shape = MaterialTheme.shapes.extraSmall)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("${cnLabel(k)}  ${"%.1f".format(v * 100)}%", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        DonutChart(
            data = data.toMap(),
            modifier = Modifier.weight(1f).aspectRatio(1f)
        )
    }
}


@Composable
private fun DonutChart(
    data: Map<String, Double>,
    modifier: Modifier = Modifier,
    strokeWidth: Float = 22f,
    showCenter: Boolean = true,
    gapAngleDeg: Float = 2.4f          // 每段之间的缝隙角度
) {
    val total = data.values.sum().coerceAtLeast(1e-6)
    val scheme = MaterialTheme.colorScheme
    val bgColor = scheme.background
    val trackColor = scheme.outlineVariant.copy(alpha = 0.18f) // 底环颜色（更轻）

    // 仅绘制有值的分段，且按大小降序
    val entries = remember(data) { data.entries.filter { it.value > 0 }.sortedByDescending { it.value } }
    val nVisible = entries.size
    val totalAngle = 360f - (gapAngleDeg * nVisible.coerceAtLeast(0))

    // 颜色表（与之前一致）
    val colors = remember(entries, scheme) { entries.map { (k, _) -> colorForClass(k, scheme) } }
    val sweeps = remember(entries, totalAngle, total) { entries.map { (it.value / total * totalAngle).toFloat() } }

    // 入场动画（整体从 0→1）
    val anim by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "donutAnim"
    )

    // 中心标签内容：占比最高的类
    val topIdx = entries.indices.maxByOrNull { entries[it].value }
    val centerName = topIdx?.let { cnLabel(entries[it].key) } ?: ""
    val centerPct  = topIdx?.let { String.format("%.0f%%", entries[it].value * 100) } ?: ""

    Box(modifier = modifier) {
        // 画布
        androidx.compose.foundation.Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val diameter = minOf(w, h)
            val topLeft = Offset((w - diameter) / 2f, (h - diameter) / 2f)
            val arcSize = Size(diameter, diameter)

            // 背景底环（让稀疏时也更完整）
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )

            // 分段
            var start = -90f
            entries.forEachIndexed { idx, _ ->
                val sweep = sweeps[idx] * anim
                if (sweep > 0f) {
                    drawArc(
                        color = colors[idx],
                        startAngle = start,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round) // 圆头更柔和
                    )
                    start += sweeps[idx] + gapAngleDeg // 留出缝隙
                }
            }

            // 中心空心
            val hole = diameter - strokeWidth * 2f
            if (hole > 0f) {
                drawCircle(
                    color = bgColor,
                    radius = hole / 2f,
                    center = Offset(w / 2f, h / 2f)
                )
            }
        }

        // 中心标签（不画在 Canvas，避免字体处理麻烦）
        if (showCenter && centerName.isNotBlank()) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(centerPct, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(centerName, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}




private fun colorForClass(k: String, scheme: ColorScheme): Color = when (k) {
    "GOOD"      -> scheme.primary
    "ROM_SHORT" -> scheme.tertiary
    "SWING"     -> scheme.error
    "ASYM"      -> scheme.secondary
    "TEMPO"     -> scheme.primaryContainer
    "JERK"      -> scheme.errorContainer
    else        -> scheme.outline
}

/** 类别字母 → 中文。稍后你给正式映射时替换这里即可。 */
private fun cnLabel(k: String): String = when (k) {
    "GOOD"      -> "标准"
    "ROM_SHORT" -> "幅度偏小"
    "SWING"     -> "摆动"
    "ASYM"      -> "姿态/对称性问题"
    "TEMPO"     -> "节奏偏差"
    "JERK"      -> "急促/抖动"
    else        -> k
}


