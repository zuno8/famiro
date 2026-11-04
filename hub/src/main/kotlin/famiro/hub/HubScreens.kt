package famiro.hub

import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import famiro.core.DoorState
import famiro.core.ErrorCode
import famiro.core.PairedClient
import famiro.ui.Dial
import famiro.ui.LocalPalette
import famiro.ui.PillButton
import famiro.ui.TopBar
import java.util.Date
import famiro.ui.R as UiR

data class Checks(val myEntrance: Boolean, val accessibility: Boolean, val battery: Boolean, val relay: Boolean)

data class DoorView(val state: DoorState = DoorState.UNKNOWN, val error: String? = null, val checkedAt: Long? = null)

enum class PasswordMode { NONE, ENTER, CREATE }

@Composable
fun HubFrame(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
    ) { content() }
}

@Composable
fun HubHome(
    checks: Checks,
    door: DoorView,
    checking: Boolean,
    onCheck: () -> Unit,
    onAccessibility: () -> Unit,
    onBattery: () -> Unit,
    onPhones: () -> Unit,
) {
    val palette = LocalPalette.current
    val target = when (door.state) {
        DoorState.LOCKED -> palette.locked
        DoorState.UNLOCKED -> palette.unlocked
        DoorState.UNKNOWN -> palette.unknown
    }
    val color by animateColorAsState(target, label = "door")
    val canCheck = checks.myEntrance && checks.accessibility
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar(stringResource(R.string.app_name))
        Spacer(Modifier.weight(1f))
        Dial(color = color, busy = checking, size = 176.dp, onClick = if (canCheck) onCheck else null) {
            Icon(
                painter = painterResource(if (door.state == DoorState.UNLOCKED) UiR.drawable.ic_lock_open else UiR.drawable.ic_lock),
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(64.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(
                when (door.state) {
                    DoorState.LOCKED -> R.string.locked
                    DoorState.UNLOCKED -> R.string.unlocked
                    DoorState.UNKNOWN -> R.string.unknown
                },
            ),
            fontSize = 28.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.height(38.dp),
        )
        DoorLine(door)
        Spacer(Modifier.weight(1f))
        SetupChips(checks, onAccessibility, onBattery)
        Spacer(Modifier.height(20.dp))
        PillButton(stringResource(R.string.pair_phone), palette.accent, enabled = checks.relay, onClick = onPhones)
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun DoorLine(door: DoorView) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val text = when {
        door.error != null -> stringResource(errorText(door.error))
        door.checkedAt != null -> stringResource(R.string.updated, DateFormat.getTimeFormat(context).format(Date(door.checkedAt)))
        else -> ""
    }
    Text(
        text = text,
        fontSize = 15.sp,
        color = if (door.error != null) palette.danger else palette.muted,
        modifier = Modifier.height(22.dp),
    )
}

@Composable
private fun SetupChips(checks: Checks, onAccessibility: () -> Unit, onBattery: () -> Unit) {
    Column(Modifier.padding(horizontal = 32.dp)) {
        Row {
            Chip(stringResource(R.string.myentrance), checks.myEntrance, null, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Chip(stringResource(R.string.accessibility), checks.accessibility, onAccessibility, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row {
            Chip(stringResource(R.string.battery), checks.battery, onBattery, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Chip(stringResource(R.string.relay), checks.relay, null, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = LocalPalette.current.muted.copy(alpha = 0.15f))
}

@Composable
private fun Chip(label: String, ok: Boolean, onFix: (() -> Unit)?, modifier: Modifier) {
    val palette = LocalPalette.current
    val actionable = !ok && onFix != null
    val tint = if (ok) palette.locked else palette.unlocked
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (ok) MaterialTheme.colorScheme.surface else palette.unlocked.copy(alpha = 0.12f),
        modifier = modifier
            .height(40.dp)
            .clickable(enabled = actionable) { onFix?.invoke() },
    ) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(if (ok) UiR.drawable.ic_check else UiR.drawable.ic_alert),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(label, fontSize = 13.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
fun HubPhones(qr: Bitmap?, phones: List<PairedClient>, onRemove: (PairedClient) -> Unit, onDone: () -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar(stringResource(R.string.phones))
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(16.dp))
            Surface(shape = RoundedCornerShape(28.dp), color = Color.White, shadowElevation = 2.dp) {
                Box(Modifier.size(272.dp).padding(20.dp), contentAlignment = Alignment.Center) {
                    qr?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize()) }
                }
            }
            Spacer(Modifier.height(28.dp))
            if (phones.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .fillMaxWidth(),
                ) {
                    Column {
                        phones.forEachIndexed { index, phone ->
                            if (index > 0) Divider()
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .padding(start = 20.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(phone.name, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                TextButton(onClick = { onRemove(phone) }) { Text(stringResource(R.string.remove), color = palette.danger) }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        PillButton(stringResource(R.string.done), palette.accent, enabled = true, onClick = onDone)
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun PasswordDialog(mode: PasswordMode, error: Int?, onSubmit: (String, String) -> Unit, onDismiss: () -> Unit) {
    var first by remember(mode) { mutableStateOf("") }
    var second by remember(mode) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column {
                PasswordField(first, if (mode == PasswordMode.CREATE) R.string.new_password else R.string.password) { first = it }
                if (mode == PasswordMode.CREATE) {
                    Spacer(Modifier.height(8.dp))
                    PasswordField(second, R.string.repeat_password) { second = it }
                }
                Text(
                    text = error?.let { stringResource(it) } ?: "",
                    color = LocalPalette.current.danger,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .height(20.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(first, second) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PasswordField(value: String, label: Int, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        shape = RoundedCornerShape(14.dp),
    )
}

@Composable
fun ConfirmPairing(name: String, onAdd: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        text = { Text(stringResource(R.string.add_phone, name), fontSize = 18.sp) },
        confirmButton = { TextButton(onClick = onAdd) { Text(stringResource(R.string.add)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun errorText(code: String): Int = when (code) {
    ErrorCode.NOT_SYNCED -> R.string.error_not_synced
    ErrorCode.APP_UNAVAILABLE -> R.string.error_app
    else -> R.string.error_other
}
