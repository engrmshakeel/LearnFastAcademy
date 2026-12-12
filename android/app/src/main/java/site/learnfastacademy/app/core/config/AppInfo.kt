package site.learnfastacademy.app.core.config

import site.learnfastacademy.app.BuildConfig

/** Single source of truth for app identity and release metadata. */
object AppInfo {
    const val NAME = "Learn Fast Academy"
    const val DOMAIN = "learnfastacademy.site"
    const val WEBSITE = "https://learnfastacademy.site"
    val VERSION_NAME: String = BuildConfig.VERSION_NAME   // "1.2"
    val VERSION_CODE: Int = BuildConfig.VERSION_CODE      // 2
    /** Configurable via -PLFA_API_BASE_URL; defaults to https://learnfastacademy.site/api/ */
    val API_BASE_URL: String = BuildConfig.API_BASE_URL

    /** Generic client identifier sent to the API (no personal data). */
    val USER_AGENT: String
        get() = "LearnFastAcademy/$VERSION_NAME (Android ${android.os.Build.VERSION.RELEASE}; build $VERSION_CODE)"
}
