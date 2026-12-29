<div align="center">

# Hamrah

**A complete, free and open companion for prayer, Quran and worship, for one person, a family or a circle of friends.**

![Platform](https://img.shields.io/badge/Android-8.0%2B-0b5d44)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7f52ff)
![Rust](https://img.shields.io/badge/Rust-core-b7410e)
![License](https://img.shields.io/badge/license-All%20rights%20reserved-blue)
![Version](https://img.shields.io/badge/version-1.0.0%20in%20progress-orange)

*Hamrah* (ہمراہ) means "along with you".

</div>

### [⬇ Download Hamrah.apk](../../releases/latest/download/Hamrah.apk)

> Android 8.0 or newer. Install the latest signed release, or build it yourself as in [Building](#building).

## Contents

[What it is](#what-it-is) · [Features](#features) · [Privacy and security](#privacy-and-security) · [How it is made](#how-it-is-made) ·
[Building](#building) · [Your own server](#your-own-server) · [Using it](#using-it) · [Tests](#tests) · [Known limits](#known-limits) ·
[Roadmap](#roadmap) · [Contributing](#contributing) · [Credits and licenses](#credits-and-licenses)

## What it is

Hamrah brings together what usually takes five or six apps: prayer times and Azan, a prayer record, the Quran with translation, tafsir
and recitation, the large books of hadith, duas and rulings, Ramadan, Qibla, and a way to encourage each other. It is made for

- **one person** who wants a calm app without advertisements, without tracking and without an account,
- **a family**: husband or wife, parents, children, brothers and sisters,
- **friends** who finish the Quran together or remind each other gently.

What sets it apart:

| | |
|---|---|
| **Works without an account** | Everything except groups and synchronisation runs on the phone alone. |
| **Sealed before it leaves the phone** | Shared and synchronised records are encrypted on the phone. The server keeps them, but cannot read them. |
| **Consent for every kind of record** | A new member of a group sees a name and nothing else, until its owner shares something. |
| **No ranking of worship** | Groups see what they have done together, never who did the most or the least. |
| **Four languages** | English, Urdu in Nastaliq, Roman Urdu and Arabic, each complete, right-to-left where it belongs. |
| **Nothing for sale** | No advertisements, no analytics, no paid part, no Google Play services. |

## Features

### Prayer

- **Times for the whole world**, calculated on the phone, by 22 methods (Karachi, Muslim World League, ISNA, Umm al-Qura, Egypt, Turkey,
  Tehran, Jafari and others). The method usual in a country is taken by itself and can be changed.
- **Asr by either rule**, a choice of rules for places where the night stays light, and correction in minutes for each prayer.
- **Any town** by name, by the position of the phone, from a built-in list, or by coordinates.
- **Azan** in full or short, a weekly schedule, a light or vibration instead, quiet hours, and notifications that show the next prayer. With the screen off or locked it fills the whole screen like a call, with a slider to stop it.
- **Record** of each prayer: on time, late, in congregation, qaza; history, statistics and nafl prayers.
- **Qaza plan**: work out what is owed from years before the app, set a pace for each day, and see when it will be done.
- **Mosque**: times of the congregation, distance and a reminder to leave.
- **Qibla** with compass, and without one by the direction of the sun.

### Quran and hadith

- The **whole Quran** in the Uthmani text, by surah or para, as verses or as pages of a book, with rukus, paras and colours for tajweed.
- **Translations** in Urdu and English and the Indo-Pak script are in the app and work without internet from the first day; only Kanz ul Iman is loaded once, when it is chosen. For readers of Roman Urdu the Urdu
  translation is written in Latin letters on the phone, word for word.
- **Tafsir**, verse by verse (at present in Arabic, see [Known limits](#known-limits)).
- **Recitation** verse by verse or by surah; the word being recited is marked; speed, repetition and translation in between.
- **Hifz**: divide what you learn into small parts; the app brings each part back after 1, 3, 7, 14, 30, 60 and 90 days, and sooner when
  it was forgotten.
- **Recite and listen**: record your own recitation, or say a verse and find it.
- **Six books of hadith** in Arabic, and a collection with Urdu and English, explanations and grades; search, bookmarks, a hadith a day.

### Knowledge

- How to pray, wudu and ghusl, fasting, Zakat, Hajj and Umrah, Kalimas, duas, names of Allah and of the Prophet ﷺ, history, marriage,
  newborns, rights of others, and rulings for men and for women.
- **Zakat calculator** and reminder for the yearly day.
- **Search over everything**, in every language, also with spelling mistakes.
- **Rafiq**, an optional assistant that answers from the texts of the app and names its sources. It needs a server with a key of its own.

### Fasting and Ramadan

- **My fasts**: the whole year, with qaza and nafl fasts and what is still owed.
- **Ramadan**: the thirty days with Sehri and Iftar, Taraweeh, Quran and charity.
- Hijri calendar with correction, special days, and the times of sun and moon.

### Together

- **Groups** for family and friends, with several members; a person can be in more than one. Joining takes an invitation code.
- **Relations** (wife or husband, parent, child, brother or sister, friend) that only you see. They decide what the app *proposes* to
  share; nothing is shared until you agree.
- **Khatm together**: thirty paras, each taken by whoever wants it.
- **Common goals**: so many Durood, pages or fasts as a group. Everybody sees the total, and only their own part of it.
- **Gifts**: a letter, picture or recording that opens at a time you choose. **Gentle reminders** to pray, limited in number.
- **Children under 13** have an account of their own, after a parent has approved it.
- **Travel**: rulings, shortened prayers and the way home.

### Health, only if you want it

Water, sleep, steps and moods, and for women an area for the cycle with its rulings for prayer and fasting. Both are **off at the start**,
stay on the phone, and the cycle has a lock and an encryption of its own. Neither is ever proposed for sharing.

### Comfort

Widgets for the home screen, light and dark, larger letters, less movement, app lock with fingerprint or PIN, reading aloud, encrypted
backups to a file or folder of your choice, and a check of the app by itself.

## Privacy and security

- **No tracking**: no analytics, no advertisements, no identifiers, no crash reports that leave the phone by themselves.
- **End-to-end encryption.** Each account has a secret that is made on the phone. Its records are sealed with it, and what you share is
  sealed for the person who receives it (X25519, HKDF, AES-256-GCM). The server sees who shares with whom and when, and how much, but not what.
- **A new phone needs no code.** Signing in with the same Google account brings records, settings and bookmarks back by themselves. The key for
  it waits in a hidden folder in the user's own Google Drive (`drive.appdata`: the app can see nothing else there). Google has the key but not the
  records, the server has the records but not the key. Whoever does not allow the folder uses a recovery code of 28 signs instead.
- **Rules on the server**, not only in the app: every table is closed, and each function checks who is asking. See [`server/schema.sql`](server/schema.sql).
- **Permissions** are asked for only when a feature needs them, and every one can be refused.

| Permission | What for |
|---|---|
| Internet | Recitation, Kanz ul Iman, weather, groups |
| Approximate location | Prayer times and Qibla; a town can be typed instead. An exact position is never asked for |
| Notifications, exact alarms, start after boot, vibration, wake lock, foreground service, full screen notifications | Azan and reminders at the right minute, recitation with the screen off |
| Microphone | Recording a recitation, speaking a search |
| Physical activity | Counting steps, only if chosen |
| Biometrics | App lock |

Which services are asked, and with what:

| Service | What is sent | When |
|---|---|---|
| tanzil.net | Nothing but the request for a text | Only when you choose Kanz ul Iman |
| everyayah.com, quran.com | Surah and verse | When you listen |
| Open-Meteo | A rounded position; the name of a town | Weather, search for a town |
| Aladhan | A rounded position | When you compare the times |
| GitHub | Nothing but the request | When you look for a new version |
| Google Gemini or OpenRouter, through your own server | The question, the pages of the app that fit, and your name, age, birthday and gender unless you switch that off | Only a general question to Rafiq, and only when the server has the Rafiq function. The server of the official app does not have it at present |
| Your Supabase server | Account, group, sealed records | Only with an account |
| Google Drive, hidden folder of the app | The key of the account, no records | Right after signing in, if you allow it |

## How it is made

```mermaid
flowchart LR
  subgraph Phone
    UI[Compose pages and widgets] --> Data[Repositories]
    Data --> Room[(Room database)]
    Data --> Assets[Quran, hadith, lessons]
    UI --> Core[Rust core]
    Data --> Core
    Sync[Sync engine] --> Core
    Data <--> Sync
  end
  subgraph Server[Supabase]
    Auth[Sign-in]
    SQL[(Postgres with rules)]
    Files[(Sealed files)]
    Fn[Rafiq function]
  end
  Sync <-->|sealed records| SQL
  Sync <-->|sealed files| Files
  UI --> Auth
  UI --> Fn
```

| Part | Technology | Why |
|---|---|---|
| Interface | Kotlin, Jetpack Compose, Glance | One language for pages and widgets, and layouts that turn for right-to-left |
| Records | Room, DataStore | Everything works offline; the phone is where the records live |
| Calculations | **Rust** | Prayer times, Qibla, moon, Hijri date, Zakat, text search and encryption: fast, without garbage, and tested apart from Android |
| Background | WorkManager, AlarmManager | Azan on the minute, synchronisation when there is a network |
| Server | Supabase: Postgres, Auth, Storage, Edge Functions | Open source, so that anybody can run their own |

The way of a record: a page changes it through a repository, Room keeps it and marks it as not yet sent. The sync engine seals it in the
Rust core and sends it. The other phone of the same account takes it and keeps whichever change is later. A share is a copy, sealed for one person.

```text
app/                 the Android app
  src/main/java/app/hamrah/prayer/
    core/            bridge to Rust, prayer schedule, sky
    data/            database, texts, settings, repositories
    sync/            server, encryption of the account, sharing
    cycle/           the private area with its own encryption
    audio/           recitation, reading aloud, recording
    reminder/        Azan and notifications
    backup/          encrypted backups
    assistant/       Rafiq
    ui/ widget/      pages and widgets
  src/main/assets/   Quran, hadith, lessons
  src/test/          tests that run on the computer
core/                the Rust library
server/              database, rules and functions for Supabase
tools/               scripts for texts, fonts and pictures
```

## Building

You need

- JDK 17 or newer, and the Android SDK with platform 37 and NDK `28.2.13676358`
- Rust 1.90 or newer with the Android targets

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
git clone https://github.com/Muhammad-Hanzala103/hamrah.git
cd hamrah
./gradlew :app:assembleDebug
```

The APK is then in `app/build/outputs/apk/debug/`. No key, account or configuration is needed: without a server the app simply has no
accounts and groups. Gradle builds the Rust library by itself. If the NDK is somewhere else, name its folder in `HAMRAH_NDK`.

| File, never committed | What for | Example |
|---|---|---|
| `hamrah.properties` | Address and publishable key of your server, repository for updates | [`hamrah.example.properties`](hamrah.example.properties) |
| a file outside of the project, named in `HAMRAH_SIGNING` | Signing key for releases | [`signing.example.properties`](signing.example.properties) |

A release: raise the numbers in `version.properties`, then `./gradlew :app:assembleRelease`.

| Problem | Solution |
|---|---|
| `cargo` is not found | Install Rust from [rustup.rs](https://rustup.rs) and open a new terminal |
| "can't find crate for `core`" | The Android targets are missing, see `rustup target add` above |
| NDK not found | Install the version above with the SDK manager, or set `HAMRAH_NDK` |
| Sign-in opens the browser and nothing comes back | Add `app.hamrah.prayer://signed-in` to the redirect addresses of Supabase |

## Your own server

Accounts, groups and Rafiq need a Supabase project; the free plan is enough for a family or a small community. The steps are in
[`server/README.md`](server/README.md). In short: create a project, run one SQL file, switch on Google sign-in, and write the address and the
*publishable* key into `hamrah.properties`. Secret keys stay on the server and are never part of the app.

## Using it

1. Choose a language and, if you like, tell the app your place. Prayer times are there at once.
2. **Settings → Place** has the method, the rule for Asr and single corrections. Compare once with your mosque.
3. **Settings → Azan** decides what sounds at which prayer. Some makers of phones stop apps in the background; the page *Check* says what to change.
4. **Quran**: a translation in your language already stands under the verses; another one, or none, is chosen at the top.
5. For family and friends: **Settings → Account**, sign in, then **Groups → new group** and send the invitation.
6. On the page of a person choose what they may see. It can be taken back at any time.

## Tests

| What | How | Covers |
|---|---|---|
| Rust core | `cargo test` in `core/` | Prayer times, Qibla, moon, Hijri, Zakat, search, encryption |
| App | `./gradlew :app:testDebugUnitTest` | Records, texts, synchronisation between several people, encryption, backups, reminders, all four languages |
| Server functions | `node --test server/functions/*/index.test.mjs` | Limits, refusals, no secrets in answers |

The app is tested on the computer against the same Rust code that runs on the phone: 418 tests of the app in version 1.1.0.

## Known limits

Said openly, so that nobody has to find out alone:

- **Not yet tried on a real phone in this form.** Hamrah comes out of an app that is in daily use on phones, but the parts made anew for
  it (accounts, groups, Rust core, khatm, goals, Qaza plan, Hifz, search for towns) have so far been tested on the computer only.
- **The rules in SQL** ran on a live Supabase project, with 44 checks by invented people ([`server/tests/rules.sql`](server/tests/rules.sql)). Signing in and groups between real phones have not been tried yet.
- **Sign-in by a code sent by mail** is written but switched off, because it needs a mail service.
- **Tafsir is Arabic only.** No short Urdu or English tafsir was found that may be passed on in a free app.
- **The six books of hadith are Arabic only** for the same reason. The collection of HadeethEnc has Urdu and English.
- **Roman Urdu of translations** is made letter by letter from the published Urdu. A few rare words may be spelled unusually.
- **Prayer times** are calculated. Mosques may differ by minutes, and beyond about 48 degrees north or south rules differ in summer.
- **Moon and Hijri date** are calculated as well; the announcement in your country decides. A correction of up to three days is in the settings.
- **Rafiq** can be wrong. It shows its sources and is no mufti. The free services behind it have limits of their own on countries and age.
- **Health pages** give general information and replace no doctor.

## Roadmap

- [x] First release 1.0.0 as a signed APK
- [ ] Sign-in by mail
- [ ] Tafsir and hadith in more languages, as soon as there are texts that may be used
- [ ] More interface languages

## Contributing

Reports and ideas are welcome, above all bugs, translations, prayer methods of single countries, and reports from phones we do not have.
Please note that Hamrah is not open-source: any contribution offered for inclusion is accepted under the [Hamrah License](LICENSE), with its
copyright assigned to Muhammad Hanzala, who remains the sole rights holder.

1. Open an issue first if it is more than a small fix.
2. Keep to the style of the code: small, plain, and with a comment only where the reason is not obvious.
3. Every text needs all four languages and every new rule a test. Run the tests above before a pull request.
4. **Religious texts** need a source that can be checked and a license that allows them here. Nothing is written from memory.
5. Never commit keys, real records or names of real people.

Please report a security problem privately through *Security → Report a vulnerability* of this repository, not as an open issue.

## Credits and licenses

Made by **Muhammad Hanzala**. Copyright © 2026 Muhammad Hanzala and the contributors of Hamrah.

The source is published to be read and studied under the [Hamrah License](LICENSE). Hamrah is **not** open-source: you may download and use
the official app for yourself, free of charge, but all other rights are reserved — you may not copy, change, redistribute or build your own
app from this code. See the [LICENSE](LICENSE) for the exact terms. It comes without any warranty.

Texts, fonts and sounds belong to others and keep their own terms:

| What | From | Terms |
|---|---|---|
| Quran, Uthmani text | [Tanzil Project](https://tanzil.net) | CC BY 3.0, unchanged |
| Quran, Indo-Pak script | [fawazahmed0/quran-api](https://github.com/fawazahmed0/quran-api) | Unlicense |
| Kanz ul Iman, Ahmad Raza Khan | [Tanzil](https://tanzil.net/trans/) | Non-commercial; loaded by the phone, not in this repository |
| Muhammad Junagarhi (Urdu), Rowwad and Noor International (English), Al-Muyassar and Al-Mukhtasar (Arabic tafsir) | [QuranEnc.com](https://quranenc.com) | Unchanged, with source and version, which stand in the first line of each file |
| Hadith with Urdu and English | [HadeethEnc.com](https://hadeethenc.com) | Unchanged, with the source |
| Six books in Arabic | [fawazahmed0/hadith-api](https://github.com/fawazahmed0/hadith-api) | Unlicense |
| Recitation | [EveryAyah](https://everyayah.com): Mishary Rashid Alafasy, Mahmoud Khalil Al-Husary | Belongs to the reciters; loaded by the phone |
| Times of the words | [Quran Foundation](https://api-docs.quran.com) | Service |
| Azan | Asim Javed, [archive.org](https://archive.org) | CC0 |
| Fonts | [Scheherazade New](https://software.sil.org/scheherazade/), [Gulzar](https://github.com/simoncozens/Gulzar), Fraunces, Figtree | SIL Open Font License 1.1 |
| Weather, air, towns | [Open-Meteo](https://open-meteo.com), [GeoNames](https://www.geonames.org) | CC BY 4.0, non-commercial use |
| Second source for times | [Aladhan](https://aladhan.com) | Service |
| Libraries | Kotlin, kotlinx, Android Jetpack; RustCrypto, curve25519-dalek, jni | Apache 2.0, MIT, BSD |

Whoever makes a commercial version has to replace Kanz ul Iman and the weather service.
