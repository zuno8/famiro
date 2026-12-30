package famiro.client

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import famiro.ui.FamiroDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import famiro.core.DoorState
import famiro.core.FreePeriod
import famiro.ui.FreeLine
import famiro.ui.TurnstileDialog
import famiro.ui.turnstilePage
import java.time.LocalDate
import java.time.ZoneOffset
import famiro.ui.Dial
import famiro.ui.LocalPalette
import famiro.ui.PillButton
import famiro.ui.Site
import famiro.ui.TopBar
import famiro.ui.R as UiR
import java.util.Date

@Composable
fun FamiroScreen(
    state: UiState,
    onScan: () -> Unit,
    onCode: (code: String, turnstile: String) -> Unit,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
    ) {
        if (state.paired) DoorScreen(state, onToggle, onRefresh) else PairScreen(state, onScan, onCode)
    }
}

@Composable
private fun DoorScreen(state: UiState, onToggle: () -> Unit, onRefresh: () -> Unit) {
    val palette = LocalPalette.current
    val target = when (state.door) {
        DoorState.LOCKED -> palette.locked
        DoorState.UNLOCKED -> palette.unlocked
        DoorState.UNKNOWN -> palette.unknown
    }
    val color by animateColorAsState(target, label = "door")
    val action = if (state.door == DoorState.LOCKED) R.string.unlock else R.string.lock
    val actionColor = if (state.door == DoorState.LOCKED) palette.unlocked else palette.locked
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.app_name))
        Spacer(Modifier.weight(1f))
        Panel {
            Dial(color = color, busy = state.busy, size = 168.dp, onClick = null) {
                Icon(
                    painter = painterResource(if (state.door == DoorState.UNLOCKED) UiR.drawable.ic_lock_open else UiR.drawable.ic_lock),
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(64.dp),
                )
            }
            Text(
                text = stringResource(
                    when (state.door) {
                        DoorState.LOCKED -> R.string.locked
                        DoorState.UNLOCKED -> R.string.unlocked
                        DoorState.UNKNOWN -> R.string.unknown
                    },
                ),
                fontSize = 28.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.height(38.dp),
            )
            StatusLine(state)
            Spacer(Modifier.height(12.dp))
            RefreshButton(enabled = !state.busy, onClick = onRefresh)
            Spacer(Modifier.height(20.dp))
            PillButton(
                text = stringResource(action),
                color = actionColor,
                enabled = !state.busy && !state.held && state.door != DoorState.UNKNOWN && state.paid,
                onClick = onToggle,
                modifier = Modifier,
            )
            Note(state)
        }
        Spacer(Modifier.weight(1.4f))
        VersionLine(state.hub)
    }
}

@Composable
private fun PairScreen(state: UiState, onScan: () -> Unit, onCode: (code: String, turnstile: String) -> Unit) {
    val palette = LocalPalette.current
    var entering by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.app_name))
        Spacer(Modifier.weight(1f))
        Panel {
            Dial(color = palette.accent, busy = state.busy, size = 168.dp, onClick = null) {
                Icon(painterResource(UiR.drawable.ic_qr), contentDescription = null, tint = palette.accent, modifier = Modifier.size(64.dp))
            }
            StatusLine(state)
            Spacer(Modifier.height(20.dp))
            PillButton(text = stringResource(R.string.scan), color = palette.accent, enabled = !state.busy, onClick = onScan, modifier = Modifier)
            TextButton(onClick = { entering = true }, enabled = !state.busy, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.enter_code), color = palette.accent)
            }
        }
        if (entering) {
            CodeDialog(
                onSubmit = {
                    entering = false
                    checking = it
                },
                onDismiss = { entering = false },
            )
        }
        checking?.let { code ->
            TurnstileDialog(
                pageUrl = turnstilePage(BuildConfig.LICENSE_SERVER, BuildConfig.TURNSTILE_SITE_KEY),
                onToken = { token ->
                    checking = null
                    onCode(code, token)
                },
                onDismiss = { checking = null },
                buttons = { TextButton(onClick = { checking = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        Text(
            text = stringResource(R.string.pair_help),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
            color = palette.muted,
            modifier = Modifier.padding(start = 40.dp, end = 40.dp, top = 20.dp),
        )
        Spacer(Modifier.weight(1.4f))
        Footer()
        VersionLine(hub = null)
    }
}

@Composable
private fun Footer() {
    val uri = LocalUriHandler.current
    val color = LocalPalette.current.muted
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
        TextButton(onClick = { uri.openUri(Site.terms) }) { Text(stringResource(R.string.terms), color = color, fontSize = 13.sp) }
        TextButton(onClick = { uri.openUri(Site.privacy) }) { Text(stringResource(R.string.privacy), color = color, fontSize = 13.sp) }
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content() }
    }
}

@Composable
private fun RefreshButton(enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, palette.muted.copy(alpha = 0.35f)),
        modifier = Modifier.height(44.dp),
    ) {
        Icon(painterResource(UiR.drawable.ic_refresh), contentDescription = null, tint = palette.muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.refresh), color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp)
    }
}

