package famiro.hub

import android.graphics.Bitmap
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import famiro.core.DoorState
import famiro.core.FreePeriod
import java.time.LocalDate
import java.time.ZoneOffset
import famiro.core.ErrorCode
import famiro.core.PairedClient
import famiro.ui.FamiroDialog
import famiro.ui.LocalPalette
import famiro.ui.PillButton
import famiro.ui.R as UiR
import famiro.ui.TopBar
import java.util.Date

data class Checks(val myEntrance: Boolean, val accessibility: Boolean, val battery: Boolean, val screenLock: Boolean, val relay: Boolean) {
    val ready: Boolean get() = myEntrance && accessibility && battery && screenLock && relay
}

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

private enum class Entry(val label: Int) { CREATE(R.string.create_account), SIGN_IN(R.string.sign_in) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FirstRun(
    busy: Boolean,
    error: Int?,
    resetNote: Int?,
    onCreate: (String, String) -> Unit,
    onSignIn: (String, String) -> Unit,
    onForgot: (String) -> Unit,
    onResetClosed: () -> Unit,
    onSwitch: () -> Unit,
) {
    val palette = LocalPalette.current
    var entry by rememberSaveable { mutableStateOf(Entry.CREATE) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var agreed by rememberSaveable { mutableStateOf(false) }
    var resetting by rememberSaveable { mutableStateOf(false) }
    val creating = entry == Entry.CREATE
    val ready = email.isNotBlank() && password.isNotEmpty() && (agreed || !creating) && !busy
    val submit = { if (entry == Entry.CREATE) onCreate(email, password) else onSignIn(email, password) }
    val scroll = rememberScrollState()
    val typing = WindowInsets.isImeVisible
    LaunchedEffect(typing) {
        if (typing) snapshotFlow { scroll.maxValue }.collect { scroll.animateScrollTo(it) }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .verticalScroll(scroll)
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconBadge(UiR.drawable.ic_lock, palette.accent, 72.dp)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.app_name), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(32.dp))
            EntrySwitch(entry, enabled = !busy) { entry = it; onSwitch() }
            Spacer(Modifier.height(20.dp))
            EmailField(email, Modifier.fillMaxWidth()) { email = it }
            Spacer(Modifier.height(12.dp))
            PasswordField(password, R.string.password, Modifier.fillMaxWidth(), onDone = { if (ready) submit() }) { password = it }
            ErrorLine(error)
            Consent(agreed, visible = creating, enabled = !busy) { agreed = it }
            Spacer(Modifier.height(12.dp))
            PillButton(stringResource(entry.label), palette.accent, enabled = ready, onClick = submit, modifier = Modifier, compact = true)
            TextButton(
                onClick = { resetting = true },
                enabled = entry == Entry.SIGN_IN && !busy,
                modifier = Modifier.padding(top = 8.dp).alpha(if (entry == Entry.SIGN_IN) 1f else 0f),
            ) {
                Text(stringResource(R.string.forgot), color = palette.muted)
            }
        }
    }
    if (resetting) {
        ResetDialog(
            initial = email,
            busy = busy,
            note = resetNote,
            onSend = onForgot,
            onClose = {
                resetting = false
                onResetClosed()
            },
        )
    }
}

@Composable
fun ConfirmEmail(email: String, busy: Boolean, note: Int?, onContinue: () -> Unit, onResend: () -> Unit, onSignOut: () -> Unit) {
    val palette = LocalPalette.current
    var signingOut by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconBadge(UiR.drawable.ic_mail, palette.accent, 72.dp)
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.confirm_title),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.confirm_sent_to), fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, color = palette.muted)
            Text(
                email,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(stringResource(R.string.confirm_open), fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, color = palette.muted)
            Spacer(Modifier.height(8.dp))
            Text(
                note?.let { stringResource(it) } ?: "",
                fontSize = 13.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
                color = if (note == R.string.confirm_sent) palette.accent else palette.danger,
                modifier = Modifier.height(18.dp),
            )
            Spacer(Modifier.height(16.dp))
            PillButton(stringResource(R.string.continue_label), palette.accent, enabled = !busy, onClick = onContinue, modifier = Modifier, compact = true)
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onResend, enabled = !busy) { Text(stringResource(R.string.send_again)) }
            TextButton(onClick = { signingOut = true }, enabled = !busy) { Text(stringResource(R.string.sign_out), color = palette.muted) }
        }
    }
    if (signingOut) {
        ConfirmSignOut(
            onSignOut = {
                signingOut = false
                onSignOut()
            },
            onCancel = { signingOut = false },
        )
    }
}

