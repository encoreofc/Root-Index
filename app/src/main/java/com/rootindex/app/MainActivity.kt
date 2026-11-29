package com.rootindex.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rootindex.app.ui.C
import com.rootindex.app.ui.CheckScreen
import com.rootindex.app.ui.DatabaseScreen
import com.rootindex.app.ui.DeviceScreen
import com.rootindex.app.ui.Hairline
import com.rootindex.app.ui.HomeScreen
import com.rootindex.app.ui.I
import com.rootindex.app.ui.Ico
import com.rootindex.app.ui.InfoScreen
import com.rootindex.app.ui.RootTheme
import com.rootindex.app.ui.T
import com.rootindex.app.ui.appBackground

private enum class Tab(val label: String) {
    HOME("Home"),
    CHECK("Root Check"),
    DATABASE("Database");

    val icon: ImageVector
        get() = when (this) {
            HOME -> I.Home
            CHECK -> I.Shield
            DATABASE -> I.Database
        }
}

/** Pages opened on top of the Home tab. */
private const val NONE = 0
private const val DEVICE = 1
private const val ABOUT = 2

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RootTheme {
                var tab by rememberSaveable { mutableIntStateOf(0) }
                var page by rememberSaveable { mutableIntStateOf(NONE) }
                BackHandler(enabled = tab != 0 || page != NONE) {
                    when {
                        page == ABOUT -> page = DEVICE
                        page == DEVICE -> page = NONE
                        else -> tab = 0
                    }
                }
                val holder = rememberSaveableStateHolder()
                Column(Modifier.fillMaxSize().appBackground().statusBarsPadding()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        // Keeps each tab's scroll position while the user switches around.
                        holder.SaveableStateProvider("$tab-$page") {
                            when {
                                page == DEVICE -> DeviceScreen(vm, onBack = { page = NONE }, onAbout = { page = ABOUT })
                                page == ABOUT -> InfoScreen(onBack = { page = DEVICE })
                                Tab.entries[tab] == Tab.HOME -> HomeScreen(vm, onOpenDevice = { page = DEVICE })
                                Tab.entries[tab] == Tab.CHECK -> CheckScreen(vm)
                                else -> DatabaseScreen()
                            }
                        }
                    }
                    BottomBar(tab) { tab = it; page = NONE }
                }
            }
        }
    }
}

@Composable
private fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().background(C.solid).navigationBarsPadding()) {
        Hairline()
        Row(Modifier.fillMaxWidth()) {
            Tab.entries.forEachIndexed { i, t ->
                val sel = i == selected
                val tint = if (sel) C.ink else C.muted
                Column(
                    Modifier
                        .weight(1f)
                        .selectable(selected = sel, role = Role.Tab) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .size(width = 68.dp, height = 36.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (sel) C.ink.copy(alpha = 0.09f) else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) { Ico(t.icon, tint, 26.dp) }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        t.label,
                        style = T.small.copy(
                            color = if (sel) C.text else C.muted,
                            fontSize = 14.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                        )
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}
