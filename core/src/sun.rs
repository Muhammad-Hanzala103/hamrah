// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

//! The five prayers of a day from the position of the sun.

use crate::degrees::{cos, sin, tan, wrap};

/// J2000 is 2000-01-01 12:00 UTC, 10957.5 days after the Unix epoch.
const DAYS_1970_TO_J2000: f64 = 10957.5;
/// Refraction of the air and half the width of the sun.
const HORIZON: f64 = 0.833;
const CIVIL: f64 = 6.0;
const NAUTICAL: f64 = 12.0;

/// When Isha begins.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Isha {
    /// The sun is so many degrees below the horizon.
    Angle(f64),
    /// So many minutes after Maghrib.
    Minutes(f64),
}

/// What to do in summer nights of the north and south in which the sky never gets dark.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum HighLatitude {
    /// Fajr never earlier and Isha never later than the middle of the night.
    Middle,
    /// Fajr in the last seventh of the night at the earliest, Isha after the first at the latest.
    Seventh,
    /// The part of the night is the angle divided by sixty.
    Angle,
}

#[derive(Clone, Copy, Debug)]
pub struct Method {
    pub fajr_angle: f64,
    pub isha: Isha,
    /// Degrees below the horizon for Maghrib; zero for the moment of sunset.
    pub maghrib_angle: f64,
    /// Length of the shadow at Asr in heights of the object, beside the shadow of noon: 1, or 2 for Hanafis.
    pub shadow: f64,
    pub high_latitude: HighLatitude,
}

/// Moments in seconds since 1970, rounded to the minute.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Day {
    pub fajr: i64,
    pub sunrise: i64,
    pub noon: i64,
    pub asr: i64,
    pub sunset: i64,
    pub maghrib: i64,
    pub isha: i64,
    pub next_fajr: i64,
    pub civil_dawn: i64,
    pub civil_dusk: i64,
    pub nautical_dawn: i64,
    pub nautical_dusk: i64,
    /// The sun does not give all of these times here today; a rule took its place.
    pub estimated: bool,
}

/// All times of the day that is `epoch_day` days after 1970-01-01.
pub fn times(epoch_day: i64, latitude: f64, longitude: f64, method: &Method) -> Day {
    // Where the sun does not rise or set at all, the nearest latitude counts at which it does.
    let mut place = latitude;
    let whole = |l: f64| (-1..=1).all(|d| SolarDay::new(epoch_day + d, l, longitude).horizon().is_some());
    while !whole(place) {
        place -= 0.25 * place.signum();
    }
    let today = SolarDay::new(epoch_day, place, longitude);
    let tomorrow = SolarDay::new(epoch_day + 1, place, longitude);
    let yesterday = SolarDay::new(epoch_day - 1, place, longitude);
    // Checked above; the fallback is never reached.
    let (sunrise, sunset) = today.horizon().unwrap_or((6.0, 18.0));
    let next_sunrise = tomorrow.horizon().map_or(sunrise, |h| h.0) + 24.0;
    let last_sunset = yesterday.horizon().map_or(sunset, |h| h.1) - 24.0;

    let mut estimated = place != latitude;
    let mut dawn = |found: Option<f64>, angle: f64, rise: f64, night: f64| {
        let earliest = rise - night * method.high_latitude.part(angle);
        match found {
            Some(hours) if hours >= earliest => hours,
            _ => {
                estimated = true;
                earliest
            }
        }
    };
    let fajr = dawn(today.before(method.fajr_angle), method.fajr_angle, sunrise, sunrise - last_sunset);
    let next_fajr = dawn(
        tomorrow.before(method.fajr_angle).map(|h| h + 24.0),
        method.fajr_angle,
        next_sunrise,
        next_sunrise - sunset,
    );
    let night = next_sunrise - sunset;
    let mut dusk = |angle: f64| {
        let latest = sunset + night * method.high_latitude.part(angle);
        match today.after(angle) {
            Some(hours) if hours <= latest => hours,
            _ => {
                estimated = true;
                latest
            }
        }
    };
    let maghrib = if method.maghrib_angle > 0.0 { dusk(method.maghrib_angle) } else { sunset };
    let isha = match method.isha {
        Isha::Angle(angle) => dusk(angle),
        Isha::Minutes(minutes) => maghrib + minutes / 60.0,
    };

    // For the eye only, so the middle of the night is good enough where there is no such moment.
    let before = |angle| today.before(angle).unwrap_or((last_sunset + sunrise) / 2.0);
    let after = |angle| today.after(angle).unwrap_or(sunset + night / 2.0);
    let at = |hours: f64| epoch_day * 86_400 + (hours * 60.0 + 0.5).floor() as i64 * 60;
    Day {
        fajr: at(fajr),
        sunrise: at(sunrise),
        noon: at(today.noon()),
        asr: at(today.asr(method.shadow)),
        sunset: at(sunset),
        maghrib: at(maghrib),
        isha: at(isha),
        next_fajr: at(next_fajr),
        civil_dawn: at(before(CIVIL)),
        civil_dusk: at(after(CIVIL)),
        nautical_dawn: at(before(NAUTICAL)),
        nautical_dusk: at(after(NAUTICAL)),
        estimated,
    }
}

