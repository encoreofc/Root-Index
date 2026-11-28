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
import com.rootindex.app.ui.I
import com.rootindex.app.ui.Ico
import com.rootindex.app.ui.InfoScreen
import com.rootindex.app.ui.RootTheme
import com.rootindex.app.ui.T
import com.rootindex.app.ui.appBackground

private enum class Tab(val label: String) {
    HOME("Home"),
    DEVICE("Device"),
    DATABASE("Database"),
    ABOUT("About");

    val icon: ImageVector
        get() = when (this) {
            HOME -> I.Shield
            DEVICE -> I.Phone
            DATABASE -> I.Database
            ABOUT -> I.Info
        }
}

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RootTheme {
                var tab by rememberSaveable { mutableIntStateOf(0) }
                BackHandler(enabled = tab != 0) { tab = 0 }
                Column(Modifier.fillMaxSize().appBackground().statusBarsPadding()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (Tab.entries[tab]) {
                            Tab.HOME -> CheckScreen(vm, onOpenDevice = { tab = Tab.DEVICE.ordinal })
                            Tab.DEVICE -> DeviceScreen(vm)
                            Tab.DATABASE -> DatabaseScreen()
                            Tab.ABOUT -> InfoScreen()
                        }
                    }
                    BottomBar(tab) { tab = it }
                }
            }
        }
    }
}

@Composable
private fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().background(C.surfaceSolid).navigationBarsPadding()) {
        Hairline()
        Row(Modifier.fillMaxWidth()) {
            Tab.entries.forEachIndexed { i, t ->
                val sel = i == selected
                val tint = if (sel) C.accent else C.muted
                Column(
                    Modifier
                        .weight(1f)
                        .selectable(selected = sel, role = Role.Tab) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .size(width = 60.dp, height = 32.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (sel) C.accent.copy(alpha = 0.18f) else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) { Ico(t.icon, tint, 24.dp) }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        t.label,
                        style = T.small.copy(
                            color = if (sel) C.text else C.muted,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                        )
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}
