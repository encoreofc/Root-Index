package com.rootindex.app.data.model

enum class RootType(val key: String) {
    PERSISTENT("persistent"), // bootloader unlock + flash (Magisk / KernelSU / APatch)
    TEMP("temp")              // exploit based, gone after reboot
}

/** One community bucket: persistent => patch "*", temp => one bucket per security patch. */
data class Bucket(val rootType: String, val patch: String, val success: Int, val fail: Int) {
    val status get() = statusOf(success, fail)
}

/** Distinct devices that rooted / failed on one model. */
data class ModelSummary(val brand: String, val name: String, val codename: String, val worked: Int, val failed: Int) {
    val status get() = statusOf(worked, failed)
}

enum class Status(val label: String) {
    UNVERIFIED("Unverified"),
    PROVEN("Proven"),
    MIXED("Mixed results"),
    FAILED("Failed")
}

/** A success vote exists only after the app verified real root, so one is enough to prove it can be done. */
fun statusOf(success: Int, fail: Int): Status = when {
    success > 0 && fail == 0 -> Status.PROVEN
    success > 0 -> Status.MIXED
    fail > 0 -> Status.FAILED
    else -> Status.UNVERIFIED
}
