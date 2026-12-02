package com.example.dumb_app.feature.profile

import android.app.DatePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.example.dumb_app.core.util.UserSession
import java.time.LocalDate
import java.time.Period


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditBodyDataScreen(
    navController: NavController,
    viewModel: EditBodyDataViewModel = viewModel()
) {
    val backEntry by navController.currentBackStackEntryAsState()
    val handle: SavedStateHandle? = backEntry?.savedStateHandle

    val user = UserSession.currentUser ?: return

    var birthDate by remember { mutableStateOf(LocalDate.parse(user.birthday)) }
    var heightInput by remember { mutableStateOf(user.height.toInt().toString()) }
    var weightInput by remember { mutableStateOf(user.weight.toInt().toString()) }

    val genderOptions = listOf(0 to "不便透露", 1 to "男", 2 to "女")
    var gender by remember {
        mutableStateOf(genderOptions.firstOrNull { it.first == user.gender } ?: genderOptions.first())
    }

    val context = LocalContext.current
    val datePickerDialog = remember {
        DatePickerDialog(
            context,
            { _, y, m0, d -> birthDate = LocalDate.of(y, m0 + 1, d) },
            birthDate.year,
            birthDate.monthValue - 1,
            birthDate.dayOfMonth
        )
    }

    val uiState by viewModel.uiState.collectAsState()
    LaunchedEffect(uiState) { if (uiState is BodyUiState.Success) navController.popBackStack() }

    // 校验与脏值
    val h = heightInput.toFloatOrNull()
    val w = weightInput.toFloatOrNull()
    val heightErr = h == null || h !in 100f..230f
    val weightErr = w == null || w !in 30f..300f
    val canSave = (birthDate.toString() != user.birthday) ||
            (gender.first != user.gender) ||
            (heightInput != user.height.toInt().toString()) ||
            (weightInput != user.weight.toInt().toString())
    val age = Period.between(birthDate, LocalDate.now()).years

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("修改身体数据") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        bottomBar = {
            SaveBar(
                enabled = canSave && !heightErr && !weightErr,
                saving = uiState is BodyUiState.Loading
            ) {
                handle?.let {
                    viewModel.submit(
                        birthdayStr = birthDate.toString(),
                        heightCm = h ?: 0f,
                        weightKg = w ?: 0f,
                        genderCode = gender.first,
                        handle = it
                    )
                }
            }
        }
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 出生日期（系统 DatePickerDialog）
            ElevatedCard(
                modifier = Modifier.fillMaxWidth().clickable {
                    datePickerDialog.datePicker.updateDate(
                        birthDate.year, birthDate.monthValue - 1, birthDate.dayOfMonth
                    )
                    datePickerDialog.show()
                }
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("出生日期：$birthDate", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.weight(1f))
                    Text("年龄 $age 岁", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            NumberField(
                value = heightInput,
                onValueChange = { heightInput = it },
                label = "身高",
                unitText = "cm",
                isError = heightErr,
                supportingText = if (heightErr) "请输入 100–230 的数值" else null
            )

            NumberField(
                value = weightInput,
                onValueChange = { weightInput = it },
                label = "体重",
                unitText = "kg",
                isError = weightErr,
                supportingText = if (weightErr) "请输入 30–300 的数值" else null
            )

            Text("性别", style = MaterialTheme.typography.titleSmall)
            OptionRowSelector(
                options = genderOptions,
                optionLabel = { it.second },
                value = gender,
                onChange = { gender = it }
            )
        }
    }
}
