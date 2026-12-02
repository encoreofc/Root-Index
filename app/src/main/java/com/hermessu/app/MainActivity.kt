package com.hermessu.app

import android.graphics.Color as SystemColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.hermessu.app.data.update.UpdateScheduler
import com.hermessu.app.data.update.Updater
import com.hermessu.app.ui.BootImageScreen
import com.hermessu.app.ui.BootOnceScreen
import com.hermessu.app.ui.BottomNav
import com.hermessu.app.ui.C
import com.hermessu.app.ui.ConnectScreen
import com.hermessu.app.ui.FlashScreen
import com.hermessu.app.ui.HomeScreen
import com.hermessu.app.ui.InfoScreen
import com.hermessu.app.ui.LocalRootScreen
import com.hermessu.app.ui.LocalTempMode
import com.hermessu.app.ui.PatchScreen
import com.hermessu.app.ui.RestoreScreen
import com.hermessu.app.ui.ExtractScreen
import com.hermessu.app.ui.ModulesScreen
import com.hermessu.app.ui.RootTab
import com.hermessu.app.ui.RootTheme
import com.hermessu.app.ui.SettingsScreen
import com.hermessu.app.ui.SuperuserScreen
import com.hermessu.app.ui.TerminalScreen
import com.hermessu.app.ui.UnlockScreen
import com.hermessu.app.ui.VerifyScreen
import com.hermessu.app.ui.appBackground

/**
 * TABS is the five-tab home (Home / Superuser / Modules / Terminal / Settings, tab bar visible). Everything else is a
 * full-screen step reached from one of the tabs, with its own back control and no tab bar.
 *
 * CABLE is the first stage of both flows. Temporary root ends in BOOT_ONCE, permanent root in FLASH.
 */
private enum class Page { TABS, ABOUT, CABLE, UNLOCK, BOOT_IMAGE, PATCH, FLASH, BOOT_ONCE, VERIFY, LOCAL_ROOT, RESTORE }

@OptIn(ExperimentalLayoutApi::class)
class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val home: HomeViewModel by viewModels()
    private val term: TerminalViewModel by viewModels()
    private val extract: ExtractViewModel by viewModels()

    override fun onStart() {
        super.onStart()
        Updater.appVisible = true
    }

    override fun onStop() {
        Updater.appVisible = false
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Updater.noteLaunch(this)
        UpdateScheduler.schedule(this)
        setContent {
            RootTheme {
                // Look for an update whenever the app opens (the Updater skips repeats within 5 minutes).
                val appContext = LocalContext.current.applicationContext
                LaunchedEffect(Unit) { Updater.checkAndDownload(appContext, manual = false) }

                // Draw behind the system bars and keep their icons readable in both looks.
                val dark = C.dark
                DisposableEffect(dark) {
                    val style = if (dark) {
                        SystemBarStyle.dark(SystemColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(SystemColor.TRANSPARENT, SystemColor.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose { }
                }

                var page by rememberSaveable { mutableStateOf(Page.TABS) }
                var tab by rememberSaveable { mutableStateOf(RootTab.HOME) }
                val temporary = vm.mode == RootMode.TEMPORARY
                val keyboardOpen = WindowInsets.isImeVisible

                BackHandler(enabled = page != Page.TABS || tab != RootTab.HOME) {
                    when (page) {
                        Page.ABOUT -> {
                            page = Page.TABS
                            tab = RootTab.SETTINGS
                        }
                        Page.CABLE, Page.LOCAL_ROOT, Page.RESTORE -> page = Page.TABS
                        Page.UNLOCK, Page.BOOT_IMAGE -> page = Page.CABLE
                        Page.PATCH -> page = Page.BOOT_IMAGE
                        Page.FLASH, Page.BOOT_ONCE -> page = Page.PATCH
                        Page.VERIFY -> page = if (temporary) Page.BOOT_ONCE else Page.FLASH
                        Page.TABS -> tab = RootTab.HOME
                    }
                }

                CompositionLocalProvider(LocalTempMode provides temporary) {
                    Column(Modifier.fillMaxSize().appBackground().statusBarsPadding().imePadding()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            when (page) {
                                Page.ABOUT -> InfoScreen(onBack = { page = Page.TABS; tab = RootTab.SETTINGS })
                                Page.CABLE -> ConnectScreen(
                                    vm,
                                    onBack = { page = Page.TABS },
                                    onUnlock = { page = Page.UNLOCK },
                                    onBootImage = { page = Page.BOOT_IMAGE }
                                )
                                Page.UNLOCK -> UnlockScreen(vm, onBack = { page = Page.CABLE }, onNext = { page = Page.BOOT_IMAGE })
                                Page.BOOT_IMAGE -> BootImageScreen(vm, onBack = { page = Page.CABLE }, onNext = { page = Page.PATCH })
                                Page.PATCH -> PatchScreen(
                                    vm,
                                    onBack = { page = Page.BOOT_IMAGE },
                                    onNext = { page = if (vm.mode == RootMode.TEMPORARY) Page.BOOT_ONCE else Page.FLASH }
                                )
                                Page.FLASH -> FlashScreen(vm, onBack = { page = Page.PATCH }, onNext = { page = Page.VERIFY })
                                Page.BOOT_ONCE -> BootOnceScreen(vm, onBack = { page = Page.PATCH }, onNext = { page = Page.VERIFY })
                                Page.VERIFY -> VerifyScreen(
                                    vm,
                                    onBack = { page = if (vm.mode == RootMode.TEMPORARY) Page.BOOT_ONCE else Page.FLASH },
                                    onDone = { page = Page.TABS }
                                )
                                Page.LOCAL_ROOT -> LocalRootScreen(vm, onBack = { page = Page.TABS })
                                Page.RESTORE -> RestoreScreen(vm, onBack = { page = Page.TABS })
                                Page.TABS -> when (tab) {
                                    RootTab.HOME -> HomeScreen(
                                        home,
                                        onTemporary = { vm.chooseMode(RootMode.TEMPORARY); page = Page.CABLE },
                                        onPermanentCable = { vm.chooseMode(RootMode.PERMANENT); page = Page.CABLE },
                                        onPermanentLocal = { page = Page.LOCAL_ROOT },
                                        onRestore = { page = Page.RESTORE },
                                        onOpenSuperuser = { tab = RootTab.SUPERUSER },
                                        onOpenModules = { tab = RootTab.MODULES }
                                    )
                                    RootTab.SUPERUSER -> SuperuserScreen()
                                    RootTab.MODULES -> ModulesScreen()
                                    RootTab.EXTRACT -> ExtractScreen(extract)
                                    RootTab.TERMINAL -> TerminalScreen(term, vm)
                                    RootTab.SETTINGS -> SettingsScreen(onAbout = { page = Page.ABOUT })
                                }
                            }
                        }
                        if (page == Page.TABS) {
                            // While typing in the terminal the keyboard needs the room more than the tab bar does.
                            if (!(tab == RootTab.TERMINAL && keyboardOpen)) {
                                BottomNav(current = tab, onSelect = { tab = it })
                            }
                        } else {
                            Spacer(Modifier.navigationBarsPadding())
                        }
                    }
                }
            }
        }
    }
}
