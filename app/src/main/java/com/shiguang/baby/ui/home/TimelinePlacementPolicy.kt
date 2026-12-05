package com.shiguang.baby.ui.home

import com.shiguang.baby.domain.model.MediaItem

/** 仅由首页明确的本地增删登记；同步及日期编辑不登记。 */
internal class TimelinePlacementRequest(
    val addedUuids: Set<String> = emptySet(),
    val removedIds: Set<Long> = emptySet()
) {
    val isSmallChange: Boolean get() = addedUuids.size + removedIds.size in 1..5
}

internal enum class TimelinePlacementDecision { WAIT, SKIP, ANIMATE }

internal fun decideTimelinePlacement(
    previous: List<MediaItem>?,
    current: List<MediaItem>,
    request: TimelinePlacementRequest?
): TimelinePlacementDecision {
    if (previous == null || request == null || !request.isSmallChange) return TimelinePlacementDecision.SKIP
    if (previous == current) return TimelinePlacementDecision.WAIT
    val oldById = previous.associateBy { it.id }
    val newById = current.associateBy { it.id }
    val removed = oldById.keys - newById.keys
    val added = current.filter { it.id !in oldById }
    if (removed != request.removedIds || added.size != request.addedUuids.size ||
        added.map { it.uuid }.toSet() != request.addedUuids
    ) return TimelinePlacementDecision.SKIP

    // 留存条目的内容和顺序也必须不变，避免与日期编辑、同步更新混合播放。
    val oldSurvivors = previous.filter { it.id in newById }
    val newSurvivors = current.filter { it.id in oldById }
    return if (oldSurvivors == newSurvivors) TimelinePlacementDecision.ANIMATE else TimelinePlacementDecision.SKIP
}
