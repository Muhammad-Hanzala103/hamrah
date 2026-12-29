// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

//! Zakat on wealth and on grazing animals after the Hanafi rules. Works in any currency.

pub const GOLD_NISAB_TOLA: f64 = 7.5;
pub const SILVER_NISAB_TOLA: f64 = 52.5;

#[derive(Clone, Copy, Debug, Default)]
pub struct Wealth {
    pub gold_tola: f64,
    pub gold_price: f64,
    pub silver_tola: f64,
    pub silver_price: f64,
    /// Money, goods for trade and everything else that counts.
    pub besides: f64,
    pub owed: f64,
    /// Given in advance for this year.
    pub given: f64,
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Due {
    pub wealth: f64,
    /// Not known without a price.
    pub nisab: Option<f64>,
    pub due: f64,
    /// What remains after what was given in advance.
    pub left: f64,
}

/// Gold on its own counts from 7.5 tola. As soon as there is anything beside it, everything is
/// added up and measured by the value of 52.5 tola of silver.
pub fn of(w: &Wealth) -> Due {
    let wealth = (w.gold_tola * w.gold_price + w.silver_tola * w.silver_price + w.besides - w.owed).max(0.0);
    let only_gold = w.gold_tola > 0.0 && w.silver_tola == 0.0 && w.besides == 0.0;
    let (weight, price) =
        if only_gold { (GOLD_NISAB_TOLA, w.gold_price) } else { (SILVER_NISAB_TOLA, w.silver_price) };
    let nisab = (price > 0.0).then_some(weight * price);
    let due = if nisab.is_some_and(|n| wealth >= n) { wealth / 40.0 } else { 0.0 };
    Due { wealth, nisab, due, left: (due - w.given).max(0.0) }
}

/// Sheep and goats to give, one year old.
pub fn goats(count: i32) -> i32 {
    match count {
        ..40 => 0,
        40..=120 => 1,
        121..=200 => 2,
        201..400 => 3,
        _ => count / 100,
    }
}

/// Cows and buffaloes: calves of one year, and of two. From sixty on by thirties and forties.
pub fn cows(count: i32) -> (i32, i32) {
    match count {
        ..30 => (0, 0),
        30..40 => (1, 0),
        40..60 => (0, 1),
        _ => {
            let tens = count / 10;
            // Some mixture of thirties and forties makes up every number of tens from six on.
            let twos = (0..=tens / 4).rev().find(|t| (tens - t * 4) % 3 == 0).unwrap_or(0);
            ((tens - twos * 4) / 3, twos)
        }
    }
}

/// Camels: goats, then she-camels that have completed one, two, three and four years.
pub fn camels(count: i32) -> [i32; 5] {
    match count {
        ..25 => [count.max(0) / 5, 0, 0, 0, 0],
        25..=35 => [0, 1, 0, 0, 0],
        36..=45 => [0, 0, 1, 0, 0],
        46..=60 => [0, 0, 0, 1, 0],
        61..=75 => [0, 0, 0, 0, 1],
        76..=90 => [0, 0, 2, 0, 0],
        91..=120 => [0, 0, 0, 2, 0],
        // Above 120 the count begins again beside two of three years.
        121..145 => [(count - 120) / 5, 0, 0, 2, 0],
        145..150 => [0, 1, 0, 2, 0],
        _ => {
            let threes = count / 50;
            match count % 50 {
                rest @ 0..=24 => [rest / 5, 0, 0, threes, 0],
                25..=35 => [0, 1, 0, threes, 0],
                36..=45 => [0, 0, 1, threes, 0],
                _ => [0, 0, 0, threes + 1, 0],
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_fortieth_from_the_nisab_on() {
        let gold = Wealth { gold_tola: 7.5, gold_price: 400_000.0, ..Default::default() };
        assert_eq!(of(&gold).due, 75_000.0);
        assert_eq!(of(&Wealth { gold_tola: 7.4, ..gold }).due, 0.0);
        // A little money beside the gold brings the nisab of silver.
        let mixed = Wealth { gold_tola: 1.0, besides: 1.0, silver_price: 5_000.0, ..gold };
        assert_eq!(of(&mixed).nisab, Some(262_500.0));
        assert_eq!(of(&mixed).due, 400_001.0 / 40.0);
        assert_eq!(of(&Wealth { besides: 1e9, ..Default::default() }).nisab, None);
        assert_eq!(of(&Wealth { owed: 1e9, ..gold }).wealth, 0.0);
        assert_eq!(of(&Wealth { given: 80_000.0, ..gold }).left, 0.0);
    }

    #[test]
    fn animals() {
        assert_eq!([39, 40, 121, 399, 400, 555].map(goats), [0, 1, 2, 3, 4, 5]);
        assert_eq!(
            [29, 30, 40, 60, 70, 80, 90, 120].map(cows).map(|c| c.0 * 30 + c.1 * 40),
            [0, 30, 40, 60, 70, 80, 90, 120]
        );
        assert_eq!(camels(4), [0; 5]);
        assert_eq!(camels(24), [4, 0, 0, 0, 0]);
        assert_eq!(camels(140), [4, 0, 0, 2, 0]);
        assert_eq!(camels(149), [0, 1, 0, 2, 0]);
        assert_eq!(camels(150), [0, 0, 0, 3, 0]);
        assert_eq!(camels(196), [0, 0, 0, 4, 0]);
    }
}
