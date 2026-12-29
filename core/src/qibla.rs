// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

//! Direction and distance of the Kaaba.

const KAABA: (f64, f64) = (21.422487, 39.826206);
const EARTH_KM: f64 = 6371.0;

/// The shortest way over the ground between two places given as latitude and longitude.
pub fn kilometres(from: (f64, f64), to: (f64, f64)) -> f64 {
    let half = |a: f64, b: f64| ((b - a).to_radians() / 2.0).sin().powi(2);
    let a = half(from.0, to.0) + from.0.to_radians().cos() * to.0.to_radians().cos() * half(from.1, to.1);
    2.0 * EARTH_KM * a.clamp(0.0, 1.0).sqrt().asin()
}

pub fn distance(latitude: f64, longitude: f64) -> f64 {
    kilometres((latitude, longitude), KAABA)
}

/// Great circle, in degrees clockwise from true north.
pub fn bearing(latitude: f64, longitude: f64) -> f64 {
    let (here, there) = (latitude.to_radians(), KAABA.0.to_radians());
    let across = (KAABA.1 - longitude).to_radians();
    let angle = across.sin().atan2(here.cos() * there.tan() - here.sin() * across.cos());
    (angle.to_degrees() + 360.0) % 360.0
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn known_directions() {
        assert!((bearing(33.6844, 73.0479) - 255.9).abs() < 1.0);
        assert!((bearing(40.7128, -74.0060) - 58.5).abs() < 0.5);
        assert!((bearing(-6.2088, 106.8456) - 295.1).abs() < 0.5);
        assert!((distance(33.6844, 73.0479) - 3570.0).abs() < 60.0);
        assert!(distance(KAABA.0, KAABA.1) < 0.001);
    }
}