@Composable
private fun ResetDialog(initial: String, busy: Boolean, note: Int?, onSend: (String) -> Unit, onClose: () -> Unit) {
    var email by remember { mutableStateOf(initial) }
    val sent = note == R.string.reset_sent
    FamiroDialog(
        onDismiss = onClose,
        title = stringResource(R.string.reset_title),
        buttons = {
            TextButton(onClick = onClose) { Text(stringResource(if (sent) R.string.ok else R.string.cancel)) }
            if (!sent) {
                TextButton(onClick = { onSend(email) }, enabled = email.isNotBlank() && !busy) { Text(stringResource(R.string.send)) }
            }
        },
    ) {
        Column {
            EmailField(email, Modifier.fillMaxWidth()) { email = it }
            ErrorLine(note, ok = sent)
        }
    }
}

@Composable
private fun Consent(agreed: Boolean, visible: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (visible) 1f else 0f)
            .toggleable(value = agreed, enabled = visible && enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = agreed,
            onCheckedChange = null,
            enabled = visible && enabled,
            colors = CheckboxDefaults.colors(checkedColor = palette.accent),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            legalLinks(R.string.agree_terms, palette.accent, linked = visible),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = palette.muted,
        )
    }
}

@Composable
private fun EntrySwitch(selected: Entry, enabled: Boolean, onSelect: (Entry) -> Unit) {
    val palette = LocalPalette.current
    val track = RoundedCornerShape(24.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f), track)
            .padding(4.dp),
    ) {
        Entry.entries.forEach { entry ->
            val on = entry == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (on) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .selectable(selected = on, enabled = enabled, role = Role.Tab) { onSelect(entry) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(entry.label),
                    fontSize = 15.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (on) MaterialTheme.colorScheme.onSurface else palette.muted,
                )
            }
        }
    }
}

@Composable
private fun EmailField(value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier,
    )
}

@Composable
fun HubHome(
    checks: Checks,
    door: DoorView,
    deviceCount: Int,
    devices: DevicesPanel?,
    onDevices: () -> Unit,
    email: String,
    onAccount: () -> Unit,
    onAccessibility: () -> Unit,
    onBattery: () -> Unit,
    onScreenLock: () -> Unit,
    paid: Boolean,
    until: String?,
    update: String?,
    onUpdate: () -> Unit,
) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.app_name))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(8.dp))
            DoorStrip(door)
            Spacer(Modifier.height(16.dp))
            DevicesCard(deviceCount, checks.ready, devices, onToggle = onDevices)
            SectionTitle(stringResource(R.string.status))
            HubCard {
                StatusRow(R.string.myentrance, stringResource(R.string.myentrance_hint), checks.myEntrance, null)
                RowDivider()
                StatusRow(R.string.accessibility, stringResource(R.string.accessibility_hint), checks.accessibility, onAccessibility)
                RowDivider()
                StatusRow(R.string.battery, stringResource(R.string.battery_hint), checks.battery, onBattery)
                RowDivider()
                StatusRow(R.string.screen_lock, stringResource(R.string.screen_lock_hint), checks.screenLock, onScreenLock)
                RowDivider()
                StatusRow(
                    R.string.relay,
                    stringResource(if (checks.accessibility) R.string.relay_hint else R.string.relay_needs_accessibility),
                    checks.relay,
                    null,
                )
                RowDivider()
                val free = until?.takeIf { paid }
                StatusRow(
                    R.string.activation,
                    when {
                        free != null -> stringResource(R.string.free_until, FreePeriod.display(free))
                        paid -> stringResource(R.string.active)
                        else -> stringResource(R.string.paid_hint)
                    },
                    paid,
                    null,
                    optional = true,
                    hintColor = free?.let { if (FreePeriod.endingSoon(it, LocalDate.now(ZoneOffset.UTC))) palette.ending else palette.free },
                )

            }
            Spacer(Modifier.height(16.dp))
            HubCard {
                if (update != null) {
                    LinkRow(UiR.drawable.ic_refresh, stringResource(R.string.update_to, update), palette.accent, onUpdate)
                    RowDivider()
                }
                LinkRow(UiR.drawable.ic_person, stringResource(R.string.account_payment), palette.accent, onAccount, detail = email)
            }
            Text(
                BuildConfig.VERSION_NAME,
                fontSize = 13.sp,
                color = palette.muted,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 24.dp),
            )
        }
    }
}

@Composable
internal fun LinkRow(
    icon: Int,
    text: String,
    tint: Color,
    onClick: () -> Unit,
    detail: String? = null,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (detail == null) 20.dp else 16.dp)
            .height(if (detail == null) 56.dp else 72.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (detail == null) {
            Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        } else {
            IconBadge(icon, tint, 40.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text,
                fontSize = if (detail == null) 16.sp else 17.sp,
                fontWeight = if (detail == null) FontWeight.Normal else FontWeight.SemiBold,
                color = textColor,
            )
            if (detail != null) Text(detail, fontSize = 13.sp, color = LocalPalette.current.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(painterResource(UiR.drawable.ic_chevron), contentDescription = null, tint = LocalPalette.current.muted, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = LocalPalette.current.muted,
        modifier = Modifier.padding(start = 40.dp, top = 28.dp, bottom = 8.dp),
    )
}

@Composable
internal fun RowDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = LocalPalette.current.muted.copy(alpha = 0.15f))
}

