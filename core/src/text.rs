// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

//! Finds words whichever way they are written: with or without vowel signs, in Arabic or Urdu
//! letters, and in any of the common spellings of Roman Urdu.

use std::collections::HashSet;
use std::sync::OnceLock;

/// Words of a question that say nothing about its subject.
const FILLERS: &str = "the a an of to in on is are was what when how who why which do does did can i my me it for \
    and or with about tell ka ki ke ko se mein main par hai hain ho hota hoti hote kya kaise kaisay kab kaun kitne \
    kitni kitna aur ya yeh ye woh wo jo to bhi mujhe batao bataye karna karte karen karein chahiye tha thi raha rahi \
    کا کی کے کو سے میں پر ہے ہیں ہو ہوتا ہوتی ہوتے کیا کیسے کب کون کتنے کتنی کتنا اور یا یہ وہ جو تو بھی مجھے بتاؤ \
    بتائیں کرنا کرتے کریں چاہیے تھا تھی تھے \
    ما ماذا هو هي هل في من على إلى عن كيف متى كم أين هذا هذه أن إن أو عند لي أنا هناك";

/// Spellings that the rules of [`latin`] cannot bring together.
fn same(word: &str) -> Option<&'static str> {
    Some(match word {
        "ramzan" | "ramazan" | "ramadhan" => "ramadan",
        "wuzu" | "wazu" | "wudhu" => "wudu",
        "salah" | "salat" | "salaat" => "namaz",
        "adhan" => "azan",
        "hadees" | "hadis" => "hadith",
        "sadaqa" => "sadqa",
        _ => return None,
    })
}

/// The plain form: small letters, no signs, one letter for each sound that is written in several ways.
pub fn normal(text: &str) -> String {
    let mut plain = String::with_capacity(text.len());
    for c in text.chars().flat_map(char::to_lowercase) {
        match c {
            '\u{0610}'..='\u{061A}'
            | '\u{064B}'..='\u{065F}'
            | '\u{0670}'
            | '\u{06D6}'..='\u{06ED}'
            | '\u{08D3}'..='\u{08FF}'
            | '\u{0640}'
            | '\''
            | '’'
            | '`' => {}
            'أ' | 'إ' | 'آ' | 'ٱ' => plain.push('ا'),
            'ي' | 'ى' | 'ئ' | 'ے' => plain.push('ی'),
            'ك' => plain.push('ک'),
            'ه' | 'ھ' | 'ة' | 'ۃ' | 'ۂ' | 'ۀ' => plain.push('ہ'),
            'ؤ' => plain.push('و'),
            c if c.is_alphanumeric() => plain.push(c),
            _ => plain.push(' '),
        }
    }
    let mut out = String::with_capacity(plain.len());
    for word in plain.split(' ').filter(|w| !w.is_empty()) {
        if !out.is_empty() {
            out.push(' ');
        }
        if word.starts_with(|c: char| c.is_ascii_lowercase()) { latin(word, &mut out) } else { out.push_str(word) }
    }
    out
}

/// Roman Urdu has no fixed spelling: "Janazah" and "janaza", "azaan" and "azan" are the same.
fn latin(word: &str, out: &mut String) {
    let simple = match same(word) {
        Some(known) => known.to_owned(),
        None => word.replace("ee", "i").replace("oo", "u").replace("ph", "f").replace('v', "w"),
    };
    let mut letters: Vec<char> = Vec::with_capacity(simple.len());
    for c in simple.chars() {
        if letters.last() != Some(&c) {
            letters.push(c);
        }
    }
    if letters.len() > 3 && letters.ends_with(&['a', 'h']) {
        letters.pop();
    }
    if letters.len() > 3 && letters.ends_with(&['a', 'y']) {
        letters.truncate(letters.len() - 2);
        letters.push('e');
    }
    out.extend(letters);
}

