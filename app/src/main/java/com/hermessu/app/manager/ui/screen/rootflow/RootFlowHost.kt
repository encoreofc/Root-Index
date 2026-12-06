package com.hermessu.app.manager.ui.screen.rootflow

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hermessu.app.ExtractViewModel
import com.hermessu.app.MainViewModel
import com.hermessu.app.RootMode
import com.hermessu.app.TerminalViewModel
import com.hermessu.app.ui.BackButton
import com.hermessu.app.ui.BootImageScreen
import com.hermessu.app.ui.BootOnceScreen
import com.hermessu.app.ui.ConnectScreen
import com.hermessu.app.ui.ExtractScreen
import com.hermessu.app.ui.FlashScreen
import com.hermessu.app.ui.I
import com.hermessu.app.ui.InfoScreen
import com.hermessu.app.ui.LocalRootScreen
import com.hermessu.app.ui.LocalTempMode
import com.hermessu.app.ui.PatchScreen
import com.hermessu.app.ui.RestoreScreen
import com.hermessu.app.ui.RootTheme
import com.hermessu.app.ui.ScreenTitle
import com.hermessu.app.ui.Section
import com.hermessu.app.ui.SettingsRow
import com.hermessu.app.ui.SettingsScreen
import com.hermessu.app.ui.SuperuserScreen
import com.hermessu.app.ui.TerminalScreen
import com.hermessu.app.ui.UnlockScreen
import com.hermessu.app.ui.UpdateCard
import com.hermessu.app.ui.VerifyScreen
import com.hermessu.app.ui.appBackground

/** Which page of the root tools opens first. */
enum class RootFlowStart { HUB, ABOUT }

private enum class FlowPage {
    HUB, ABOUT, CABLE, UNLOCK, BOOT_IMAGE, PATCH, FLASH, BOOT_ONCE, VERIFY, LOCAL_ROOT, RESTORE,
    SUPERUSER, EXTRACT, TERMINAL, SETTINGS
}

/**
 * The steps that get root onto a phone (cable flow, local root, restore) and the tools around them
 * (finishing the daemon setup, partition extract, terminal, updates), opened from the manager's Home page.
 *
 * Each step is the screen it has always been; this host only decides which one is showing and where
 * "back" and "next" lead. [onExit] leaves the tools and returns to the manager pages.
 */