@Composable
private fun StatusLine(state: UiState) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val problem = state.problem
    val text = when {
        problem != null -> stringResource(problemText(problem))
        state.updatedAt != null -> stringResource(R.string.updated, DateFormat.getTimeFormat(context).format(Date(state.updatedAt)))
        else -> ""
    }
    Text(
        text = text,
        fontSize = 15.sp,
        color = if (problem != null) palette.danger else palette.muted,
        modifier = Modifier.height(22.dp),
    )
}

@Composable
private fun VersionLine(hub: String?) {
    val app = stringResource(R.string.version_app, BuildConfig.VERSION_NAME)
    Text(
        text = if (hub == null) app else "$app · ${stringResource(R.string.version_hub, hub)}",
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        color = LocalPalette.current.muted,
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
    )
}

@Composable
private fun Note(state: UiState) {
    val until = state.until?.takeIf { state.paid }
    val context = LocalContext.current
    val text = when {
        state.problem == Problem.OFFLINE && state.lastReply != null ->
            stringResource(R.string.last_reply, DateUtils.formatDateTime(context, state.lastReply, LAST_REPLY_FORMAT))
        !state.paid && state.updatedAt != null -> stringResource(R.string.not_activated)
        state.update != null -> stringResource(R.string.hub_update)
        else -> ""
    }
    Column(Modifier.padding(top = 12.dp).height(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (until != null) {
            FreeLine(
                text = stringResource(R.string.free_until, FreePeriod.display(until)),
                ending = FreePeriod.endingSoon(until, LocalDate.now(ZoneOffset.UTC)),
            )
        }
        Text(
            text = text,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
            color = LocalPalette.current.muted,
        )
    }
}

@Composable
private fun CodeDialog(onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf("") }
    FamiroDialog(
        onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = { onSubmit(code) }, enabled = code.isNotBlank()) { Text(stringResource(R.string.ok)) }
        },
    ) {
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.uppercase().take(CODE_INPUT_MAX) },
            label = { Text(stringResource(R.string.hub_code)) },
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 20.sp, letterSpacing = 2.sp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            shape = RoundedCornerShape(14.dp),
        )
    }
}

private const val CODE_INPUT_MAX = 14

@StringRes
private fun problemText(problem: Problem): Int = when (problem) {
    Problem.CODE_NOT_FOUND -> R.string.error_code_not_found
    Problem.REVOKED -> R.string.error_revoked
    Problem.OFFLINE -> R.string.error_offline
    Problem.NOT_SYNCED -> R.string.error_not_synced
    Problem.APP -> R.string.error_app
    Problem.NOT_CONFIRMED -> R.string.error_not_confirmed
    Problem.BUSY -> R.string.error_busy
    Problem.BAD_CODE -> R.string.error_code
    Problem.PAIR_FAILED -> R.string.error_pair
    Problem.NETWORK -> R.string.error_network
}

private const val LAST_REPLY_FORMAT = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL
