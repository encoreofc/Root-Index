package com.rootindex.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rootindex.app.ui.C
import com.rootindex.app.ui.CheckScreen
import com.rootindex.app.ui.DatabaseScreen
import com.rootindex.app.ui.Hairline
import com.rootindex.app.ui.Ico
import com.rootindex.app.ui.InfoScreen
import com.rootindex.app.ui.RootTheme
import com.rootindex.app.ui.T

private enum class Tab(val label: String, @DrawableRes val icon: Int) {
    CHECK("Check", R.drawable.ic_scan),
    DATABASE("Database", R.drawable.ic_database),
    ABOUT("About", R.drawable.ic_info)
}

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RootTheme {
                var tab by rememberSaveable { mutableIntStateOf(0) }
                Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (Tab.entries[tab]) {
                            Tab.CHECK -> CheckScreen(vm)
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
    Column(Modifier.fillMaxWidth().background(C.surface).navigationBarsPadding()) {
        Hairline()
        Row(Modifier.fillMaxWidth()) {
            Tab.entries.forEachIndexed { i, t ->
                val sel = i == selected
                val tint = if (sel) C.accent else C.muted
                Column(
                    Modifier
                        .weight(1f)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.fillMaxWidth(0.35f).height(2.dp).background(if (sel) C.accent else Color.Transparent))
                    Spacer(Modifier.height(9.dp))
                    Ico(t.icon, tint, 22.dp)
                    Spacer(Modifier.height(4.dp))
                    Text(t.label, style = T.small.copy(color = tint, fontSize = 11.sp))
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}
