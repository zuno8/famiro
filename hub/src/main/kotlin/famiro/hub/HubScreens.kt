package famiro.hub

import android.graphics.Bitmap
import android.text.format.DateFormat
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import famiro.core.DoorState
import famiro.core.ErrorCode
import famiro.core.PairedClient
import famiro.ui.LocalPalette
import famiro.ui.PillButton
import famiro.ui.TopBar
import java.util.Date
import famiro.ui.R as UiR

data class Checks(val myEntrance: Boolean, val accessibility: Boolean, val battery: Boolean, val relay: Boolean)

data class DoorView(val state: DoorState = DoorState.UNKNOWN, val error: String? = null, val checkedAt: Long? = null)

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
fun FirstRun(error: Int?, onSubmit: (String, String) -> Unit) {
    val palette = LocalPalette.current
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar(stringResource(R.string.app_name))
        Spacer(Modifier.weight(1f))
        IconBadge(UiR.drawable.ic_lock, palette.accent, 72.dp)
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.password), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(24.dp))
        PasswordField(first, R.string.new_password) { first = it }
        Spacer(Modifier.height(8.dp))
        PasswordField(second, R.string.repeat_password) { second = it }
        ErrorLine(error)
        Spacer(Modifier.weight(1f))
        PillButton(stringResource(R.string.continue_), palette.accent, enabled = first.isNotEmpty(), onClick = { onSubmit(first, second) })
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun HubHome(
    checks: Checks,
    door: DoorView,
    phoneCount: Int,
    onPhones: () -> Unit,
    onAdd: () -> Unit,
    onAccessibility: () -> Unit,
    onBattery: () -> Unit,
) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.app_name))
        Spacer(Modifier.height(8.dp))
        DoorStrip(door)
        Spacer(Modifier.height(16.dp))
        PhonesCard(phoneCount, enabled = checks.relay, onClick = onPhones)
        Spacer(Modifier.weight(1f))
        SetupChips(checks, onAccessibility, onBattery)
        Spacer(Modifier.height(20.dp))
        PillButton(stringResource(R.string.add_phone), palette.accent, enabled = checks.relay, onClick = onAdd)
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun DoorStrip(door: DoorView) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val color = when (door.state) {
        DoorState.LOCKED -> palette.locked
        DoorState.UNLOCKED -> palette.unlocked
        DoorState.UNKNOWN -> palette.unknown
    }
    val detail = when {
        door.error != null -> stringResource(errorText(door.error))
        door.checkedAt != null -> stringResource(R.string.updated, DateFormat.getTimeFormat(context).format(Date(door.checkedAt)))
        else -> ""
    }
    Card {
        Row(Modifier.padding(horizontal = 16.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(if (door.state == DoorState.UNLOCKED) UiR.drawable.ic_lock_open else UiR.drawable.ic_lock, color, 40.dp)
            Spacer(Modifier.width(14.dp))
            Text(
                text = stringResource(
                    when (door.state) {
                        DoorState.LOCKED -> R.string.locked
                        DoorState.UNLOCKED -> R.string.unlocked
                        DoorState.UNKNOWN -> R.string.unknown
                    },
                ),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(detail, fontSize = 13.sp, color = if (door.error != null) palette.danger else palette.muted)
        }
    }
}

@Composable
private fun PhonesCard(count: Int, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Card(Modifier.clickable(enabled = enabled, onClick = onClick)) {
        Row(Modifier.padding(horizontal = 20.dp).height(128.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(UiR.drawable.ic_phone, palette.accent, 64.dp)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.phones), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(pluralStringResource(R.plurals.paired_count, count, count), fontSize = 15.sp, color = palette.muted)
            }
            Icon(painterResource(UiR.drawable.ic_lock), contentDescription = null, tint = palette.muted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Icon(painterResource(UiR.drawable.ic_chevron), contentDescription = null, tint = palette.muted, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
fun HubPhones(
    phones: List<PairedClient>,
    qr: Bitmap?,
    onAdd: () -> Unit,
    onRename: (PairedClient) -> Unit,
    onRemove: (PairedClient) -> Unit,
    onPassword: () -> Unit,
    onDone: () -> Unit,
) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.phones)) {
            TextButton(onClick = onPassword) { Text(stringResource(R.string.change_password), color = palette.muted) }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(8.dp))
            if (qr != null) {
                Surface(shape = RoundedCornerShape(28.dp), color = Color.White, shadowElevation = 2.dp) {
                    Box(Modifier.size(264.dp).padding(18.dp)) {
                        Image(qr.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
            if (phones.isNotEmpty()) {
                Card {
                    phones.forEachIndexed { index, phone ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = palette.muted.copy(alpha = 0.15f))
                        PhoneRow(phone, onRename, onRemove)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        if (qr == null) {
            PillButton(stringResource(R.string.add_phone), palette.accent, enabled = true, onClick = onAdd)
        } else {
            PillButton(stringResource(R.string.done), palette.accent, enabled = true, onClick = onDone)
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun PhoneRow(phone: PairedClient, onRename: (PairedClient) -> Unit, onRemove: (PairedClient) -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clickable { onRename(phone) }
            .padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(UiR.drawable.ic_phone), contentDescription = null, tint = palette.accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            phone.name,
            fontSize = 17.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Icon(painterResource(UiR.drawable.ic_edit), contentDescription = stringResource(R.string.name), tint = palette.muted, modifier = Modifier.size(18.dp))
        TextButton(onClick = { onRemove(phone) }) { Text(stringResource(R.string.remove), color = palette.danger) }
    }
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
private fun Chip(label: String, ok: Boolean, onFix: (() -> Unit)?, modifier: Modifier) {
    val palette = LocalPalette.current
    val actionable = !ok && onFix != null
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
                tint = if (ok) palette.locked else palette.unlocked,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(label, fontSize = 13.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .then(modifier),
    ) { Column { content() } }
}

@Composable
private fun IconBadge(icon: Int, color: Color, size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier
            .size(size)
            .background(color.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun PasswordDialog(change: Boolean, error: Int?, onSubmit: (String, String) -> Unit, onDismiss: () -> Unit) {
    var first by remember(change) { mutableStateOf("") }
    var second by remember(change) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column {
                PasswordField(first, if (change) R.string.new_password else R.string.password) { first = it }
                if (change) {
                    Spacer(Modifier.height(8.dp))
                    PasswordField(second, R.string.repeat_password) { second = it }
                }
                ErrorLine(error)
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(first, second) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun NameDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(NAME_MAX) },
                label = { Text(stringResource(R.string.name)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ConfirmPairing(name: String, onAdd: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        text = { Text(stringResource(R.string.confirm_add, name), fontSize = 18.sp) },
        confirmButton = { TextButton(onClick = onAdd) { Text(stringResource(R.string.add)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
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
private fun ErrorLine(error: Int?) {
    Text(
        text = error?.let { stringResource(it) } ?: "",
        color = LocalPalette.current.danger,
        fontSize = 14.sp,
        modifier = Modifier
            .padding(top = 8.dp)
            .height(20.dp),
    )
}

private const val NAME_MAX = 40

private fun errorText(code: String): Int = when (code) {
    ErrorCode.NOT_SYNCED -> R.string.error_not_synced
    ErrorCode.APP_UNAVAILABLE -> R.string.error_app
    else -> R.string.error_other
}
