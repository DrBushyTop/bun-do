package fi.bundo.ui

import androidx.core.content.edit
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fi.bundo.R
import kotlin.math.sin

/** Decorative events are consumed once per app session, including when motion is disabled. */
class HouseholdMotion {
    var preferred by mutableStateOf(true)
    var systemEnabled by mutableStateOf(false)
    val enabled get() = preferred && systemEnabled
}

val LocalHouseholdMotion = staticCompositionLocalOf { HouseholdMotion() }

@Composable
fun HouseholdMotionProvider(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("appearance", 0) }
    val motion = remember { HouseholdMotion().apply { preferred = preferences.getBoolean("motion", true) } }
    DisposableEffect(context) {
        fun update() { motion.systemEnabled = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = update()
        }
        update()
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    CompositionLocalProvider(LocalHouseholdMotion provides motion, content = content)
}

@Composable
internal fun MotionPreference() {
    val context = LocalContext.current
    val motion = LocalHouseholdMotion.current
    SettingToggleRow(stringResource(R.string.decorative_motion), motion.preferred, {
        motion.preferred = it
        context.getSharedPreferences("appearance", 0).edit { putBoolean("motion", it) }
    }, Modifier.testTag("decorative-motion"), icon = lineIcon(R.drawable.ic_play))
}

@Composable
internal fun TaskCue(cue: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.secondaryContainer, shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)) {
        Icon(if (icon != null) androidx.compose.ui.graphics.vector.rememberVectorPainter(icon) else painterResource(when (cue) {
            "shop" -> R.drawable.cue_shop
            else -> R.drawable.cue_home
        }), null, tint = colors.onSecondaryContainer, modifier = Modifier.padding(10.dp).size(20.dp))
    }
}

data class HouseholdFeedback(val id: Long, val kind: String)

@Composable
internal fun HouseholdSnackbar(host: SnackbarHostState, event: HouseholdFeedback?) {
    SnackbarHost(host) { data ->
        val colors = MaterialTheme.colorScheme
        Snackbar(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            containerColor = colors.inverseSurface, contentColor = colors.inverseOnSurface, dismissActionContentColor = colors.inverseOnSurface,
            action = data.visuals.actionLabel?.let { label -> {
                TextButton(onClick = data::performAction) { Text(label, color = colors.inversePrimary) }
            } },
            dismissAction = if (data.visuals.withDismissAction) ({
                IconButton(onClick = data::dismiss) { Icon(lineIcon(R.drawable.ic_x), stringResource(R.string.dismiss_confirmation), Modifier.size(20.dp)) }
            }) else null,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionIllustration(event, colors.inversePrimary)
                Text(data.visuals.message, Modifier.weight(1f))
            }
        }
    }
}

/** This never owns action state or intercepts input. A static check remains with reduced motion. */
@Composable
internal fun ActionIllustration(event: HouseholdFeedback?, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary) {
    if (event == null) return
    val motion = LocalHouseholdMotion.current
    val progress = remember { Animatable(1f) }
    LaunchedEffect(event.id, motion.enabled) {
        progress.snapTo(if (motion.enabled) 0f else 1f)
        if (motion.enabled) progress.animateTo(1f, tween(360))
    }
    if (event.kind == "file") {
        Box(Modifier.size(24.dp).testTag("action-feedback")) {
            Icon(painterResource(R.drawable.filing_paper), null, tint = tint,
                modifier = Modifier.matchParentSize().graphicsLayer { translationY = -(1f - progress.value) * 10.dp.toPx() })
            Icon(painterResource(R.drawable.filing), null, tint = tint, modifier = Modifier.matchParentSize())
        }
        return
    }
    val pulse = sin(progress.value * Math.PI).toFloat()
    val variant = if (event.kind == "complete") event.id % 3 else -1
    Icon(
        if (variant == 0L || variant == 1L) painterResource(R.drawable.bun_do)
        else painterResource(R.drawable.action_check),
        null, tint = tint,
        modifier = Modifier.size(24.dp).testTag("action-feedback").graphicsLayer {
            rotationZ = if (variant == 0L) pulse * 14f else 0f
            translationY = if (variant == 1L) -pulse * 8.dp.toPx() else 0f
            scaleX = 1f + if (variant == 2L || event.kind == "claim") pulse * .12f else 0f
            scaleY = scaleX
        },
    )
}
