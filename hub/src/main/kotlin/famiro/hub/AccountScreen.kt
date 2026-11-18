package famiro.hub

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import famiro.ui.FamiroDialog
import famiro.ui.LocalPalette
import famiro.ui.PillButton
import famiro.ui.R as UiR
import famiro.ui.TopBar

class AccountActions(
    val onBuy: () -> Unit,
    val onChangePassword: () -> Unit,
    val onSignOut: () -> Unit,
    val onDelete: (String) -> Unit,
    val onBack: () -> Unit,
)

@Composable
fun AccountScreen(account: AccountState, activation: Activation, ready: Boolean, busy: Boolean, error: Int?, actions: AccountActions) {
    val palette = LocalPalette.current
    var deleting by remember { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.account_payment), onBack = actions.onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(8.dp))
            HubCard {
                Row(Modifier.padding(horizontal = 20.dp).height(68.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(UiR.drawable.ic_person), contentDescription = null, tint = palette.muted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(
                        account.email.orEmpty(),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            PaymentCard(activation, ready, busy, actions.onBuy)
            Spacer(Modifier.height(16.dp))
            HubCard {
                LinkRow(UiR.drawable.ic_key, stringResource(R.string.change_password), palette.muted, actions.onChangePassword, enabled = !busy)
                RowDivider()
                LinkRow(UiR.drawable.ic_logout, stringResource(R.string.sign_out), palette.muted, { signingOut = true }, enabled = !busy)
            }
            Spacer(Modifier.height(16.dp))
            HubCard {
                LinkRow(UiR.drawable.ic_delete, stringResource(R.string.delete_account), palette.danger, { deleting = true }, textColor = palette.danger, enabled = !busy)
            }
            Box(Modifier.padding(horizontal = 40.dp, vertical = 8.dp)) { ErrorLine(error) }
            Text(
                legalLinks(R.string.legal_links, palette.muted),
                fontSize = 13.sp,
                color = palette.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            )
        }
    }
    if (signingOut) {
        ConfirmSignOut(
            onSignOut = {
                signingOut = false
                actions.onSignOut()
            },
            onCancel = { signingOut = false },
        )
    }
    if (deleting) {
        DeleteDialog(
            onDelete = {
                deleting = false
                actions.onDelete(it)
            },
            onCancel = { deleting = false },
        )
    }
}

@Composable
private fun PaymentCard(activation: Activation, ready: Boolean, busy: Boolean, onBuy: () -> Unit) {
    val palette = LocalPalette.current
    val paid = activation.paid
    HubCard {
        Row(Modifier.padding(horizontal = 20.dp).height(68.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(if (paid) UiR.drawable.ic_check else UiR.drawable.ic_lock),
                contentDescription = null,
                tint = if (paid) palette.locked else palette.muted,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(stringResource(R.string.activation), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(if (paid) R.string.active else R.string.price), fontSize = 13.sp, color = palette.muted)
            }
        }
        if (!paid) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
                if (!ready) {
                    Text(stringResource(R.string.buy_advice), fontSize = 13.sp, lineHeight = 18.sp, color = palette.unlocked)
                    Spacer(Modifier.height(12.dp))
                }
                PillButton(stringResource(R.string.buy), palette.accent, enabled = !busy && !activation.busy, onClick = onBuy, modifier = Modifier, compact = true)
            }
        }
    }
}

@Composable
private fun DeleteDialog(onDelete: (String) -> Unit, onCancel: () -> Unit) {
    var password by remember { mutableStateOf("") }
    FamiroDialog(
        onDismiss = onCancel,
        title = stringResource(R.string.delete_account_confirm),
        buttons = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = { onDelete(password) }, enabled = password.isNotEmpty()) {
                Text(stringResource(R.string.delete_account), color = LocalPalette.current.danger)
            }
        },
    ) {
        PasswordField(password, R.string.password) { password = it }
    }
}
