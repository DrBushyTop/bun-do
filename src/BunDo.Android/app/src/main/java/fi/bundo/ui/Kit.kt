package fi.bundo.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.TaskLink

/*
 * Bun Do's shared parts. The buttons carry Material's names on purpose: inside this package they win over a
 * star import of material3, so every screen gets the same shape and size without naming a second set.
 */
private val ButtonShape = RoundedCornerShape(10.dp)
private val ButtonPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

@Composable
internal fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.Button(onClick, modifier, enabled, ButtonShape, colors = if (!danger) ButtonDefaults.buttonColors() else
        ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError), contentPadding = ButtonPadding, content = content)

@Composable
internal fun FilledTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.FilledTonalButton(onClick, modifier, enabled, ButtonShape, contentPadding = ButtonPadding, content = content)

@Composable
internal fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.OutlinedButton(onClick, modifier, enabled, ButtonShape,
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), contentPadding = ButtonPadding, content = content)

@Composable
internal fun TextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.TextButton(onClick, modifier, enabled, ButtonShape, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp), content = content)

/** Every icon is a Lucide outline, so no screen mixes two families. */
@Composable
internal fun lineIcon(id: Int) = ImageVector.vectorResource(id)

@Composable
internal fun IconAction(icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    IconButton(onClick, modifier, enabled) { Icon(painterResource(icon), label, Modifier.size(20.dp)) }

/** Every page goes back with the same arrow in the same place. */
@Composable
internal fun BackAction(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: Int = R.string.back) =
    IconAction(R.drawable.ic_arrow_left, stringResource(label), onClick, modifier, enabled)

@Composable
internal fun BunCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier, RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { Column(content = content) }

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() },
    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/**
 * A few alternatives on one line, stretched to share its width. Only when large text really cannot fit do they
 * continue in even lines, so that none is left alone.
 */
@Composable
internal fun ChoiceRow(modifier: Modifier = Modifier, gap: Dp = 6.dp, content: @Composable () -> Unit) = Layout(content, modifier.widthIn(max = 560.dp)) { items, limits ->
    val space = gap.roundToPx()
    val room = limits.maxWidth
    val wanted = items.map { it.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(room) }
    fun fits(line: List<Int>) = line.sumOf { wanted[it] } + space * (line.size - 1) <= room
    fun split(columns: Int) = items.indices.chunked(columns)
    val columns = (items.size downTo 1).firstOrNull { count -> split(count).all(::fits) && (count < 3 || items.size % count != 1) } ?: 1
    val lines = split(columns)
    val placed = arrayOfNulls<Placeable>(items.size)
    val heights = lines.map { line ->
        val spare = (room - space * (line.size - 1) - line.sumOf { wanted[it] }).coerceAtLeast(0)
        line.forEachIndexed { position, index ->
            val width = wanted[index] + spare / line.size + if (position < spare % line.size) 1 else 0
            placed[index] = items[index].measure(Constraints(minWidth = width, maxWidth = width))
        }
        line.maxOf { placed[it]!!.height }
    }
    layout(room, heights.sum()) {
        var y = 0
        lines.forEachIndexed { row, line ->
            var x = 0
            line.forEach { index -> val item = placed[index]!!; item.placeRelative(x, y + (heights[row] - item.height) / 2); x += item.width + space }
            y += heights[row]
        }
    }
}

