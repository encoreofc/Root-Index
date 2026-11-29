package com.rootindex.app.data.model

import kotlin.math.roundToInt

/** Hints readable without root. null = this phone does not let apps read it. */
data class Signals(val oemUnlockSupported: Boolean?, val gkiKernel: Boolean?)

enum class Lock { LOCKED, UNLOCKED, UNKNOWN }

enum class FactorKind { OEM, COMMUNITY, KERNEL, BOOTLOADER }

/** [earned] null = unknown. */
data class Factor(val kind: FactorKind, val title: String, val detail: String, val earned: Int?, val max: Int)

/** [percent] null = not enough data to give a number. This is never stored in the database. */
data class Estimate(val percent: Int?, val label: String, val note: String, val factors: List<Factor>)

/** True for GKI release strings such as 5.10.101-android12-9-g30979850fc20. */
fun isGkiKernel(release: String?): Boolean? {
    if (release.isNullOrBlank()) return null
    val m = Regex("""^(\d+)\.(\d+)\.\d+-android\d+-""").find(release) ?: return false
    val major = m.groupValues[1].toInt()
    val minor = m.groupValues[2].toInt()
    return major > 5 || (major == 5 && minor >= 10)
}

/**
 * Estimate for PERSISTENT root: OEM unlock 40, community 35, GKI kernel 15, already unlocked 10.
 * Capped at 95; only a verified persistent root on this phone shows 100.
 * [community] is null when the database could not be read.
 */
fun estimate(signals: Signals?, lock: Lock, community: Bucket?, communityKnown: Boolean, provenHere: Boolean): Estimate {
    val unlocked = lock == Lock.UNLOCKED
    // An unlocked bootloader is itself proof that unlocking is supported.
    val oem: Boolean? = if (unlocked) true else signals?.oemUnlockSupported
    val worked = community?.success ?: 0
    val failed = community?.fail ?: 0
    val reports = worked + failed

    val factors = listOf(
        Factor(
            FactorKind.OEM, "OEM unlock",
            when (oem) { true -> "Supported"; false -> "Not supported"; null -> "Hidden" },
            oem?.let { if (it) 40 else 0 }, 40
        ),
        Factor(
            FactorKind.COMMUNITY, "Community",
            when {
                !communityKnown -> "Offline"
                reports == 0 -> "No reports"
                else -> "$worked of $reports worked"
            },
            // Fewer than three reports cannot earn the full weight.
            if (!communityKnown || reports == 0) null else (35.0 * worked / maxOf(reports, 3)).roundToInt(), 35
        ),
        Factor(
            FactorKind.KERNEL, "Kernel",
            when (signals?.gkiKernel) { true -> "GKI"; false -> "Not GKI"; null -> "Unknown" },
            signals?.gkiKernel?.let { if (it) 15 else 0 }, 15
        ),
        Factor(
            FactorKind.BOOTLOADER, "Bootloader",
            when (lock) { Lock.UNLOCKED -> "Unlocked"; Lock.LOCKED -> "Locked"; Lock.UNKNOWN -> "Unknown" },
            when (lock) { Lock.UNLOCKED -> 10; Lock.LOCKED -> 0; Lock.UNKNOWN -> null }, 10
        )
    )

    if (provenHere) return Estimate(100, "Proven", "Persistent root verified on this phone.", factors)
    if (oem == null && worked == 0) {
        return Estimate(null, "Not enough data", "OEM unlock support cannot be read and no one has rooted this model yet.", factors)
    }
    val percent = factors.sumOf { it.earned ?: 0 }.coerceAtMost(95)
    val label = when {
        percent >= 70 -> "Root likely"
        percent >= 40 -> "Root possible"
        else -> "Root unlikely"
    }
    val note = if (failed > worked) "Warning: most reports for this model failed." else "Persistent root estimate. Not proof yet."
    return Estimate(percent, label, note, factors)
}
