package com.rootindex.app.data.adb

/** Plain-language reading of what the phone's package installer printed. */
object InstallResult {

    fun succeeded(output: String): Boolean = output.lineSequence().any { it.trim() == "Success" }

    fun explain(output: String): String = when {
        "INSTALL_FAILED_USER_RESTRICTED" in output ->
            "The phone blocks installs over USB. Turn on \"Install via USB\" in its Developer options, then try again."
        "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in output ->
            "A differently signed copy is already on the phone. Remove it there first."
        "INSTALL_FAILED_VERSION_DOWNGRADE" in output ->
            "A newer version is already on the phone."
        "INSTALL_FAILED_INSUFFICIENT_STORAGE" in output ->
            "The phone does not have enough free storage."
        else -> "The phone did not install it."
    }
}