impl HighLatitude {
    fn part(self, angle: f64) -> f64 {
        match self {
            HighLatitude::Middle => 0.5,
            HighLatitude::Seventh => 1.0 / 7.0,
            HighLatitude::Angle => angle / 60.0,
        }
    }
}

/// Geometry of the sun for one day. Hours are counted from 00:00 UTC of that day.
struct SolarDay {
    epoch_day: f64,
    latitude: f64,
    longitude: f64,
}

struct Position {
    declination: f64,
    /// In hours.
    equation_of_time: f64,
}

impl SolarDay {
    fn new(epoch_day: i64, latitude: f64, longitude: f64) -> Self {
        SolarDay { epoch_day: epoch_day as f64, latitude, longitude }
    }

    /// Sunrise and sunset, if there are any.
    fn horizon(&self) -> Option<(f64, f64)> {
        Some((self.before(HORIZON)?, self.after(HORIZON)?))
    }

    fn noon(&self) -> f64 {
        self.solve(12.0, |_, noon| Some(noon)).unwrap_or(12.0 - self.longitude / 15.0)
    }

    fn before(&self, angle: f64) -> Option<f64> {
        self.solve(6.0, |sun, noon| Some(noon - self.hour_angle(angle, sun)?))
    }

    fn after(&self, angle: f64) -> Option<f64> {
        self.solve(18.0, |sun, noon| Some(noon + self.hour_angle(angle, sun)?))
    }

    fn asr(&self, shadow: f64) -> f64 {
        self.solve(15.0, |sun, noon| {
            let altitude = (1.0 / (shadow + tan((self.latitude - sun.declination).abs()))).atan().to_degrees();
            Some(noon + self.hour_angle(-altitude, sun)?)
        })
        .unwrap_or_else(|| self.noon())
    }

    /// The sun moves while its time is sought, so the guess is refined until it settles.
    fn solve(&self, local_guess: f64, step: impl Fn(&Position, f64) -> Option<f64>) -> Option<f64> {
        let mut hours = local_guess - self.longitude / 15.0;
        for _ in 0..4 {
            let sun = self.sun_at(hours);
            let noon = 12.0 - sun.equation_of_time - self.longitude / 15.0;
            hours = step(&sun, noon)?;
        }
        Some(hours)
    }

    fn hour_angle(&self, below_horizon: f64, sun: &Position) -> Option<f64> {
        let cosine = (-sin(below_horizon) - sin(sun.declination) * sin(self.latitude))
            / (cos(sun.declination) * cos(self.latitude));
        (-1.0..=1.0).contains(&cosine).then(|| cosine.acos().to_degrees() / 15.0)
    }

