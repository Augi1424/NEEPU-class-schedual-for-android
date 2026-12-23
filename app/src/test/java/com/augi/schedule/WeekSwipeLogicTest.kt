package com.augi.schedule

import com.augi.schedule.domain.ScheduleLogic
import org.junit.Assert.assertEquals
import org.junit.Test

class WeekSwipeLogicTest {

    @Test
    fun leftSwipeBeyondThresholdGoesNextWeek() {
        // 左滑（负位移）达到阈值 → 下一周，单次最多 +1 周
        assertEquals(4, ScheduleLogic.weekAfterHorizontalSwipe(3, 20, -200f, 120f))
        assertEquals(4, ScheduleLogic.weekAfterHorizontalSwipe(3, 20, -3000f, 120f))
        assertEquals(4, ScheduleLogic.weekAfterHorizontalSwipe(3, 20, -120f, 120f))
    }

    @Test
    fun rightSwipeBeyondThresholdGoesPreviousWeek() {
        // 右滑（正位移）达到阈值 → 上一周
        assertEquals(2, ScheduleLogic.weekAfterHorizontalSwipe(3, 20, 200f, 120f))
        assertEquals(2, ScheduleLogic.weekAfterHorizontalSwipe(3, 20, 5000f, 120f))
    }

    @Test
    fun belowThresholdKeepsCurrentWeek() {
        assertEquals(3, ScheduleLogic.weekAfterHorizontalSwipe(3, 20, -119.9f, 120f))
        assertEquals(3, ScheduleLogic.weekAfterHorizontalSwipe(3, 20, 119.9f, 120f))
        assertEquals(3, ScheduleLogic.weekAfterHorizontalSwipe(3, 20, 0f, 120f))
        assertEquals(3, ScheduleLogic.weekAfterHorizontalSwipe(3, 20, -500f, 0f))
    }

    @Test
    fun boundariesAreClampedWithinTotalWeeks() {
        // 第 1 周右滑不越界；最后一周左滑不越界；非法输入也被夹紧到 1..totalWeeks
        assertEquals(1, ScheduleLogic.weekAfterHorizontalSwipe(1, 20, 300f, 120f))
        assertEquals(20, ScheduleLogic.weekAfterHorizontalSwipe(20, 20, -300f, 120f))
        assertEquals(1, ScheduleLogic.weekAfterHorizontalSwipe(0, 20, 0f, 120f))
        assertEquals(1, ScheduleLogic.weekAfterHorizontalSwipe(5, 0, -300f, 120f))
    }
}
