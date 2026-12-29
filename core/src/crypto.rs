// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

//! Encryption of records, backups and of what one member sends to another. Everything rests on
//! known building blocks (AES-256-GCM, Argon2id, X25519, HKDF, HMAC-SHA-256) of the RustCrypto and
//! dalek projects; this module only puts them together. It holds no state and keeps no keys.

use aes_gcm::aead::{Aead, KeyInit, Payload};
use aes_gcm::{Aes256Gcm, Nonce};
use argon2::{Algorithm, Argon2, Params, Version};
use hkdf::Hkdf;
use hmac::{Hmac, Mac};
use sha2::Sha256;
use x25519_dalek::{PublicKey, StaticSecret};
use zeroize::{Zeroize, Zeroizing};

pub const KEY_BYTES: usize = 32;
const NONCE_BYTES: usize = 12;
const TAG_BYTES: usize = 16;
/// The first byte of everything sealed for a member, so that the form can change later.
const LETTER_VERSION: u8 = 1;

#[derive(Debug, PartialEq, Eq)]
pub enum Error {
    /// Wrong key, damaged, or altered: from the outside these cannot be told apart.
    Unreadable,
    /// The system gave no random numbers, or a key has the wrong length.
    Unusable,
}

pub fn random<const N: usize>() -> Result<[u8; N], Error> {
    let mut bytes = [0; N];
    getrandom::fill(&mut bytes).map_err(|_| Error::Unusable)?;
    Ok(bytes)
}

fn cipher(key: &[u8]) -> Result<Aes256Gcm, Error> {
    Aes256Gcm::new_from_slice(key).map_err(|_| Error::Unusable)
}

/// One record. `id` is bound in, so that rows cannot be exchanged for each other.
pub fn seal(key: &[u8], id: &[u8], plain: &[u8]) -> Result<Vec<u8>, Error> {
    let nonce: [u8; NONCE_BYTES] = random()?;
    let sealed =
        cipher(key)?.encrypt(&Nonce::from(nonce), Payload { msg: plain, aad: id }).map_err(|_| Error::Unusable)?;
    Ok([&nonce[..], &sealed].concat())
}

pub fn open(key: &[u8], id: &[u8], sealed: &[u8]) -> Result<Vec<u8>, Error> {
    let (nonce, text) = sealed.split_first_chunk::<NONCE_BYTES>().ok_or(Error::Unreadable)?;
    cipher(key)?.decrypt(&Nonce::from(*nonce), Payload { msg: text, aad: id }).map_err(|_| Error::Unreadable)
}

/// A piece of a long file. Its number and whether it is the last one are part of the nonce, so a file that was
/// cut off or put together anew cannot be read. Every file needs a key of its own.
pub fn seal_chunk(key: &[u8], number: u64, last: bool, plain: &[u8]) -> Result<Vec<u8>, Error> {
    cipher(key)?.encrypt(&chunk_nonce(number, last).into(), plain).map_err(|_| Error::Unusable)
}

pub fn open_chunk(key: &[u8], number: u64, last: bool, sealed: &[u8]) -> Result<Vec<u8>, Error> {
    cipher(key)?.decrypt(&chunk_nonce(number, last).into(), sealed).map_err(|_| Error::Unreadable)
}

fn chunk_nonce(number: u64, last: bool) -> [u8; NONCE_BYTES] {
    let mut nonce = [0; NONCE_BYTES];
    nonce[..8].copy_from_slice(&number.to_be_bytes());
    nonce[NONCE_BYTES - 1] = last.into();
    nonce
}

/// Argon2id: every guess of a PIN or password costs this much memory and time, also on a fast computer.
pub fn stretch(password: &[u8], salt: &[u8], memory_kb: u32, passes: u32) -> Result<[u8; KEY_BYTES], Error> {
    let params = Params::new(memory_kb, passes, 1, Some(KEY_BYTES)).map_err(|_| Error::Unusable)?;
    let mut key = [0; KEY_BYTES];
    Argon2::new(Algorithm::Argon2id, Version::V0x13, params)
        .hash_password_into(password, salt, &mut key)
        .map_err(|_| Error::Unusable)?;
    Ok(key)
}

/// A name that is always the same for `id` and says nothing to anybody without the key.
pub fn disguise(key: &[u8], id: &[u8]) -> Result<[u8; 16], Error> {
    let mut mac = <Hmac<Sha256> as KeyInit>::new_from_slice(key).map_err(|_| Error::Unusable)?;
    mac.update(id);
    let whole = mac.finalize().into_bytes();
    let mut short = [0; 16];
    short.copy_from_slice(&whole[..16]);
    Ok(short)
}

