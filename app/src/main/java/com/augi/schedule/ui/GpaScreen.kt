package com.augi.schedule.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.augi.schedule.data.db.GpaEntryEntity
import com.augi.schedule.data.repo.GpaEntryDraft
import com.augi.schedule.domain.CreditFormat
import com.augi.schedule.domain.GpaCalculator
import com.augi.schedule.domain.TextNorm
import java.util.Locale

private data class GpaSearchCandidate(
    val name: String,
    val courseCode: String,
    val credit: Double?,
    val source: String
)

@Composable
fun GpaScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val entries by vm.gpaEntries.collectAsStateWithLifecycle()
    val planCourses by vm.planCourses.collectAsStateWithLifecycle()
    val semester by vm.activeSemester.collectAsStateWithLifecycle()
    val allCourses by vm.allCourses.collectAsStateWithLifecycle()
    val countUnfilledZero by vm.settings.gpaCountUnfilledZero.collectAsStateWithLifecycle()

    var query by rememberSaveable { mutableStateOf("") }
    var showManualDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    val summary = remember(entries, countUnfilledZero) {
        GpaCalculator.compute(
            entries.map { GpaCalculator.RowInput(it.id, it.name, it.creditText, it.gradePointText) },
            countUnfilledZero
        )
    }

    val semCourses = remember(allCourses, semester) {
        val id = semester?.id
        if (id == null) emptyList() else allCourses.filter { it.semesterId == id }
    }

    val searchResults = remember(query, planCourses, semCourses) {
        val q = TextNorm.name(query.trim())
        if (q.isEmpty()) emptyList()
        else {
            val out = ArrayList<GpaSearchCandidate>()
            val seen = HashSet<String>()
            for (c in semCourses) {
                if (TextNorm.name(c.name).contains(q, ignoreCase = true) || c.courseCode.orEmpty().contains(q, ignoreCase = true)) {
                    val k = "${TextNorm.name(c.name)}|${c.courseCode.orEmpty().trim()}"
                    if (seen.add(k)) {
                        out.add(GpaSearchCandidate(c.name, c.courseCode.orEmpty(), c.credit, "本学期课表"))
                    }
                }
            }
            for (p in planCourses) {
                if (TextNorm.name(p.name).contains(q, ignoreCase = true) || p.courseCode.contains(q, ignoreCase = true)) {
                    val k = "${TextNorm.name(p.name)}|${p.courseCode.trim()}"
                    if (seen.add(k)) {
                        out.add(GpaSearchCandidate(p.name, p.courseCode, p.credit, "培养方案"))
                    }
                }
            }
            out.take(10)
        }
    }

    val density = LocalDensity.current
    // 键盘高度只作为底部 LazyColumn 的「列表内可滚动 contentPadding」：
    // 不在外层固定 Column 上加 imePadding（那会在键盘上方垫出一块实心空白把内容顶走），
    // 同时保证最后一行的学分/绩点输入框聚焦时也能滚到键盘上方。
    val imeBottomDp = with(density) { WindowInsets.ime.getBottom(density).toDp() }

    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("GPA 绩点计算", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            Text("Σ(学分×绩点)÷Σ学分", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // 顶部 GPA 实时结果卡（紧凑横条版，缩短高度、保留全部统计与开关）
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "平均绩点 · 加权 ${GpaCalculator.formatScore(summary.weightedPoints)}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                    Text(
                        GpaCalculator.formatGpa(summary.gpa),
                        fontSize = 28.sp,
                        lineHeight = 31.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "计入 ${summary.includedCount} 门 · ${trimNum(summary.totalCredits)} 学分 · 待填 ${summary.pendingCount} 门",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.height(2.dp))
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 32.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (countUnfilledZero) "未填按0计(开)" else "未填按0计(关)",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f),
                                modifier = Modifier.clickable { vm.settings.setGpaCountUnfilledZero(!countUnfilledZero) }
                            )
                            Spacer(Modifier.width(4.dp))
                            Switch(
                                checked = countUnfilledZero,
                                onCheckedChange = { vm.settings.setGpaCountUnfilledZero(it) },
                                modifier = Modifier.height(32.dp)
                            )
                        }
                    }
                }
            }
        }

        // 搜索课程（自动匹配学分）+ 手动补课外课程
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("搜索课程名/编号加入计算", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        TextButton(onClick = { query = "" }) { Text("清", fontSize = 12.sp) }
                    }
                },
                singleLine = true
            )
            Spacer(Modifier.width(6.dp))
            OutlinedButton(onClick = { showManualDialog = true }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                Text("手动加", fontSize = 12.sp)
            }
        }

        if (query.isNotBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            ) {
                if (searchResults.isEmpty()) {
                    Text(
                        "没有搜到相关课程，可点上方「手动加」直接填写课程与学分",
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 210.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(searchResults, key = { "${it.source}|${it.courseCode}|${it.name}" }) { cand ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        vm.addGpaDrafts(listOf(GpaEntryDraft(cand.name, cand.courseCode, cand.credit, cand.source)))
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(cand.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${cand.source}" + if (cand.courseCode.isNotBlank()) " · ${cand.courseCode}" else "",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    cand.credit?.let { "${CreditFormat.format(it)}分" } ?: "学分空",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (cand.credit != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.Default.Add, contentDescription = "加入", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }

        // 批量操作按钮
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { vm.addCurrentSemesterToGpa() },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 6.dp)
            ) { Text("一键加本学期课程", fontSize = 12.sp) }
            OutlinedButton(
                onClick = { vm.autoFillGpaCredits() },
                modifier = Modifier.weight(1f),
                enabled = entries.any { it.creditText.isBlank() } && planCourses.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 6.dp)
            ) { Text("补齐空学分", fontSize = 12.sp) }
            OutlinedButton(
                onClick = { showClearDialog = true },
                enabled = entries.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) { Icon(Icons.Default.Delete, contentDescription = "清空GPA列表", modifier = Modifier.size(16.dp)) }
        }

        if (entries.isEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("还没有加入课程", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("• 点上方「一键加本学期课程」：把当前学期课程连同自动匹配好的学分一起放进来。\n• 或在搜索框输入课名/编号挑课：选中即自动带出学分。\n• 培养方案没有的课：点右上角「手动加」。\n• 只需给课程填上绩点（或点快捷绩点），顶部 GPA 实时更新；未填绩点的课默认不参与计算。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 16.dp + imeBottomDp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(entries, key = { it.id }) { item ->
                GpaEntryRow(
                    item = item,
                    countUnfilledZero = countUnfilledZero,
                    onCreditChange = { text ->
                        vm.updateGpaCredit(item.id, text)
                    },
                    onGradePointChange = { text ->
                        vm.updateGpaGradePoint(item.id, text)
                    },
                    onDelete = { vm.removeGpaEntry(item) }
                )
            }
        }
    }

    if (showManualDialog) {
        GpaManualCourseDialog(
            onDismiss = { showManualDialog = false },
            onConfirm = { name, credit ->
                vm.addManualGpaCourse(name, credit) { ok -> if (ok) showManualDialog = false }
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空 GPA 计算列表？") },
            text = { Text("只清空这里算 GPA 用的课程和已填绩点，不会删除课表、学分库或其它数据。") },
            confirmButton = {
                Button(onClick = { vm.clearGpaEntries(); showClearDialog = false }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun GpaEntryRow(
    item: GpaEntryEntity,
    countUnfilledZero: Boolean,
    onCreditChange: (String) -> Unit,
    onGradePointChange: (String) -> Unit,
    onDelete: () -> Unit
) {
    var creditInput by remember(item.id) { mutableStateOf(item.creditText) }
    var gpInput by remember(item.id) { mutableStateOf(item.gradePointText) }

    // 外部批量操作（如“补齐空学分”）写入了新值时同步到输入框；正常输入时两者相等不会打断光标
    LaunchedEffect(item.creditText) { if (item.creditText != creditInput) creditInput = item.creditText }
    LaunchedEffect(item.gradePointText) { if (item.gradePointText != gpInput) gpInput = item.gradePointText }

    val rowEval = GpaCalculator.evaluateRow(
        GpaCalculator.RowInput(item.id, item.name, creditInput, gpInput),
        countUnfilledZero
    )

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (item.source.isNotBlank()) {
                    Text(item.source, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "移除该课", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = creditInput,
                    onValueChange = { v ->
                        creditInput = v
                        onCreditChange(v)
                    },
                    label = { Text("学分", fontSize = 11.sp) },
                    modifier = Modifier.width(104.dp),
                    singleLine = true,
                    isError = rowEval.creditError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                OutlinedTextField(
                    value = gpInput,
                    onValueChange = { v ->
                        gpInput = v
                        onGradePointChange(v)
                    },
                    label = { Text("绩点 (0~5)", fontSize = 11.sp) },
                    placeholder = { Text("输入绩点", fontSize = 13.sp) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    isError = rowEval.gradePointError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
            if (rowEval.creditError || rowEval.gradePointError) {
                Text(
                    if (rowEval.creditError) "学分请输入 0～50 的数字" else "绩点请输入 0～5 的数字",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("1.0", "2.0", "2.5", "3.0", "3.5", "4.0", "4.1", "4.2", "4.3", "4.5", "5.0").forEach { preset ->
                        val selected = gpInput == preset
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable {
                                val next = if (selected) "" else preset
                                gpInput = next
                                onGradePointChange(next)
                            }
                        ) {
                            Text(
                                preset,
                                fontSize = 11.sp,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                if (rowEval.included && rowEval.countedCredit > 0.0) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "×积=${String.format(Locale.US, "%.2f", rowEval.weightedPoints)}",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun GpaManualCourseDialog(onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var credit by remember { mutableStateOf("") }
    val creditValid = credit.isBlank() || GpaCalculator.parseCredit(credit) != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动加课到 GPA 计算") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("课程名称 *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = credit,
                    onValueChange = { credit = it },
                    label = { Text("学分（可稍后填）") },
                    singleLine = true,
                    isError = !creditValid,
                    supportingText = if (!creditValid) { { Text("请输入 0～50 的数字") } } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("仅课程名称必填，绩点加入列表后填写。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(name, credit) }, enabled = name.trim().isNotEmpty() && creditValid) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun trimNum(v: Double): String {
    if (kotlin.math.abs(v - kotlin.math.floor(v)) < 1e-9) return v.toLong().toString()
    return String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
}
