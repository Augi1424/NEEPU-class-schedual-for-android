package com.augi.schedule.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 「计划」页内常驻二级选项卡：日程 / 待办。 */
object PlanSubTabs {
    const val SCHEDULE = 0
    const val TODO = 1
    const val COUNT = 2
}

/**
 * 日程与待办合并页（底部「计划」标签）：顶部常驻「日程 | 待办」选项卡，点击切换下方内容。
 * 切换底部其他标签再回来时，由外部 rememberSaveable 保留上次选中的子选项卡。
 */
@Composable
fun PlanScreen(
    vm: MainViewModel,
    subTab: Int,
    onSubTabChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentSub = subTab.coerceIn(0, PlanSubTabs.COUNT - 1)
    Column(modifier = modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = currentSub,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            Tab(
                selected = currentSub == PlanSubTabs.SCHEDULE,
                onClick = { onSubTabChange(PlanSubTabs.SCHEDULE) },
                text = {
                    Text(
                        "日程",
                        fontSize = 15.sp,
                        fontWeight = if (currentSub == PlanSubTabs.SCHEDULE) FontWeight.Bold else FontWeight.Normal
                    )
                }
            )
            Tab(
                selected = currentSub == PlanSubTabs.TODO,
                onClick = { onSubTabChange(PlanSubTabs.TODO) },
                text = {
                    Text(
                        "待办",
                        fontSize = 15.sp,
                        fontWeight = if (currentSub == PlanSubTabs.TODO) FontWeight.Bold else FontWeight.Normal
                    )
                }
            )
        }
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            if (currentSub == PlanSubTabs.TODO) {
                TodoScreen(vm, Modifier.fillMaxSize())
            } else {
                ScheduleScreen(vm, Modifier.fillMaxSize())
            }
        }
    }
}
