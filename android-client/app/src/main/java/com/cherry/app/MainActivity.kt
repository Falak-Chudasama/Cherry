package com.cherry.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.cherry.app.data.SyncResult
import com.cherry.app.data.TaskUpdateResult
import com.cherry.app.data.local.PreferencesStore
import com.cherry.app.data.local.TaskEntity
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.HudFeedbackEvent
import com.cherry.app.domain.Tier
import com.cherry.app.media.TemperamentSfx
import com.cherry.app.media.UiSfx
import com.cherry.app.reminders.TaskAlarmStore
import com.cherry.app.ui.components.MorningSettlementCard
import com.cherry.app.ui.components.TemperamentHudOverlay
import com.cherry.app.ui.components.TierAvatar
import com.cherry.app.ui.components.tierGifRes
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cherry.app.ui.screens.JpViolationModal
import com.cherry.app.ui.screens.ProfileScreen
import com.cherry.app.ui.screens.QuarterScreen
import com.cherry.app.ui.screens.RemindersScreen
import com.cherry.app.ui.screens.SettingsModal
import com.cherry.app.ui.screens.TaskSheetModal
import com.cherry.app.ui.screens.TodayScreen
import com.cherry.app.ui.theme.CherryTheme
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette
import com.cherry.app.ui.theme.Newsreader
import com.cherry.app.ui.theme.tierPageTint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class MainTab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Rounded.CheckCircleOutline),
    QUARTER("Quarter", Icons.Rounded.CalendarViewWeek),
    REMINDERS("Reminders", Icons.Rounded.Alarm),
    PROFILE("Profile", Icons.Rounded.PersonOutline),
}

class MainActivity : FragmentActivity() {
    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* handled gracefully */ }

    private val isUnlocked = mutableStateOf(false)
    private val lockStatusText = mutableStateOf<String?>(null)
    private val needsBiometricEnroll = mutableStateOf(false)
    private val permanentLockoutFallback = mutableStateOf(false)
    private var isPromptShowing = false
    private var userDismissedPrompt = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val graph = (application as CherryApp).graph
        val initialNav = intent?.getStringExtra("navigate_to")

        setContent {
            val systemDark = isSystemInDarkTheme()
            val themeMode by graph.prefs.themeMode.collectAsState()
            val isDark = when (themeMode) {
                PreferencesStore.THEME_DARK -> true
                PreferencesStore.THEME_LIGHT -> false
                else -> systemDark
            }
            val unlocked by isUnlocked
            val statusMsg by lockStatusText
            val enrollRequired by needsBiometricEnroll
            val pinFallback by permanentLockoutFallback
            val lockoutUntilMs by graph.prefs.biometricLockoutUntilMs.collectAsState()

            CherryTheme(darkTheme = isDark) {
                if (unlocked) {
                    CherryMainShell(
                        graph = graph,
                        initialRoute = initialNav,
                    )
                } else {
                    CherryLockScreen(
                        statusMessage = statusMsg,
                        needsEnroll = enrollRequired,
                        lockoutUntilMs = lockoutUntilMs,
                        usePinFallback = pinFallback,
                        onLockoutExpired = {
                            graph.prefs.clearBiometricLockout()
                            lockStatusText.value = null
                            userDismissedPrompt = false
                            permanentLockoutFallback.value = false
                            requestFingerprintUnlock(force = true)
                        },
                        onUnlockClick = {
                            userDismissedPrompt = false
                            if (pinFallback) {
                                requestDeviceCredentialUnlock()
                            } else {
                                requestFingerprintUnlock(force = true)
                            }
                        },
                        onOpenEnroll = { openBiometricSettings() },
                        onExitClick = { finish() },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as CherryApp
        val graph = app.graph
        lifecycleScope.launch {
            graph.repository.purgeExpiredPeriodReminders()
            if (isUnlocked.value) {
                graph.repository.recordAppOpenToday(syncFirst = true)
            } else {
                app.triggerInstantSync(delayMs = 150L, isBackground = true)
            }
        }
        val remainingLock = graph.prefs.biometricLockoutUntilMs.value - System.currentTimeMillis()
        if (remainingLock <= 0L && graph.prefs.biometricLockoutUntilMs.value > 0L) {
            graph.prefs.clearBiometricLockout()
            lockStatusText.value = null
        }
        if (!isUnlocked.value && !userDismissedPrompt && remainingLock <= 0L) {
            window.decorView.post {
                if (!isUnlocked.value && !isPromptShowing && !userDismissedPrompt) {
                    requestFingerprintUnlock(force = false)
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        val app = application as CherryApp
        val lockedOut = app.graph.prefs.biometricLockoutUntilMs.value > System.currentTimeMillis()
        if (hasFocus && !isUnlocked.value && !isPromptShowing && !userDismissedPrompt && !lockedOut) {
            requestFingerprintUnlock(force = false)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            isUnlocked.value = false
            lockStatusText.value = null
            isPromptShowing = false
            userDismissedPrompt = false
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun openBiometricSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BIOMETRIC_STRONG)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
        runCatching { startActivity(intent) }
    }

    private fun requestDeviceCredentialUnlock() {
        if (isUnlocked.value || isPromptShowing) return
        val bm = BiometricManager.from(this)
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        } else {
            return
        }
        if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            lockStatusText.value = "Set up screen lock in Settings"
            return
        }
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isPromptShowing = false
                    userDismissedPrompt = false
                    permanentLockoutFallback.value = false
                    (application as CherryApp).graph.prefs.clearBiometricLockout()
                    lockStatusText.value = null
                    isUnlocked.value = true
                    requestNotificationPermissionIfNeeded()
                    lifecycleScope.launch {
                        (application as CherryApp).graph.repository.recordAppOpenToday(syncFirst = true)
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    isPromptShowing = false
                    userDismissedPrompt = true
                    lockStatusText.value = "Unlock required"
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Cherry")
            .setSubtitle("Use device PIN or pattern to unlock")
            .setAllowedAuthenticators(authenticators)
            .build()
        isPromptShowing = true
        runCatching { prompt.authenticate(info) }.onFailure { isPromptShowing = false }
    }

    private fun requestFingerprintUnlock(force: Boolean) {
        if (isUnlocked.value || isPromptShowing) return
        val app = application as CherryApp
        val prefs = app.graph.prefs
        val now = System.currentTimeMillis()
        if (prefs.biometricLockoutUntilMs.value > now) {
            return
        } else if (prefs.biometricLockoutUntilMs.value > 0L) {
            prefs.clearBiometricLockout()
        }

        val bm = BiometricManager.from(this)
        val authenticators = when {
            bm.canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS -> BIOMETRIC_STRONG
            bm.canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS -> BIOMETRIC_WEAK
            else -> {
                val strongState = bm.canAuthenticate(BIOMETRIC_STRONG)
                needsBiometricEnroll.value = strongState == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
                lockStatusText.value = if (needsBiometricEnroll.value) {
                    "Enroll a fingerprint in Settings to continue"
                } else {
                    "Biometric hardware unavailable"
                }
                return
            }
        }
        needsBiometricEnroll.value = false
        if (!force && lockStatusText.value != null) return

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isPromptShowing = false
                    userDismissedPrompt = false
                    permanentLockoutFallback.value = false
                    prefs.clearBiometricLockout()
                    lockStatusText.value = null
                    isUnlocked.value = true
                    requestNotificationPermissionIfNeeded()
                    lifecycleScope.launch {
                        app.graph.repository.recordAppOpenToday(syncFirst = true)
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    isPromptShowing = false
                    when (errorCode) {
                        BiometricPrompt.ERROR_LOCKOUT -> {
                            prefs.setBiometricLockoutUntil(System.currentTimeMillis() + 5 * 60_000L)
                            userDismissedPrompt = true
                            lockStatusText.value = null
                        }
                        BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> {
                            permanentLockoutFallback.value = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                            prefs.setBiometricLockoutUntil(System.currentTimeMillis() + 5 * 60_000L)
                            userDismissedPrompt = true
                            lockStatusText.value = null
                        }
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_USER_CANCELED -> {
                            userDismissedPrompt = true
                            lockStatusText.value = "Fingerprint required"
                        }
                        BiometricPrompt.ERROR_CANCELED -> Unit
                        else -> {
                            lockStatusText.value = errString.toString()
                        }
                    }
                }

                override fun onAuthenticationFailed() {
                    val lockoutUntil = prefs.recordBiometricFailure(maxAttempts = 5, lockoutMs = 5 * 60_000L)
                    if (lockoutUntil > 0L) {
                        isPromptShowing = false
                        userDismissedPrompt = true
                        lockStatusText.value = null
                    }
                }
            },
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Cherry")
            .setSubtitle("Touch fingerprint sensor to unlock")
            .setAllowedAuthenticators(authenticators)
            .setNegativeButtonText("Cancel")
            .build()

        isPromptShowing = true
        lockStatusText.value = null
        runCatching { prompt.authenticate(info) }.onFailure {
            isPromptShowing = false
        }
    }
}

@Composable
private fun CherryLockScreen(
    statusMessage: String?,
    needsEnroll: Boolean,
    lockoutUntilMs: Long,
    usePinFallback: Boolean,
    onLockoutExpired: () -> Unit,
    onUnlockClick: () -> Unit,
    onOpenEnroll: () -> Unit,
    onExitClick: () -> Unit,
) {
    val p = LocalCherryPalette.current
    // Light mode: full-bleed plain #FFD2D2 rose. Dark mode: clean neutral matte charcoal (#32322F, matches Cherry palette).
    val canvasBg = if (p.isDark) Color(0xFF32322F) else Color(0xFFFFD2D2)
    val wordmarkInk = if (p.isDark) Color(0xFFF4F3EF) else Color(0xFF1E1111)
    val subtleInk = if (p.isDark) Color(0xFFB3B0A8) else Color(0xFF6B3F3F)
    val fpTint = if (p.isDark) Color(0xFFFF5252) else Color(0xFFEF4444)
    val actionSurface = if (p.isDark) Color(0xFF222220) else Color(0x1A1E1111)
    val actionBorder = if (p.isDark) Color(0x26FFFFFF) else Color(0x261E1111)

    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    val remainingSec = ((lockoutUntilMs - nowMs) / 1000L).coerceAtLeast(0L)
    val isLockedOut = lockoutUntilMs > 0L && remainingSec > 0L

    LaunchedEffect(lockoutUntilMs) {
        if (lockoutUntilMs <= 0L) return@LaunchedEffect
        while (true) {
            val cur = System.currentTimeMillis()
            nowMs = cur
            if (cur >= lockoutUntilMs) {
                onLockoutExpired()
                break
            }
            delay(1000L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        // Center brand mark — real transparent cherry SVG directly on full-bleed canvas
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_cherry_logo),
                contentDescription = "Cherry",
                modifier = Modifier.size(92.dp),
                contentScale = ContentScale.Fit,
            )
            Text(
                text = "Cherry",
                fontFamily = Newsreader,
                fontSize = 35.sp,
                fontWeight = FontWeight.Bold,
                color = wordmarkInk,
                letterSpacing = (-0.6).sp,
            )
        }

        // Bottom retry / 5-minute cooldown controls
        if (isLockedOut || statusMessage != null || needsEnroll || usePinFallback) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 44.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isLockedOut) {
                    val mins = remainingSec / 60L
                    val secs = remainingSec % 60L
                    Text(
                        text = "Too many attempts · try again in %d:%02d".format(mins, secs),
                        fontFamily = HostGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = subtleInk,
                    )
                } else if (statusMessage != null) {
                    Text(
                        text = statusMessage,
                        fontFamily = HostGrotesk,
                        fontSize = 12.5.sp,
                        color = subtleInk,
                    )
                }
                if (!isLockedOut || usePinFallback) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(actionSurface)
                            .border(1.dp, actionBorder, RoundedCornerShape(50))
                            .clickable(onClick = if (needsEnroll) onOpenEnroll else onUnlockClick)
                            .padding(horizontal = 20.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_fingerprint),
                            contentDescription = null,
                            tint = fpTint,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = when {
                                needsEnroll -> "Open Settings"
                                usePinFallback -> "Use phone PIN"
                                else -> "Tap to unlock"
                            },
                            fontFamily = HostGrotesk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = wordmarkInk,
                        )
                    }
                }
                Text(
                    text = "Close",
                    fontFamily = HostGrotesk,
                    fontSize = 12.5.sp,
                    color = subtleInk,
                    modifier = Modifier
                        .clickable(onClick = onExitClick)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CherryMainShell(
    graph: CherryGraph,
    initialRoute: String?,
) {
    val p = LocalCherryPalette.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Keep today / currentPid / currentYear live across midnight and period rollovers
    var today by remember { mutableStateOf(CherryCalendar.todayLocal()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                today = CherryCalendar.todayLocal()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            val fresh = CherryCalendar.todayLocal()
            if (fresh != today) today = fresh
        }
    }

    val currentPid = remember(today) { CherryCalendar.getPeriodForDay(today).second }
    val currentYear = remember(today) { today.year.coerceAtLeast(2026) }

    var isRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()
    val performPullRefresh: () -> Unit = {
        if (!isRefreshing) {
            scope.launch {
                isRefreshing = true
                val startedAt = System.currentTimeMillis()
                try {
                    val freshToday = CherryCalendar.todayLocal()
                    if (freshToday != today) today = freshToday
                    graph.repository.purgeExpiredPeriodReminders(freshToday)
                    val res = graph.repository.syncNowWithStatus(isBackground = false)
                    val elapsed = System.currentTimeMillis() - startedAt
                    if (elapsed < 400L) delay(400L - elapsed)
                    when (res) {
                        SyncResult.Synced -> Unit
                        SyncResult.SkippedNoTailscale -> snackbarHostState.showSnackbar("Tailscale disconnected")
                        is SyncResult.Offline -> snackbarHostState.showSnackbar("Offline")
                    }
                } finally {
                    isRefreshing = false
                }
            }
        }
    }

    val initialTab = remember(initialRoute) {
        when (initialRoute) {
            "reminders" -> MainTab.REMINDERS
            "quarter" -> MainTab.QUARTER
            "profile" -> MainTab.PROFILE
            else -> MainTab.TODAY
        }
    }
    val pagerState = rememberPagerState(
        initialPage = initialTab.ordinal,
        pageCount = { MainTab.entries.size },
    )
    val isQuarterDragging = remember { mutableStateOf(false) }
    val activeTab by remember { derivedStateOf { MainTab.entries[pagerState.currentPage] } }
    var quarterPeriodId by remember { mutableStateOf(currentPid) }

    val shellProfile by graph.db.profileDao().observeProfile().collectAsState(initial = null)
    val shellTier = remember(shellProfile?.currentTier) { Tier.fromLabel(shellProfile?.currentTier) }

    val syncConnected by graph.prefs.syncConnected.collectAsState()
    val themeMode by graph.prefs.themeMode.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        PreferencesStore.THEME_DARK -> true
        PreferencesStore.THEME_LIGHT -> false
        else -> systemDark
    }
    val profileTint = remember(shellTier, isDark) { tierPageTint(shellTier, isDark) }
    val shellBg = if (activeTab == MainTab.PROFILE) profileTint.pageBg else p.bg
    val bottomBarBg = if (activeTab == MainTab.PROFILE) profileTint.pageBg else p.surface

    var showTaskModal by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskEntity?>(null) }
    var taskModalPeriodId by remember { mutableStateOf(currentPid) }
    var taskModalDay by remember { mutableStateOf<Int?>(null) }

    var showJpViolModal by remember { mutableStateOf<String?>(null) }
    var showSettingsModal by remember { mutableStateOf(false) }
    var tierBanner by remember { mutableStateOf<HudFeedbackEvent?>(null) }
    var activeHud by remember { mutableStateOf<HudFeedbackEvent?>(null) }

    // Surface repository / sync rejection messages to the user (never fail silently!)
    LaunchedEffect(Unit) {
        graph.repository.uiMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Temperament HUD & all-tier change banner queue
    LaunchedEffect(Unit) {
        graph.ratingEngine.hudEvents.collect { ev ->
            if (ev.isTierChange) {
                tierBanner = ev
                val sfx = when {
                    ev.becamePsychoFromViolent -> TemperamentSfx.PSYCHO
                    ev.isPromotion -> TemperamentSfx.HIGH
                    else -> TemperamentSfx.LOW
                }
                graph.sfx.playTemperament(sfx)
            } else {
                graph.sfx.playTemperament(if (ev.isGain) TemperamentSfx.HIGH else TemperamentSfx.LOW)
            }
            if (kotlin.math.abs(ev.delta) > 0.001) {
                activeHud = ev
                delay(4500L)
                if (activeHud?.id == ev.id) activeHud = null
            }
        }
    }

    LaunchedEffect(tierBanner?.id) {
        if (tierBanner != null) {
            delay(6000)
            tierBanner = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(shellBg),
    ) {
        Scaffold(
            containerColor = shellBg,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_cherry_logo),
                            contentDescription = "Cherry",
                            modifier = Modifier.size(23.dp),
                            contentScale = ContentScale.Fit,
                        )
                        Text(
                            text = "Cherry",
                            style = TextStyle(
                                fontFamily = Newsreader,
                                fontSize = 17.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.34).sp,
                                color = p.textPrimary,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                            modifier = Modifier.offset(y = 1.dp),
                        )
                        Box(
                            modifier = Modifier
                                .offset(y = 1.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (syncConnected) p.positive else p.textMuted.copy(alpha = 0.5f))
                                .clickable { showSettingsModal = true },
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(p.iconButtonBg)
                                .clickable { showSettingsModal = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Settings,
                                "Settings",
                                tint = p.textSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        // Cross-rotating sun/moon toggle: neutral textSecondary in both modes
                        val animSpec = tween<Float>(durationMillis = 300, easing = FastOutSlowInEasing)
                        val sunAlpha by animateFloatAsState(if (isDark) 0f else 1f, animSpec, label = "sunAlpha")
                        val sunRot by animateFloatAsState(if (isDark) -90f else 0f, animSpec, label = "sunRot")
                        val sunScale by animateFloatAsState(if (isDark) 0.5f else 1f, animSpec, label = "sunScale")
                        val moonAlpha by animateFloatAsState(if (isDark) 1f else 0f, animSpec, label = "moonAlpha")
                        val moonRot by animateFloatAsState(if (isDark) 0f else 90f, animSpec, label = "moonRot")
                        val moonScale by animateFloatAsState(if (isDark) 1f else 0.5f, animSpec, label = "moonScale")

                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(p.iconButtonBg)
                                .clickable {
                                    graph.prefs.setThemeMode(
                                        if (isDark) PreferencesStore.THEME_LIGHT else PreferencesStore.THEME_DARK
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LightMode,
                                contentDescription = "Switch to dark mode",
                                tint = p.textSecondary,
                                modifier = Modifier
                                    .size(19.dp)
                                    .graphicsLayer {
                                        alpha = sunAlpha
                                        rotationZ = sunRot
                                        scaleX = sunScale
                                        scaleY = sunScale
                                    },
                            )
                            Icon(
                                imageVector = Icons.Rounded.DarkMode,
                                contentDescription = "Switch to light mode",
                                tint = p.textSecondary,
                                modifier = Modifier
                                    .size(19.dp)
                                    .graphicsLayer {
                                        alpha = moonAlpha
                                        rotationZ = moonRot
                                        scaleX = moonScale
                                        scaleY = moonScale
                                    },
                            )
                        }
                        TopBarTierAvatar(
                            graph = graph,
                            onClick = {
                                scope.launch { pagerState.animateScrollToPage(MainTab.PROFILE.ordinal) }
                            },
                        )
                    }
                }
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(bottomBarBg),
                ) {
                    HorizontalDivider(thickness = 1.dp, color = p.border)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        scope.launch { pagerState.animateScrollToPage(tab.ordinal) }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) p.accent else p.textMuted,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = tab.label,
                                    fontFamily = HostGrotesk,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) p.textPrimary else p.textMuted,
                                )
                            }
                        }
                    }
                }
            },
            floatingActionButton = {
                if (activeTab == MainTab.TODAY) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .shadow(
                                elevation = if (p.isDark) 0.dp else 8.dp,
                                shape = CircleShape,
                                ambientColor = p.accent.copy(alpha = 0.25f),
                                spotColor = p.accent.copy(alpha = 0.30f),
                                clip = false,
                            )
                            .clip(CircleShape)
                            .background(p.accent)
                            .clickable {
                                editingTask = null
                                taskModalPeriodId = currentPid
                                taskModalDay = null
                                showTaskModal = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Add, "Add task", tint = p.onAccent, modifier = Modifier.size(24.dp))
                    }
                }
            },
        ) { innerPadding ->
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = performPullRefresh,
                state = pullRefreshState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullRefreshState,
                        isRefreshing = isRefreshing,
                        containerColor = p.surfaceElevated,
                        color = p.accent,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                },
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !isQuarterDragging.value,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    when (MainTab.entries[page]) {
                        MainTab.TODAY -> TodayTabRoute(
                            graph = graph,
                            currentPid = currentPid,
                            isHudActive = { activeHud != null },
                            snackbarHostState = snackbarHostState,
                            onEditTask = { task ->
                                editingTask = task
                                taskModalPeriodId = task.periodId
                                taskModalDay = null
                                showTaskModal = true
                            },
                            onOpenJp = { showJpViolModal = "Junk Points" },
                            onOpenViolation = { showJpViolModal = "Violation" },
                            onEditNotes = {
                                quarterPeriodId = currentPid
                                scope.launch { pagerState.animateScrollToPage(MainTab.QUARTER.ordinal) }
                            },
                            onAddTask = {
                                editingTask = null
                                taskModalPeriodId = currentPid
                                taskModalDay = null
                                showTaskModal = true
                            },
                        )

                        MainTab.QUARTER -> QuarterTabRoute(
                            graph = graph,
                            periodId = quarterPeriodId,
                            isHudActive = { activeHud != null },
                            snackbarHostState = snackbarHostState,
                            onChangePeriod = { quarterPeriodId = it },
                            onDraggingChange = { isQuarterDragging.value = it },
                            onAddTaskForPeriod = { pid, day ->
                                editingTask = null
                                taskModalPeriodId = pid
                                taskModalDay = day
                                showTaskModal = true
                            },
                            onEditTask = { task ->
                                editingTask = task
                                taskModalPeriodId = task.periodId
                                taskModalDay = null
                                showTaskModal = true
                            },
                        )

                        MainTab.REMINDERS -> RemindersTabRoute(
                            graph = graph,
                            isHudActive = { activeHud != null },
                            snackbarHostState = snackbarHostState,
                        )

                        MainTab.PROFILE -> ProfileTabRoute(
                            graph = graph,
                            currentPeriodId = currentPid,
                            currentYear = currentYear,
                        )
                    }
                }
            }
        }

        // Right-middle Floating Temperament HUD (GIF + thin Host Grotesk delta)
        TemperamentHudOverlay(
            event = activeHud,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp),
        )

        // Left-side Morning Settlement Card (isolated Room observation)
        if (activeTab == MainTab.TODAY) {
            MorningSettlementSlot(
                graph = graph,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 14.dp, bottom = 86.dp),
            )
        }

        // Special in-app tier change notification banner (ALL promotions & demotions)
        tierBanner?.let { ev ->
            val fromTier = ev.tierChangeFrom ?: return@let
            val toTier = ev.tierChangeTo ?: return@let
            val bannerColor = if (p.isDark) toTier.darkColor else toTier.lightTextColor
            val bannerShape = RoundedCornerShape(20.dp)
            val context = androidx.compose.ui.platform.LocalContext.current
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 60.dp, start = 16.dp, end = 16.dp)
                    .shadow(
                        elevation = if (p.isDark) 4.dp else 10.dp,
                        shape = bannerShape,
                        ambientColor = p.ambientShadow,
                        spotColor = p.spotShadow,
                        clip = false,
                    )
                    .clip(bannerShape)
                    .background(p.surface, bannerShape)
                    .border(1.dp, bannerColor.copy(alpha = 0.55f), bannerShape)
                    .clickable { tierBanner = null }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(tierGifRes(toTier))
                        .build(),
                    contentDescription = toTier.label,
                    modifier = Modifier.size(30.dp),
                    contentScale = ContentScale.Fit,
                )
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "${fromTier.label} → ${toTier.label}",
                        fontFamily = HostGrotesk,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = bannerColor,
                    )
                    Text(
                        text = ev.label ?: Tier.transitionCopy(fromTier, toTier),
                        fontFamily = HostGrotesk,
                        fontSize = 13.sp,
                        color = p.textPrimary,
                    )
                }
            }
        }
    }

    if (showTaskModal) {
        val modalContext = androidx.compose.ui.platform.LocalContext.current
        TaskSheetModal(
            existing = editingTask,
            defaultPeriodId = taskModalPeriodId,
            defaultDay = taskModalDay,
            onDismiss = { showTaskModal = false },
            onSave = { title, desc, tier, status, pid, days, subtasks, alarmTriggerMs ->
                scope.launch {
                    val existing = editingTask
                    val targetTaskId: String
                    if (existing == null) {
                        val created = graph.repository.createTask(
                            title = title,
                            tier = tier,
                            status = status,
                            periodId = pid,
                            scheduledDays = days,
                            description = desc,
                            subtasks = subtasks,
                        )
                        targetTaskId = created.taskId
                    } else {
                        targetTaskId = existing.taskId
                        graph.repository.updateTask(
                            taskId = existing.taskId,
                            title = title,
                            description = desc,
                            tier = tier,
                            periodId = pid,
                            scheduledDays = days,
                            subtasks = subtasks,
                        )
                        val effBefore = com.cherry.app.domain.LocalRatingEngine.getEffectiveStatus(
                            existing,
                            CherryCalendar.formatDate(today),
                        )
                        if (effBefore != status) {
                            when (val res = graph.repository.setTaskStatus(existing.taskId, status)) {
                                is TaskUpdateResult.Ok -> {
                                    if (status == "Done" && !res.emittedRatingFeedback && activeHud == null && !graph.sfx.isTemperamentPlaying()) {
                                        graph.sfx.playUi(UiSfx.TASK_DONE)
                                    }
                                }
                                is TaskUpdateResult.Blocked -> {
                                    graph.sfx.playUi(UiSfx.FAILED)
                                    snackbarHostState.showSnackbar(res.reason)
                                }
                            }
                        }
                    }
                    if (alarmTriggerMs != null && status != "Done") {
                        TaskAlarmStore.setAndSchedule(modalContext, targetTaskId, title, alarmTriggerMs)
                    } else {
                        TaskAlarmStore.removeAndCancel(modalContext, targetTaskId)
                    }
                }
            },
            onDelete = editingTask?.let { t ->
                { scope.launch { graph.repository.deleteTask(t.taskId) } }
            },
        )
    }

    showJpViolModal?.let { initialTab ->
        JpViolationModalRoute(
            graph = graph,
            currentPid = currentPid,
            initialTab = initialTab,
            onDismiss = { showJpViolModal = null },
        )
    }

    if (showSettingsModal) {
        SettingsModalRoute(
            graph = graph,
            snackbarHostState = snackbarHostState,
            onDismiss = { showSettingsModal = false },
        )
    }
}

