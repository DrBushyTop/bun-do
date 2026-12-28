package fi.bundo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import fi.bundo.R
import fi.bundo.data.WelcomeProgress
import fi.bundo.data.WelcomeStep
import fi.bundo.household.Household
import fi.bundo.household.HouseholdInvitation
import fi.bundo.household.InvitationLink

internal class WelcomeActions(
    val back: () -> Unit,
    val dismiss: () -> Unit,
    val family: () -> Unit,
    val create: () -> Unit,
    val join: () -> Unit,
    val signIn: (String?) -> Unit,
    val accountHelp: () -> Unit,
    val edit: (WelcomeProgress) -> Unit,
    val submit: () -> Unit,
    val open: (Household) -> Unit,
    val refresh: () -> Unit,
    val enter: () -> Unit,
    val invite: () -> Unit,
    val share: () -> Unit,
    val approve: (HouseholdInvitation, String) -> Unit,
)

/** The same form renders real account operations and deterministic native test fixtures. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WelcomeScreen(
    progress: WelcomeProgress,
    signedIn: Boolean,
    connectedAccount: Boolean,
    homes: List<Household>,
    home: Household?,
    busy: Boolean,
    message: Int?,
    hasShareLink: Boolean,
    actions: WelcomeActions,
    signInChoices: List<String> = emptyList(),
) {
    var familyChoice by rememberSaveable { mutableStateOf("create") }
    val needsSignIn = progress.step in listOf(WelcomeStep.CREATE, WelcomeStep.JOIN, WelcomeStep.HOME) && !connectedAccount
    val pending = home?.invitations?.firstOrNull { it.phase == "Pending" }
    val title = when {
        needsSignIn -> R.string.welcome_sign_in_title
        progress.step == WelcomeStep.START -> R.string.welcome_title
        progress.step == WelcomeStep.FAMILY -> R.string.welcome_family_title
        progress.step == WelcomeStep.CREATE -> R.string.welcome_create_title
        progress.step == WelcomeStep.JOIN -> R.string.welcome_join_title
        home?.active == true && !home.deleted -> R.string.welcome_ready_title
        pending != null -> R.string.welcome_wait_title
        else -> R.string.welcome_invitation_title
    }
    BackHandler(enabled = !busy, onBack = actions.back)
    // Each page starts from its top, without the keyboard of the one before it.
    val focus = LocalFocusManager.current
    LaunchedEffect(title) { focus.clearFocus() }
    val scroll = key(title) { rememberScrollState() }
    Scaffold(
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        topBar = {
            TopAppBar(title = {}, navigationIcon = {
                if (progress.step != WelcomeStep.START) BackAction(actions.back, enabled = !busy)
            })
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(scroll)
                    .padding(horizontal = 24.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val art = when {
                    progress.step == WelcomeStep.START -> R.drawable.welcome_notebook
                    progress.step == WelcomeStep.HOME && home?.active == true -> R.drawable.welcome_together
                    // A form needs the room above the keyboard, and the page before it already showed this picture.
                    !needsSignIn && progress.step in listOf(WelcomeStep.CREATE, WelcomeStep.JOIN) -> null
                    else -> R.drawable.welcome_gate
                }
                // The drawings are on paper. In the light it is brought to the colour of the page, in the dark it is a picture of its own.
                val dark = darkTheme()
                if (art != null && LocalDensity.current.fontScale < 1.8f) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Image(painterResource(art), contentDescription = null, contentScale = ContentScale.Fit, colorFilter = if (dark) null else LightPaper,
                        modifier = Modifier.height(200.dp).then(if (dark) Modifier.clip(RoundedCornerShape(16.dp)) else Modifier))
                }
                Text(stringResource(title), style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.semantics { heading() }.testTag("welcome-title"))
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message != null) Text(stringResource(message), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("welcome-error"))
                if (message == R.string.welcome_save_failed) TextButton(onClick = actions.refresh, enabled = !busy) {
                    Text(stringResource(R.string.retry))
                }
                when {
                    needsSignIn -> {
                        Text(stringResource(R.string.welcome_sign_in_body))
                        signInChoices.ifEmpty { listOf("") }.forEach { choice ->
                            WelcomeButton(if (choice.isEmpty()) stringResource(R.string.welcome_sign_in)
                                else stringResource(R.string.identity_choose, choice),
                                "welcome-sign-in-${choice.lowercase()}", !busy) { actions.signIn(choice.ifEmpty { null }) }
                        }
                        TextButton(onClick = actions.accountHelp, modifier = Modifier.fillMaxWidth(), enabled = !busy) { Text(stringResource(R.string.welcome_sign_in_help)) }
                    }
                    progress.step == WelcomeStep.START -> {
                        WelcomeButton(stringResource(R.string.welcome_local), "welcome-local", !busy, onClick = actions.dismiss)
                        Text(stringResource(R.string.welcome_local_body), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = actions.family, enabled = !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("welcome-family")) {
                            Text(stringResource(R.string.welcome_family))
                        }
                    }
                    progress.step == WelcomeStep.FAMILY -> {
                        homes.filter { !it.deleted }.forEach { item ->
                            OutlinedButton(onClick = { actions.open(item) }, enabled = !busy,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("welcome-home-${item.id}")) {
                                Text(item.name.ifBlank { stringResource(R.string.welcome_wait_title) })
                            }
                        }
                        Column(Modifier.selectableGroup()) {
                            SettingChoiceRow(stringResource(R.string.welcome_create), familyChoice == "create", { familyChoice = "create" },
                                Modifier.testTag("welcome-create"), enabled = !busy)
                            SettingChoiceRow(stringResource(R.string.welcome_join), familyChoice == "join", { familyChoice = "join" },
                                Modifier.testTag("welcome-join"), enabled = !busy)
                        }
                        WelcomeButton(stringResource(R.string.continue_action), "welcome-continue", !busy) {
                            if (familyChoice == "create") actions.create() else actions.join()
                        }
                    }
                    progress.step == WelcomeStep.CREATE || progress.step == WelcomeStep.JOIN -> {
                        if (progress.step == WelcomeStep.JOIN) Text(stringResource(R.string.welcome_join_body))
                        if (progress.step == WelcomeStep.CREATE) OutlinedTextField(
                            progress.name, { if (it.length <= 80) actions.edit(progress.copy(name = it)) },
                            label = { Text(stringResource(R.string.welcome_family_name)) }, singleLine = true,
                            enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("welcome-name"))
                        OutlinedTextField(
                            progress.displayName, { if (it.length <= 60) actions.edit(progress.copy(displayName = it)) },
                            label = { Text(stringResource(R.string.household_your_name)) }, singleLine = true,
                            enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("welcome-your-name"))
                        if (progress.step == WelcomeStep.JOIN) OutlinedTextField(
                            progress.link, { if (it.length <= 512) actions.edit(progress.copy(link = it)) },
                            label = { Text(stringResource(R.string.household_link)) }, keyboardOptions = LinkKeys, maxLines = 4,
                            enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("welcome-link"))
                        val valid = progress.displayName.isNotBlank() &&
                            if (progress.step == WelcomeStep.CREATE) progress.name.isNotBlank() else InvitationLink.parse(progress.link) != null
                        if (progress.step == WelcomeStep.JOIN && progress.link.isNotBlank() && InvitationLink.parse(progress.link) == null)
                            Text(stringResource(R.string.household_invalid_link), color = MaterialTheme.colorScheme.error)
                        WelcomeButton(stringResource(if (progress.step == WelcomeStep.CREATE) R.string.welcome_create else R.string.household_request_join),
                            "welcome-submit", valid && !busy, onClick = actions.submit)
                    }
                    progress.step == WelcomeStep.HOME -> {
                        if (home?.active == true && !home.deleted) {
                            Text(home.name, style = MaterialTheme.typography.titleLarge)
                            // Someone at the door comes first. Until they are let in, going on is the quieter choice.
                            val waiting = home.owner && home.invitations.any { it.phase == "Pending" }
                            WelcomeButton(stringResource(R.string.welcome_start), "welcome-enter", !busy, !waiting, actions.enter)
                            if (home.owner) {
                                OutlinedButton(onClick = if (hasShareLink) actions.share else actions.invite, enabled = !busy,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("welcome-invite")) {
                                    Text(stringResource(if (hasShareLink) R.string.household_share else R.string.welcome_invite))
                                }
                                home.invitations.filter { it.phase == "Pending" }.forEach { invitation ->
                                    HorizontalDivider()
                                    Text(stringResource(R.string.welcome_approval, invitation.candidateName), style = MaterialTheme.typography.titleMedium)
                                    var code by remember(invitation.id) { mutableStateOf("") }
                                    Text(invitation.code, style = MaterialTheme.typography.headlineSmall)
                                    Text(stringResource(R.string.household_owner_match))
                                    OutlinedTextField(code, { if (it.length <= 6 && it.all(Char::isDigit)) code = it },
                                        keyboardOptions = NumberKeys, label = { Text(stringResource(R.string.household_confirm_code)) }, singleLine = true,
                                        enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("welcome-confirm-${invitation.id}"))
                                    WelcomeButton(stringResource(R.string.household_approve), "welcome-approve-${invitation.id}",
                                        code.length == 6 && !busy) { actions.approve(invitation, code) }
                                }
                            }
                        } else {
                            if (pending != null && home?.deleted == false) {
                                Text(stringResource(R.string.welcome_wait_body))
                                Text(pending.code, style = MaterialTheme.typography.headlineLarge,
                                    modifier = Modifier.testTag("welcome-code"))
                                Text(stringResource(R.string.welcome_wait_hint))
                            } else if (!busy) Text(stringResource(R.string.welcome_invitation_unavailable))
                            WelcomeButton(stringResource(R.string.welcome_check), "welcome-refresh", !busy, onClick = actions.refresh)
                            if (pending == null) TextButton(onClick = actions.join, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                                Text(stringResource(R.string.welcome_new_invitation))
                            }
                        }
                    }
                }
                if (progress.step != WelcomeStep.START) TextButton(onClick = actions.dismiss, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("welcome-later")) {
                    Text(stringResource(if (signedIn) R.string.welcome_later else R.string.welcome_local))
                }
            }
        }
    }
}

/** From the drawings' own paper, #F8F7F3, to the light page, #F8F9F4. */
private val LightPaper = ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(1f, 249f / 247f, 244f / 243f, 1f) })

@Composable
private fun WelcomeButton(label: String, tag: String, enabled: Boolean, filled: Boolean = true, onClick: () -> Unit) {
    val modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag(tag)
    if (filled) Button(onClick, modifier, enabled) { Text(label) } else OutlinedButton(onClick, modifier, enabled) { Text(label) }
}
