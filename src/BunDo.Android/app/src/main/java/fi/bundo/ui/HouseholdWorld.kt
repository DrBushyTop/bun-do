package fi.bundo.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import fi.bundo.R

@Composable
internal fun shortWorldWindow(): Boolean =
    with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 600.dp

/** Static decoration on the journey page, only when there is room for it. */
@Composable
internal fun HouseholdWorld() {
    if (shortWorldWindow() || LocalConfiguration.current.fontScale >= 1.6f) return
    val paper = MaterialTheme.colorScheme.surface
    Image(painterResource(R.drawable.dojo_garden), null,
        contentScale = ContentScale.Crop, alignment = Alignment.BottomCenter,
        modifier = Modifier.fillMaxWidth().height(180.dp).testTag("household-world").drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(0f to paper, .18f to Color.Transparent, .8f to Color.Transparent, 1f to paper))
        })
}