@Composable
private fun TopBarTierAvatar(
    graph: CherryGraph,
    onClick: () -> Unit,
) {
    val profile by graph.db.profileDao().observeProfile().collectAsState(initial = null)
    val curTier = remember(profile?.currentTier) { Tier.fromLabel(profile?.currentTier) }
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        TierAvatar(tier = curTier, size = 36.dp, showRing = true)
    }
}

@Composable
private fun MorningSettlementSlot(
    graph: CherryGraph,
    modifier: Modifier = Modifier,
) {
    val pendingSettlement by graph.db.ratingEventDao().observePendingSettlement().collectAsState(initial = emptyList())
    if (pendingSettlement.isNotEmpty()) {
        MorningSettlementCard(
            events = pendingSettlement,
            onDismiss = {
                graph.repository.repoScope.launch {
                    graph.repository.acknowledgeMorningSettlement(pendingSettlement)
                }
            },
            modifier = modifier,
        )
    }
}

@Composable
private fun TodayTabRoute(
    graph: CherryGraph,
    currentPid: String,
    isHudActive: () -> Boolean,
    snackbarHostState: SnackbarHostState,
    onEditTask: (TaskEntity) -> Unit,
    onOpenJp: () -> Unit,
    onOpenViolation: () -> Unit,
    onEditNotes: () -> Unit,
    onAddTask: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val currentPeriod by graph.db.periodDao().observeById(currentPid).collectAsState(initial = null)
    val currentTasks by graph.db.taskDao().observeByPeriod(currentPid).collectAsState(initial = emptyList())
    val currentJp by graph.db.jpDao().observeByPeriod(currentPid).collectAsState(initial = emptyList())
    val currentViolations by graph.db.violationDao().observeByPeriod(currentPid).collectAsState(initial = emptyList())
    val taskAlarms by TaskAlarmStore.alarms.collectAsState()
    val jpUsedCurrent = remember(currentJp) { currentJp.sumOf { it.jpValue } }

    TodayScreen(
        period = currentPeriod,
        periodTasks = currentTasks,
        jpUsed = jpUsedCurrent,
        violationsCount = currentViolations.size,
        taskAlarms = taskAlarms,
        onSetTaskStatus = { task, newStatus ->
            graph.repository.repoScope.launch {
                when (val res = graph.repository.setTaskStatus(task.taskId, newStatus)) {
                    is TaskUpdateResult.Ok -> {
                        if (newStatus == "Done" && !res.emittedRatingFeedback && !isHudActive() && !graph.sfx.isTemperamentPlaying()) {
                            graph.sfx.playUi(UiSfx.TASK_DONE)
                        }
                    }
                    is TaskUpdateResult.Blocked -> {
                        graph.sfx.playUi(UiSfx.FAILED)
                        graph.repository.notifyUser(res.reason)
                    }
                }
            }
        },
        onEditTask = onEditTask,
        onReorderTasks = { orderedIds ->
            graph.repository.repoScope.launch { graph.repository.reorderTasks(orderedIds) }
        },
        onOpenJp = onOpenJp,
        onOpenViolation = onOpenViolation,
        onEditNotes = onEditNotes,
        onAddTask = onAddTask,
        onShowMessage = { msg ->
            scope.launch {
                snackbarHostState.showSnackbar(msg)
            }
        },
    )
}

