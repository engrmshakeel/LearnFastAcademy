package site.learnfastacademy.app.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.repository.AuthRepository
import site.learnfastacademy.app.domain.model.User
import javax.inject.Inject

@HiltViewModel
class ForcePasswordViewModel @Inject constructor(private val auth: AuthRepository) : ViewModel() {
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    fun save(pw: String) = viewModelScope.launch {
        busy = true; error = null
        when (val r = auth.setOwnPassword(pw)) {
            is Outcome.Success -> Unit // the session updates and the app opens
            is Outcome.Failure -> error = r.error.message
        }
        busy = false
    }
    fun signOut() = viewModelScope.launch { auth.logout() }
}

/**
 * v2.1: a student whose account (or password reset) came from the academy signed in with a temporary password.
 * They choose their own password before anything else; the server refuses other requests until then.
 */
@Composable
fun ForcePasswordScreen(user: User, vm: ForcePasswordViewModel = hiltViewModel()) {
    var pw by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val mismatch = again.isNotEmpty() && pw != again
    Box(Modifier.fillMaxSize().systemBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Choose your own password", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text("Assalam-o-Alaikum ${user.name}! You signed in with a temporary password from the academy. Please choose your own password to continue." +
                (user.username?.let { "\nYour username is $it." } ?: ""), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(pw, { pw = it }, label = { Text("New password (at least 8 characters)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(again, { again = it }, label = { Text("Type it again") }, singleLine = true, isError = mismatch,
                supportingText = { if (mismatch) Text("The two passwords are different.") },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button({ vm.save(pw) }, enabled = !vm.busy && pw.length >= 8 && pw == again, modifier = Modifier.fillMaxWidth()) {
                if (vm.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Save and continue")
            }
            TextButton(vm::signOut) { Text("Sign out") }
        }
    }
}
