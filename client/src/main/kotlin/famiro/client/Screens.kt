package famiro.client

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import famiro.core.DoorState
import famiro.ui.Dial
import famiro.ui.LocalPalette
import famiro.ui.PillButton
import famiro.ui.TopBar
import famiro.ui.R as UiR
import java.util.Date

@Composable
fun FamiroScreen(
    state: UiState,
    onScan: () -> Unit,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
    onUnpair: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
    ) {
        if (state.paired) DoorScreen(state, onToggle, onRefresh, onUnpair) else PairScreen(state, onScan)
    }
}

@Composable
private fun DoorScreen(state: UiState, onToggle: () -> Unit, onRefresh: () -> Unit, onUnpair: () -> Unit) {
    val palette = LocalPalette.current
    val target = when (state.door) {
        DoorState.LOCKED -> palette.locked
        DoorState.UNLOCKED -> palette.unlocked
        DoorState.UNKNOWN -> palette.unknown
    }
    val color by animateColorAsState(target, label = "door")
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar(stringResource(R.string.app_name)) { Menu(onUnpair) }
        Spacer(Modifier.weight(1f))
        Dial(color = color, busy = state.busy, onClick = onRefresh) {
            Icon(
                painter = painterResource(if (state.door == DoorState.UNLOCKED) UiR.drawable.ic_lock_open else UiR.drawable.ic_lock),
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(88.dp),
            )
        }
        Spacer(Modifier.height(36.dp))
        Text(
            text = stringResource(
                when (state.door) {
                    DoorState.LOCKED -> R.string.locked
                    DoorState.UNLOCKED -> R.string.unlocked
                    DoorState.UNKNOWN -> R.string.unknown
                },
            ),
            fontSize = 34.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.height(46.dp),
        )
        StatusLine(state)
        Spacer(Modifier.weight(1f))
        val action = if (state.door == DoorState.LOCKED) R.string.unlock else R.string.lock
        val actionColor = if (state.door == DoorState.LOCKED) palette.unlocked else palette.locked
        PillButton(
            text = stringResource(action),
            color = actionColor,
            enabled = !state.busy && state.door != DoorState.UNKNOWN,
            onClick = onToggle,
        )
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun PairScreen(state: UiState, onScan: () -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar(stringResource(R.string.app_name))
        Spacer(Modifier.weight(1f))
        Dial(color = palette.accent, busy = state.busy, size = 200.dp, onClick = null) {
            Icon(painterResource(UiR.drawable.ic_qr), contentDescription = null, tint = palette.accent, modifier = Modifier.size(72.dp))
        }
        Spacer(Modifier.height(36.dp))
        StatusLine(state)
        Spacer(Modifier.weight(1f))
        PillButton(text = stringResource(R.string.scan), color = palette.accent, enabled = !state.busy, onClick = onScan)
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Menu(onUnpair: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(UiR.drawable.ic_more), contentDescription = stringResource(R.string.settings), tint = LocalPalette.current.muted)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.unpair)) }, onClick = {
                open = false
                confirm = true
            })
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            text = { Text(stringResource(R.string.unpair_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onUnpair()
                }) { Text(stringResource(R.string.unpair), color = LocalPalette.current.danger) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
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

@StringRes
private fun problemText(problem: Problem): Int = when (problem) {
    Problem.OFFLINE -> R.string.error_offline
    Problem.NOT_SYNCED -> R.string.error_not_synced
    Problem.APP -> R.string.error_app
    Problem.NOT_CONFIRMED -> R.string.error_not_confirmed
    Problem.COOLDOWN -> R.string.error_cooldown
    Problem.BUSY -> R.string.error_busy
    Problem.BAD_CODE -> R.string.error_code
    Problem.PAIR_FAILED -> R.string.error_pair
    Problem.NETWORK -> R.string.error_network
}