@Composable
private fun QuarterTabRoute(
    graph: CherryGraph,
    periodId: String,
    isHudActive: () -> Boolean,
    snackbarHostState: SnackbarHostState,
    onChangePeriod: (String) -> Unit,
    onDraggingChange: (Boolean) -> Unit,
    onAddTaskForPeriod: (String, Int?) -> Unit,
    onEditTask: (TaskEntity) -> Unit,
) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(periodId) {
        graph.repository.ensurePeriod(periodId)
    }
    val quarterPeriod by graph.db.periodDao().observeById(periodId).collectAsState(initial = null)
    val quarterTasks by graph.db.taskDao().observeByPeriod(periodId).collectAsState(initial = emptyList())
    val quarterJp by graph.db.jpDao().observeByPeriod(periodId).collectAsState(initial = emptyList())
    val quarterViolations by graph.db.violationDao().observeByPeriod(periodId).collectAsState(initial = emptyList())

    QuarterScreen(
        periodId = periodId,
        period = quarterPeriod,
        tasks = quarterTasks,
        jpEntries = quarterJp,
        violations = quarterViolations,
        onChangePeriod = onChangePeriod,
        onDraggingChange = onDraggingChange,
        onAddTaskForPeriod = onAddTaskForPeriod,
        onSetTaskStatus = { task, newStatus ->
            graph.repository.repoScope.launch {
                when (val res = graph.repository.setTaskStatus(task.taskId, newStatus)) {
                    is TaskUpdateResult.Ok -> {
                        if (newStatus == "Done" && !res.emittedRatingFeedback && !isHudActive() && !graph.sfx.isTemperamentPlaying()) {
                            graph.sfx.playUi(UiSfx.TASK_DONE)
                        }
                    }
                    is TaskUpdateResult.Blocked -> {
                        graph.sfx.playUi(UiSfx.FAILED)
                        graph.repository.notifyUser(res.reason)
                    }
                }
            }
        },
        onEditTask = onEditTask,
        onSaveBoard = { pid, notices, insights, summary ->
            graph.repository.repoScope.launch {
                graph.repository.savePeriodBoard(pid, notices, insights, summary)
                graph.repository.notifyUser("Saved")
            }
        },
    )
}

