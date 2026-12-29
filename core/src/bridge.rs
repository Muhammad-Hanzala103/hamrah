// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

//! The border to Kotlin: each function here is one `external fun` of `app.hamrah.prayer.core.Native`.
//! "Nothing" crosses it as null for arrays and as the smallest number for moments.

use std::panic::{AssertUnwindSafe, catch_unwind};

use jni::JNIEnv;
use jni::objects::{JByteArray, JClass, JDoubleArray, JObject, JObjectArray, JString};
use jni::sys::{
    jboolean, jbyteArray, jdouble, jdoubleArray, jint, jintArray, jlong, jlongArray, jobjectArray, jstring,
};
use zeroize::Zeroizing;

use crate::crypto::{self, KEY_BYTES};
use crate::{hijri, moon, qibla, sun, text, zakat};

const NOTHING: jlong = jlong::MIN;

/// Neither a panic nor a failed call to Java may leave this library as anything but an exception or a null.
fn guard<T: Copy>(env: &mut JNIEnv, otherwise: T, work: impl FnOnce(&mut JNIEnv) -> jni::errors::Result<T>) -> T {
    let result = catch_unwind(AssertUnwindSafe(|| work(env)));
    match result {
        Ok(Ok(value)) => value,
        Ok(Err(_)) | Err(_) => {
            if !env.exception_check().unwrap_or(true) {
                let _ = env.throw_new("java/lang/IllegalStateException", "hamrah_core");
            }
            otherwise
        }
    }
}

fn longs(env: &mut JNIEnv, values: &[jlong]) -> jni::errors::Result<jlongArray> {
    let array = env.new_long_array(values.len() as jint)?;
    env.set_long_array_region(&array, 0, values)?;
    Ok(array.into_raw())
}

fn ints(env: &mut JNIEnv, values: &[jint]) -> jni::errors::Result<jintArray> {
    let array = env.new_int_array(values.len() as jint)?;
    env.set_int_array_region(&array, 0, values)?;
    Ok(array.into_raw())
}

/// Null for whatever could not be sealed or opened.
fn bytes(env: &mut JNIEnv, value: Result<Vec<u8>, crypto::Error>) -> jni::errors::Result<jbyteArray> {
    match value {
        Ok(value) => Ok(env.byte_array_from_slice(&value)?.into_raw()),
        Err(_) => Ok(std::ptr::null_mut()),
    }
}

fn secret(env: &mut JNIEnv, array: &JByteArray) -> jni::errors::Result<Zeroizing<Vec<u8>>> {
    env.convert_byte_array(array).map(Zeroizing::new)
}

