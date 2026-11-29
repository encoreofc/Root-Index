package com.rootindex.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.rootindex.app.data.guide.BrandGuide

@Composable
fun BrandScreen(onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BackButton(onBack)
        ScreenTitle("Before you unlock", "Notes by brand, as of ${BrandGuide.AS_OF}")

        Panel {
            InfoLine(
                I.Info,
                "Unlocking erases the target phone and can affect its warranty and some apps. Makers change their rules, " +
                    "so check the maker's own page for your exact model."
            )
        }

        BrandGuide.BRANDS.forEach { brand ->
            Panel {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(brand.name, style = T.h2)
                    Tag(brand.support.label, brand.support.color())
                    Text(brand.notes, style = T.small)
                }
            }
        }
    }
}

private fun BrandGuide.Support.color(): Color = when (this) {
    BrandGuide.Support.USUAL -> C.ok
    BrandGuide.Support.CHECK -> C.mixed
    BrandGuide.Support.SEPARATE -> C.unknown
    BrandGuide.Support.NO -> C.bad
}