@Composable
private fun RemindersTabRoute(
    graph: CherryGraph,
    isHudActive: () -> Boolean,
    snackbarHostState: SnackbarHostState,
) {
    val scope = rememberCoroutineScope()
    val upcomingReminders by graph.db.reminderDao().observeUpcoming().collectAsState(initial = emptyList())
    val completedReminders by graph.db.reminderDao().observeCompleted().collectAsState(initial = emptyList())

    RemindersScreen(
        upcoming = upcomingReminders,
        completed = completedReminders,
        onCreateReminder = { raw, overrideMs ->
            graph.repository.repoScope.launch {
                graph.repository.createReminderFromInput(raw, overrideMs)
                graph.sfx.playUi(UiSfx.NOTIFICATION)
            }
        },
        onToggleComplete = { rem, done ->
            graph.repository.repoScope.launch {
                graph.repository.setReminderCompleted(rem.reminderId, done)
                if (done && !isHudActive() && !graph.sfx.isTemperamentPlaying()) {
                    graph.sfx.playUi(UiSfx.TASK_DONE)
                }
            }
        },
        onSnooze = { rem, mins ->
            graph.repository.repoScope.launch {
                graph.repository.snoozeReminder(rem.reminderId, mins)
                graph.repository.notifyUser("Snoozed ${mins}m")
            }
        },
        onDelete = { rem ->
            graph.repository.repoScope.launch { graph.repository.deleteReminder(rem.reminderId) }
        },
    )
}

