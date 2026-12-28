package fi.bundo.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fi.bundo.R
import fi.bundo.data.TaskLink

/*
 * Bun Do's shared parts. The buttons carry Material's names on purpose: inside this package they win over a
 * star import of material3, so every screen gets the same shape and size without naming a second set.
 */
private val ButtonShape = RoundedCornerShape(10.dp)
private val ButtonPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

/** What a control is drawn on. On dark only its edge is drawn: a fill darker than the sheet or dialog behind it would look like a hole. */
@Composable
private fun controlFill() = if (darkTheme()) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLowest

/** Large enough that a row has to give its words more room. */
@Composable
internal fun largeText() = LocalDensity.current.fontScale >= 1.3f

/** An icon inside a line of text grows with it. */
@Composable
internal fun textIcon(size: Dp) = size * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)

/** An icon at the start of text that may wrap: it stays with the first line. */
@Composable
private fun LineIcon(icon: Int, size: Dp, style: TextStyle, tint: Color) =
    Box(Modifier.height(with(LocalDensity.current) { style.lineHeight.toDp() }), Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(textIcon(size)), tint = tint) }

@Composable
internal fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.Button(onClick, modifier, enabled, ButtonShape, colors = if (!danger) ButtonDefaults.buttonColors() else
        ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError), contentPadding = ButtonPadding, content = content)

@Composable
internal fun FilledTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.FilledTonalButton(onClick, modifier, enabled, ButtonShape, contentPadding = ButtonPadding, content = content)

@Composable
internal fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.OutlinedButton(onClick, modifier, enabled, ButtonShape,
        colors = ButtonDefaults.outlinedButtonColors(containerColor = controlFill(),
            contentColor = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface),
        border = BorderStroke(1.dp, controlEdge()), contentPadding = ButtonPadding, content = content)

@Composable
internal fun TextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.TextButton(onClick, modifier, enabled, ButtonShape, colors = if (!danger) ButtonDefaults.textButtonColors() else
        ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp), content = content)

internal val NumberKeys = KeyboardOptions(keyboardType = KeyboardType.Number)
internal val LinkKeys = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None)

/** The label stands above a quiet box that turns green when it is being written in. */
@Composable
internal fun OutlinedTextField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge, label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null, supportingText: (@Composable () -> Unit)? = null, isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), keyboardActions: KeyboardActions = KeyboardActions.Default, singleLine: Boolean = false, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val muted = colors.onSurfaceVariant.copy(alpha = if (enabled) 1f else .6f)
    @Composable fun slot(style: TextStyle, color: Color, content: @Composable () -> Unit) =
        CompositionLocalProvider(LocalContentColor provides color) { ProvideTextStyle(style, content) }
    BasicTextField(value, onValueChange, modifier, enabled, textStyle = textStyle.copy(color = colors.onSurface.copy(alpha = if (enabled) 1f else .6f)),
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, singleLine = singleLine, maxLines = maxLines, minLines = minLines, interactionSource = interactions,
        cursorBrush = SolidColor(if (isError) colors.error else colors.primary), decorationBox = { field ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (label != null) slot(MaterialTheme.typography.labelMedium, if (isError) colors.error else muted, label)
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).background(controlFill(), ButtonShape)
                    .border(if (focused || isError) 1.5.dp else 1.dp, if (isError) colors.error else if (focused) colors.primary else controlEdge(), ButtonShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = if (minLines > 1) Alignment.Top else Alignment.CenterVertically) {
                    leadingIcon?.invoke()
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty() && placeholder != null) slot(textStyle, muted, placeholder)
                        field()
                    }
                }
                if (supportingText != null) slot(MaterialTheme.typography.bodySmall, if (isError) colors.error else muted, supportingText)
            }
        })
}

/** A menu is told apart by its edge, like a card, not by a shadow. */
@Composable
internal fun DropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    androidx.compose.material3.DropdownMenu(expanded, onDismissRequest, modifier, shape = RoundedCornerShape(12.dp),
        containerColor = if (darkTheme()) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 0.dp, shadowElevation = 0.dp, border = BorderStroke(1.dp, controlEdge()), content = content)