fn key(env: &mut JNIEnv, array: &JByteArray) -> jni::errors::Result<Option<Zeroizing<[u8; KEY_BYTES]>>> {
    let all = secret(env, array)?;
    Ok(<[u8; KEY_BYTES]>::try_from(&all[..]).ok().map(Zeroizing::new))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_prayerTimes(
    mut env: JNIEnv,
    _: JClass,
    epoch_day: jlong,
    latitude: jdouble,
    longitude: jdouble,
    fajr_angle: jdouble,
    isha_angle: jdouble,
    isha_minutes: jdouble,
    maghrib_angle: jdouble,
    shadow: jdouble,
    high_latitude: jint,
) -> jlongArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let method = sun::Method {
            fajr_angle,
            isha: if isha_minutes > 0.0 { sun::Isha::Minutes(isha_minutes) } else { sun::Isha::Angle(isha_angle) },
            maghrib_angle,
            shadow,
            high_latitude: match high_latitude {
                1 => sun::HighLatitude::Seventh,
                2 => sun::HighLatitude::Angle,
                _ => sun::HighLatitude::Middle,
            },
        };
        let d = sun::times(epoch_day, latitude, longitude, &method);
        longs(
            env,
            &[
                d.fajr,
                d.sunrise,
                d.noon,
                d.asr,
                d.sunset,
                d.maghrib,
                d.isha,
                d.next_fajr,
                d.civil_dawn,
                d.civil_dusk,
                d.nautical_dawn,
                d.nautical_dusk,
                d.estimated.into(),
            ],
        )
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_kilometres(
    _: JNIEnv,
    _: JClass,
    latitude: jdouble,
    longitude: jdouble,
    to_latitude: jdouble,
    to_longitude: jdouble,
) -> jdouble {
    qibla::kilometres((latitude, longitude), (to_latitude, to_longitude))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_qiblaDistance(
    _: JNIEnv,
    _: JClass,
    latitude: jdouble,
    longitude: jdouble,
) -> jdouble {
    qibla::distance(latitude, longitude)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_qiblaBearing(
    _: JNIEnv,
    _: JClass,
    latitude: jdouble,
    longitude: jdouble,
) -> jdouble {
    qibla::bearing(latitude, longitude)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_moonElongation(_: JNIEnv, _: JClass, at: jlong) -> jdouble {
    moon::elongation(at)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_moonIllumination(
    _: JNIEnv,
    _: JClass,
    at: jlong,
) -> jdouble {
    moon::illumination(at)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_moonAltitude(
    _: JNIEnv,
    _: JClass,
    at: jlong,
    latitude: jdouble,
    longitude: jdouble,
) -> jdouble {
    moon::altitude(at, latitude, longitude)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_moonNext(
    mut env: JNIEnv,
    _: JClass,
    after: jlong,
    elongation: jdouble,
) -> jlong {
    guard(&mut env, NOTHING, |_| Ok(moon::next_elongation(after, elongation)))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_moonVisible(
    mut env: JNIEnv,
    _: JClass,
    from: jlong,
    to: jlong,
    latitude: jdouble,
    longitude: jdouble,
) -> jlongArray {
    guard(&mut env, std::ptr::null_mut(), |env| match moon::visible(from, to, latitude, longitude) {
        Some((start, end)) => longs(env, &[start, end]),
        None => Ok(std::ptr::null_mut()),
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_moonRiseAndSet(
    mut env: JNIEnv,
    _: JClass,
    from: jlong,
    to: jlong,
    latitude: jdouble,
    longitude: jdouble,
) -> jlongArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (rise, set) = moon::rise_and_set(from, to, latitude, longitude);
        longs(env, &[rise.unwrap_or(NOTHING), set.unwrap_or(NOTHING)])
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_hijriOf(
    mut env: JNIEnv,
    _: JClass,
    epoch_day: jlong,
) -> jintArray {
    guard(&mut env, std::ptr::null_mut(), |env| match hijri::from_epoch_day(epoch_day) {
        Some(date) => ints(env, &[date.year, date.month as jint, date.day as jint]),
        None => Ok(std::ptr::null_mut()),
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_hijriDay(
    _: JNIEnv,
    _: JClass,
    year: jint,
    month: jint,
    day: jint,
) -> jlong {
    let part = |n: jint| u32::try_from(n).unwrap_or(0);
    hijri::to_epoch_day(hijri::Date { year, month: part(month), day: part(day) }).unwrap_or(NOTHING)
}

/// Zero outside of the table.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_hijriMonthLength(
    _: JNIEnv,
    _: JClass,
    year: jint,
    month: jint,
) -> jint {
    u32::try_from(month).ok().and_then(|month| hijri::month_length(year, month)).unwrap_or(0) as jint
}

/// In the order of [`zakat::Wealth`]; out come wealth, nisab or NaN, what is due and what is left of it.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_zakat(
    mut env: JNIEnv,
    _: JClass,
    wealth: JDoubleArray,
) -> jdoubleArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let mut w = [0.0; 7];
        env.get_double_array_region(&wealth, 0, &mut w)?;
        let due = zakat::of(&zakat::Wealth {
            gold_tola: w[0],
            gold_price: w[1],
            silver_tola: w[2],
            silver_price: w[3],
            besides: w[4],
            owed: w[5],
            given: w[6],
        });
        let array = env.new_double_array(4)?;
        env.set_double_array_region(&array, 0, &[due.wealth, due.nisab.unwrap_or(f64::NAN), due.due, due.left])?;
        Ok(array.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_goats(_: JNIEnv, _: JClass, count: jint) -> jint {
    zakat::goats(count)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_cows(mut env: JNIEnv, _: JClass, count: jint) -> jintArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (ones, twos) = zakat::cows(count);
        ints(env, &[ones, twos])
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_camels(
    mut env: JNIEnv,
    _: JClass,
    count: jint,
) -> jintArray {
    guard(&mut env, std::ptr::null_mut(), |env| ints(env, &zakat::camels(count)))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_normal(
    mut env: JNIEnv,
    _: JClass,
    words: JString,
) -> jstring {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let words: String = env.get_string(&words)?.into();
        Ok(env.new_string(text::normal(&words))?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_words(
    mut env: JNIEnv,
    _: JClass,
    query: JString,
) -> jobjectArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let query: String = env.get_string(&query)?.into();
        let words = text::words(&query);
        let array = env.new_object_array(words.len() as jint, "java/lang/String", JObject::null())?;
        for (place, word) in words.iter().enumerate() {
            let word = env.new_string(word)?;
            env.set_object_array_element(&array, place as jint, &word)?;
            env.delete_local_ref(word)?;
        }
        Ok(array.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_distance(
    mut env: JNIEnv,
    _: JClass,
    a: JString,
    b: JString,
    most: jint,
) -> jint {
    guard(&mut env, jint::MAX, |env| {
        let (a, b): (String, String) = (env.get_string(&a)?.into(), env.get_string(&b)?.into());
        Ok(text::distance(&a, &b, usize::try_from(most).unwrap_or(0)) as jint)
    })
}

/// `lines` are bytes of UTF-8, because copying a whole book as a Java string would cost more than searching it.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_holding(
    mut env: JNIEnv,
    _: JClass,
    lines: JByteArray,
    words: JObjectArray,
) -> jintArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let lines = env.convert_byte_array(&lines)?;
        let mut sought = Vec::new();
        for place in 0..env.get_array_length(&words)? {
            let word = JString::from(env.get_object_array_element(&words, place)?);
            sought.push(env.get_string(&word)?.into());
            env.delete_local_ref(word)?;
        }
        let found: Vec<jint> =
            text::holding(&String::from_utf8_lossy(&lines), &sought).iter().map(|n| *n as jint).collect();
        ints(env, &found)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_stretch(
    mut env: JNIEnv,
    _: JClass,
    password: JByteArray,
    salt: JByteArray,
    memory_kb: jint,
    passes: jint,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (password, salt) = (secret(env, &password)?, env.convert_byte_array(&salt)?);
        let cost = (u32::try_from(memory_kb).unwrap_or(0), u32::try_from(passes).unwrap_or(0));
        bytes(env, crypto::stretch(&password, &salt, cost.0, cost.1).map(|key| key.to_vec()))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_seal(
    mut env: JNIEnv,
    _: JClass,
    key: JByteArray,
    id: JByteArray,
    plain: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (key, id, plain) = (secret(env, &key)?, env.convert_byte_array(&id)?, secret(env, &plain)?);
        bytes(env, crypto::seal(&key, &id, &plain))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_open(
    mut env: JNIEnv,
    _: JClass,
    key: JByteArray,
    id: JByteArray,
    sealed: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (key, id, sealed) = (secret(env, &key)?, env.convert_byte_array(&id)?, env.convert_byte_array(&sealed)?);
        bytes(env, crypto::open(&key, &id, &sealed))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_sealChunk(
    mut env: JNIEnv,
    _: JClass,
    key: JByteArray,
    number: jlong,
    last: jboolean,
    plain: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (key, plain) = (secret(env, &key)?, secret(env, &plain)?);
        bytes(env, crypto::seal_chunk(&key, number as u64, last != 0, &plain))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_openChunk(
    mut env: JNIEnv,
    _: JClass,
    key: JByteArray,
    number: jlong,
    last: jboolean,
    sealed: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (key, sealed) = (secret(env, &key)?, env.convert_byte_array(&sealed)?);
        bytes(env, crypto::open_chunk(&key, number as u64, last != 0, &sealed))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_disguise(
    mut env: JNIEnv,
    _: JClass,
    key: JByteArray,
    id: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (key, id) = (secret(env, &key)?, env.convert_byte_array(&id)?);
        bytes(env, crypto::disguise(&key, &id).map(|name| name.to_vec()))
    })
}

/// One of the keys that come from the secret of an account, 32 bytes.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_expand(
    mut env: JNIEnv,
    _: JClass,
    from: JByteArray,
    label: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (from, label) = (secret(env, &from)?, env.convert_byte_array(&label)?);
        bytes(env, crypto::expand(&from, &label).map(|key| key.to_vec()))
    })
}

/// The secret key and behind it the public one, 32 bytes each.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_keyPair(mut env: JNIEnv, _: JClass) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        bytes(env, crypto::key_pair().map(|(secret, public)| [secret, public].concat()))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_publicKey(
    mut env: JNIEnv,
    _: JClass,
    secret_key: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let found = key(env, &secret_key)?.map(|k| crypto::public_key(&k).to_vec()).ok_or(crypto::Error::Unusable);
        bytes(env, found)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_sealFor(
    mut env: JNIEnv,
    _: JClass,
    sender: JByteArray,
    recipient: JByteArray,
    context: JByteArray,
    plain: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (context, plain) = (env.convert_byte_array(&context)?, secret(env, &plain)?);
        let sealed = match (key(env, &sender)?, key(env, &recipient)?) {
            (Some(sender), Some(recipient)) => crypto::seal_for(&sender, &recipient, &context, &plain),
            _ => Err(crypto::Error::Unusable),
        };
        bytes(env, sealed)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_hamrah_prayer_core_Native_openFrom(
    mut env: JNIEnv,
    _: JClass,
    recipient: JByteArray,
    sender: JByteArray,
    context: JByteArray,
    sealed: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let (context, sealed) = (env.convert_byte_array(&context)?, env.convert_byte_array(&sealed)?);
        let plain = match (key(env, &recipient)?, key(env, &sender)?) {
            (Some(recipient), Some(sender)) => crypto::open_from(&recipient, &sender, &context, &sealed),
            _ => Err(crypto::Error::Unusable),
        };
        bytes(env, plain)
    })
}