@Composable
private fun StatusRow(label: Int, hint: String, ok: Boolean, onFix: (() -> Unit)?, optional: Boolean = false, hintColor: Color? = null) {
    val palette = LocalPalette.current
    val actionable = !ok && onFix != null
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable(enabled = actionable) { onFix?.invoke() }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(
                when {
                    ok -> UiR.drawable.ic_check
                    optional -> UiR.drawable.ic_lock
                    else -> UiR.drawable.ic_alert
                },
            ),
            contentDescription = null,
            tint = when {
                ok -> palette.locked
                optional -> palette.muted
                else -> palette.unlocked
            },
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            Text(hint, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = hintColor ?: palette.muted)
        }
        if (actionable) {
            Spacer(Modifier.width(6.dp))
            Icon(painterResource(UiR.drawable.ic_chevron), contentDescription = null, tint = palette.muted, modifier = Modifier.size(22.dp))
        }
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
    HubCard {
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

class DevicesPanel(
    val devices: List<PairedClient>,
    val canAdd: Boolean,
    val onAdd: () -> Unit,
    val onRename: (PairedClient) -> Unit,
    val onRemove: (PairedClient) -> Unit,
)

@Composable
private fun DevicesCard(count: Int, ready: Boolean, panel: DevicesPanel?, onToggle: () -> Unit) {
    val palette = LocalPalette.current
    HubCard {
        Row(
            Modifier
                .fillMaxWidth()
                .height(72.dp)
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(UiR.drawable.ic_phone, palette.accent, 40.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.devices), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(pluralStringResource(R.plurals.paired_count, count, count), fontSize = 13.sp, color = palette.muted)
            }
            when {
                panel != null -> Chevron(-90f)
                count == 0 -> IconBadge(UiR.drawable.ic_add, if (ready) palette.accent else palette.muted, 40.dp)
                else -> {
                    Icon(painterResource(UiR.drawable.ic_lock), contentDescription = null, tint = palette.muted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Chevron(90f)
                }
            }
        }
        if (panel != null) DeviceList(panel)
    }
}

@Composable
private fun Chevron(degrees: Float) {
    Icon(
        painterResource(UiR.drawable.ic_chevron),
        contentDescription = null,
        tint = LocalPalette.current.muted,
        modifier = Modifier.size(24.dp).rotate(degrees),
    )
}

@Composable
private fun DeviceList(panel: DevicesPanel) {
    val palette = LocalPalette.current
    RowDivider()
    Text(
        stringResource(R.string.devices_help),
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = palette.muted,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
    )
    panel.devices.forEach { device ->
        RowDivider()
        PhoneRow(device, panel.onRename, panel.onRemove)
    }
    RowDivider()
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(enabled = panel.canAdd, onClick = panel.onAdd)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = if (panel.canAdd) palette.accent else palette.muted
        Icon(painterResource(UiR.drawable.ic_add), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Text(stringResource(R.string.add_device), fontSize = 17.sp, fontWeight = FontWeight.Medium, color = tint)
            if (!panel.canAdd) Text(stringResource(R.string.add_blocked), fontSize = 13.sp, lineHeight = 18.sp, color = palette.unlocked)
        }
    }
}

