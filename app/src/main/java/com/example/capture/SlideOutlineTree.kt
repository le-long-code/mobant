package com.example.capture

/**
 * Pure Kotlin HTML-style implicit outline tree engine for tutorial slides.
 *
 * Keeps the linear `orderIndex` sequence as the single source of truth:
 * - `outlineLevel == 0` is a normal content slide (leaf attached to the nearest preceding heading)
 * - `outlineLevel in 1..6` is a section heading (`H1..H6`)
 *
 * Skipped levels (e.g., `H1 -> H4`) attach directly to the nearest preceding heading with a
 * strictly smaller effective depth — no phantom empty nodes are synthesized.
 */
object SlideOutline {
    const val BODY_LEVEL = 0
    const val MIN_HEADING_LEVEL = 1
    const val MAX_HEADING_LEVEL = 6
    const val MAX_VISUAL_INDENT = 4

    /** Internal effective depth for body slides so they always nest beneath any H1..H6 heading. */
    internal const val BODY_EFFECTIVE_DEPTH = MAX_HEADING_LEVEL + 1

    fun clamp(level: Int): Int = level.coerceIn(BODY_LEVEL, MAX_HEADING_LEVEL)

    fun isHeading(level: Int): Boolean = clamp(level) >= MIN_HEADING_LEVEL

    fun effectiveDepth(level: Int): Int {
        val clamped = clamp(level)
        return if (clamped == BODY_LEVEL) BODY_EFFECTIVE_DEPTH else clamped
    }

    fun formatBadge(level: Int): String? {
        val clamped = clamp(level)
        return if (clamped >= MIN_HEADING_LEVEL) "H$clamped" else null
    }

    fun formatLabel(level: Int): String {
        val clamped = clamp(level)
        return if (clamped >= MIN_HEADING_LEVEL) "H$clamped" else "Slide"
    }

    fun clampedIndentSteps(visualDepth: Int): Int = visualDepth.coerceIn(0, MAX_VISUAL_INDENT)

    fun headingLevels(): List<Int> = (MIN_HEADING_LEVEL..MAX_HEADING_LEVEL).toList()
}

/**
 * Minimal immutable snapshot of a slide used by [SlideOutlineTree] so all tree, filter,
 * and mutation logic stays pure Kotlin and fast to test on the JVM.
 */
data class SlideOutlineItem(
    val id: Long,
    val uid: String,
    val title: String,
    val outlineLevel: Int,
    val isDivider: Boolean = false,
)

/**
 * Derived structural metadata for one slide inside the ordered list.
 */
data class SlideOutlineNode(
    val index: Int,
    val item: SlideOutlineItem,
    val parentIndex: Int?,
    val parentUid: String?,
    val ancestorUids: List<String>,
    val breadcrumb: List<String>,
    val visualDepth: Int,
    val subtreeEndIndex: Int,
    val directChildCount: Int,
    val descendantCount: Int,
) {
    val isHeading: Boolean
        get() = SlideOutline.isHeading(item.outlineLevel)

    val hasChildren: Boolean
        get() = descendantCount > 0

    val subtreeSize: Int
        get() = (subtreeEndIndex - index + 1).coerceAtLeast(1)

    val indentedSteps: Int
        get() = SlideOutline.clampedIndentSteps(visualDepth)
}

/**
 * Render-ready visible row produced by [SlideOutlineTree.buildVisibleRows].
 */
data class SlideOutlineVisibleRow(
    val node: SlideOutlineNode,
    val isCollapsed: Boolean,
    val isDirectMatch: Boolean,
    val isContextOnly: Boolean,
    val matchedDescendantCount: Int,
    val totalDescendantCount: Int,
    val isScopeRoot: Boolean,
)

data class SlideSubtreeShiftResult(
    val updatedLevels: Map<Long, Int>,
)

object SlideOutlineTree {