/// One of several keys that are all made from the same secret. `label` says which one, so none tells anything about another.
pub fn expand(secret: &[u8], label: &[u8]) -> Result<[u8; KEY_BYTES], Error> {
    let mut key = [0; KEY_BYTES];
    Hkdf::<Sha256>::new(None, secret).expand(label, &mut key).map_err(|_| Error::Unusable)?;
    Ok(key)
}

/// The secret key of a member and the one that everybody in their groups may know.
pub fn key_pair() -> Result<([u8; KEY_BYTES], [u8; KEY_BYTES]), Error> {
    let secret: [u8; KEY_BYTES] = random()?;
    Ok((secret, public_key(&secret)))
}

pub fn public_key(secret: &[u8; KEY_BYTES]) -> [u8; KEY_BYTES] {
    PublicKey::from(&StaticSecret::from(*secret)).to_bytes()
}

/// For one member only. Two agreements go into the key: one with a pair made for this letter, so that no two
/// letters share a key, and one with the sender's own, so that nobody else, not even the server, can write in
/// their name. `context` says what it is and between whom; it must be the same when it is opened.
pub fn seal_for(
    sender: &[u8; KEY_BYTES],
    recipient: &[u8; KEY_BYTES],
    context: &[u8],
    plain: &[u8],
) -> Result<Vec<u8>, Error> {
    let fresh = StaticSecret::from(random::<KEY_BYTES>()?);
    let fresh_public = PublicKey::from(&fresh).to_bytes();
    let to = PublicKey::from(*recipient);
    let sender = StaticSecret::from(*sender);
    let key = letter_key(
        fresh.diffie_hellman(&to),
        sender.diffie_hellman(&to),
        &fresh_public,
        &PublicKey::from(&sender).to_bytes(),
        recipient,
    )?;
    let sealed = seal_chunk_with(&key, context, plain)?;
    Ok([&[LETTER_VERSION][..], &fresh_public, &sealed].concat())
}

pub fn open_from(
    recipient: &[u8; KEY_BYTES],
    sender: &[u8; KEY_BYTES],
    context: &[u8],
    sealed: &[u8],
) -> Result<Vec<u8>, Error> {
    let (&version, rest) = sealed.split_first().ok_or(Error::Unreadable)?;
    let (fresh, text) = rest.split_first_chunk::<KEY_BYTES>().ok_or(Error::Unreadable)?;
    if version != LETTER_VERSION || text.len() < TAG_BYTES {
        return Err(Error::Unreadable);
    }
    let me = StaticSecret::from(*recipient);
    let key = letter_key(
        me.diffie_hellman(&PublicKey::from(*fresh)),
        me.diffie_hellman(&PublicKey::from(*sender)),
        fresh,
        sender,
        &PublicKey::from(&me).to_bytes(),
    )?;
    // The key belongs to this one letter, so a fixed nonce is never used twice with it.
    cipher(&key[..])?
        .decrypt(&Nonce::from([0; NONCE_BYTES]), Payload { msg: text, aad: context })
        .map_err(|_| Error::Unreadable)
}

fn seal_chunk_with(key: &[u8; KEY_BYTES], context: &[u8], plain: &[u8]) -> Result<Vec<u8>, Error> {
    cipher(key)?
        .encrypt(&Nonce::from([0; NONCE_BYTES]), Payload { msg: plain, aad: context })
        .map_err(|_| Error::Unusable)
}

fn letter_key(
    once: x25519_dalek::SharedSecret,
    always: x25519_dalek::SharedSecret,
    fresh: &[u8; KEY_BYTES],
    sender: &[u8; KEY_BYTES],
    recipient: &[u8; KEY_BYTES],
) -> Result<Zeroizing<[u8; KEY_BYTES]>, Error> {
    // A public key of low order would make the agreement known to everybody.
    if !once.was_contributory() || !always.was_contributory() {
        return Err(Error::Unreadable);
    }
    let mut agreed = [once.to_bytes(), always.to_bytes()].concat();
    let mut key = Zeroizing::new([0; KEY_BYTES]);
    let info = [&b"hamrah letter 1"[..], fresh, sender, recipient].concat();
    let done = Hkdf::<Sha256>::new(None, &agreed).expand(&info, &mut key[..]);
    agreed.zeroize();
    done.map_err(|_| Error::Unusable)?;
    Ok(key)
}

#[cfg(test)]
mod tests {
    use super::*;

    const KEY: [u8; 32] = [7; 32];

    fn hex(text: &str) -> Vec<u8> {
        (0..text.len()).step_by(2).map(|i| u8::from_str_radix(&text[i..i + 2], 16).unwrap()).collect()
    }

