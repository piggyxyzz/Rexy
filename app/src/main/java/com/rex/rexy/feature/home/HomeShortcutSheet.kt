package com.rex.rexy.feature.home

import com.rex.rexy.ui.theme.recessedSurface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.rex.rexy.R
import com.rex.rexy.ui.DragVelocityTracker
import com.rex.rexy.ui.components.RexyBackButton
import com.rex.rexy.ui.components.RexySearchField
import com.rex.rexy.ui.player.RexyPlayerSheet
import com.rex.rexy.ui.player.RexySheetContent
import com.rex.rexy.ui.player.reorderEdgeFraction
import com.rex.rexy.ui.theme.RexyIndication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class ShortcutPage { Editor, Picker }

private class ShortcutSelection {
    var query by mutableStateOf("")
    var category by mutableStateOf(ShortcutCategory.Library)
    var ids by mutableStateOf(emptyList<String>())
}

@Composable
internal fun HomeShortcutSheet(
    catalog: HomeShortcutCatalog,
    pins: List<HomeShortcut>,
    save: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var page by remember { mutableStateOf(if (pins.isEmpty()) ShortcutPage.Picker else ShortcutPage.Editor) }
    var selection by remember { mutableStateOf(ShortcutSelection()) }
    var editorBeforeAdding by remember { mutableStateOf<List<HomeShortcut>?>(null) }
    val editorScroll = rememberLazyListState()
    val pinIds = remember(pins) { pins.map { it.id } }
    val availableSlots = MAX_HOME_SHORTCUTS - pins.size

    RexyPlayerSheet(
        title = null,
        panelTint = rememberUpdatedState(MaterialTheme.colorScheme.surface),
        onDismiss = onDismiss,
        onRequestDismiss = { close ->
            if (page == ShortcutPage.Picker) page = ShortcutPage.Editor else close()
        }
    ) { close ->
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        fun returnToEditor() {
            if (page != ShortcutPage.Picker) return
            focus.clearFocus()
            keyboard?.hide()
            page = ShortcutPage.Editor
        }

        RexySheetContent(page, Modifier.fillMaxWidth(), depth = { it.ordinal }) { destination ->
            val active = page == destination
            Column(
                Modifier.fillMaxWidth().then(
                    if (active) Modifier else Modifier.focusProperties { canFocus = false }
                        .clearAndSetSemantics { hideFromAccessibility() }
                )
            ) {
                when (destination) {
                    ShortcutPage.Editor -> {
                        LaunchedEffect(active, editorBeforeAdding) {
                            if (active && editorBeforeAdding != null) {
                                // Let the incoming lazy list lay out its old keys before inserting the new ones.
                                withFrameNanos {}
                                withFrameNanos {}
                                editorBeforeAdding = null
                            }
                        }
                        ShortcutEditor(
                            editorBeforeAdding ?: pins, editorScroll, active,
                            onSave = { if (page == ShortcutPage.Editor) save(it) },
                            onAdd = {
                                if (page == ShortcutPage.Editor && availableSlots > 0) {
                                    editorBeforeAdding = null
                                    selection = ShortcutSelection()
                                    page = ShortcutPage.Picker
                                }
                            },
                            onDone = { if (page == ShortcutPage.Editor) close() }
                        )
                    }
                    ShortcutPage.Picker -> {
                        LaunchedEffect(active) {
                            if (!active) {
                                focus.clearFocus()
                                keyboard?.hide()
                            }
                        }
                        val currentSelection = selection
                        val eligibleSelection = currentSelection.ids
                            .filter { it !in pinIds && it in catalog.all }
                            .take(availableSlots)
                        key(currentSelection) {
                            ShortcutPicker(
                                catalog, pinIds, currentSelection, eligibleSelection, availableSlots, active,
                                onBack = ::returnToEditor,
                                onConfirm = {
                                    if (page == ShortcutPage.Picker && selection === currentSelection && eligibleSelection.isNotEmpty()) {
                                        editorBeforeAdding = pins
                                        save(pinIds + eligibleSelection)
                                        returnToEditor()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ShortcutEditor(
    pins: List<HomeShortcut>,
    scroll: LazyListState,
    active: Boolean,
    onSave: (List<String>) -> Unit,
    onAdd: () -> Unit,
    onDone: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val reorder = remember(scroll) { ShortcutReorder(scroll) }
    val save by rememberUpdatedState(onSave)
    val order = reorder.preview ?: pins
    val canReorder = active && pins.size > 1
    LaunchedEffect(reorder, canReorder) {
        if (!canReorder) return@LaunchedEffect
        snapshotFlow { reorder.edgeSpeed() != 0f }.collect { atEdge ->
            if (!atEdge) return@collect
            var previous = withFrameNanos { it }
            while (reorder.edgeSpeed() != 0f) {
                val now = withFrameNanos { it }
                val seconds = ((now - previous) / 1_000_000_000f).coerceAtMost(0.04f)
                previous = now
                if (scroll.dispatchRawDelta(reorder.edgeSpeed() * seconds) != 0f) reorder.update()
            }
        }
    }

    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        ShortcutHeading("Edit shortcuts", Modifier.weight(1f))
        TextButton(onClick = onDone, enabled = active) { Text("Done", fontWeight = FontWeight.SemiBold) }
    }
    Text(
        "${pins.size} of $MAX_HOME_SHORTCUTS shortcuts",
        Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        color = colors.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall
    )

    if (pins.isEmpty()) {
        ShortcutEmpty("No shortcuts pinned")
    }
    LazyColumn(
        Modifier.fillMaxWidth().weight(1f, fill = false)
            .clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainer),
        state = scroll,
        userScrollEnabled = active
    ) {
        itemsIndexed(order, key = { _, item -> item.id }) { index, item ->
            fun moveTo(target: Int): Boolean {
                if (target !in pins.indices || reorder.dragged != null) return false
                val moved = pins.toMutableList().apply { add(target, removeAt(index)) }
                onSave(moved.map { it.id })
                return true
            }
            val dragging = reorder.dragged == item.id
            val drop = reorder.drop?.takeIf { it.id == item.id }
            val settling = drop != null
            LaunchedEffect(drop) {
                if (drop != null) {
                    drop.offset.animateTo(0f, spring(stiffness = 520f), initialVelocity = drop.velocity)
                    if (reorder.drop === drop) reorder.drop = null
                }
            }
            Box(
                Modifier.fillMaxWidth()
                    .animateItem(placementSpec = if (dragging || settling) null else spring(stiffness = 520f))
                    .zIndex(if (dragging || settling) 1f else 0f)
                    .graphicsLayer {
                        translationY = when {
                            dragging -> reorder.offset(item.id)
                            drop != null -> drop.offset.value
                            else -> 0f
                        }
                    }
                    .background(if (dragging) colors.surfaceContainerHighest else colors.surfaceContainer)
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 10.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ShortcutArt(item, 36.dp)
                    ShortcutTitle(item.title, Modifier.weight(1f).padding(start = 10.dp))
                    Box(
                        Modifier.size(48.dp).then(
                            if (canReorder) Modifier.semantics {
                                contentDescription = "Reorder ${item.title}"
                                customActions = buildList {
                                    for ((target, label) in listOf(index - 1 to "Move up", index + 1 to "Move down")) {
                                        if (target in pins.indices) add(CustomAccessibilityAction(label) { moveTo(target) })
                                    }
                                }
                            }.onPreviewKeyEvent { event ->
                                event.isAltPressed && event.type == KeyEventType.KeyDown && when (event.key) {
                                    Key.DirectionUp -> moveTo(index - 1)
                                    Key.DirectionDown -> moveTo(index + 1)
                                    else -> false
                                }
                            }.focusable().pointerInput(reorder, pins, item.id) {
                                var started = false
                                var velocity = DragVelocityTracker()
                                try {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            velocity = DragVelocityTracker()
                                            started = reorder.start(item.id, pins)
                                            if (started) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                        },
                                        onVerticalDrag = { change, delta ->
                                            if (started) {
                                                velocity.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta)
                                                reorder.dragBy(delta)
                                            }
                                        },
                                        onDragEnd = {
                                            if (started) reorder.finish(velocity.velocity(), save)
                                            started = false
                                        },
                                        onDragCancel = {
                                            if (started) reorder.cancel()
                                            started = false
                                        }
                                    )
                                } finally {
                                    if (started) reorder.cancel()
                                }
                            } else Modifier
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (pins.size > 1) Icon(
                            painterResource(R.drawable.rexy_queue_drag_handle), null, Modifier.size(18.dp),
                            tint = colors.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onSave(pins.filterNot { it.id == item.id }.map { it.id }) },
                        enabled = active && reorder.dragged == null,
                        modifier = Modifier.semantics { contentDescription = "Remove ${item.title}" }
                    ) {
                        Text(
                            "−",
                            Modifier.clearAndSetSemantics {},
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.error.copy(alpha = if (active) 0.85f else 0.38f)
                        )
                    }
                }
                if (index != order.lastIndex) HorizontalDivider(
                    Modifier.align(Alignment.BottomCenter).padding(start = 56.dp, end = 12.dp),
                    color = colors.outlineVariant.copy(alpha = 0.6f)
                )
            }
        }
    }
    FilledTonalButton(
        onClick = onAdd,
        enabled = active && pins.size < MAX_HOME_SHORTCUTS && reorder.dragged == null,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp)
    ) {
        Text("+", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.width(8.dp))
        Text("Add shortcut")
    }
}

@Composable
private fun ShortcutPicker(
    catalog: HomeShortcutCatalog,
    pinned: List<String>,
    selection: ShortcutSelection,
    selected: List<String>,
    slots: Int,
    active: Boolean,
    onBack: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val category = selection.category
    val term = selection.query.trim()
    val list = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val visibleRows = remember(catalog, pinned, category) {
        catalog.categories.getValue(category).asSequence().filterNot { it.id in pinned }.take(7).count()
            .coerceAtLeast(4)
    }
    val resultsHeight by animateDpAsState(52.dp * visibleRows, tween(220), label = "Shortcut results height")
    val request = remember(catalog, pinned, category, term) { Any() }
    val matches by produceState<Pair<Any, List<HomeShortcut>>?>(null, request) {
        val results = withContext(Dispatchers.Default) {
            catalog.categories.getValue(category).filter {
                ensureActive()
                it.id !in pinned && it.title.contains(term, ignoreCase = true)
            }
        }
        value = request to results
    }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 570.dp)) {
        val compact = maxHeight < 360.dp
        val search = @Composable {
            RexySearchField(
                selection.query,
                onQueryChange = {
                    if (active) {
                        selection.query = it
                        list.requestScrollToItem(0)
                    }
                },
                placeholder = "Search shortcuts",
                onSearch = {
                    focus.clearFocus()
                    keyboard?.hide()
                },
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        val filters = @Composable {
            LazyRow(
                Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(ShortcutCategory.entries, key = { it.name }) { filter ->
                    val checked = filter == category
                    Box(
                        Modifier.heightIn(min = 48.dp).clip(CircleShape).selectable(
                            selected = checked,
                            enabled = active,
                            interactionSource = null,
                            indication = RexyIndication,
                            role = Role.RadioButton
                        ) {
                            selection.category = filter
                            list.requestScrollToItem(0)
                        },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            filter.label,
                            Modifier.background(if (checked) colors.primary else colors.surfaceContainer, CircleShape)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            color = if (checked) colors.onPrimary else colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RexyBackButton(onBack, enabled = active)
                ShortcutHeading("Add shortcuts", Modifier.padding(start = 6.dp))
            }
            search()
            if (!compact) filters()
            LazyColumn(
                Modifier.weight(1f, fill = false).fillMaxWidth().height(resultsHeight),
                state = list, userScrollEnabled = active
            ) {
                if (compact) item("categories") { filters() }
                val results = matches?.takeIf { it.first === request }?.second
                if (results.isNullOrEmpty()) {
                    item("status") {
                        ShortcutEmpty(when {
                            slots == 0 -> "All shortcut slots are filled"
                            results == null -> "Loading shortcuts…"
                            term.isNotEmpty() -> "No matching shortcuts"
                            else -> "No unpinned shortcuts in ${category.label}"
                        })
                    }
                } else {
                    items(results, key = { it.id }) { item ->
                        val checked = item.id in selected
                        ShortcutChoice(item, checked, active && (checked || selected.size < slots)) {
                            selection.ids = if (checked) selected - item.id else selected + item.id
                        }
                    }
                }
            }
            val remaining = slots - selected.size
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (remaining == 1) "1 slot left" else "$remaining slots left",
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                Button(
                    onClick = onConfirm, enabled = active && selected.isNotEmpty(),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(when (selected.size) {
                        0 -> "Add selected"
                        1 -> "Add 1 shortcut"
                        else -> "Add ${selected.size} shortcuts"
                    })
                }
            }
        }
    }
}

@Composable
private fun ShortcutChoice(item: HomeShortcut, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
            .background(if (checked) colors.recessedSurface else colors.surface)
            .toggleable(checked, enabled = enabled, role = Role.Checkbox, interactionSource = null,
                indication = RexyIndication, onValueChange = { onToggle() })
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ShortcutArt(item, 36.dp)
        ShortcutTitle(item.title, Modifier.weight(1f).padding(horizontal = 10.dp))
        Box(
            Modifier.size(22.dp).background(if (checked) colors.primary else colors.surface, CircleShape)
                .border(1.dp, if (checked) colors.primary else colors.onSurfaceVariant, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (checked) Text("✓", Modifier.clearAndSetSemantics {}, color = colors.onPrimary,
                style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun ShortcutHeading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold)
}

@Composable
private fun ShortcutTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ShortcutEmpty(message: String) {
    Text(
        message, Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 18.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium
    )
}

private class ShortcutDrop(val id: String, offset: Float, val velocity: Float) {
    val offset = Animatable(offset)
}

private class ShortcutReorder(private val list: LazyListState) {
    var dragged by mutableStateOf<String?>(null)
        private set
    var preview by mutableStateOf<List<HomeShortcut>?>(null)
        private set
    var drop by mutableStateOf<ShortcutDrop?>(null)
    private var top by mutableFloatStateOf(0f)
    private var rowHeight = 1

    private val scrollOffset get() = list.firstVisibleItemIndex * rowHeight + list.firstVisibleItemScrollOffset

    fun start(id: String, pins: List<HomeShortcut>): Boolean {
        if (dragged != null) return false
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return false
        rowHeight = row.size.coerceAtLeast(1)
        top = row.offset + (drop?.takeIf { it.id == id }?.offset?.value ?: 0f)
        drop = null
        preview = pins
        dragged = id
        return true
    }

    fun dragBy(delta: Float) {
        val layout = list.layoutInfo
        top = (top + delta).coerceIn(layout.viewportStartOffset.toFloat(),
            (layout.viewportEndOffset - rowHeight).coerceAtLeast(layout.viewportStartOffset).toFloat())
        update()
    }

    fun update() {
        val rows = preview ?: return
        val from = rows.indexOfFirst { it.id == dragged }
        if (from < 0) return
        val to = ((top + scrollOffset) / rowHeight).roundToInt().coerceIn(rows.indices)
        if (from != to) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
            preview = rows.toMutableList().apply { add(to, removeAt(from)) }
        }
    }

    fun offset(id: String): Float {
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return 0f
        return top - row.offset
    }

    fun edgeSpeed(): Float {
        if (dragged == null) return 0f
        val layout = list.layoutInfo
        return reorderEdgeFraction(
            top - layout.viewportStartOffset, layout.viewportEndOffset - top - rowHeight,
            rowHeight.toFloat(), list.canScrollBackward, list.canScrollForward
        ) * rowHeight * 8f
    }

    fun finish(velocity: Float, save: (List<String>) -> Unit) {
        val id = dragged ?: return
        val rows = preview ?: return
        val destination = rows.indexOfFirst { it.id == id }
        val offset = top - (destination * rowHeight - scrollOffset)
        drop = ShortcutDrop(id, offset, velocity.coerceIn(-rowHeight * 6f, rowHeight * 6f))
        save(rows.map { it.id })
        cancel()
    }

    fun cancel() {
        dragged = null
        preview = null
    }
}
