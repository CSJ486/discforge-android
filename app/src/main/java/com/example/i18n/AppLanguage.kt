package com.example.i18n

import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

enum class AppLanguage(
    val code: String,
    val englishName: String,
    val nativeName: String,
    val bcp47Tag: String,
    val isRtl: Boolean = false
) {
    SYSTEM("system", "System Default", "System Default", ""),
    ARABIC("ar", "Arabic", "العربية", "ar", isRtl = true),
    CHINESE_SIMPLIFIED("zh-CN", "Chinese (Simplified)", "简体中文", "zh-CN"),
    CHINESE_TRADITIONAL("zh-TW", "Chinese (Traditional)", "繁體中文", "zh-TW"),
    CZECH("cs", "Czech", "Čeština", "cs"),
    DUTCH("nl", "Dutch", "Nederlands", "nl"),
    ENGLISH("en", "English", "English", "en"),
    FILIPINO("fil", "Filipino", "Filipino", "fil"),
    FINNISH("fi", "Finnish", "Suomi", "fi"),
    FRENCH("fr", "French", "Français", "fr"),
    GERMAN("de", "German", "Deutsch", "de"),
    GREEK("el", "Greek", "Ελληνικά", "el"),
    HINDI("hi", "Hindi", "हिन्दी", "hi"),
    INDONESIAN("id", "Indonesian", "Bahasa Indonesia", "id"),
    ITALIAN("it", "Italian", "Italiano", "it"),
    JAPANESE("ja", "Japanese", "日本語", "ja"),
    KOREAN("ko", "Korean", "한국어", "ko"),
    MALAY("ms", "Malay", "Bahasa Melayu", "ms"),
    POLISH("pl", "Polish", "Polski", "pl"),
    PORTUGUESE("pt", "Portuguese", "Português", "pt"),
    RUSSIAN("ru", "Russian", "Русский", "ru"),
    SPANISH("es", "Spanish", "Español", "es"),
    SWEDISH("sv", "Swedish", "Svenska", "sv"),
    THAI("th", "Thai", "ไทย", "th"),
    TURKISH("tr", "Turkish", "Türkçe", "tr"),
    UKRAINIAN("uk", "Ukrainian", "Українська", "uk"),
    VIETNAMESE("vi", "Vietnamese", "Tiếng Việt", "vi");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: SYSTEM

        fun resolveEffective(code: String?, deviceLocale: Locale = Locale.getDefault()): AppLanguage {
            val selected = fromCode(code)
            if (selected != SYSTEM) return selected
            return fromDeviceLocale(deviceLocale)
        }

        fun fromDeviceLocale(locale: Locale): AppLanguage {
            val lang = locale.language.lowercase(Locale.ROOT)
            val country = locale.country.uppercase(Locale.ROOT)
            val script = locale.script
            return when (lang) {
                "ar" -> ARABIC
                "zh" -> if (script.equals("Hant", true) || country in setOf("TW", "HK", "MO")) {
                    CHINESE_TRADITIONAL
                } else {
                    CHINESE_SIMPLIFIED
                }
                "cs" -> CZECH
                "nl" -> DUTCH
                "fil", "tl" -> FILIPINO
                "fi" -> FINNISH
                "fr" -> FRENCH
                "de" -> GERMAN
                "el" -> GREEK
                "hi" -> HINDI
                "id", "in" -> INDONESIAN
                "it" -> ITALIAN
                "ja" -> JAPANESE
                "ko" -> KOREAN
                "ms" -> MALAY
                "pl" -> POLISH
                "pt" -> PORTUGUESE
                "ru" -> RUSSIAN
                "es" -> SPANISH
                "sv" -> SWEDISH
                "th" -> THAI
                "tr" -> TURKISH
                "uk" -> UKRAINIAN
                "vi" -> VIETNAMESE
                else -> ENGLISH
            }
        }
    }
}

