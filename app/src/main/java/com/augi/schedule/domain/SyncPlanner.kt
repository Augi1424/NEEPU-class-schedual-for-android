package com.augi.schedule.domain

data class ExistingSlotState(
    val id: Long,
    val dayOfWeek: Int,
    val startSection: Int,
    val endSection: Int,
    val weeksCsv: String,
    val source: String,
    val manuallyEdited: Boolean,
    val originSignature: String
) {
    val isManualProtected: Boolean get() = source == "MANUAL" || manuallyEdited
}

data class SlotSyncPlan(
    val toInsert: List<ParsedSlot>,
    val toUpdate: List<Pair<Long, ParsedSlot>>,
    val toDeleteIds: List<Long>,
    val keptManualCount: Int
)

object SlotSyncPlanner {
    fun sync(existing: List<ExistingSlotState>, incoming: List<ParsedSlot>): SlotSyncPlan {
        val unmatched = existing.toMutableList()
        val toInsert = mutableListOf<ParsedSlot>()
        val toUpdate = mutableListOf<Pair<Long, ParsedSlot>>()
        val toDelete = mutableListOf<Long>()
        var keptManual = 0

        val handledIncoming = HashSet<ParsedSlot>()
        // Pass 1: 按导入时的 originSignature 精确匹配（用户改了教室/老师不影响，因为 signature 不含它们）
        for (slot in incoming.distinctBy { it.identityKey }) {
            val candidates = unmatched.filter { it.originSignature.isNotBlank() && it.originSignature == slot.signature }
            val chosen = candidates.firstOrNull { !it.isManualProtected } ?: candidates.firstOrNull()
            if (chosen != null) {
                unmatched.remove(chosen)
                if (chosen.isManualProtected) keptManual++ else toUpdate.add(chosen.id to slot)
                handledIncoming.add(slot)
            }
        }

        // Pass 2: 周次在新文件中调整过（如 4-14 变 4-15），按星期+开始节次兜底配对
        for (slot in incoming.distinctBy { it.identityKey }) {
            if (slot in handledIncoming) continue
            val candidates = unmatched.filter { it.dayOfWeek == slot.dayOfWeek && it.startSection == slot.startSection }
            val chosen = candidates.firstOrNull { !it.isManualProtected } ?: candidates.firstOrNull()
            if (chosen != null) {
                unmatched.remove(chosen)
                if (chosen.isManualProtected) keptManual++ else toUpdate.add(chosen.id to slot)
                handledIncoming.add(slot)
            }
        }

        for (slot in incoming.distinctBy { it.identityKey }) {
            if (slot !in handledIncoming) toInsert.add(slot)
        }
        for (e in unmatched) {
            if (e.isManualProtected) keptManual++ else toDelete.add(e.id)
        }
        return SlotSyncPlan(toInsert, toUpdate, toDelete, keptManual)
    }
}

object CourseSyncPlanner {
    fun shouldDeleteMissingImportedCourse(
        infoManuallyEdited: Boolean,
        creditManuallyEdited: Boolean,
        slots: List<ExistingSlotState>
    ): Boolean = !(infoManuallyEdited || creditManuallyEdited || slots.any { it.isManualProtected })
}
