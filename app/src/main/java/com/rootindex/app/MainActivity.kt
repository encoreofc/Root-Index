package com.rootindex.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.rootindex.app.ui.BootImageScreen
import com.rootindex.app.ui.BottomNav
import com.rootindex.app.ui.BrandScreen
import com.rootindex.app.ui.ConnectScreen
import com.rootindex.app.ui.ConsoleScreen
import com.rootindex.app.ui.FlashScreen
import com.rootindex.app.ui.InfoScreen
import com.rootindex.app.ui.LocalRootScreen
import com.rootindex.app.ui.PatchScreen
import com.rootindex.app.ui.RootTab
import com.rootindex.app.ui.RootTheme
import com.rootindex.app.ui.SettingsScreen
import com.rootindex.app.ui.SuperuserScreen
import com.rootindex.app.ui.UnlockScreen
import com.rootindex.app.ui.VerifyScreen
import com.rootindex.app.ui.appBackground

/**
 * TABS is the two-tab home (Home / Settings, bottom nav visible). Everything else is a full-screen
 * step reached from one of the two tabs, with its own back arrow and no bottom nav.
 */
private enum class Page { TABS, ABOUT, UNLOCK, BOOT_IMAGE, PATCH, FLASH, VERIFY, CONSOLE, BRANDS, LOCAL_ROOT, SUPERUSER }

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RootTheme {
                var page by rememberSaveable { mutableStateOf(Page.TABS) }
                var tab by rememberSaveable { mutableStateOf(RootTab.HOME) }

                BackHandler(enabled = page != Page.TABS || tab != RootTab.HOME) {
                    when (page) {
                        Page.PATCH -> page = Page.BOOT_IMAGE
                        Page.FLASH -> page = Page.PATCH
                        Page.VERIFY -> page = Page.FLASH
                        Page.ABOUT, Page.CONSOLE, Page.BRANDS, Page.SUPERUSER -> {
                            page = Page.TABS
                            tab = RootTab.SETTINGS
                        }
                        Page.UNLOCK, Page.BOOT_IMAGE, Page.LOCAL_ROOT -> page = Page.TABS
                        Page.TABS -> tab = RootTab.HOME
                    }
                }

                Column(Modifier.fillMaxSize().appBackground().statusBarsPadding()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (page) {
                            Page.ABOUT -> InfoScreen(onBack = { page = Page.TABS; tab = RootTab.SETTINGS })
                            Page.UNLOCK -> UnlockScreen(vm, onBack = { page = Page.TABS }, onNext = { page = Page.BOOT_IMAGE })
                            Page.BOOT_IMAGE -> BootImageScreen(vm, onBack = { page = Page.TABS }, onNext = { page = Page.PATCH })
                            Page.PATCH -> PatchScreen(vm, onBack = { page = Page.BOOT_IMAGE }, onNext = { page = Page.FLASH })
                            Page.FLASH -> FlashScreen(vm, onBack = { page = Page.PATCH }, onNext = { page = Page.VERIFY })
                            Page.VERIFY -> VerifyScreen(vm, onBack = { page = Page.FLASH }, onDone = { page = Page.TABS })
                            Page.CONSOLE -> ConsoleScreen(vm, onBack = { page = Page.TABS; tab = RootTab.SETTINGS })
                            Page.BRANDS -> BrandScreen(onBack = { page = Page.TABS; tab = RootTab.SETTINGS })
                            Page.SUPERUSER -> SuperuserScreen(onBack = { page = Page.TABS; tab = RootTab.SETTINGS })
                            Page.LOCAL_ROOT -> LocalRootScreen(vm, onBack = { page = Page.TABS })
                            Page.TABS -> when (tab) {
                                RootTab.HOME -> ConnectScreen(
                                    vm,
                                    onUnlock = { page = Page.UNLOCK },
                                    onBootImage = { page = Page.BOOT_IMAGE },
                                    onLocalRoot = { page = Page.LOCAL_ROOT }
                                )
                                RootTab.SETTINGS -> SettingsScreen(
                                    onAbout = { page = Page.ABOUT },
                                    onSuperuser = { page = Page.SUPERUSER },
                                    onConsole = { page = Page.CONSOLE },
                                    onBrands = { page = Page.BRANDS }
                                )
                            }
                        }
                    }
                    if (page == Page.TABS) {
                        BottomNav(current = tab, onSelect = { tab = it })
                    }
                }
            }
        }
    }
}
