// app/src/main/java/com/example/dumb_app/feature/profile/ProfileScreen.kt
package com.example.dumb_app.feature.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.example.dumb_app.ui.theme.ThemeController
import java.time.LocalDate
import java.time.Period
import kotlin.math.pow
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.runtime.collectAsState
import com.example.dumb_app.core.util.RehabMode
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalContext


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(navController: NavController) {
    val backEntry by navController.currentBackStackEntryAsState()
    val handle   = backEntry?.savedStateHandle

    val vm: ProfileViewModel = viewModel()
    val ui by vm.uiState.collectAsState()

    // 面板与描边（与全局保持一致）
    val panel       = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f)
    val panelBorder = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)
    val panel2      = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.04f)

    LaunchedEffect(backEntry) { vm.loadProfile() }

    when (ui) {
        is ProfileUiState.Idle,
        is ProfileUiState.Loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        is ProfileUiState.Error -> {
            val msg = (ui as ProfileUiState.Error).msg
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("加载失败：$msg")
                Spacer(Modifier.height(8.dp))
                Button(onClick = { vm.loadProfile() }) { Text("重试") }
            }
        }
        is ProfileUiState.Success -> {
            val user = (ui as ProfileUiState.Success).user

            val context = LocalContext.current
            LaunchedEffect(Unit) {
                RehabMode.init(context)   // 只需调用一次；之后会持续监听 DataStore
            }

            val rehabOn by RehabMode.enabledFlow.collectAsState()

            // 从子页面回填后刷新
            handle?.getLiveData<String>("username")?.observe(backEntry!!) {
                vm.loadProfile().also { handle.remove<String>("username") }
            }
            handle?.getLiveData<String>("birthDate")?.observe(backEntry!!) {
                vm.loadProfile().also { handle.remove<String>("birthDate") }
            }
            handle?.getLiveData<Int>("height")?.observe(backEntry!!) {
                vm.loadProfile().also { handle.remove<Int>("height") }
            }
            handle?.getLiveData<Int>("weight")?.observe(backEntry!!) {
                vm.loadProfile().also { handle.remove<Int>("weight") }
            }
            handle?.getLiveData<String>("gender")?.observe(backEntry!!) {
                vm.loadProfile().also { handle.remove<String>("gender") }
            }
            handle?.getLiveData<Int>("aim")?.observe(backEntry!!) {
                vm.loadProfile().also { handle.remove<Int>("aim") }
            }
            handle?.getLiveData<Float>("trainWeight")?.observe(backEntry!!) {
                vm.loadProfile().also { handle.remove<Float>("trainWeight") }
            }

            // 基本字段
            val username    = user.name
            val birthDate   = LocalDate.parse(user.birthday)
            val age         = Period.between(birthDate, LocalDate.now()).years
            val genderStr   = when (user.gender) { 1 -> "男"; 2 -> "女"; else -> "不便透露" }
            val heightCm    = user.height.toInt()
            val weightKg    = user.weight.toInt()
            val goalText    = aimIntToStr(user.aim)
            val trainWeight = user.hwWeight

            // 只记“数值”在 remember 里（不读 MaterialTheme）
            val bmi: Float? = remember(heightCm, weightKg) {
                if (heightCm > 0 && weightKg > 0)
                    weightKg / ((heightCm / 100f).pow(2))
                else null
            }
            val bmiText  = bmi?.let { String.format("%.1f", it) } ?: "--"
            val bmiLevel = bmi?.let {
                when {
                    it < 18.5f -> "偏瘦"
                    it < 24.0f -> "正常"
                    it < 28.0f -> "超重"
                    else       -> "肥胖"
                }
            } ?: "--"
            // 颜色在 remember 外部决定（可读 MaterialTheme）
            val bmiColor = when (bmiLevel) {
                "偏瘦" -> MaterialTheme.colorScheme.tertiary
                "正常" -> Color(0xFF2E7D32)
                "超重" -> MaterialTheme.colorScheme.primary
                "肥胖" -> MaterialTheme.colorScheme.error
                else   -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(), // 底部安全区（可选）
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // ===== 头部：渐变资料卡 =====
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, panelBorder),
                            elevation = CardDefaults.cardElevation(0.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.Transparent)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(
                                        Brush.linearGradient(
                                            colors = listOf(
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                            )
                                        )
                                    )
                                    .padding(16.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.AccountCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(64.dp).clip(CircleShape),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = username,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            InfoPill(text = "年龄 $age", bg = panel2)
                                            InfoPill(text = genderStr, bg = panel2)
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { navController.navigate("editUsername") },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("编辑", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }

                    // ===== 基础信息 =====
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { navController.navigate("editBodyData") },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = panel),
                            elevation = CardDefaults.cardElevation(0.dp),
                            border = BorderStroke(1.dp, panelBorder)
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("基础信息", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                    Icon(Icons.Default.ChevronRight, contentDescription = null)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StatSmall(title = "身高", value = "${heightCm}cm", bg = panel2)
                                    StatSmall(title = "体重", value = "${weightKg}kg", bg = panel2)
                                    StatSmall(title = "BMI", value = bmiText, bg = panel2, accent = bmiColor, extra = bmiLevel)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    InfoPill(text = "生日 $birthDate", bg = panel2)
                                    InfoPill(text = "性别 $genderStr", bg = panel2)
                                }
                                Text(
                                    "点击查看/修改",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // ===== 模式设置 =====
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = panel),
                            elevation = CardDefaults.cardElevation(0.dp),
                            border = BorderStroke(1.dp, panelBorder)
                        ) {
                            Column(
                                Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("模式设置", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilterChip(
                                        selected = !rehabOn,
                                        onClick = { RehabMode.setAsync(context, false) },
                                        label = { Text("训练模式") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.FitnessCenter, contentDescription = null, modifier = Modifier.size(18.dp))
                                        }
                                    )
                                    FilterChip(
                                        selected = rehabOn,
                                        onClick = { RehabMode.setAsync(context, true) },
                                        label = { Text("康复模式") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Favorite, contentDescription = null, modifier = Modifier.size(18.dp))
                                        }
                                    )
                                }
                                Text(
                                    text = if (rehabOn)
                                        "康复模式：更温和的组数与节奏，提示更侧重安全与关节保护。"
                                    else
                                        "训练模式：维持你的当前训练节奏与目标设置。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // ===== 训练设置 =====
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { navController.navigate("editTrainData") },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = panel),
                            elevation = CardDefaults.cardElevation(0.dp),
                            border = BorderStroke(1.dp, panelBorder)
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("训练设置", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                    Icon(Icons.Default.ChevronRight, contentDescription = null)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StatSmall(title = "训练目标", value = goalText, bg = panel2)
                                    StatSmall(title = "配重(kg)", value = String.format("%.1f", trainWeight), bg = panel2)
                                }
                                Text(
                                    "点击查看/修改",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // ===== 外观设置 =====
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = panel),
                            elevation = CardDefaults.cardElevation(0.dp),
                            border = BorderStroke(1.dp, panelBorder)
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("外观设置", style = MaterialTheme.typography.titleMedium)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("深色模式", style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            "开启后使用橙色深色配色；关闭为当前浅色配色。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = ThemeController.useOrangeDark,
                                        onCheckedChange = { ThemeController.useOrangeDark = it }
                                    )
                                }
                            }
                        }
                    }

                    // 末尾垫一点空间（可选）
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }

        }
    }
}

/** 小圆角信息胶囊 */
@Composable
private fun InfoPill(text: String, bg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

/** 小统计块：标题+数值(+可选副标题)
 *  注意：RowScope 扩展，这样内部可以安全使用 weight(1f)
 */
@Composable
private fun RowScope.StatSmall(
    title: String,
    value: String,
    bg: Color,
    accent: Color = MaterialTheme.colorScheme.onBackground,
    extra: String? = null
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = accent)
        if (!extra.isNullOrBlank()) {
            Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** aim 枚举 → 中文描述 */
private fun aimIntToStr(code: Int): String = when (code) {
    1 -> "手臂"
    2 -> "肩部"
    3 -> "胸部"
    4 -> "背部"
    5 -> "腿部"
    else -> "无目标"
}
