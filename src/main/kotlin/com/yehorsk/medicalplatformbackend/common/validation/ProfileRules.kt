package com.yehorsk.medicalplatformbackend.common.validation

/** Limits for the personal details people enter about themselves, at registration and in the profile. */
object ProfileRules {
    const val NAME_MAX = 50
    const val TITLE_MAX = 50
    const val PHONE_MAX = 30
    const val CONTACT_NAME_MAX = 100
    const val LICENSE_MAX = 50

    /** The size of the database columns. */
    const val TEXT_MAX = 255

    /**
     * Names are shown to other people, also in emails, so they can't hold a link: letters of any alphabet, spaces,
     * hyphens and apostrophes, and a dot only at the end of a word ("J. R.", but not "evil.com").
     * Blank text passes, so that only the "required" message is shown for it.
     * Without repeated groups, because those overflow the stack on a very long text.
     */
    const val NAME_PATTERN = "^\\s*$|^(?!.*\\.[^ -])['’]?\\p{L}[\\p{L}\\p{M} .'’-]*$"
}
