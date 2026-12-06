package com.hermessu.app.manager

import android.os.Parcelable
import com.hermessu.app.R
import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import com.hermessu.app.manager.Natives.Profile.RootProfileFlag

/**
 * @author weishu
 * @date 2022/12/8.
 */
object Natives {
    // minimal supported kernel version
    // 10915: allowlist breaking change, add app profile
    // 10931: app profile struct add 'version' field
    // 10946: add capabilities
    // 10977: change groups_count and groups to avoid overflow write
    // 11071: Fix the issue of failing to set a custom SELinux type.
    // 12143: breaking: new supercall impl
    // 32310: new get_allow_list ioctl
    // 32336: new set_sepolicy ioctl
    // 32377: add set_init_pgrp ioctl
    // 32513: add uapi version
    const val MINIMAL_SUPPORTED_KERNEL = 32513

    // The full version string of the root engine, or null when there is no root.
    fun getFullVersion(): String? = RootEngine.versionName.ifBlank { null }
    const val MINIMAL_SUPPORTED_KERNEL_FULL = "v3.0.0"

    // 12040: Support disable sucompat mode
    const val KERNEL_SU_DOMAIN = "u:r:ksu:s0"

    const val ROOT_UID = 0
    const val ROOT_GID = 0

    fun isVersionLessThan(v1Full: String, v2Full: String): Boolean {
        fun extractVersionParts(version: String): List<Int> {
            val match = Regex("""v\d+(\.\d+)*""").find(version)
            val simpleVersion = match?.value ?: version
            return simpleVersion.trimStart('v').split('.').map { it.toIntOrNull() ?: 0 }
        }

        val v1Parts = extractVersionParts(v1Full)
        val v2Parts = extractVersionParts(v2Full)
        val maxLength = maxOf(v1Parts.size, v2Parts.size)
        for (i in 0 until maxLength) {
            val num1 = v1Parts.getOrElse(i) { 0 }
            val num2 = v2Parts.getOrElse(i) { 0 }
            if (num1 != num2) return num1 < num2
        }
        return false
    }

    val version: Int
        get() = RootEngine.versionCode

    val isSafeMode: Boolean
        get() = false

    val isLkmMode: Boolean
        get() = false

    val isLkmBundled: Boolean
        get() = false

    val isLateLoadMode: Boolean
        get() = false

    // True when this app can get root from the engine on this phone (see RootEngine).
    val isManager: Boolean
        get() = RootEngine.hasRoot

    val isPrBuild: Boolean
        get() = false

    fun uidShouldUmount(uid: Int): Boolean = false

    /**
     * Get the profile of the given package.
     * @param key usually the package name
     * @return return null if failed.
     */
    fun getAppProfile(key: String?, uid: Int): Profile =
        Profile(name = key.orEmpty(), currentUid = uid, allowSu = RootEngine.isAllowed(uid))

    fun setAppProfile(profile: Profile?): Boolean =
        profile != null && RootEngine.setAllowed(profile.currentUid, profile.allowSu)

    /**
     * `su` compat mode can be disabled temporarily.
     *  0: disabled
     *  1: enabled
     *  negative : error
     */
    fun isSuEnabled(): Boolean = RootEngine.hasRoot
    fun setSuEnabled(enabled: Boolean): Boolean = false

    /**
     * Kernel module umount can be disabled temporarily.
     *  0: disabled
     *  1: enabled
     *  negative : error
     */
    fun isKernelUmountEnabled(): Boolean = false
    fun setKernelUmountEnabled(enabled: Boolean): Boolean = false

    /**
     * SELinux hide can be disabled temporarily.
     *  0: disabled
     *  1: enabled
     *  negative : error
     */
    fun isSelinuxHideEnabled(): Boolean = false
    fun setSelinuxHideEnabled(enabled: Boolean): Int = -1

    
    fun isAvcSpoofEnabled(): Boolean = false
    fun setAvcSpoofEnabled(enabled: Boolean): Boolean = false

    /**
     * Mount hide can be disabled temporarily.
     *  0: disabled
     *  1: enabled
     *  negative : error
     */
    fun isMountHideEnabled(): Boolean = false
    fun setMountHideEnabled(enabled: Boolean): Int = -1

    /**
     * Get the user name for the uid.
     */
    fun getUserName(uid: Int): String? = null

    fun getSuperuserCount(): Int = RootEngine.allowedCount()

    fun getHookType(): String = ""

    private const val NON_ROOT_DEFAULT_PROFILE_KEY = "$"
    private const val NOBODY_UID = 9999

    fun setDefaultUmountModules(umountModules: Boolean): Boolean {
        Profile(
            NON_ROOT_DEFAULT_PROFILE_KEY,
            NOBODY_UID,
            false,
            umountModules = umountModules
        ).let {
            return setAppProfile(it)
        }
    }

    fun isDefaultUmountModules(): Boolean {
        getAppProfile(NON_ROOT_DEFAULT_PROFILE_KEY, NOBODY_UID).let {
            return it.umountModules
        }
    }

    // There is no kernel interface to match against, so the two sides always agree.
    val kernelUAPIVersion: Int
        get() = UAPI_VERSION

    val managerUAPIVersion: Int
        get() = UAPI_VERSION

    /** Never on: the engine either answers (full pages) or there is no root at all. */
    fun isPreviewMode(): Boolean = false

    /** Whether the Superuser and Modules pages can work, which they can once the engine has given root. */
    fun isFullFeatured(): Boolean = isManager

    @Keep
    @Immutable
    @Parcelize
    @Serializable
    data class Profile(
        // and there is a default profile for root and non-root
        val name: String,
        // current uid for the package, this is convivent for kernel to check
        // if the package name doesn't match uid, then it should be invalidated.
        val currentUid: Int = 0,

        // if this is true, kernel will grant root permission to this package
        val allowSu: Boolean = false,

        // these are used for root profile
        val rootUseDefault: Boolean = true,
        val rootTemplate: String? = null,
        val uid: Int = ROOT_UID,
        val gid: Int = ROOT_GID,
        val groups: List<Int> = mutableListOf(),
        val capabilities: List<Int> = mutableListOf(),
        val context: String = KERNEL_SU_DOMAIN,
        val namespace: Int = Namespace.INHERITED.ordinal,

        val nonRootUseDefault: Boolean = true,
        val umountModules: Boolean = true,
        var rules: String = "", // this field is save in ksud!!

        val flags: Long = FLAG_KSU_NO_NEW_PRIVS,
    ) : Parcelable {
        @Keep
        enum class RootProfileFlag(val display: String, val desc: Int) {
            NO_NEW_PRIVS(
                "NO_NEW_PRIVS",
                R.string.profile_flags_desc_no_new_privs
            )
        }

        enum class Namespace {
            INHERITED,
            GLOBAL,
            INDIVIDUAL,
        }

        constructor() : this("")
    }

    const val FLAG_KSU_NO_NEW_PRIVS = 1L

    private const val UAPI_VERSION = 1
}

fun List<RootProfileFlag>.toRawFlags(): Long =
    fold(0L) { acc, flag -> acc.or(1L.shl(flag.ordinal)) }

fun List<RootProfileFlag>.toOrdinalList(): List<Int> =
    map { it.ordinal }

fun Long.toRootProfileFlags(): List<RootProfileFlag> =
    RootProfileFlag.entries.filter { 1L.shl(it.ordinal).and(this) != 0L }.toList()
