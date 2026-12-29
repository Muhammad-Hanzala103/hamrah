// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import android.content.Context

/** A person who uses this phone. [suffix] marks their files; the first one has the plain names. */
data class PhoneProfile(val suffix: String, val name: String)

/**
 * Whose records this phone shows. Everybody who uses it has a database and settings of their own, and an account on the
 * server always belongs to one of them. So whoever signs in never finds anything of somebody else.
 *
 * A debug build can also open a preview: invented people in files of their own. Release builds are
 * made with [previewAllowed] off and never read those files.
 */
class ActiveAccount(context: Context, previewAllowed: Boolean) {
    private val store = context.getSharedPreferences("active_account", Context.MODE_PRIVATE)

    val suffix: String = suffixFor(store.getString(SUFFIX, null).orEmpty(), previewAllowed)

    /** True while invented people are shown. Nothing then reaches the server. */
    val isPreview = isPreview(suffix)

    val profiles: List<PhoneProfile>
        get() = store.getStringSet(PROFILES, null).orEmpty().plus("").sortedBy { it.drop(1).toIntOrNull() ?: 0 }.map { PhoneProfile(it, store.getString(NAME + it, null).orEmpty()) }

    fun setName(name: String) = store.edit().putString(NAME + suffix, name).apply()

    /** Files for one more person. */
    fun newProfile(): String {
        val next = "_" + ((profiles.maxOf { it.suffix.drop(1).toIntOrNull() ?: 1 }) + 1)
        store.edit().putStringSet(PROFILES, store.getStringSet(PROFILES, null).orEmpty() + next).commit()
        return next
    }

    /** The files that belong to the account [userId]: known ones, or the present ones if they have no account yet. */
    fun suffixOf(userId: String): String =
        profiles.map { it.suffix }.firstOrNull { store.getString(ACCOUNT + it, null) == userId }
            ?: if (store.contains(ACCOUNT + suffix)) newProfile() else suffix

    fun bind(suffix: String, userId: String) = store.edit().putString(ACCOUNT + suffix, userId).commit()

    /** After the account was deleted the records stay here, and any account may take them. */
    fun unbind() = store.edit().remove(ACCOUNT + suffix).commit()

    /** Takes effect at the next start of the app. */
    fun switchTo(suffix: String) = store.edit().putString(SUFFIX, suffix).commit()

    fun startPreview() {
        store.edit().putString(BEFORE_PREVIEW, suffix.takeUnless { isPreview } ?: store.getString(BEFORE_PREVIEW, "")).putString(SUFFIX, PREVIEW).commit()
    }

    fun endPreview() {
        store.edit().putString(SUFFIX, store.getString(BEFORE_PREVIEW, "")).remove(BEFORE_PREVIEW).commit()
    }

    companion object {
        const val PREVIEW = "_preview"
        private const val SUFFIX = "suffix"
        private const val PROFILES = "profiles"
        private const val NAME = "name"
        private const val ACCOUNT = "account"
        private const val BEFORE_PREVIEW = "before_preview"

        fun isPreview(suffix: String) = suffix == PREVIEW
        fun suffixFor(stored: String, previewAllowed: Boolean) = if (isPreview(stored) && !previewAllowed) "" else stored
    }
}