@Composable
internal fun MenuAction(label: Int, icon: Int, tag: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) =
    MenuAction(stringResource(label), icon, tag, enabled, danger, onClick)

@Composable
internal fun MenuAction(label: String, icon: Int, tag: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger && enabled) MaterialTheme.colorScheme.error else Color.Unspecified
    DropdownMenuItem(text = { Text(label, color = ink) }, enabled = enabled, modifier = Modifier.testTag(tag), onClick = onClick,
        leadingIcon = { Icon(painterResource(icon), null, Modifier.size(20.dp), tint = if (ink == Color.Unspecified) LocalContentColor.current else ink) })
}

/** One of several in a menu. Its check stands where an action has its icon, so all words start at the same edge. */
@Composable
internal fun MenuChoice(label: String, chosen: Boolean, tag: String, enabled: Boolean = true, onClick: () -> Unit) =
    DropdownMenuItem(text = { Text(label) }, enabled = enabled, modifier = Modifier.testTag(tag).semantics { selected = chosen }, onClick = onClick,
        leadingIcon = { Box(Modifier.size(20.dp)) { if (chosen) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) } })

@Composable
internal fun MenuLabel(text: Int) = SectionLabel(stringResource(text), Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp))

@Composable
internal fun MenuDivider() = HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)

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

/** Every page below the list: the way back, then its name on the same line. */
@Composable
internal fun PageHeader(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true, label: Int = R.string.back,
    action: (@Composable () -> Unit)? = null) =
    Row(modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = if (onBack == null) 16.dp else 4.dp, end = if (action == null) 16.dp else 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) BackAction(onBack, Modifier.testTag("back"), enabled, label)
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        action?.invoke()
    }

@Composable
internal fun dialogColor() = if (darkTheme()) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest

/**
 * Every question and choice over a page. With an [action], the way out stands on the left and the action, filled, on the right.
 * Without one there is a single button that closes. [danger] marks an action that loses something. [status] stays above the buttons
 * while the rest scrolls, so a wait or a failure is always seen beside the button it is about.
 */
@Composable
internal fun BunDialog(title: String, onDismiss: () -> Unit, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}, actionTag: String = "",
    enabled: Boolean = true, closable: Boolean = true, danger: Boolean = false, close: Int = if (action == null) R.string.close else R.string.voice_cancel,
    closeTag: String = "", status: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val dismiss by rememberUpdatedState { if (closable) onDismiss() }
    Dialog({ dismiss() }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(LocalDensity provides density) {
            // The dialog covers the whole window so that it can keep its buttons above the keyboard. A tap beside it still closes it.
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { dismiss() } }.safeDrawingPadding(), Alignment.Center) {
            Surface(modifier.padding(horizontal = 24.dp, vertical = 16.dp).pointerInput(Unit) { detectTapGestures { } }.widthIn(max = 480.dp).fillMaxWidth().semantics { testTagsAsResourceId = true },
                RoundedCornerShape(16.dp), dialogColor(), border = BorderStroke(1.dp, controlEdge())) {
                Column(Modifier.padding(20.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                        Column(Modifier.weight(1f, fill = false).padding(top = 12.dp, bottom = 20.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
                        if (status != null) Box(Modifier.padding(bottom = 16.dp)) { status() }
                    }
                    if (action == null) OutlinedButton(onDismiss, Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag(closeTag), closable) { Text(stringResource(close)) }
                    else ActionPair(secondary = { OutlinedButton(onDismiss, it.testTag(closeTag), closable) { Text(stringResource(close)) } }) {
                        Button(onAction, it.testTag(actionTag), enabled, danger) { Text(action) }
                    }
                }
            }
            }
        }
    }
}

