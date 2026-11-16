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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import famiro.ui.FamiroDialog
import famiro.ui.LocalPalette
import famiro.ui.PillButton
import famiro.ui.R as UiR
import famiro.ui.TopBar

class PurchaseActions(
    val onBuy: () -> Unit,
    val onBack: () -> Unit,
)

class AccountActions(
    val onChangePassword: () -> Unit,
    val onSignOut: () -> Unit,
    val onDelete: (String) -> Unit,
    val onBack: () -> Unit,
)

@Composable
fun ActivationCard(paid: Boolean, ready: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    HubCard(Modifier.clickable(enabled = ready, onClick = onClick)) {
        Row(Modifier.padding(horizontal = 20.dp).height(68.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(if (paid) UiR.drawable.ic_check else UiR.drawable.ic_lock),
                contentDescription = null,
                tint = if (paid && ready) palette.locked else palette.muted,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.activation),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (ready) MaterialTheme.colorScheme.onSurface else palette.muted,
                )
                Text(
                    stringResource(
                        when {
                            !ready -> R.string.add_blocked
                            paid -> R.string.active
                            else -> R.string.not_active
                        },
                    ),
                    fontSize = 13.sp,
                    color = if (ready) palette.muted else palette.unlocked,
                )
            }
            Icon(
                painterResource(UiR.drawable.ic_chevron),
                contentDescription = null,
                tint = palette.muted.copy(alpha = if (ready) 1f else 0.4f),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
fun PurchaseScreen(activation: Activation, busy: Boolean, error: Int?, actions: PurchaseActions) {
    val palette = LocalPalette.current
    val paid = activation.paid
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.activation), onBack = actions.onBack)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                IconBadge(if (paid) UiR.drawable.ic_check else UiR.drawable.ic_lock, if (paid) palette.locked else palette.accent, 72.dp)
                Spacer(Modifier.height(20.dp))
                Text(
                    stringResource(if (paid) R.string.active else R.string.price),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (!paid) {
                    ErrorLine(error)
                    Spacer(Modifier.height(24.dp))
                    PillButton(stringResource(R.string.buy), palette.accent, enabled = !busy && !activation.busy, onClick = actions.onBuy, modifier = Modifier)
                }
            }
        }
    }
}

@Composable
fun AccountScreen(account: AccountState, busy: Boolean, error: Int?, actions: AccountActions) {
    val palette = LocalPalette.current
    var deleting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.account), onBack = actions.onBack)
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
            HubCard {
                LinkRow(UiR.drawable.ic_key, stringResource(R.string.change_password), palette.muted, actions.onChangePassword, enabled = !busy)
                RowDivider()
                LinkRow(UiR.drawable.ic_logout, stringResource(R.string.sign_out), palette.muted, actions.onSignOut, enabled = !busy)
            }
            Spacer(Modifier.height(16.dp))
            HubCard {
                LinkRow(UiR.drawable.ic_delete, stringResource(R.string.delete_account), palette.danger, { deleting = true }, textColor = palette.danger, enabled = !busy)
            }
            Box(Modifier.padding(horizontal = 40.dp, vertical = 8.dp)) { ErrorLine(error) }
        }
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
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            shape = RoundedCornerShape(14.dp),
        )
    }
}
