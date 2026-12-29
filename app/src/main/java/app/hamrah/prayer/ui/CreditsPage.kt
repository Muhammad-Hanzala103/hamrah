// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.hamrah.prayer.R

/** What is known about the right to use something. Nothing is called allowed that has not been read in its license. */
internal enum class Right(@StringRes val label: Int) {
    FREE(R.string.right_free), UNCHANGED(R.string.right_unchanged), PRIVATE(R.string.right_private),

    /** Comes from a service when it is used and stands under its terms; the app gives nothing of it away. */
    SERVICE(R.string.right_service),
}

/** [holder] and [terms] are names, the same in every language. */
internal class Credit(@StringRes val what: Int, val holder: String, val terms: String, val right: Right, val link: String)

internal val CREDITS = listOf(
    Credit(R.string.credit_quran, "Tanzil Project (Uthmani text 1.1)", "CC BY 3.0", Right.FREE, "https://tanzil.net"),
    Credit(R.string.credit_quran_indopak, "fawazahmed0/quran-api", "Unlicense", Right.FREE, "https://github.com/fawazahmed0/quran-api"),
    Credit(R.string.credit_translation, "Kanz ul Iman, Ahmad Raza Khan; tanzil.net", "Tanzil: non-commercial", Right.PRIVATE, "https://tanzil.net/trans/"),
    Credit(
        R.string.credit_translation, "Muhammad Junagarhi, Rowwad Translation Center, Noor International Center; QuranEnc.com", "QuranEnc.com", Right.UNCHANGED,
        "https://quranenc.com",
    ),
    Credit(R.string.credit_tafsir, "Al-Tafsir al-Muyassar, Al-Mukhtasar; QuranEnc.com", "QuranEnc.com", Right.UNCHANGED, "https://quranenc.com"),
    Credit(R.string.credit_hadith_enc, "HadeethEnc.com", "HadeethEnc.com", Right.UNCHANGED, "https://hadeethenc.com"),
    Credit(R.string.credit_hadith, "fawazahmed0/hadith-api", "Unlicense", Right.FREE, "https://github.com/fawazahmed0/hadith-api"),
    Credit(R.string.credit_recitation, "Mishary Rashid Alafasy, Mahmoud Khalil Al-Husary; everyayah.com", "© reciters", Right.SERVICE, "https://everyayah.com"),
    Credit(R.string.credit_words, "quran.com, Quran Foundation", "quran.com API", Right.SERVICE, "https://api-docs.quran.com"),
    Credit(R.string.credit_azan, "Asim Javed; archive.org", "CC0 1.0", Right.FREE, "https://archive.org"),
    Credit(R.string.credit_font_quran, "Scheherazade New, SIL International", "SIL Open Font License 1.1", Right.FREE, "https://software.sil.org/scheherazade/"),
    Credit(R.string.credit_font_urdu, "Gulzar, The Gulzar Project Authors", "SIL Open Font License 1.1", Right.FREE, "https://github.com/simoncozens/Gulzar"),
    Credit(R.string.credit_font_latin, "Fraunces, The Fraunces Project Authors; Figtree, The Figtree Project Authors", "SIL Open Font License 1.1", Right.FREE, "https://fonts.google.com/specimen/Fraunces"),
    Credit(R.string.credit_times, "aladhan.com, Islamic Network", "aladhan.com", Right.SERVICE, "https://aladhan.com"),
    Credit(R.string.credit_places, "GeoNames.org; Open-Meteo.com", "CC BY 4.0", Right.SERVICE, "https://www.geonames.org"),
    Credit(R.string.credit_weather, "Open-Meteo.com", "CC BY 4.0, non-commercial", Right.PRIVATE, "https://open-meteo.com"),
    Credit(R.string.credit_libraries, "Kotlin, kotlinx, Android Jetpack", "Apache License 2.0", Right.FREE, "https://www.apache.org/licenses/LICENSE-2.0"),
    Credit(R.string.credit_libraries, "Rust: jni, RustCrypto, curve25519-dalek", "MIT, Apache License 2.0, BSD 3-Clause", Right.FREE, "https://github.com/RustCrypto"),
)

/** Whose work is in the app, and under which terms. */
@Composable
fun CreditsPage() {
    val context = LocalContext.current
    PageColumn {
        InfoCard(R.string.credits_own, R.drawable.art_logo) {
            Text(ltr("© 2026 Muhammad Hanzala and the contributors of Hamrah"), style = MaterialTheme.typography.titleMedium)
            Text(ltr("Hamrah License · All rights reserved"), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.credits_own_note))
        }
        Text(stringResource(R.string.credits_note), style = MaterialTheme.typography.bodySmall)
        CREDITS.forEach { credit ->
            HamrahCard(onClick = { context.tryStart(Intent(Intent.ACTION_VIEW, credit.link.toUri())) }, padding = 14.dp) {
                Text(stringResource(credit.what), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
                Text(ltr(credit.holder), style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(ltr(credit.terms), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        stringResource(credit.right.label), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End,
                        color = if (credit.right == Right.PRIVATE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        Text(stringResource(R.string.credits_open_note), style = MaterialTheme.typography.bodySmall)
    }
}
