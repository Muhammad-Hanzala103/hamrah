// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.runtime.DisposableEffect
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Birthdays
import app.hamrah.prayer.data.Gender
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Profile
import app.hamrah.prayer.data.Settings
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PHOTO_PIXELS = 640

/** What the person wants to be called. */
@Composable
internal fun callName(profile: Profile) = profile.nickname.ifBlank { stringResource(R.string.person_me) }

@Composable
private fun Avatar(@DrawableRes art: Int, size: Dp) = Box(
    Modifier.size(size).clip(CircleShape).background(Brush.verticalGradient(listOf(Color(0xFFFBF3DC), Color(0xFFD9C48C)))),
    contentAlignment = Alignment.Center,
) { Art(art, size * 0.94f) }

/** The chosen picture or figure. */
@Composable
fun ProfilePhoto(profile: Profile, size: Dp, modifier: Modifier = Modifier) {
    val file = LocalContext.current.container.profilePhoto
    val hasFigure = profile.avatar in figuresFor(profile.gender)
    val photo by produceState<ImageBitmap?>(null, profile.photo, hasFigure) {
        value = if (profile.photo == 0L || hasFigure) {
            null
        } else {
            withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
        }
    }
    val gold = Brush.linearGradient(listOf(Color(0xFFF8E3A0), Color(0xFFD9AC45), Color(0xFFA87A20)))
    Box(modifier.size(size).clip(CircleShape).background(gold), contentAlignment = Alignment.Center) {
        val picture = photo
        if (picture != null) {
            Image(
                picture, null, Modifier.size(size).border(2.dp, gold, CircleShape).clip(CircleShape), contentScale = ContentScale.Crop,
            )
        } else {
            Avatar(figureOf(profile), size - 4.dp)
        }
    }
}

internal fun genderLabel(gender: Gender?) = when (gender) {
    Gender.MALE -> R.string.gender_male
    Gender.FEMALE -> R.string.gender_female
    null -> R.string.gender_none
}

@Composable
fun ProfilePage(owner: Person, settings: Settings, today: LocalDate) {
    val context = LocalContext.current
    val container = context.container
    val profile = settings.profile
    fun change(edit: (Profile) -> Profile) { container.scope.launch { container.settings.updateProfile(edit) } }
    var nickname by remember { mutableStateOf(profile.nickname) }
    var about by remember { mutableStateOf(profile.about) }
    var phone by remember { mutableStateOf(profile.phone) }
    var failed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            container.scope.launch {
                failed = !importPhoto(context, uri, container.profilePhoto)
                if (!failed) container.settings.updateProfile { it.copy(photo = container.clock.millis(), avatar = 0) }
            }
        }
    }
    // Others see the name and the figure; the picture stays here.
    DisposableEffect(Unit) { onDispose { container.scope.launch { container.sync.profileChanged() } } }
    val born = profile.birthDate
    PageColumn {
        HamrahCard(padding = 22.dp) {
            Column(
                Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProfilePhoto(profile, 132.dp)
                Text(callName(profile), style = MaterialTheme.typography.headlineMedium)
                if (born != null) Text(stringResource(R.string.age_years, Birthdays.age(born, today)), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text(stringResource(R.string.choose_photo)) }
                    if (profile.photo != 0L) {
                        TextButton(onClick = {
                            change { it.copy(photo = 0) }
                            container.scope.launch(Dispatchers.IO) { container.profilePhoto.delete() }
                        }) { Text(stringResource(R.string.remove)) }
                    }
                }
                if (failed) Text(stringResource(R.string.photo_failed), color = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.avatar), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    // The picture itself comes first, so that it can be taken again after a figure.
                    val choices = (if (profile.photo != 0L) listOf(0) else emptyList()) + figuresFor(profile.gender)
                    val chosen = if (profile.avatar in choices) profile.avatar else choices[0]
                    choices.forEach { choice ->
                        val label = if (choice == 0) stringResource(R.string.avatar_photo) else stringResource(R.string.avatar) + " $choice"
                        Box(
                            Modifier.clip(CircleShape)
                                .border(3.dp, if (choice == chosen) MaterialTheme.colorScheme.secondary else Color.Transparent, CircleShape)
                                .selectable(choice == chosen, role = Role.RadioButton) { change { it.copy(avatar = choice) } }
                                .semantics { contentDescription = label }.padding(5.dp),
                        ) { ProfilePhoto(profile.copy(avatar = choice), 64.dp) }
                    }
                }
            }
        }
        HamrahCard {
            OutlinedTextField(
                nickname, { text -> nickname = text.take(30); change { it.copy(nickname = nickname.trim()) }; container.active.setName(nickname.trim()) },
                Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.nickname)) }, singleLine = true,
            )
            DateButton(R.string.birth_date, born) { picked -> if (picked < today) change { it.copy(birthDate = picked) } }
            Text(stringResource(R.string.gender), style = MaterialTheme.typography.titleSmall)
            Segments(listOf(Gender.MALE, Gender.FEMALE, null), profile.gender, {
                stringResource(genderLabel(it))
            }) { gender -> change { it.copy(gender = gender) } }
            HeightFields(profile, ::change)
            OutlinedTextField(
                phone, { text ->
                    phone = text.filter { it.isDigit() || it in "+ " }.take(18)
                    change { it.copy(phone = phone.trim()) }
                },
                Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.phone_number)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )
            Text(stringResource(R.string.phone_note), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                about, { text -> about = text.take(200); change { it.copy(about = about.trim()) } },
                Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.about_me)) },
            )
        }
        WeightCard(owner, today, profile.heightCm)
    }
}

/** Turned upright, made small and kept inside the app, so the picture can be deleted from the gallery. */
private suspend fun importPhoto(context: Context, source: Uri, target: File): Boolean = withContext(Dispatchers.IO) {
    try {
        val picture = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, source)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val small = minOf(info.size.width, info.size.height)
                if (small > PHOTO_PIXELS) {
                    decoder.setTargetSize(info.size.width * PHOTO_PIXELS / small, info.size.height * PHOTO_PIXELS / small)
                }
            }
        } else {
            context.contentResolver.openInputStream(source)?.use(BitmapFactory::decodeStream) ?: return@withContext false
        }
        val side = minOf(picture.width, picture.height)
        val square = Bitmap.createBitmap(picture, (picture.width - side) / 2, (picture.height - side) / 2, side, side)
        target.outputStream().use { square.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    } catch (_: IOException) {
        false
    }
}