/** One alternative in a [ChoiceRow]. [selected] is null for a choice that acts at once and leaves nothing selected. */
@Composable
internal fun Choice(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean? = null, enabled: Boolean = true, icon: Int? = null, inset: Dp = 10.dp) {
    val colors = MaterialTheme.colorScheme
    val on = selected == true
    val shape = ButtonShape
    val press = if (selected == null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        else Modifier.selectable(on, enabled = enabled, role = Role.RadioButton, onClick = onClick)
    Box(modifier.minimumInteractiveComponentSize().clip(shape).background(if (on) colors.secondaryContainer else colors.surfaceContainerLowest)
        .border(if (on) 1.5.dp else 1.dp, if (on) colors.primary else colors.outlineVariant, shape).then(press)
        .heightIn(min = 36.dp).padding(horizontal = inset, vertical = 6.dp), contentAlignment = Alignment.Center) {
        val ink = (if (on) colors.onSecondaryContainer else colors.onSurface).copy(alpha = if (enabled) 1f else .38f)
        if (icon != null) Icon(painterResource(icon), text, Modifier.size(18.dp), tint = ink)
        else Text(text, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal enum class Tone { QUIET, TONAL, WARN }

@Composable
internal fun Badge(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.QUIET, icon: Int? = null) {
    val colors = MaterialTheme.colorScheme
    val (ink, paper) = when (tone) {
        Tone.QUIET -> colors.onSurfaceVariant to colors.surfaceVariant
        Tone.TONAL -> colors.onSecondaryContainer to colors.secondaryContainer
        Tone.WARN -> warnColors().let { it.text to it.container }
    }
    Row(modifier.background(paper, RoundedCornerShape(7.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(13.dp), tint = ink)
        Text(text, style = MaterialTheme.typography.labelMedium, color = ink)
    }
}

/** The square box people tick. The whole 48 dp around it responds. */
@Composable
internal fun TaskCheckbox(checked: Boolean, label: String, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val strong = enabled && onCheckedChange != null
    Box(modifier.size(48.dp).clip(CircleShape).toggleable(checked, enabled = strong, role = Role.Checkbox) { onCheckedChange?.invoke(it) }
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(5.dp)
        Box(Modifier.size(18.dp).background(if (checked) colors.primary else colors.surfaceContainerLowest, shape)
            .border(1.5.dp, if (checked) colors.primary else if (strong) colors.outline else colors.outlineVariant, shape), contentAlignment = Alignment.Center) {
            if (checked) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(13.dp), tint = colors.onPrimary)
        }
    }
}

/** The one thing to do now. An empty box asks for it instead of leaving the gap unnoticed. */
@Composable
internal fun NextStep(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(11.dp)
    val empty = text.isEmpty()
    if (empty && onClick == null) return
    Row(modifier.fillMaxWidth().then(if (onClick != null) Modifier.minimumInteractiveComponentSize() else Modifier).clip(shape)
        .then(if (empty) Modifier.border(1.dp, colors.outlineVariant, shape) else Modifier.background(colors.secondaryContainer))
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 8.dp).testTag("next-step-box"),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val ink = if (empty) colors.onSurfaceVariant else colors.onSecondaryContainer
        Icon(painterResource(if (empty) R.drawable.ic_plus else R.drawable.ic_arrow_right), null, Modifier.size(16.dp), tint = ink)
        Text(if (empty) stringResource(R.string.task_add_next) else text, color = ink, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun LinkChip(link: TaskLink, modifier: Modifier = Modifier) {
    val browser = LocalUriHandler.current
    val label = stringResource(R.string.task_open_link, link.label)
    Row(modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(9.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(9.dp))
        // A phone without any browser has nothing to open, and nothing is lost.
        .clickable(role = Role.Button, onClickLabel = label) { runCatching { browser.openUri(link.url) } }
        .heightIn(min = 36.dp).padding(horizontal = 10.dp, vertical = 6.dp).testTag("task-link"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        val color = MaterialTheme.colorScheme.primary
        Icon(painterResource(when (link.kind) { TaskLink.Kind.TICKET -> R.drawable.ic_ticket; TaskLink.Kind.CHANGE -> R.drawable.ic_git_pull_request
            else -> R.drawable.ic_external_link }), null, Modifier.size(16.dp), tint = color)
        Text(link.label, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Initials for the person who has taken a task. */
@Composable
internal fun Avatar(name: String, description: String) {
    val initials = name.split(' ').filter(String::isNotEmpty).take(2).joinToString("") { it.take(1) }.uppercase()
    Box(Modifier.size(26.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape).semantics { contentDescription = description },
        contentAlignment = Alignment.Center) {
        Text(initials, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1)
    }
}

/**
 * One task in a list. Closed, it is a compact line with its next step. Open, it is a card with everything needed to start.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun TaskItem(title: String, why: String, next: String, links: List<TaskLink>, open: Boolean, onTap: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, done: Boolean = false, tapLabel: String? = null, leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
    badges: (@Composable () -> Unit)? = null, onAddNext: (() -> Unit)? = null, actions: (@Composable FlowRowScope.() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    if (!open) Row(modifier.fillMaxWidth().padding(start = if (leading == null) 16.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        Row(Modifier.weight(1f).clickable(enabled = enabled, role = Role.Button, onClickLabel = tapLabel, onClick = onTap)
            .heightIn(min = 52.dp).padding(end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (done) colors.onSurfaceVariant else colors.onSurface,
                    textDecoration = if (done) TextDecoration.LineThrough else null, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val line = if (next.isNotEmpty()) "→ $next" else why.lineSequence().firstOrNull().orEmpty()
                if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing?.invoke()
        }
    } else BunCard(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag("open-task")) {
        Row(Modifier.fillMaxWidth().padding(start = if (leading == null) 14.dp else 2.dp, end = 14.dp, top = 4.dp)) {
            leading?.invoke()
            Column(Modifier.weight(1f).clickable(enabled = enabled, role = Role.Button, onClickLabel = tapLabel, onClick = onTap).heightIn(min = 48.dp)
                .padding(vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                badges?.invoke()
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (why.isNotEmpty()) Text(why, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis)
            NextStep(next, onClick = if (next.isEmpty()) onAddNext else null)
            if (links.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                links.take(4).forEach { LinkChip(it) }
            }
            if (actions != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        }
    }
}

/** An unset optional part of a task, quiet but reachable. */
@Composable
internal fun AddRow(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Int = R.drawable.ic_plus) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