@Composable
fun RootFlowHost(start: RootFlowStart, onExit: () -> Unit) {
    val owner = LocalActivity.current as ComponentActivity
    val vm = viewModel<MainViewModel>(viewModelStoreOwner = owner)
    val term = viewModel<TerminalViewModel>(viewModelStoreOwner = owner)
    val extract = viewModel<ExtractViewModel>(viewModelStoreOwner = owner)

    var page by rememberSaveable { mutableStateOf(if (start == RootFlowStart.ABOUT) FlowPage.ABOUT else FlowPage.HUB) }
    val temporary = vm.mode == RootMode.TEMPORARY

    BackHandler {
        when (page) {
            FlowPage.HUB -> onExit()
            FlowPage.ABOUT -> if (start == RootFlowStart.ABOUT) onExit() else page = FlowPage.SETTINGS
            FlowPage.UNLOCK, FlowPage.BOOT_IMAGE -> page = FlowPage.CABLE
            FlowPage.PATCH -> page = FlowPage.BOOT_IMAGE
            FlowPage.FLASH, FlowPage.BOOT_ONCE -> page = FlowPage.PATCH
            FlowPage.VERIFY -> page = if (temporary) FlowPage.BOOT_ONCE else FlowPage.FLASH
            else -> page = FlowPage.HUB
        }
    }

    RootTheme {
        CompositionLocalProvider(LocalTempMode provides temporary) {
            Column(Modifier.fillMaxSize().appBackground().statusBarsPadding().imePadding()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (page) {
                        FlowPage.HUB -> Hub(
                            onExit = onExit,
                            onTemporary = { vm.chooseMode(RootMode.TEMPORARY); page = FlowPage.CABLE },
                            onPermanent = { vm.chooseMode(RootMode.PERMANENT); page = FlowPage.CABLE },
                            onLocal = { page = FlowPage.LOCAL_ROOT },
                            onRestore = { page = FlowPage.RESTORE },
                            onSetup = { page = FlowPage.SUPERUSER },
                            onExtract = { page = FlowPage.EXTRACT },
                            onTerminal = { page = FlowPage.TERMINAL },
                            onSettings = { page = FlowPage.SETTINGS },
                        )
                        FlowPage.ABOUT -> InfoScreen(onBack = {
                            if (start == RootFlowStart.ABOUT) onExit() else page = FlowPage.SETTINGS
                        })
                        FlowPage.CABLE -> ConnectScreen(
                            vm,
                            onBack = { page = FlowPage.HUB },
                            onUnlock = { page = FlowPage.UNLOCK },
                            onBootImage = { page = FlowPage.BOOT_IMAGE },
                        )
                        FlowPage.UNLOCK -> UnlockScreen(vm, onBack = { page = FlowPage.CABLE }, onNext = { page = FlowPage.BOOT_IMAGE })
                        FlowPage.BOOT_IMAGE -> BootImageScreen(vm, onBack = { page = FlowPage.CABLE }, onNext = { page = FlowPage.PATCH })
                        FlowPage.PATCH -> PatchScreen(
                            vm,
                            onBack = { page = FlowPage.BOOT_IMAGE },
                            onNext = { page = if (vm.mode == RootMode.TEMPORARY) FlowPage.BOOT_ONCE else FlowPage.FLASH },
                        )
                        FlowPage.FLASH -> FlashScreen(vm, onBack = { page = FlowPage.PATCH }, onNext = { page = FlowPage.VERIFY })
                        FlowPage.BOOT_ONCE -> BootOnceScreen(vm, onBack = { page = FlowPage.PATCH }, onNext = { page = FlowPage.VERIFY })
                        FlowPage.VERIFY -> VerifyScreen(
                            vm,
                            onBack = { page = if (vm.mode == RootMode.TEMPORARY) FlowPage.BOOT_ONCE else FlowPage.FLASH },
                            onDone = { page = FlowPage.HUB },
                        )
                        FlowPage.LOCAL_ROOT -> LocalRootScreen(vm, onBack = { page = FlowPage.HUB })
                        FlowPage.RESTORE -> RestoreScreen(vm, onBack = { page = FlowPage.HUB })
                        FlowPage.SUPERUSER -> SuperuserScreen(onBack = { page = FlowPage.HUB })
                        FlowPage.EXTRACT -> Column(Modifier.fillMaxSize()) {
                            Box(Modifier.padding(horizontal = 18.dp)) { BackButton { page = FlowPage.HUB } }
                            ExtractScreen(extract)
                        }
                        FlowPage.TERMINAL -> Column(Modifier.fillMaxSize()) {
                            Box(Modifier.padding(horizontal = 18.dp)) { BackButton { page = FlowPage.HUB } }
                            TerminalScreen(term, vm)
                        }
                        FlowPage.SETTINGS -> Column(Modifier.fillMaxSize()) {
                            Box(Modifier.padding(horizontal = 18.dp)) { BackButton { page = FlowPage.HUB } }
                            SettingsScreen(onAbout = { page = FlowPage.ABOUT })
                        }
                    }
                }
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun Hub(
    onExit: () -> Unit,
    onTemporary: () -> Unit,
    onPermanent: () -> Unit,
    onLocal: () -> Unit,
    onRestore: () -> Unit,
    onSetup: () -> Unit,
    onExtract: () -> Unit,
    onTerminal: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onExit)
        ScreenTitle("Root tools", "Get root, finish the setup and look after the phone")

        UpdateCard(compact = true)

        Section("Get root")
        SettingsRow(I.Usb, "Temporary root over a cable", "Root another phone until it restarts", onTemporary)
        SettingsRow(I.Lock, "Permanent root over a cable", "Unlock, patch and flash another phone", onPermanent)
        SettingsRow(I.Phone, "Root this phone", "Use root this phone already has to patch its own boot image", onLocal)
        SettingsRow(I.Refresh, "Restore stock", "Put the original boot image back on this phone", onRestore)

        Section("After rooting")
        SettingsRow(I.Shield, "Finish setup", "Complete the root daemon's setup on a freshly patched phone", onSetup)

        Section("Tools")
        SettingsRow(I.Extract, "Extract partitions", "Copy partitions off this phone", onExtract)
        SettingsRow(I.Terminal, "Terminal", "Run fastboot and adb commands", onTerminal)
        SettingsRow(I.Settings, "Updates and feel", "App updates, theme and haptic feedback", onSettings)
        Spacer(Modifier.height(12.dp))
    }
}