@Composable
internal fun BunCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier, RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { Column(content = content) }

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() },
    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/**
 * A few alternatives on one line, as equal columns when every label fits in one. Longer labels take what they need.
 * Only when large text really cannot fit do they continue on more lines, in columns that line up, so that none is left alone.
 */
@Composable
internal fun ChoiceRow(modifier: Modifier = Modifier, gap: Dp = 6.dp, content: @Composable () -> Unit) = Layout(content, modifier.widthIn(max = 560.dp)) { items, limits ->
    val space = gap.roundToPx()
    val room = limits.maxWidth
    val wanted = items.map { it.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(room) }
    val single = wanted.sum() + space * (items.size - 1) <= room
    fun column(count: Int) = (room - space * (count - 1)) / count
    val even = !single || wanted.all { it <= column(items.size.coerceAtLeast(1)) }
    val columns = if (single) items.size.coerceAtLeast(1) else
        (items.size - 1 downTo 2).firstOrNull { count -> items.size % count != 1 && wanted.all { it <= column(count) } } ?: 1
    val lines = items.indices.chunked(columns)
    // What does not divide evenly goes a pixel at a time to the first columns, so every row ends at the same edge.
    val rest = room - space * (columns - 1) - column(columns) * columns
    val placed = arrayOfNulls<Placeable>(items.size)
    val heights = lines.map { line ->
        val spare = (room - space * (line.size - 1) - line.sumOf { wanted[it] }).coerceAtLeast(0)
        line.forEachIndexed { position, index ->
            val width = if (even) column(columns) + (if (position < rest) 1 else 0) else wanted[index] + spare / line.size + if (position < spare % line.size) 1 else 0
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
    val label = MaterialTheme.typography.labelLarge
    // An icon is as tall as the words beside it, also when text is large.
    val height = with(LocalDensity.current) { label.lineHeight.toDp() } + 12.dp
    val press = if (selected == null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        else Modifier.selectable(on, enabled = enabled, role = Role.RadioButton, onClick = onClick)
    // The space around it keeps two lines of choices apart when large text makes each taller than its 48 dp target.
    Box(modifier.minimumInteractiveComponentSize().padding(vertical = 3.dp).clip(shape)
        .background(if (on) colors.secondaryContainer.copy(alpha = if (enabled) 1f else .5f) else controlFill())
        .border(if (on) 2.dp else 1.dp, if (!on) controlEdge() else if (enabled) colors.primary else colors.outline.copy(alpha = .5f), shape).then(press)
        .heightIn(min = maxOf(36.dp, height)).padding(horizontal = inset, vertical = 6.dp), contentAlignment = Alignment.Center) {
        val ink = (if (on) colors.onSecondaryContainer else colors.onSurface).copy(alpha = if (enabled) 1f else .38f)
        if (icon != null) Icon(painterResource(icon), text, Modifier.size(textIcon(18.dp)), tint = ink)
        else Text(text, style = label, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(textIcon(13.dp)), tint = ink)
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
        Box(Modifier.size(18.dp).background(if (checked) colors.primary else controlFill(), shape)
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
        .then(if (empty) Modifier.border(1.dp, controlEdge(), shape) else Modifier.background(colors.secondaryContainer))
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 8.dp).testTag("next-step-box"), verticalAlignment = Alignment.CenterVertically) {
        val ink = if (empty) colors.onSurfaceVariant else colors.onSecondaryContainer
        val style = MaterialTheme.typography.bodyMedium
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LineIcon(if (empty) R.drawable.ic_plus else R.drawable.ic_arrow_right, 16.dp, style, ink)
            Text(if (empty) stringResource(R.string.task_add_next) else text, color = ink, style = style)
        }
    }
}

@Composable
internal fun LinkChip(link: TaskLink, modifier: Modifier = Modifier) {
    val browser = LocalUriHandler.current
    val label = stringResource(R.string.task_open_link, link.label)
    Row(modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
        // A phone without any browser has nothing to open, and nothing is lost.
        .clickable(role = Role.Button, onClickLabel = label) { runCatching { browser.openUri(link.url) } }
        .heightIn(min = 36.dp).padding(horizontal = 10.dp, vertical = 6.dp).testTag("task-link"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        val color = MaterialTheme.colorScheme.primary
        Icon(painterResource(when (link.kind) { TaskLink.Kind.TICKET -> R.drawable.ic_ticket; TaskLink.Kind.CHANGE -> R.drawable.ic_git_pull_request
            else -> R.drawable.ic_external_link }), null, Modifier.size(textIcon(16.dp)), tint = color)
        Text(link.label, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A read that did not get through. Nothing is lost, so it is not red. */
@Composable
internal fun ConnectionNote(text: String, modifier: Modifier = Modifier, icon: Int = R.drawable.ic_refresh_cw) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(painterResource(icon), null, Modifier.padding(top = 2.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A page with nothing on it yet looks at rest, not broken. */
@Composable
internal fun EmptyState(title: String, modifier: Modifier = Modifier, hint: String? = null) =
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(R.drawable.bun_do), null, Modifier.size(72.dp).padding(bottom = 12.dp), tint = rabbitInk())
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
    badges: (@Composable () -> Unit)? = null, onNext: (() -> Unit)? = null, actions: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val large = largeText()
    if (!open) Row(modifier.fillMaxWidth().padding(start = if (leading == null) 16.dp else 1.dp), verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        Row(Modifier.weight(1f).clickable(enabled = enabled, role = Role.Button, onClickLabel = tapLabel, onClick = onTap)
            .heightIn(min = 52.dp).padding(end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (done) colors.onSurfaceVariant else colors.onSurface,
                    textDecoration = if (done) TextDecoration.LineThrough else null, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val line = next.ifEmpty { why.lineSequence().firstOrNull().orEmpty() }
                if (line.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (next.isNotEmpty()) LineIcon(R.drawable.ic_arrow_right, 12.dp, MaterialTheme.typography.bodySmall, colors.onSurfaceVariant)
                    // Large text leaves room for a few words only, so the next step may then take a second line.
                    Text(line, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, overflow = TextOverflow.Ellipsis,
                        maxLines = if (next.isNotEmpty() && large) 2 else 1)
                }
                // Beside large text there is no room for both, so what stood at the end of the row goes under its words.
                if (large && trailing != null) FlowRow(Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val gap = if (placeable.height == 0) 0 else 4.dp.roundToPx()
                    layout(placeable.width, placeable.height + gap) { placeable.place(0, gap) }
                }, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) { trailing() }
            }
            if (!large) trailing?.invoke()
        }
    } else BunCard(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("open-task")) {
        Row(Modifier.fillMaxWidth().padding(start = if (leading == null) 16.dp else 1.dp, top = 4.dp)) {
            leading?.invoke()
            Row(Modifier.weight(1f).clickable(enabled = enabled, role = Role.Button, onClickLabel = tapLabel, onClick = onTap).heightIn(min = 48.dp)
                .testTag("queue-details").padding(top = 13.dp, bottom = 13.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = if (done) colors.onSurfaceVariant else colors.onSurface, textDecoration = if (done) TextDecoration.LineThrough else null)
                    badges?.invoke()
                }
                Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.padding(top = 2.dp).size(18.dp), tint = colors.onSurfaceVariant)
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // Under the title, past the checkbox. The step below it is a box and keeps the card's edge.
            if (why.isNotEmpty()) Text(why, Modifier.padding(start = if (leading == null) 0.dp else 33.dp, bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis)
            NextStep(next, onClick = onNext)
            if (links.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                links.take(4).forEach { LinkChip(it) }
            }
            actions?.invoke()
        }
    }
}

/** An unset optional part of a task: a plain line, green because it can be pressed. */
@Composable
internal fun AddRow(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Int = R.drawable.ic_plus) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(painterResource(icon), null, Modifier.size(textIcon(18.dp)), tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

