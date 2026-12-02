package com.hermessu.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermessu.app.data.extract.PartitionCatalog
import com.hermessu.app.data.server.BlobDownload
import com.hermessu.app.data.server.Contribute
import com.hermessu.app.data.server.MatchResult
import com.hermessu.app.data.server.MatchResult.Verdict
import com.hermessu.app.data.server.ServerCheck

/**
 * Asks the RootIndex server whether it already holds files for this exact build. Nothing is sent until the
 * button is pressed, and what is sent is only the build details (fingerprint, vbmeta digest, model).
 * The answer is always written out in words; the border colour only backs it up.
 */
@Composable
fun ServerCard(
    state: ServerCheck.State,
    download: BlobDownload.State,
    onCheck: () -> Unit,
    onDownload: (MatchResult.Image) -> Unit
) {
    val tint: Color? = if (state is ServerCheck.State.Done) verdictTint(state.match.verdict) else null
    Panel(tint = tint) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("SERVER DATABASE", style = T.section)
            when (state) {
                ServerCheck.State.Idle -> {
                    Text(
                        "Ask the RootIndex server whether files for this exact build are already stored. " +
                            "If they are, you can download them here, no root needed. " +
                            "Only the build details are sent, nothing from your storage.",
                        style = T.small
                    )
                    GhostButton("Check this phone", onClick = onCheck)
                }
                ServerCheck.State.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = C.ink, strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Asking the server", style = T.body)
                }
                is ServerCheck.State.Failed -> {
                    Text(state.message, style = T.small)
                    GhostButton("Try again", onClick = onCheck)
                }
                is ServerCheck.State.Done -> DoneBody(state, download, onCheck, onDownload)
            }
        }
    }
}

@Composable
private fun DoneBody(
    state: ServerCheck.State.Done,
    download: BlobDownload.State,
    onCheck: () -> Unit,
    onDownload: (MatchResult.Image) -> Unit
) {
    val id = state.identity
    val match = state.match

    Text(headline(match.verdict), style = T.h2)
    Text(explain(match, id.hasDigest), style = T.small)

    val busy = download is BlobDownload.State.Working
    val images = match.exact?.images.orEmpty()
    images.forEach { im ->
        Text(
            "${im.part} · ${PartitionCatalog.formatSize(im.size)} · ${tierText(im)}",
            style = T.mono
        )
        GhostButton(
            if (im.conflict && !im.recommended) "Download ${im.part}.img (less common copy)" else "Download ${im.part}.img",
            enabled = !busy
        ) { onDownload(im) }
    }
    if (images.any { !it.confirmed }) {
        Text(
            "Unverified means only one phone has sent that file so far. Flash it only if you can put the original back.",
            style = T.small
        )
    }
    when (download) {
        is BlobDownload.State.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), color = C.ink, strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text(download.text, style = T.body)
        }
        is BlobDownload.State.Done ->
            Text("Saved ${download.name}. Its SHA-256 matches the database.", style = T.small.copy(color = C.ok))
        is BlobDownload.State.Failed ->
            Text("${download.part}: ${download.message}", style = T.small.copy(color = C.bad))
        BlobDownload.State.Idle -> Unit
    }

    Hairline()
    Text(listOf(id.brand, id.model).filter { it.isNotEmpty() }.joinToString(" "), style = T.body)
    Text(id.fingerprint, style = T.mono, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(
        "vbmeta digest: " + if (id.hasDigest) id.vbmetaDigest.take(16) + "…" else "not readable on this phone",
        style = T.mono
    )
    GhostButton("Check again", onClick = onCheck)
}

private fun verdictTint(v: Verdict): Color? = when (v) {
    Verdict.EXACT_WITH_FILES -> C.ok
    Verdict.EXACT_NO_FILES, Verdict.SAME_FINGERPRINT -> C.mixed
    Verdict.OTHER_BUILDS, Verdict.NOT_KNOWN -> null
}

private fun headline(v: Verdict): String = when (v) {
    Verdict.EXACT_WITH_FILES -> "Files for this exact build are available"
    Verdict.EXACT_NO_FILES -> "This exact build is known, but no files are stored yet"
    Verdict.SAME_FINGERPRINT -> "Same fingerprint, but not a verified exact match"
    Verdict.OTHER_BUILDS -> "Only other builds of this model are known"
    Verdict.NOT_KNOWN -> "This build is not in the database yet"
}

