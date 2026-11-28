package com.rootindex.app.data.model

enum class RootType(val key: String) {
    PERSISTENT("persistent"), // bootloader unlock + flash (Magisk / KernelSU / APatch)
    TEMP("temp")              // exploit based, gone after reboot
}

/** One community bucket: persistent => patch "*", temp => one bucket per security patch. */
data class Bucket(val rootType: String, val patch: String, val success: Int, val fail: Int) {
    val total get() = success + fail
    val status get() = statusOf(success, fail)
}

data class ModelRef(val name: String, val codename: String)

enum class Status(val label: String) {
    UNVERIFIED("Unverified"),
    LIKELY("Likely"),
    CONFIRMED("Confirmed"),
    MIXED("Mixed results"),
    NOT_POSSIBLE("Not possible")
}

const val MIN_SAMPLE = 3

/** Pure arithmetic on distinct-device votes. No boolean "is_rooted" anywhere. */
fun statusOf(success: Int, fail: Int): Status {
    val n = success + fail
    if (n == 0) return Status.UNVERIFIED
    if (n < MIN_SAMPLE) return if (success > fail) Status.LIKELY else Status.UNVERIFIED
    val rate = success.toDouble() / n
    return when {
        rate >= 0.8 -> Status.CONFIRMED
        rate <= 0.2 -> Status.NOT_POSSIBLE
        else -> Status.MIXED
    }
}
