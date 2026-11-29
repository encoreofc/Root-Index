package com.rootindex.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.rootindex.app.ui.BootImageScreen
import com.rootindex.app.ui.ConnectScreen
import com.rootindex.app.ui.InfoScreen
import com.rootindex.app.ui.RootTheme
import com.rootindex.app.ui.UnlockScreen
import com.rootindex.app.ui.appBackground

private const val MAIN = 0
private const val ABOUT = 1
private const val UNLOCK = 2
private const val BOOT_IMAGE = 3

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RootTheme {
                var page by rememberSaveable { mutableIntStateOf(MAIN) }
                BackHandler(enabled = page != MAIN) { page = MAIN }

                Box(Modifier.fillMaxSize().appBackground().statusBarsPadding()) {
                    when (page) {
                        ABOUT -> InfoScreen(onBack = { page = MAIN })
                        UNLOCK -> UnlockScreen(vm, onBack = { page = MAIN }, onNext = { page = BOOT_IMAGE })
                        BOOT_IMAGE -> BootImageScreen(vm, onBack = { page = MAIN })
                        else -> ConnectScreen(
                            vm,
                            onAbout = { page = ABOUT },
                            onUnlock = { page = UNLOCK },
                            onBootImage = { page = BOOT_IMAGE }
                        )
                    }
                }
            }
        }
    }
}