private fun explain(m: MatchResult, hasDigest: Boolean): String = when (m.verdict) {
    Verdict.EXACT_WITH_FILES ->
        "Fingerprint and vbmeta digest both match. A file marked confirmed was sent by several different phones."
    Verdict.EXACT_NO_FILES ->
        "Nobody has uploaded this build's files yet."
    Verdict.SAME_FINGERPRINT ->
        if (hasDigest) {
            "${m.sameFingerprint} stored build(s) have this fingerprint but a different vbmeta digest. " +
                "Their files are not safe to flash on this phone."
        } else {
            "This phone does not show its vbmeta digest, so an exact match cannot be proven. " +
                "${m.sameFingerprint} stored build(s) share the fingerprint."
        }
    Verdict.OTHER_BUILDS ->
        "${m.otherBuilds} other build(s) of this model are stored. They are not safe to flash on this build."
    Verdict.NOT_KNOWN ->
        "Nothing is stored for this model yet."
}

private fun tierText(im: MatchResult.Image): String {
    val phones = if (im.installs == 1) "1 phone" else "${im.installs} phones"
    val base = if (im.confirmed) "confirmed by $phones" else "unverified, $phones"
    return if (im.conflict) "$base, a different copy exists" else base
}

/**
 * Shown on the result screen after an extraction: offers the boot-chain files that were just saved to the
 * RootIndex database. Nothing is sent until the button is pressed. The card says what is sent and what is
 * checked first; afterwards it lists, per file, what happened, in words with a coloured dot.
 */
@Composable
fun ContributeCard(
    state: Contribute.State,
    count: Int,
    onShare: () -> Unit,
    live: Boolean = false,
    onClose: (() -> Unit)? = null,
    blockedReason: String? = null
) {
    Panel {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("SERVER DATABASE", style = T.section)
            when (state) {
                Contribute.State.Idle -> {
                    if (blockedReason != null) {
                        Text(
                            "Only phones with temporary root can share boot files: their files are the untouched " +
                                "ones from the manufacturer, which is what other people need.",
                            style = T.small
                        )
                        Text(blockedReason, style = T.small)
                    } else {
                    Text(
                        if (live) {
                            "Share $count boot partition(s) of the running slot straight from this phone. " +
                                "Nothing is saved to storage first. Each one is read and checked in " +
                                "the app's private space, which is emptied afterwards. A partition that already " +
                                "carries a root tool, or has been changed, is never sent."
                        } else {
                            "Share $count boot file(s) from the running slot, so anyone with the same build can " +
                                "download them. Each file is read again and checked first. A file that already " +
                                "carries a root tool, or has been changed, is never sent."
                        },
                        style = T.small
                    )
                    Text(
                        "Sent: the file as it is, its SHA-256, and this phone's build details " +
                            "(fingerprint, vbmeta digest, model). Not sent: IMEI, serial number, accounts, " +
                            "location, or any other partition.",
                        style = T.small
                    )
                    PrimaryButton(if (live) "Share from this phone" else "Share boot files", I.Upload) { onShare() }
                    }
                }
                is Contribute.State.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = C.ink, strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(state.text, style = T.body)
                }
                is Contribute.State.Failed -> {
                    Text(state.message, style = T.small)
                    GhostButton("Try again", onClick = onShare)
                    if (onClose != null) GhostButton("Close", onClick = onClose)
                }
                is Contribute.State.Done -> {
                    val sent = state.results.count { it.outcome == Contribute.Outcome.UPLOADED }
                    val failed = state.results.count { it.outcome == Contribute.Outcome.FAILED }
                    Text(
                        when {
                            failed > 0 -> "$failed could not be sent"
                            sent > 0 -> "$sent uploaded"
                            else -> "Nothing needed to be sent"
                        },
                        style = T.h2
                    )
                    state.results.forEach { r ->
                        Row(verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                Text(r.node, style = T.body)
                                Text(r.note, style = T.small)
                            }
                            Spacer(Modifier.width(10.dp))
                            Tag(outcomeWord(r.outcome), outcomeTint(r.outcome))
                        }
                    }
                    if (failed > 0) GhostButton("Try again", onClick = onShare)
                    if (onClose != null) GhostButton("Close", onClick = onClose)
                }
            }
        }
    }
}

private fun outcomeWord(o: Contribute.Outcome): String = when (o) {
    Contribute.Outcome.UPLOADED -> "Uploaded"
    Contribute.Outcome.ALREADY_HAVE -> "Already stored"
    Contribute.Outcome.ALREADY_COUNTED -> "Already counted"
    Contribute.Outcome.SKIPPED -> "Not shared"
    Contribute.Outcome.FAILED -> "Failed"
}

private fun outcomeTint(o: Contribute.Outcome): Color = when (o) {
    Contribute.Outcome.UPLOADED, Contribute.Outcome.ALREADY_HAVE, Contribute.Outcome.ALREADY_COUNTED -> C.ok
    Contribute.Outcome.SKIPPED -> C.mixed
    Contribute.Outcome.FAILED -> C.bad
}