@Composable
private fun ProfileTabRoute(
    graph: CherryGraph,
    currentPeriodId: String,
    currentYear: Int,
) {
    val profile by graph.db.profileDao().observeProfile().collectAsState(initial = null)
    val allPeriods by graph.db.periodDao().observeAll().collectAsState(initial = emptyList())
    val allSnapshots by graph.db.dailySnapshotDao().observeAll().collectAsState(initial = emptyList())
    val periodEvents by graph.db.ratingEventDao().observeByPeriod(currentPeriodId, 80).collectAsState(initial = emptyList())
    val yearEvents by graph.db.ratingEventDao().observeByYear("$currentYear-%").collectAsState(initial = emptyList())
    val yearSnapshots by graph.db.dailySnapshotDao().observeByYear("$currentYear-%").collectAsState(initial = emptyList())

    ProfileScreen(
        profile = profile,
        allPeriods = allPeriods,
        allSnapshots = allSnapshots,
        recentEvents = periodEvents,
        yearEvents = yearEvents,
        yearSnapshots = yearSnapshots,
        currentPeriodId = currentPeriodId,
        currentYear = currentYear,
    )
}

@Composable
private fun JpViolationModalRoute(
    graph: CherryGraph,
    currentPid: String,
    initialTab: String,
    onDismiss: () -> Unit,
) {
    val currentPeriod by graph.db.periodDao().observeById(currentPid).collectAsState(initial = null)
    val currentJp by graph.db.jpDao().observeByPeriod(currentPid).collectAsState(initial = emptyList())
    val profile by graph.db.profileDao().observeProfile().collectAsState(initial = null)
    val rules by graph.db.ruleDao().observeActive().collectAsState(initial = emptyList())
    val qJpLimit by graph.prefs.quarterJpLimit.collectAsState()
    val sJpLimit by graph.prefs.surplusJpLimit.collectAsState()
    val meta = remember(currentPid) { CherryCalendar.parsePeriodMeta(currentPid) }
    val isSurplus = meta.type == "SURPLUS"
    val jpUsedCurrent = remember(currentJp) { currentJp.sumOf { it.jpValue } }
    val currentTier = remember(profile?.currentTier) { Tier.fromLabel(profile?.currentTier) }

    // CRITICAL: Launch ALL writes on graph.repository.repoScope (NOT rememberCoroutineScope!),
    // because onDismiss() immediately removes this composable and cancels local scopes mid-write!
    JpViolationModal(
        initialTab = initialTab,
        jpUsed = jpUsedCurrent,
        jpLimit = currentPeriod?.jpLimit ?: if (isSurplus) sJpLimit else qJpLimit,
        keysRemaining = currentPeriod?.remainingKeys ?: if (isSurplus) 1 else 3,
        currentTier = currentTier,
        rules = rules,
        onDismiss = onDismiss,
        onLogJp = { food, base, extra, servings, notes ->
            graph.repository.repoScope.launch {
                runCatching {
                    graph.repository.logJunkPoints(food, base, extra, servings, notes)
                }.onFailure { err ->
                    graph.repository.notifyUser("Failed to save JP: ${err.message ?: "error"}")
                }
            }
        },
        onLogViolation = { ruleId, ruleName, notes ->
            graph.repository.repoScope.launch {
                runCatching {
                    graph.repository.logViolation(ruleId, ruleName, notes)
                    graph.sfx.playUi(UiSfx.FAILED)
                }.onFailure { err ->
                    graph.repository.notifyUser("Failed to log violation: ${err.message ?: "error"}")
                }
            }
        },
        onQuickAddRule = { name ->
            graph.repository.repoScope.launch {
                graph.repository.createRule(name)
            }
        },
    )
}