data class AppStrings(
    // Navigation & Destination Titles
    val navHome: String,
    val navAuthor: String,
    val navExplorer: String,
    val navTemplates: String,
    val navSettings: String,
    val back: String,
    val titleDashboard: String,
    val titleAuthor: String,
    val titleExplorer: String,
    val titleTemplates: String,
    val titleCapacity: String,
    val titleDiscDetails: String,
    val titleFloppyCreator: String,
    val titleConverter: String,
    val titleDiscUtils: String,
    val titleSettings: String,
    val titleAbout: String,
    val titleLicense: String,
    val titleOssLicenses: String,
    val titlePrivacyPolicy: String,

    // Dashboard
    val heroBadge: String,
    val openWorkspace: String,
    val sectionProjectStorage: String,
    val sectionDiscDetails: String,
    val sectionTools: String,
    val dashNewDiscTitle: String,
    val dashNewDiscSub: String,
    val dashOpenIsoTitle: String,
    val dashOpenIsoSub: String,
    val dashExtractIsoTitle: String,
    val dashExtractIsoSub: String,
    val dashBrowseContentsTitle: String,
    val dashBrowseContentsSub: String,
    val dashTemplatesTitle: String,
    val dashTemplatesSub: String,
    val dashFloppyTitle: String,
    val dashFloppySub: String,
    val dashConverterTitle: String,
    val dashConverterSub: String,
    val dashDiscUtilsTitle: String,
    val dashDiscUtilsSub: String,
    val dashCustomCapacityTitle: String,
    val dashCustomCapacitySub: String,
    val dashDiscDetailsTitle: String,
    val dashDiscDetailsSub: String,
    val dashSettingsTitle: String,
    val dashSettingsSub: String,
    val dashAboutTitle: String,
    val dashAboutSub: String,

    // DiscUsageIndicator & DiscDetailsDashboard
    val targetMedia: String,
    val filesAdded: String,
    val fsOverhead: String,
    val remaining: String,
    val overLimit: String,
    val estImage: String,
    val capacity: String,
    val targetDisc: String,
    val discDetailsEmptyHint: String,
    val loadOpticalDisc: String,
    val autoDetect: String,
    val discType: String,
    val discCapacity: String,
    val remainingFreeSpace: String,
    val imageFormat: String,
    val browseFiles: String,
    val fullDiscDetails: String,
    val openAnother: String,

    // Authoring
    val tabDiscContent: String,
    val tabFilesystemInfo: String,
    val tabBootOutput: String,
    val capacityButton: String,
    val createButton: String,
    val addFiles: String,
    val addAudioTracks: String,
    val addFolder: String,
    val newFolder: String,
    val clearAll: String,
    val albumAndSubcodes: String,
    val editCue: String,

    // Explorer
    val explorerTitle: String,
    val explorerSubtitle: String,
    val openCue: String,
    val openImage: String,
    val clearButton: String,
    val clearDiscButton: String,
    val noImageLoaded: String,
    val noImageDesc: String,
    val extractAll: String,
    val extractZip: String,
    val selectButton: String,
    val doneSelect: String,
    val editInAuthor: String,
    val viewCue: String,
    val copyProtectionDetected: String,
    val audioCdRipperTitle: String,
    val discDetailsDashboardTitle: String,
    val openIso: String,

    // Templates
    val templatesHeader: String,
    val templatesDesc: String,
    val allCategories: String,
    val legacyVcdTitle: String,
    val activeChip: String,

    // Settings & About
    val appearance: String,
    val themeSystem: String,
    val themeLight: String,
    val themeDark: String,
    val languageSection: String,
    val languageDescription: String,
    val selectLanguageTitle: String,
    val searchLanguagesHint: String,
    val systemDefault: String,
    val authoringDefaults: String,
    val preserveLegacyVcdTitle: String,
    val preserveLegacyVcdDesc: String,
    val verifyIntegrityTitle: String,
    val verifyIntegrityDesc: String,
    val aboutButton: String,
    val legalSectionTitle: String,
    val appLicense: String,
    val ossLicenses: String,
    val privacyPolicy: String,
    val aboutTitle: String,
    val creatorTitle: String,
    val followSocial: String,
    val close: String
)

val LocalAppStrings = staticCompositionLocalOf { EnglishStrings }