@Composable
fun QrDialog(qr: Bitmap, code: String, onCancel: () -> Unit) {
    FamiroDialog(
        onDismiss = onCancel,
        buttons = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(R.string.pair_help),
                fontSize = 15.sp,
                lineHeight = 21.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(12.dp))
            Surface(shape = RoundedCornerShape(12.dp), color = Color.White) {
                Image(qr.asImageBitmap(), contentDescription = null, modifier = Modifier.size(224.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                code,
                fontSize = 24.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun PhoneRow(phone: PairedClient, onRename: (PairedClient) -> Unit, onRemove: (PairedClient) -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clickable { onRename(phone) }
            .padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(UiR.drawable.ic_phone), contentDescription = null, tint = palette.accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(phone.name, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
            Text(usage(phone), fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = palette.muted)
        }
        IconButton(onClick = { onRemove(phone) }) {
            Icon(painterResource(UiR.drawable.ic_delete), contentDescription = stringResource(R.string.remove), tint = palette.muted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun usage(phone: PairedClient): String {
    val context = LocalContext.current
    fun time(ms: Long) = DateUtils.formatDateTime(context, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
    val used = phone.lastUsedAt?.let { stringResource(R.string.device_used, time(it)) }
    val added = phone.addedAt?.let { stringResource(R.string.device_added, time(it)) } ?: return used.orEmpty()
    return "$added\n${used ?: stringResource(R.string.device_unused)}"
}

private val CardShape = RoundedCornerShape(24.dp)

@Composable
internal fun HubCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .clip(CardShape)
            .then(modifier),
    ) { Column { content() } }
}

@Composable
internal fun IconBadge(icon: Int, color: Color, size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier
            .size(size)
            .background(color.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(size * 0.5f))
    }
}

enum class PasswordMode { ENTER, CHANGE }

@Composable
fun PasswordDialog(
    mode: PasswordMode,
    error: Int?,
    busy: Boolean,
    onSubmit: (current: String, new: String, repeat: String) -> Unit,
    onForgot: () -> Unit,
    onDismiss: () -> Unit,
) {
    var current by remember(mode) { mutableStateOf("") }
    var fresh by remember(mode) { mutableStateOf("") }
    var repeat by remember(mode) { mutableStateOf("") }
    FamiroDialog(
        onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onForgot) { Text(stringResource(R.string.forgot), color = LocalPalette.current.muted) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            val filled = current.isNotEmpty() && (mode == PasswordMode.ENTER || fresh.isNotEmpty())
            TextButton(onClick = { onSubmit(current, fresh, repeat) }, enabled = filled && !busy) {
                Box(contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.ok), modifier = Modifier.alpha(if (busy) 0f else 1f))
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
        },
    ) {
        Column {
            PasswordField(current, if (mode == PasswordMode.CHANGE) R.string.current_password else R.string.password) { current = it }
            if (mode == PasswordMode.CHANGE) {
                Spacer(Modifier.height(8.dp))
                PasswordField(fresh, R.string.new_password) { fresh = it }
                Spacer(Modifier.height(8.dp))
                PasswordField(repeat, R.string.repeat_password) { repeat = it }
            }
            ErrorLine(error, ok = error == R.string.reset_sent)
        }
    }
}

@Composable
fun NameDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember(initial) { mutableStateOf(initial) }
    FamiroDialog(
        onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
    ) {
        NameField(name) { name = it }
    }
}

@Composable
fun ConfirmRemove(name: String, onRemove: () -> Unit, onCancel: () -> Unit) {
    FamiroDialog(
        onDismiss = onCancel,
        title = stringResource(R.string.confirm_remove, name),
        buttons = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.remove), color = LocalPalette.current.danger) }
        },
    )
}

@Composable
fun ConfirmSignOut(onSignOut: () -> Unit, onCancel: () -> Unit) {
    FamiroDialog(
        onDismiss = onCancel,
        title = stringResource(R.string.confirm_sign_out),
        buttons = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = onSignOut) { Text(stringResource(R.string.sign_out), color = LocalPalette.current.danger) }
        },
    )
}

@Composable
fun ConfirmPairing(suggested: String, onAdd: (String) -> Unit, onCancel: () -> Unit) {
    var name by remember(suggested) { mutableStateOf(suggested.take(NAME_MAX)) }
    FamiroDialog(
        onDismiss = {},
        title = stringResource(R.string.confirm_add),
        buttons = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = { onAdd(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.add)) }
        },
    ) {
        NameField(name) { name = it }
    }
}

@Composable
private fun NameField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(NAME_MAX)) },
        label = { Text(stringResource(R.string.name)) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
    )
}

@Composable
internal fun PasswordField(value: String, label: Int, modifier: Modifier = Modifier, onDone: (() -> Unit)? = null, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = if (onDone == null) ImeAction.Default else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = onDone?.let { { it() } }),
        modifier = modifier,
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    painterResource(if (visible) UiR.drawable.ic_visibility_off else UiR.drawable.ic_visibility),
                    contentDescription = null,
                    tint = LocalPalette.current.muted,
                )
            }
        },
        shape = RoundedCornerShape(14.dp),
    )
}

@Composable
internal fun ErrorLine(error: Int?, ok: Boolean = false) {
    ErrorText(error?.let { stringResource(it) } ?: "", color = if (ok) LocalPalette.current.accent else LocalPalette.current.danger)
}

@Composable
private fun ErrorText(text: String, modifier: Modifier = Modifier.padding(top = 4.dp, start = 4.dp), color: Color = LocalPalette.current.danger) {
    Text(
        text = text,
        color = color,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        modifier = modifier.height(16.dp),
    )
}

private const val NAME_MAX = 40

private fun errorText(code: String): Int = when (code) {
    ErrorCode.NOT_SYNCED -> R.string.error_not_synced
    ErrorCode.APP_UNAVAILABLE -> R.string.error_app
    else -> R.string.error_other
}
