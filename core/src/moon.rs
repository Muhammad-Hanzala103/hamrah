// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

//! Position of the moon from the largest terms of Meeus, Astronomical Algorithms, chapter 47.
//! Phases are good to a few minutes: ample for the eye, not for rulings about a sighting.
//! Moments are milliseconds since 1970.

use crate::degrees::{asin, cos, sin, wrap};

const MINUTE: i64 = 60_000;
/// Refraction of 34 minutes of arc and half the width of the moon.
const UPPER_EDGE: f64 = -0.83;
/// Below this height the moon is usually lost behind buildings, hills and haze.
const VISIBLE_ALTITUDE: f64 = 5.0;
const VISIBLE_ILLUMINATION: f64 = 0.01;

struct Position {
    longitude: f64,
    latitude: f64,
    distance_km: f64,
    /// Angle ahead of the sun, 0 to 360.
    elongation: f64,
}

fn days_since_j2000(at: i64) -> f64 {
    at as f64 / 86_400_000.0 - 10957.5
}

fn position(at: i64) -> Position {
    let t = days_since_j2000(at) / 36525.0;
    let mean_longitude = 218.3164477 + 481267.88123421 * t;
    let d = 297.8501921 + 445267.1114034 * t;
    let sun = 357.5291092 + 35999.0502909 * t;
    let m = 134.9633964 + 477198.8675055 * t;
    let f = 93.2720950 + 483202.0175233 * t;

    let longitude = mean_longitude
        + 6.288774 * sin(m)
        + 1.274027 * sin(2.0 * d - m)
        + 0.658314 * sin(2.0 * d)
        + 0.213618 * sin(2.0 * m)
        - 0.185116 * sin(sun)
        - 0.114332 * sin(2.0 * f)
        + 0.058793 * sin(2.0 * d - 2.0 * m)
        + 0.057066 * sin(2.0 * d - sun - m)
        + 0.053322 * sin(2.0 * d + m)
        + 0.045758 * sin(2.0 * d - sun)
        - 0.040923 * sin(sun - m)
        - 0.034720 * sin(d)
        - 0.030383 * sin(sun + m);
    let latitude = 5.128122 * sin(f)
        + 0.280602 * sin(m + f)
        + 0.277693 * sin(m - f)
        + 0.173237 * sin(2.0 * d - f)
        + 0.055413 * sin(2.0 * d - m + f)
        + 0.046271 * sin(2.0 * d - m - f)
        + 0.032573 * sin(2.0 * d + f);
    let distance_km = 385000.56
        - 20905.355 * cos(m)
        - 3699.111 * cos(2.0 * d - m)
        - 2955.968 * cos(2.0 * d)
        - 569.925 * cos(2.0 * m);
    let sun_longitude = 280.46646 + 36000.76983 * t + 1.914602 * sin(sun) + 0.019993 * sin(2.0 * sun) - 0.0057;
    Position { longitude, latitude, distance_km, elongation: (wrap(longitude - sun_longitude) + 360.0) % 360.0 }
}

/// Angle ahead of the sun in degrees: 0 is new, 180 is full.
pub fn elongation(at: i64) -> f64 {
    position(at).elongation
}

/// Part of the disc that is lit, 0 to 1.
pub fn illumination(at: i64) -> f64 {
    let p = position(at);
    (1.0 - cos(p.elongation) * cos(p.latitude)) / 2.0
}

/// Height above the horizon in degrees.
pub fn altitude(at: i64, latitude: f64, longitude: f64) -> f64 {
    let p = position(at);
    let obliquity = 23.4393;
    let right_ascension = (sin(p.longitude) * cos(obliquity) - sin(p.latitude) / cos(p.latitude) * sin(obliquity))
        .atan2(cos(p.longitude))
        .to_degrees();
    let declination = asin(sin(p.latitude) * cos(obliquity) + cos(p.latitude) * sin(obliquity) * sin(p.longitude));
    let sidereal = 280.46061837 + 360.98564736629 * days_since_j2000(at) + longitude;
    let height =
        asin(sin(latitude) * sin(declination) + cos(latitude) * cos(declination) * cos(sidereal - right_ascension));
    height - asin(6378.14 / p.distance_km) * cos(height)
}

/// The next moment at which the moon is `target` degrees ahead of the sun.
pub fn next_elongation(after: i64, target: f64) -> i64 {
    let offset = |t: i64| wrap(position(t).elongation - target);
    let step = 6 * 60 * MINUTE;
    let mut low = after;
    // The angle only grows, so the target is where the offset turns from negative to positive.
    while !(offset(low) < 0.0 && offset(low + step) >= 0.0) {
        low += step;
    }
    let mut high = low + step;
    while high - low > MINUTE / 2 {
        let middle = low + (high - low) / 2;
        if offset(middle) < 0.0 { low = middle } else { high = middle }
    }
    high
}

/// The first stretch between two moments in which the moon can be seen in a clear sky.
pub fn visible(from: i64, to: i64, latitude: f64, longitude: f64) -> Option<(i64, i64)> {
    let seen =
        |t: i64| altitude(t, latitude, longitude) >= VISIBLE_ALTITUDE && illumination(t) >= VISIBLE_ILLUMINATION;
    let steps = || (from..=to).step_by((5 * MINUTE) as usize);
    let start = steps().find(|&t| seen(t))?;
    Some((start, steps().find(|&t| t > start && !seen(t)).unwrap_or(to)))
}

/// When the moon rises and sets between two moments: about once a day each, now and then not at all.
pub fn rise_and_set(from: i64, to: i64, latitude: f64, longitude: f64) -> (Option<i64>, Option<i64>) {
    let is_up = |t: i64| altitude(t, latitude, longitude) > UPPER_EDGE;
    let (mut rise, mut set) = (None, None);
    let mut at = from;
    while at < to {
        let next = (at + 10 * MINUTE).min(to);
        if is_up(at) != is_up(next) {
            let (mut low, mut high) = (at, next);
            while high - low > MINUTE / 3 {
                let middle = low + (high - low) / 2;
                if is_up(middle) == is_up(at) { low = middle } else { high = middle }
            }
            let found = if is_up(next) { &mut rise } else { &mut set };
            found.get_or_insert(high);
        }
        at = next;
    }
    (rise, set)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Full moons of 2026 as published: 3 January 10:03 and 24 December 01:28 UTC.
    #[test]
    fn full_moons() {
        for (after, published) in [(1_767_225_600_000, 1_767_434_580_000i64), (1_797_811_200_000, 1_798_075_680_000)]
        {
            let found = next_elongation(after, 180.0);
            assert!((found - published).abs() < 15 * MINUTE, "{found}");
            assert!(illumination(found) > 0.99);
        }
    }

    #[test]
    fn rises_and_sets_once_a_day() {
        let day = 86_400_000;
        let (mut rises, mut sets) = (0, 0);
        for n in 0..59 {
            let from = 1_798_743_600_000 + n * day;
            let (rise, set) = rise_and_set(from, from + day, 33.68, 73.05);
            rises += i32::from(rise.is_some());
            sets += i32::from(set.is_some());
        }
        assert!((56..=58).contains(&rises) && (56..=58).contains(&sets), "{rises} {sets}");
    }
}
