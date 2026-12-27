package app.tibyan

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.tibyan.ui.AppViewModel
import app.tibyan.ui.screens.*
import app.tibyan.ui.theme.Gold
import app.tibyan.ui.theme.TibyanTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val appVm: AppViewModel by viewModels()
    private val locked = mutableStateOf(true)
    private var backgroundedAt = 0L
    private val sharedText = mutableStateOf<String?>(null)

    private val smsPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    /** A newer release that must be installed before the app can be used (checked on every return to the app). */
    private val mustUpdateState = mutableStateOf<app.tibyan.update.UpdateInfo?>(null)

    override fun onResume() {
        super.onResume()
        mustUpdateState.value = app.tibyan.update.Updates.pending(this)
        lifecycleScope.launch { app.tibyan.update.Updates.check(this@MainActivity)?.let { mustUpdateState.value = it } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Hide content in Recents by default; FLAG_SECURE (no screenshots) follows the user's setting below.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        handleShare(intent)
        lifecycleScope.launch {
            val st = appVm.settingsRepo.current()
            if (st.onboardingDone && st.analyzedVersion < BuildConfig.VERSION_CODE) app.tibyan.work.Work.reanalyze(this@MainActivity)
            else app.tibyan.work.Work.processNow(this@MainActivity)
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { backgroundedAt = SystemClock.elapsedRealtime() }
            override fun onStart(owner: LifecycleOwner) {
                val s = appVm.settings.value ?: return
                if (s.biometricLock && backgroundedAt > 0 && SystemClock.elapsedRealtime() - backgroundedAt >= s.autoLockSeconds * 1000L) locked.value = true
            }
        })

        setContent {
            val mustUpdate by mustUpdateState
            val s by appVm.settings.collectAsStateWithLifecycle()
            val settings = s ?: return@setContent
            LaunchedEffect(settings.blockScreenshots) {
                if (settings.blockScreenshots) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            TibyanTheme(settings.darkMode, settings.hideAmounts) {
                val isLocked by locked
                when {
                    mustUpdate != null -> app.tibyan.update.UpdateRequiredScreen(mustUpdate!!)
                    !settings.onboardingDone -> OnboardingScreen(requestPermissions = ::requestSms, onDone = { locked.value = false })
                    settings.biometricLock && isLocked -> {
                        LaunchedEffect(Unit) { authenticate() }
                        LockScreen(::authenticate)
                    }
                    else -> {
                        if (!settings.biometricLock) locked.value = false
                        // After an update: what's new, once per version (all missed versions together).
                        var news by remember { mutableStateOf(app.tibyan.ui.screens.ReleaseNotes.unseen(this@MainActivity, true)) }
                        if (news.isNotEmpty()) app.tibyan.ui.screens.WhatsNewDialog(news) {
                            app.tibyan.ui.screens.ReleaseNotes.markSeen(this@MainActivity); news = emptyList()
                        }
                        AppNav(onToggleHide = { appVm.toggleHide() }, requestSms = ::requestSms, shared = sharedText.value, consumeShared = { sharedText.value = null }, onWiped = { finishAffinity(); android.os.Process.killProcess(android.os.Process.myPid()) })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action == app.tibyan.widget.BudgetWidget.ACTION_QUICK_ADD) app.tibyan.ui.screens.QuickLaunch.pending.value =
            runCatching { app.tibyan.ui.screens.QuickKind.valueOf(intent.getStringExtra(app.tibyan.widget.BudgetWidget.EXTRA_KIND) ?: "") }
                .getOrDefault(app.tibyan.ui.screens.QuickKind.EXPENSE)
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            sharedText.value = intent.getStringExtra(Intent.EXTRA_TEXT)
        }
    }

    private fun requestSms() {
        val perms = mutableListOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        smsPermission.launch(perms.toTypedArray())
    }

    private fun authenticate() {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { locked.value = false }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("فتح تِبيان")
            .setSubtitle("بالبصمة أو رمز الجهاز")
            .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(info)
    }
}

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val tabs = listOf(
    Tab("home", "الرئيسية", Icons.Filled.Home),
    Tab("transactions", "العمليات", Icons.Filled.ReceiptLong),
    Tab("cards", "التحليلات", Icons.Filled.PieChart),
    Tab("planning", "الميزانيات", Icons.Filled.AccountBalanceWallet),
    Tab("more", "المزيد", Icons.Filled.Menu),
)

/** Which tab a screen belongs to, so the bar keeps showing where the user is. */
private fun tabOf(route: String?): String? = when {
    route == null -> null
    tabs.any { it.route == route } -> route
    route == "search" || route == "review" || route.startsWith("tx/") -> "transactions"
    route == "installments" -> "planning"
    else -> "more"
}

@Composable
private fun AppNav(onToggleHide: () -> Unit, requestSms: () -> Unit, shared: String?, consumeShared: () -> Unit, onWiped: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    val go: (String) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
    val back: () -> Unit = { nav.popBackStack() }

    LaunchedEffect(shared) { if (shared != null) go("paste") }

    Scaffold(
        bottomBar = {
            // Visible on every screen (except first-run setup) so the user can always jump between sections.
            if (current != null && current != "onboarding") {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    val active = tabOf(current)
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = active == t.route,
                            onClick = {
                                // Home is the start destination: go back to it instead of re-navigating (which could be a no-op).
                                if (t.route == "home") { if (!nav.popBackStack("home", inclusive = false)) nav.navigate("home") }
                                else nav.navigate(t.route) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true }
                            },
                            icon = { Icon(t.icon, t.label) },
                            label = { Text(t.label, style = MaterialTheme.typography.labelMedium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                        )
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad)) {
            composable("home") { HomeScreen(go, onToggleHide) }
            composable("transactions") { TransactionsScreen(go) }
            composable("search") { TransactionsScreen(go, focusSearch = true, onBack = back) }
            composable("review") { TransactionsScreen(go, reviewOnly = true, onBack = back) }
            composable("assistant") { AssistantScreen(back) }
            composable("more") { app.tibyan.ui.screens.MoreScreen(go) }
            composable("planning") { PlanningScreen(go) }
            composable("accounts") { AccountsScreen(go, back) }
            composable("tx/{id}", listOf(navArgument("id") { type = NavType.LongType })) { TxDetailScreen(back) }
            composable("account/{id}", listOf(navArgument("id") { type = NavType.LongType })) { AccountDetailScreen(it.arguments!!.getLong("id"), go, back) }
            composable("settings") { SettingsScreen(go, back, onWiped) }
            composable("import") { ImportScreen(back, requestSms) }
            composable("paste") {
                val initial = remember { shared ?: "" }
                LaunchedEffect(Unit) { consumeShared() }
                PasteScreen(back, initial)
            }
            composable("rules") { RulesScreen(back) }
            composable("categories") { CategoriesScreen(back) }
            composable("memory") { MemoryScreen(back) }
            composable("ai") { AiCenterScreen(back) }
            composable("about") { AboutScreen(back) }
            composable("cards") { CardsScreen(go, null) }
            composable("installments") { app.tibyan.ui.screens.InstallmentsScreen(back) }
        }
    }
}