    /// Low-precision coordinates from the Astronomical Almanac, good to about 0.01 degree.
    fn sun_at(&self, utc_hours: f64) -> Position {
        let days = self.epoch_day - DAYS_1970_TO_J2000 + utc_hours / 24.0;
        let anomaly = 357.529 + 0.98560028 * days;
        let mean_longitude = 280.459 + 0.98564736 * days;
        let longitude = mean_longitude + 1.915 * sin(anomaly) + 0.020 * sin(2.0 * anomaly);
        let obliquity = 23.439 - 0.00000036 * days;
        let right_ascension = (cos(obliquity) * sin(longitude)).atan2(cos(longitude)).to_degrees();
        Position {
            declination: (sin(obliquity) * sin(longitude)).asin().to_degrees(),
            equation_of_time: wrap(mean_longitude - right_ascension) / 15.0,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const KARACHI: Method = Method {
        fajr_angle: 18.0,
        isha: Isha::Angle(18.0),
        maghrib_angle: 0.0,
        shadow: 2.0,
        high_latitude: HighLatitude::Middle,
    };

    fn ordered(day: &Day) -> bool {
        let list = [day.fajr, day.sunrise, day.noon, day.asr, day.sunset, day.maghrib, day.isha, day.next_fajr];
        list.windows(2).all(|w| w[0] <= w[1])
    }

    /// 2027-01-01 in Islamabad from api.aladhan.com, Karachi method, Hanafi, UTC+5.
    #[test]
    fn agrees_with_a_published_table() {
        let day = times(20_819, 33.6844, 73.0479, &KARACHI);
        let clock = |t: i64| (t - 20_819 * 86_400) / 60 + 5 * 60;
        for (ours, theirs) in [
            (day.fajr, 5 * 60 + 43),
            (day.sunrise, 7 * 60 + 12),
            (day.asr, 15 * 60 + 32),
            (day.sunset, 17 * 60 + 10),
            (day.isha, 18 * 60 + 39),
        ] {
            assert!((clock(ours) - theirs).abs() <= 1, "{} {}", clock(ours), theirs);
        }
        assert!(!day.estimated);
    }

    #[test]
    fn every_day_everywhere_is_in_order() {
        for latitude in (-90..=90).step_by(3) {
            for longitude in [-179.0, -75.0, 0.0, 73.0, 180.0] {
                for day in (20_454..20_820).step_by(5) {
                    for high_latitude in [HighLatitude::Middle, HighLatitude::Seventh, HighLatitude::Angle] {
                        let t = times(day, latitude as f64, longitude, &Method { high_latitude, ..KARACHI });
                        assert!(ordered(&t), "{latitude} {longitude} {day} {high_latitude:?} {t:?}");
                    }
                }
            }
        }
    }

    #[test]
    fn the_next_fajr_is_the_fajr_of_the_next_day() {
        for latitude in [0.0, 33.0, 52.0, 60.0, 70.0, -55.0] {
            for day in 20_454..20_820 {
                let today = times(day, latitude, 13.0, &KARACHI);
                let tomorrow = times(day + 1, latitude, 13.0, &KARACHI);
                // Where the sun stops rising, the latitude that stands in changes from day to day.
                let slack = if latitude > 65.0 { 40 * 60 } else { 60 };
                assert!((today.next_fajr - tomorrow.fajr).abs() <= slack, "{latitude} {day}");
            }
        }
    }

    #[test]
    fn says_when_a_rule_took_the_place_of_the_sun() {
        let june = 20_624; // 2026-06-20
        assert!(times(june, 59.33, 18.07, &KARACHI).estimated);
        assert!(times(june, 78.2, 15.6, &KARACHI).estimated);
        assert!(!times(june, 33.68, 73.05, &KARACHI).estimated);
    }
}
