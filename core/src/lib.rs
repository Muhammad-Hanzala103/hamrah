// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

//! Everything in Hamrah that can be right or wrong without a phone: the times of prayer, the
//! Qibla, the moon, the Hijri calendar, Zakat, the search in texts, and encryption.
//!
//! The modules know nothing of Android. [`bridge`] is the only one that speaks with Java.

mod bridge;
pub mod crypto;
pub mod hijri;
pub mod moon;
pub mod qibla;
pub mod sun;
pub mod text;
pub mod zakat;

/// Trigonometry in degrees, as the astronomical formulas are printed.
pub(crate) mod degrees {
    pub fn sin(x: f64) -> f64 {
        x.to_radians().sin()
    }
    pub fn cos(x: f64) -> f64 {
        x.to_radians().cos()
    }
    pub fn tan(x: f64) -> f64 {
        x.to_radians().tan()
    }
    pub fn asin(x: f64) -> f64 {
        x.asin().to_degrees()
    }
    /// Into -180..180.
    pub fn wrap(x: f64) -> f64 {
        x - 360.0 * ((x + 180.0) / 360.0).floor()
    }
}
