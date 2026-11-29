package com.rootindex.app.data.guide

/**
 * What to expect from each maker before trying to unlock. Gathered in November 2026 from public reports;
 * makers change these rules often, so the app says so and never blocks anything based on this list.
 */
object BrandGuide {

    enum class Support(val label: String) {
        USUAL("Usual steps"),
        CHECK("Check first"),
        SEPARATE("Maker's approval"),
        NO("Not supported")
    }

    data class Brand(val name: String, val support: Support, val notes: String)

    const val AS_OF = "November 2026"

    val BRANDS = listOf(
        Brand(
            "Google Pixel", Support.USUAL,
            "Turn on OEM unlocking in Developer options, then use Unlock in this app. Pixels locked to a carrier cannot be unlocked."
        ),
        Brand(
            "Nothing", Support.USUAL,
            "Reported to use the usual steps: OEM unlocking, then Unlock in this app."
        ),
        Brand(
            "OnePlus", Support.CHECK,
            "Many global models have used the usual steps. Some carrier or China-market models need a token or an application, " +
                "and rules may have tightened. Check your exact model and software version first."
        ),
        Brand(
            "Xiaomi, Redmi, POCO", Support.SEPARATE,
            "Needs Xiaomi's approval and Xiaomi's own unlock tool on a Windows PC, with waiting periods and account limits. " +
                "This app cannot do that unlock. Do it first, then use the later steps here."
        ),
        Brand(
            "Motorola", Support.SEPARATE,
            "Supported models need an unlock code from Motorola's website. This app cannot send the code yet. " +
                "Many carrier models are excluded."
        ),
        Brand(
            "Sony", Support.SEPARATE,
            "Supported models need an unlock code from Sony's developer website. This app cannot send the code yet."
        ),
        Brand(
            "OPPO, realme", Support.CHECK,
            "Reported to be possible only on selected models, mostly China-market, through the maker's application. " +
                "Assume it is not possible unless you have confirmed your model."
        ),
        Brand(
            "vivo, iQOO", Support.NO,
            "No public unlock program has been reported."
        ),
        Brand(
            "Samsung", Support.NO,
            "Samsung phones do not use standard fastboot, so this app cannot work with them. " +
                "One UI 8 also appears to remove the OEM unlocking option."
        ),
        Brand(
            "Huawei", Support.NO,
            "Unlock codes stopped for products launched after May 2018."
        )
    )
}
