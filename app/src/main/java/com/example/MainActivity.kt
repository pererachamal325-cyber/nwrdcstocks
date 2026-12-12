package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.BulkHandlingRepository
import com.example.data.ThemePreferences
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOut
import com.example.ui.screens.MainWorkspaceScreen
import com.example.ui.theme.BulkHandlingTheme
import com.example.ui.viewmodel.BulkHandlingViewModel
import com.example.ui.viewmodel.WorkspaceLobbyViewModel
import com.example.ui.workspace.WorkspaceSetupScreen
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BulkHandlingRoot()
        }
    }
}

@Composable
fun BulkHandlingRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themePrefs = remember(context) { ThemePreferences(context.applicationContext) }
    val savedDarkMode by themePrefs.isDarkMode.collectAsStateWithLifecycle(initialValue = null)
    val systemDark = isSystemInDarkTheme()
    val isDarkTheme = savedDarkMode ?: systemDark

    val onToggleTheme: () -> Unit = {
        scope.launch {
            themePrefs.setDarkMode(!isDarkTheme)
        }
    }

    BulkHandlingTheme(darkTheme = isDarkTheme) {
        AppNavigation(
            themePrefs = themePrefs,
            isDarkTheme = isDarkTheme,
            onToggleTheme = onToggleTheme
        )
    }
}

@Composable
fun AppNavigation(
    themePrefs: ThemePreferences,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    auth: FirebaseAuth = Firebase.auth
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf(auth.currentUser) }
    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            isDarkTheme = isDarkTheme,
            onToggleTheme = onToggleTheme,
            onAuthSuccess = { currentUser = auth.currentUser }
        )
    } else {
        val uid = user.uid
        val email = user.email
        val displayName = user.displayName.orEmpty()
        val savedWorkspaceId by themePrefs.savedWorkspaceId.collectAsStateWithLifecycle(initialValue = null)

        key(uid) {
            val selectedWorkspaceId = savedWorkspaceId
            val handleSignOut: () -> Unit = {
                scope.launch {
                    themePrefs.setActiveWorkspaceId(null)
                    signOut(credentialManager, scope)
                }
            }

            if (selectedWorkspaceId.isNullOrBlank()) {
                val lobbyVm: WorkspaceLobbyViewModel = viewModel(
                    key = "lobby_$uid",
                    factory = viewModelFactory {
                        initializer {
                            val app = checkNotNull(this[APPLICATION_KEY])
                            val dbId = app.getString(R.string.firestore_database_id)
                            val db = FirebaseFirestore.getInstance(dbId)
                            WorkspaceLobbyViewModel(BulkHandlingRepository(db), uid, email)
                        }
                    }
                )
                WorkspaceSetupScreen(
                    viewModel = lobbyVm,
                    userDisplayName = displayName,
                    userEmail = email.orEmpty(),
                    currentUserId = uid,
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = onToggleTheme,
                    onWorkspaceSelected = { wsId ->
                        scope.launch { themePrefs.setActiveWorkspaceId(wsId) }
                    },
                    onSignOut = handleSignOut
                )
            } else {
                val mainVm: BulkHandlingViewModel = viewModel(
                    key = "ws_${uid}_$selectedWorkspaceId",
                    factory = viewModelFactory {
                        initializer {
                            val app = checkNotNull(this[APPLICATION_KEY])
                            val dbId = app.getString(R.string.firestore_database_id)
                            val db = FirebaseFirestore.getInstance(dbId)
                            BulkHandlingViewModel(BulkHandlingRepository(db), selectedWorkspaceId, uid, email)
                        }
                    }
                )
                MainWorkspaceScreen(
                    viewModel = mainVm,
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = onToggleTheme,
                    onSwitchWorkspace = {
                        scope.launch { themePrefs.setActiveWorkspaceId(null) }
                    },
                    onSignOut = handleSignOut
                )
            }
        }
    }
}