@Composable
private fun SettingsModalRoute(
    graph: CherryGraph,
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val serverUrl by graph.prefs.serverUrl.collectAsState()
    val syncConnected by graph.prefs.syncConnected.collectAsState()
    val lastSyncStatus by graph.prefs.lastSyncStatus.collectAsState()
    val clientPresenceSummary by graph.prefs.clientPresenceSummary.collectAsState()
    val pendingOutboxCount by graph.db.outboxDao().observePendingCount().collectAsState(initial = 0)
    val qJpLimit by graph.prefs.quarterJpLimit.collectAsState()
    val sJpLimit by graph.prefs.surplusJpLimit.collectAsState()
    val soundEnabled by graph.prefs.soundEnabled.collectAsState()
    val themeMode by graph.prefs.themeMode.collectAsState()
    val rules by graph.db.ruleDao().observeActive().collectAsState(initial = emptyList())
    var isSyncing by remember { mutableStateOf(false) }

    SettingsModal(
        serverUrl = serverUrl,
        syncConnected = syncConnected,
        lastSyncStatus = lastSyncStatus,
        clientPresenceSummary = clientPresenceSummary,
        isSyncing = isSyncing,
        pendingOutboxCount = pendingOutboxCount,
        quarterJpLimit = qJpLimit,
        surplusJpLimit = sJpLimit,
        soundEnabled = soundEnabled,
        themeMode = themeMode,
        rules = rules,
        onDismiss = onDismiss,
        onSyncNow = {
            if (!isSyncing) {
                scope.launch {
                    isSyncing = true
                    try {
                        val ok = graph.repository.syncNow()
                        snackbarHostState.showSnackbar(if (ok) "Synced" else "Offline")
                    } finally {
                        isSyncing = false
                    }
                }
            }
        },
        onSaveJpLimits = { q, s ->
            graph.repository.repoScope.launch {
                graph.repository.updateJpLimits(q, s)
                snackbarHostState.showSnackbar("Limits saved")
            }
        },
        onToggleSound = { graph.prefs.setSoundEnabled(it) },
        onChangeThemeMode = { graph.prefs.setThemeMode(it) },
        onAddRule = { name -> graph.repository.repoScope.launch { graph.repository.createRule(name) } },
        onDeleteRule = { id -> graph.repository.repoScope.launch { graph.repository.deleteRule(id) } },
    )
}