    /**
     * Derives tree relationships in O(n) using a monotonic depth stack.
     */
    fun buildNodes(items: List<SlideOutlineItem>): List<SlideOutlineNode> {
        if (items.isEmpty()) return emptyList()

        val parentIndices = IntArray(items.size) { -1 }
        val stack = ArrayDeque<Pair<Int, Int>>() // (index, effectiveDepth)

        for (i in items.indices) {
            val depth = SlideOutline.effectiveDepth(items[i].outlineLevel)
            while (stack.isNotEmpty() && stack.last().second >= depth) {
                stack.removeLast()
            }
            parentIndices[i] = if (stack.isNotEmpty()) stack.last().first else -1
            if (SlideOutline.isHeading(items[i].outlineLevel)) {
                stack.addLast(i to depth)
            }
        }

        val subtreeEnd = IntArray(items.size) { it }
        for (i in items.indices) {
            val myDepth = SlideOutline.effectiveDepth(items[i].outlineLevel)
            if (!SlideOutline.isHeading(items[i].outlineLevel)) {
                subtreeEnd[i] = i
                continue
            }
            var end = i
            var j = i + 1
            while (j < items.size) {
                if (SlideOutline.effectiveDepth(items[j].outlineLevel) <= myDepth) break
                end = j
                j++
            }
            subtreeEnd[i] = end
        }

        val directChildCounts = IntArray(items.size)
        for (i in items.indices) {
            val p = parentIndices[i]
            if (p >= 0) directChildCounts[p]++
        }

        val nodes = ArrayList<SlideOutlineNode>(items.size)
        for (i in items.indices) {
            val ancestorIndices = ArrayList<Int>()
            var p = parentIndices[i]
            while (p >= 0) {
                ancestorIndices.add(p)
                p = parentIndices[p]
            }
            ancestorIndices.reverse()

            val ancestorUids = ancestorIndices.map { items[it].uid }
            val breadcrumb = ancestorIndices.map { items[it].title }
            val pIdx = parentIndices[i].takeIf { it >= 0 }

            nodes.add(
                SlideOutlineNode(
                    index = i,
                    item = items[i],
                    parentIndex = pIdx,
                    parentUid = pIdx?.let { items[it].uid },
                    ancestorUids = ancestorUids,
                    breadcrumb = breadcrumb,
                    visualDepth = ancestorIndices.size,
                    subtreeEndIndex = subtreeEnd[i],
                    directChildCount = directChildCounts[i],
                    descendantCount = (subtreeEnd[i] - i).coerceAtLeast(0),
                ),
            )
        }
        return nodes
    }

    /**
     * Returns all heading nodes (used for branch-scope pickers, collapse-all, and navigation).
     */
    fun headingNodes(nodes: List<SlideOutlineNode>): List<SlideOutlineNode> =
        nodes.filter { it.isHeading }

    /**
     * Returns the visible rows after applying branch scope, collapse state, and filter predicate.
     *
     * When [isFilterActive] is true:
     * - If [flatMatchesOnly] is false (default), ancestor headings of any matched slide stay
     *   visible as muted context rows (`isContextOnly = true`) and matching branches auto-expand.
     * - If [flatMatchesOnly] is true, only direct matches are returned (UI can show breadcrumbs).
     */
    fun buildVisibleRows(
        nodes: List<SlideOutlineNode>,
        collapsedUids: Set<String> = emptySet(),
        scopeRootUid: String? = null,
        isFilterActive: Boolean = false,
        flatMatchesOnly: Boolean = false,
        matchesPredicate: (SlideOutlineNode) -> Boolean = { true },
    ): List<SlideOutlineVisibleRow> {
        if (nodes.isEmpty()) return emptyList()

        val scopeNode = scopeRootUid?.let { uid -> nodes.firstOrNull { it.item.uid == uid } }
        val scopeStart = scopeNode?.index ?: 0
        val scopeEnd = scopeNode?.subtreeEndIndex ?: nodes.lastIndex
        val scopedRange = scopeStart..scopeEnd

        val directMatches = BooleanArray(nodes.size)
        for (i in scopedRange) {
            directMatches[i] = matchesPredicate(nodes[i])
        }

        // Count matched descendants for every node within scope.
        val matchedDescendants = IntArray(nodes.size)
        for (i in scopedRange) {
            val node = nodes[i]
            if (node.descendantCount <= 0) continue
            val end = minOf(node.subtreeEndIndex, scopeEnd)
            var count = 0
            for (j in (i + 1)..end) {
                if (directMatches[j]) count++
            }
            matchedDescendants[i] = count
        }

        val visible = ArrayList<SlideOutlineVisibleRow>(nodes.size)
        var skipUntilExclusive = -1

        for (i in scopedRange) {
            val node = nodes[i]
            val isDirect = directMatches[i]
            val matchedDesc = matchedDescendants[i]
            val hasMatchedDesc = matchedDesc > 0
            val isScopeRoot = scopeNode != null && i == scopeNode.index

            if (isFilterActive && flatMatchesOnly) {
                if (isDirect) {
                    visible.add(
                        SlideOutlineVisibleRow(
                            node = node,
                            isCollapsed = false,
                            isDirectMatch = true,
                            isContextOnly = false,
                            matchedDescendantCount = matchedDesc,
                            totalDescendantCount = node.descendantCount,
                            isScopeRoot = isScopeRoot,
                        ),
                    )
                }
                continue
            }

            if (isFilterActive && !isDirect && !hasMatchedDesc && !isScopeRoot) {
                continue
            }

            if (!isFilterActive && i < skipUntilExclusive) {
                continue
            }

            val effectivelyCollapsed = !isFilterActive &&
                !isScopeRoot &&
                node.hasChildren &&
                node.item.uid in collapsedUids

            if (effectivelyCollapsed) {
                skipUntilExclusive = node.subtreeEndIndex + 1
            }

            visible.add(
                SlideOutlineVisibleRow(
                    node = node,
                    isCollapsed = effectivelyCollapsed,
                    isDirectMatch = isDirect,
                    isContextOnly = isFilterActive && !isDirect && (hasMatchedDesc || isScopeRoot),
                    matchedDescendantCount = matchedDesc,
                    totalDescendantCount = node.descendantCount,
                    isScopeRoot = isScopeRoot,
                ),
            )
        }

        return visible
    }