/// What is worth searching for in a question; empty when nothing is.
pub fn words(query: &str) -> Vec<String> {
    static QUIET: OnceLock<HashSet<String>> = OnceLock::new();
    let quiet = QUIET.get_or_init(|| FILLERS.split_whitespace().map(normal).collect());
    let plain = normal(query);
    let mut all: Vec<&str> = Vec::new();
    for word in plain.split(' ').filter(|w| w.chars().nth(1).is_some()) {
        if !all.contains(&word) {
            all.push(word);
        }
    }
    let telling: Vec<String> = all.iter().filter(|w| !quiet.contains(**w)).map(|w| w.to_string()).collect();
    if telling.is_empty() {
        all.iter().filter(|w| w.chars().nth(2).is_some()).map(|w| w.to_string()).collect()
    } else {
        telling
    }
}

/// How many letters differ, are missing, too many or have changed places; more than `most` counts as one more.
pub fn distance(a: &str, b: &str, most: usize) -> usize {
    let (a, b): (Vec<char>, Vec<char>) = (a.chars().collect(), b.chars().collect());
    if a.len().abs_diff(b.len()) > most {
        return most + 1;
    }
    let mut older: Vec<usize> = Vec::new();
    let mut before: Vec<usize> = (0..=b.len()).collect();
    for i in 1..=a.len() {
        let mut row = vec![i; b.len() + 1];
        for j in 1..=b.len() {
            let differs = usize::from(a[i - 1] != b[j - 1]);
            row[j] = (before[j] + 1).min(row[j - 1] + 1).min(before[j - 1] + differs);
            if i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1] {
                row[j] = row[j].min(older[j - 2] + 1);
            }
        }
        if row.iter().min().is_some_and(|m| *m > most) {
            return most + 1;
        }
        older = std::mem::replace(&mut before, row);
    }
    before[b.len()]
}

/// The numbers of the lines that hold every word. What stands before a tab in a line is its name, not its text.
pub fn holding(lines: &str, words: &[String]) -> Vec<usize> {
    if words.is_empty() {
        return Vec::new();
    }
    lines
        .lines()
        .enumerate()
        .filter(|(_, line)| {
            let text = line.split_once('\t').map_or(*line, |(_, text)| text);
            words.iter().all(|word| text.contains(word.as_str()))
        })
        .map(|(number, _)| number)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn spellings_meet() {
        for (a, b) in [
            ("Janazah", "janaza"),
            ("azaan", "Azan"),
            ("rozay", "roze"),
            ("RAMZAN", "ramadan"),
            ("نماز کی قضا", "نماز كي قضا"),
            ("صَلَاةِ", "صلاة"),
            ("Qur'an", "quran"),
        ] {
            assert_eq!(normal(a), normal(b));
        }
        assert_eq!(normal("  one,  two-three "), "one two thri");
        assert_eq!(normal(""), "");
    }

    #[test]
    fn questions_lose_their_fillers() {
        assert_eq!(words("What is the time of Fajr?"), ["time", "fajr"]);
        assert_eq!(words("قضا نماز کیا ہے"), ["قضا", "نماز"]);
        assert_eq!(words("kya hai"), ["kya", "hai"]);
        assert!(words("a").is_empty());
    }

    #[test]
    fn distances() {
        assert_eq!(distance("sajda", "sajda", 2), 0);
        assert_eq!(distance("sajda", "sjada", 2), 1);
        assert_eq!(distance("sajda", "sajdah", 1), 1);
        assert_eq!(distance("sajda", "zakat", 2), 3);
        assert_eq!(distance("", "abc", 1), 2);
    }

    #[test]
    fn lines_that_hold_all_words() {
        let lines = "7\tfajr namaz\n8\tnamaz\nfajr\tzuhr namaz\n";
        assert_eq!(holding(lines, &["namaz".into(), "fajr".into()]), [0]);
        assert_eq!(holding(lines, &["namaz".into()]), [0, 1, 2]);
        assert!(holding(lines, &[]).is_empty());
    }
}