    #[test]
    fn records_open_only_as_themselves() {
        let sealed = seal(&KEY, b"a", b"secret").unwrap();
        assert_eq!(open(&KEY, b"a", &sealed).unwrap(), b"secret");
        assert_eq!(open(&KEY, b"b", &sealed), Err(Error::Unreadable));
        assert_eq!(open(&[8; 32], b"a", &sealed), Err(Error::Unreadable));
        assert_ne!(sealed, seal(&KEY, b"a", b"secret").unwrap());
        for at in 0..sealed.len() {
            let mut damaged = sealed.clone();
            damaged[at] ^= 1;
            assert_eq!(open(&KEY, b"a", &damaged), Err(Error::Unreadable));
        }
        assert_eq!(open(&KEY, b"a", &[]), Err(Error::Unreadable));
        assert_eq!(seal(&[1, 2], b"a", b""), Err(Error::Unusable));
    }

    /// Test case 14 of the GCM specification: a key, a nonce and a block of zeros.
    #[test]
    fn aes_gcm_is_the_standard_one() {
        let sealed = cipher(&[0; 32]).unwrap().encrypt(&Nonce::from([0; 12]), &[0u8; 16][..]).unwrap();
        assert_eq!(sealed, hex("cea7403d4d606b6e074ec5d3baf39d18d0d1c8a799996bf0265b98b5d48ab919"));
    }

    /// The key of Bob in RFC 7748, section 6.1.
    #[test]
    fn x25519_is_the_standard_one() {
        let secret: [u8; 32] =
            hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb").try_into().unwrap();
        assert_eq!(
            public_key(&secret).to_vec(),
            hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")
        );
    }

    #[test]
    fn chunks_keep_their_place() {
        let first = seal_chunk(&KEY, 0, false, b"one").unwrap();
        assert_eq!(open_chunk(&KEY, 0, false, &first).unwrap(), b"one");
        assert_eq!(open_chunk(&KEY, 1, false, &first), Err(Error::Unreadable));
        assert_eq!(open_chunk(&KEY, 0, true, &first), Err(Error::Unreadable));
    }

    #[test]
    fn letters_reach_one_member_and_name_their_sender() {
        let (a, a_public) = key_pair().unwrap();
        let (b, b_public) = key_pair().unwrap();
        let (c, c_public) = key_pair().unwrap();
        let letter = seal_for(&a, &b_public, b"PRAYERS", b"five").unwrap();
        assert_eq!(open_from(&b, &a_public, b"PRAYERS", &letter).unwrap(), b"five");
        // Not for a third one, not as something else, and not in the name of a third one.
        assert_eq!(open_from(&c, &a_public, b"PRAYERS", &letter), Err(Error::Unreadable));
        assert_eq!(open_from(&b, &a_public, b"HEALTH", &letter), Err(Error::Unreadable));
        assert_eq!(open_from(&b, &c_public, b"PRAYERS", &letter), Err(Error::Unreadable));
        for at in 0..letter.len() {
            let mut damaged = letter.clone();
            damaged[at] ^= 1;
            assert_eq!(open_from(&b, &a_public, b"PRAYERS", &damaged), Err(Error::Unreadable));
        }
        assert_eq!(seal_for(&a, &[0; 32], b"", b""), Err(Error::Unreadable));
    }

    #[test]
    fn stretching_depends_on_everything() {
        let key = stretch(b"123456", b"0123456789abcdef", 64, 1).unwrap();
        assert_eq!(key, stretch(b"123456", b"0123456789abcdef", 64, 1).unwrap());
        assert_ne!(key, stretch(b"123457", b"0123456789abcdef", 64, 1).unwrap());
        assert_ne!(key, stretch(b"123456", b"0123456789abcdeg", 64, 1).unwrap());
        assert_ne!(key, stretch(b"123456", b"0123456789abcdef", 64, 2).unwrap());
    }

    #[test]
    fn disguises_are_stable() {
        assert_eq!(disguise(&KEY, b"x").unwrap(), disguise(&KEY, b"x").unwrap());
        assert_ne!(disguise(&KEY, b"x").unwrap(), disguise(&KEY, b"y").unwrap());
    }

    #[test]
    fn keys_of_one_secret_differ_by_their_label() {
        let one = expand(b"0123456789abcdef", b"records").unwrap();
        assert_eq!(one, expand(b"0123456789abcdef", b"records").unwrap());
        assert_ne!(one, expand(b"0123456789abcdef", b"letters").unwrap());
        assert_ne!(one, expand(b"0123456789abcdeg", b"records").unwrap());
    }
}
