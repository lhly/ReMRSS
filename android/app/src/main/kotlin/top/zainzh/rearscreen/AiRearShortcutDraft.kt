package top.zainzh.rearscreen

/** The editor orders entries; export and activation still use the six stable legacy slots. */
internal data class AiRearShortcutDraft(
    val entries: List<Entry> = emptyList(),
    val allApps: Boolean = false,
    private val nextKey: Int = LIMIT,
    private val untouchedSlots: List<String?>? = null,
) {
    data class Entry(val key: Int, val component: String)

    val full get() = entries.size >= LIMIT
    val grid get() = AiRearGrid(untouchedSlots ?: List(LIMIT) { entries.getOrNull(it)?.component }, allApps)

    fun parked(index: Int): Boolean {
        return allApps && index >= 0 && index == entryIndexAtSlot(LIMIT - 1)
    }

    private fun entryIndexAtSlot(slot: Int): Int {
        val slots = grid.apps
        if (slots.getOrNull(slot) == null) return -1
        return slots.take(slot).count { it != null }
    }

    fun entryAtSlot(slot: Int): Entry? = entries.getOrNull(entryIndexAtSlot(slot))

    fun replaceAtSlot(slot: Int, component: String): AiRearShortcutDraft {
        val index = entryIndexAtSlot(slot)
        if (index < 0 || entries.any { it.component == component }) return this
        return copy(
            entries = entries.toMutableList().apply { this[index] = this[index].copy(component = component) },
            untouchedSlots = untouchedSlots?.toMutableList()?.apply { this[slot] = component },
        )
    }

    fun reorderVisible(fromSlot: Int, toSlot: Int): AiRearShortcutDraft {
        val from = entryIndexAtSlot(fromSlot)
        val to = entryIndexAtSlot(toSlot)
        if (from < 0 || to < 0 || from == to || parked(from) || parked(to)) return this
        val reordered = entries.toMutableList().apply { add(to, removeAt(from)) }
        val slots = untouchedSlots?.let { old ->
            val order = reordered.iterator()
            old.map { if (it == null) null else order.next().component }
        }
        return copy(entries = reordered, untouchedSlots = slots)
    }

    fun add(component: String): AiRearShortcutDraft =
        if (full || entries.any { it.component == component }) this
        else copy(entries = entries + Entry(nextKey, component), nextKey = nextKey + 1, untouchedSlots = null)

    fun toggleSelection(component: String): AiRearShortcutDraft =
        if (entries.any { it.component == component }) {
            copy(entries = entries.filterNot { it.component == component }, untouchedSlots = null)
        } else {
            add(component)
        }

    fun remove(key: Int): AiRearShortcutDraft =
        if (entries.none { it.key == key }) this
        else copy(entries = entries.filterNot { it.key == key }, untouchedSlots = null)

    fun move(key: Int, to: Int): AiRearShortcutDraft {
        val from = entries.indexOfFirst { it.key == key }
        if (from == -1 || to !in entries.indices || from == to) return this
        return copy(entries = entries.toMutableList().apply { add(to, removeAt(from)) }, untouchedSlots = null)
    }

    fun withAllApps(enabled: Boolean, preserveSlots: Boolean = false): AiRearShortcutDraft =
        if (enabled == allApps) this
        else copy(allApps = enabled, untouchedSlots = untouchedSlots.takeIf { preserveSlots })

    companion object {
        const val LIMIT = 6

        fun fromGrid(grid: AiRearGrid) = AiRearShortcutDraft(
            grid.apps.mapIndexedNotNull { index, component -> component?.let { Entry(index, it) } },
            grid.allApps, untouchedSlots = grid.apps,
        )
    }
}
