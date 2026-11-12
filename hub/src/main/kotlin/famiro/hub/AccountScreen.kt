package famiro.hub

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import famiro.ui.FamiroDialog
import famiro.ui.LocalPalette
import famiro.ui.PillButton
import famiro.ui.TopBar
import famiro.ui.R as UiR

class AccountActions(
    val onCreate: (String, String) -> Unit,
    val onSignIn: (String, String) -> Unit,
    val onForgot: (String) -> Unit,
    val onResend: () -> Unit,
    val onBuy: () -> Unit,
    val onSignOut: () -> Unit,
    val onDelete: (String) -> Unit,
    val onBack: () -> Unit,
)

@Composable
fun ActivationCard(paid: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    HubCard(Modifier.clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 20.dp).height(68.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(if (paid) UiR.drawable.ic_check else UiR.drawable.ic_lock),
                contentDescription = null,
                tint = if (paid) palette.locked else palette.muted,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.activation), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(if (paid) R.string.active else R.string.not_active), fontSize = 13.sp, color = palette.muted)
            }
            Icon(painterResource(UiR.drawable.ic_chevron), contentDescription = null, tint = palette.muted, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
fun AccountScreen(account: AccountState, activation: Activation, busy: Boolean, error: Int?, actions: AccountActions) {
    val palette = LocalPalette.current
    var deleting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.activation), onBack = actions.onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 32.dp)) {
            Spacer(Modifier.height(8.dp))
            val email = account.email
            when {
                email == null -> SignInForm(busy, actions)
                else -> {
                    Text(email, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(
                            when {
                                activation.paid -> R.string.active
                                !account.verified -> R.string.verify_email
                                else -> R.string.price
                            },
                        ),
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        color = if (activation.paid) palette.locked else palette.muted,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(error?.let { stringResource(it) } ?: "", color = palette.danger, fontSize = 13.sp, modifier = Modifier.height(18.dp))
            if (email != null) {
                Spacer(Modifier.height(16.dp))
                if (!account.verified) {
                    TextButton(onClick = actions.onResend, enabled = !busy) { Text(stringResource(R.string.resend)) }
                }
                TextButton(onClick = actions.onSignOut, enabled = !busy) { Text(stringResource(R.string.sign_out)) }
                TextButton(onClick = { deleting = true }, enabled = !busy) { Text(stringResource(R.string.delete_account), color = palette.danger) }
            }
        }
        if (account.email != null && account.verified && !activation.paid) {
            PillButton(stringResource(R.string.buy), palette.accent, enabled = !busy && !activation.busy, onClick = actions.onBuy)
            Spacer(Modifier.height(32.dp))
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
private fun SignInForm(busy: Boolean, actions: AccountActions) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Text(stringResource(R.string.sign_in_note), fontSize = 15.sp, lineHeight = 21.sp, color = LocalPalette.current.muted)
    Spacer(Modifier.height(16.dp))
    OutlinedTextField(
        value = email,
        onValueChange = { email = it },
        label = { Text(stringResource(R.string.email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = { Text(stringResource(R.string.account_password)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(12.dp))
    val ready = email.isNotBlank() && password.isNotEmpty() && !busy
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { actions.onForgot(email) }, enabled = email.isNotBlank() && !busy) { Text(stringResource(R.string.forgot)) }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { actions.onCreate(email, password) }, enabled = ready) { Text(stringResource(R.string.create_account)) }
        TextButton(onClick = { actions.onSignIn(email, password) }, enabled = ready) { Text(stringResource(R.string.sign_in)) }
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
            label = { Text(stringResource(R.string.account_password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            shape = RoundedCornerShape(14.dp),
        )
    }
}