    /**
     * Collects the contiguous index range `[start..end]` for a heading's subtree (or `[i..i]` for a body slide).
     */
    fun subtreeIndices(items: List<SlideOutlineItem>, itemId: Long): IntRange? {
        val nodes = buildNodes(items)
        val node = nodes.firstOrNull { it.item.id == itemId } ?: return null
        return node.index..node.subtreeEndIndex
    }

    /**
     * Returns a reordered list of IDs after moving the item's contiguous subtree up (`delta < 0`)
     * or down (`delta > 0`).
     *
     * Moving **up** skips before the previous sibling block at the same or higher level (or directly
     * before the preceding item if it is already the first child under a parent).
     * Moving **down** skips after the next block whose effective depth is <= this node's depth.
     */
    fun computeMoveSubtreeOrder(
        items: List<SlideOutlineItem>,
        itemId: Long,
        delta: Int,
    ): List<Long> {
        val currentOrder = items.map { it.id }
        if (delta == 0 || items.size <= 1) return currentOrder

        val nodes = buildNodes(items)
        val node = nodes.firstOrNull { it.item.id == itemId } ?: return currentOrder
        val start = node.index
        val end = node.subtreeEndIndex
        val myDepth = SlideOutline.effectiveDepth(node.item.outlineLevel)

        val blockIds = currentOrder.subList(start, end + 1)
        val remaining = ArrayList<Long>(currentOrder.size - blockIds.size).apply {
            addAll(currentOrder.subList(0, start))
            addAll(currentOrder.subList(end + 1, currentOrder.size))
        }

        val insertPos: Int = if (delta < 0) {
            if (start == 0) return currentOrder
            // Find the start of the preceding sibling/block at <= myDepth if possible.
            var cursor = start - 1
            while (cursor > 0 && SlideOutline.effectiveDepth(items[cursor].outlineLevel) > myDepth) {
                cursor--
            }
            if (SlideOutline.effectiveDepth(items[cursor].outlineLevel) < myDepth) {
                // Immediately beneath a parent heading; move just above the parent.
                cursor
            } else {
                cursor
            }
        } else {
            if (end >= items.lastIndex) return currentOrder
            val nextStart = end + 1
            val nextEnd = nodes[nextStart].subtreeEndIndex
            val nextLength = nextEnd - nextStart + 1
            // In `remaining`, `nextStart` moved to `start`.
            start + nextLength
        }

        val safeInsert = insertPos.coerceIn(0, remaining.size)
        remaining.addAll(safeInsert, blockIds)
        return remaining
    }

    /**
     * Computes updated `outlineLevel` values when deleting a heading while **keeping** its slides.
     * Descendant headings are promoted up by 1 level (clamped to `>= 1`), body slides remain `0`.
     */
    fun computePromoteLevelsOnDelete(
        items: List<SlideOutlineItem>,
        headingItemId: Long,
    ): Map<Long, Int> {
        val nodes = buildNodes(items)
        val node = nodes.firstOrNull { it.item.id == headingItemId } ?: return emptyMap()
        if (!node.isHeading || node.descendantCount == 0) return emptyMap()

        val updates = linkedMapOf<Long, Int>()
        for (i in (node.index + 1)..node.subtreeEndIndex) {
            val child = items[i]
            if (SlideOutline.isHeading(child.outlineLevel)) {
                val promoted = (SlideOutline.clamp(child.outlineLevel) - 1)
                    .coerceAtLeast(SlideOutline.MIN_HEADING_LEVEL)
                if (promoted != child.outlineLevel) {
                    updates[child.id] = promoted
                }
            }
        }
        return updates
    }

    /**
     * Shifts a heading and all descendant headings by `delta` (`+1` indent, `-1` outdent).
     * Body slides remain `0`.
     */
    fun computeShiftSubtreeLevels(
        items: List<SlideOutlineItem>,
        rootItemId: Long,
        delta: Int,
    ): SlideSubtreeShiftResult {
        if (delta == 0) return SlideSubtreeShiftResult(emptyMap())
        val nodes = buildNodes(items)
        val root = nodes.firstOrNull { it.item.id == rootItemId } ?: return SlideSubtreeShiftResult(emptyMap())
        if (!root.isHeading) return SlideSubtreeShiftResult(emptyMap())

        val updates = linkedMapOf<Long, Int>()
        for (i in root.index..root.subtreeEndIndex) {
            val current = items[i]
            if (!SlideOutline.isHeading(current.outlineLevel)) continue
            val next = (SlideOutline.clamp(current.outlineLevel) + delta)
                .coerceIn(SlideOutline.MIN_HEADING_LEVEL, SlideOutline.MAX_HEADING_LEVEL)
            if (next != current.outlineLevel) {
                updates[current.id] = next
            }
        }
        return SlideSubtreeShiftResult(updates)
    }
}
