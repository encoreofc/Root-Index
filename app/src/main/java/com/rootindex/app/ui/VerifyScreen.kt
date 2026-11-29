package com.rootindex.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rootindex.app.MainViewModel
import com.rootindex.app.ManagerState
import com.rootindex.app.VerifyPhase
import com.rootindex.app.VerifyState
import com.rootindex.app.WizardStep
import com.rootindex.app.data.adb.RootCheck

@Composable
fun VerifyScreen(vm: MainViewModel, onBack: () -> Unit, onDone: () -> Unit) {
    val verify = vm.verify

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BackButton(onBack)
        StepIndicator(WizardStep.VERIFY)
        ScreenTitle("Reboot & verify", "Check root on the started phone")

        if (verify.phase == VerifyPhase.WORKING) {
            Panel {
                Column(
                    Modifier.fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(color = C.ink)
                    Text(verify.line ?: "Working", style = T.h2, textAlign = TextAlign.Center)
                }
            }
        } else {
            when (verify.phase) {
                VerifyPhase.DONE -> ResultCard(verify)
                VerifyPhase.FAILED -> ProblemCard("Could not check", listOfNotNull(verify.failure), null)
                else -> Unit
            }

            Section("On the target phone")
            Panel {
                InfoLine(I.Info, "Let it start into Android. The first start can take a few minutes. After an unlock it begins with setup again.")
                Hairline()
                InfoLine(I.Usb, "Turn on Developer options, then USB debugging. Connect the cable and allow debugging when asked.")
                Hairline()
                InfoLine(I.Chip, "Install the root manager app with the button below. Open it on the target phone and finish any setup it asks for.")
                Hairline()
                InfoLine(I.Check, "When a root request appears for Shell, allow it. If none appears, allow Shell in the manager app.")
            }

            ManagerPanel(vm.manager)
            GhostButton(
                if (vm.manager.ok == true) "Install the root manager app again" else "Install the root manager app",
                enabled = !vm.manager.working
            ) { vm.installManager() }

            PrimaryButton(
                if (verify.phase == VerifyPhase.IDLE) "Check root" else "Check again",
                I.Check,
                enabled = !vm.manager.working
            ) { vm.verifyRoot() }
            if (verify.report?.outcome == RootCheck.Outcome.WORKING) GhostButton("Back to start") { onDone() }
        }
    }
}

@Composable
private fun ManagerPanel(manager: ManagerState) {
    if (manager.working) {
        Panel {
            Column(
                Modifier.fillMaxWidth().padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = C.ink)
                Text(manager.line ?: "Working", style = T.body, textAlign = TextAlign.Center)
            }
        }
    } else if (manager.message != null) {
        Panel(tint = if (manager.ok == true) C.ok else C.bad) {
            InfoLine(if (manager.ok == true) I.Check else I.Close, manager.message)
        }
    }
}

@Composable
private fun ResultCard(verify: VerifyState) {
    val report = verify.report ?: return
    val (title, body) = when (report.outcome) {
        RootCheck.Outcome.WORKING -> "Root works" to "A command ran as root on the phone."
        RootCheck.Outcome.NOT_GRANTED ->
            "Root is installed, but not allowed yet" to "The su command is there. Allow Shell in the root manager app, then check again."
        RootCheck.Outcome.NOT_FOUND ->
            "No root found" to "The phone has no su command. If it was just flashed, finish the manager app's setup and check again."
    }
    val tint = when (report.outcome) {
        RootCheck.Outcome.WORKING -> C.ok
        RootCheck.Outcome.NOT_GRANTED -> C.mixed
        RootCheck.Outcome.NOT_FOUND -> C.bad
    }
    Panel(tint = tint) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(if (report.outcome == RootCheck.Outcome.WORKING) I.Check else I.Info, tint = tint)
            Text(title, style = T.h2)
            Text(body, style = T.small)
            if (report.model != null) Text("Checked phone: ${report.model}", style = T.small)
            if (verify.samePhone == false) {
                Text("This is not the phone that was connected in fastboot.", style = T.small.copy(color = C.bad))
            }
        }
    }
}
