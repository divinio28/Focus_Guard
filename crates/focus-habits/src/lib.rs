//! Habit progress that does not punish setbacks.
//!
//! There are no streaks. Progress is the share of recorded days that went well
//! within a recent window, so a hard day changes it a little and never resets
//! it. Days without a check-in are unknown, not failures.

use std::collections::BTreeMap;

use thiserror::Error;

/// Why a commitment could not be created.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Error)]
pub enum HabitError {
    /// The title was blank.
    #[error("commitment title is empty")]
    EmptyTitle,
}

/// Days since 1970-01-01 in the user's local calendar, computed by the platform.
pub type LocalDay = i32;

/// How a day went, as the user sees it.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CheckIn {
    /// The commitment was kept.
    Kept,
    /// The day was difficult.
    Setback,
}

/// Something the user wants to do every day, and how it has been going.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Commitment {
    title: String,
    check_ins: BTreeMap<LocalDay, CheckIn>,
}

/// Progress over a window of days.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Progress {
    /// Days the commitment was kept.
    pub kept: u32,
    /// Days with any check-in.
    pub recorded: u32,
}

impl Commitment {
    /// Creates a commitment with a non-blank title.
    pub fn new(title: &str) -> Result<Self, HabitError> {
        let title = title.trim();
        if title.is_empty() {
            return Err(HabitError::EmptyTitle);
        }
        Ok(Self {
            title: title.to_owned(),
            check_ins: BTreeMap::new(),
        })
    }

    /// The user's own words.
    pub fn title(&self) -> &str {
        &self.title
    }

    /// Records a day. Recording it again replaces the earlier answer.
    pub fn check_in(&mut self, day: LocalDay, check_in: CheckIn) {
        self.check_ins.insert(day, check_in);
    }

    /// Progress over the `days` days that end with `today`.
    pub fn progress(&self, today: LocalDay, days: u16) -> Progress {
        let answers = self.check_ins.iter().map(|(day, answer)| (*day, *answer));
        Progress::over(answers, today, days)
    }
}

impl Progress {
    /// Progress over the `days` days that end with `today`, from at most one answer a day.
    pub fn over(
        answers: impl IntoIterator<Item = (LocalDay, CheckIn)>,
        today: LocalDay,
        days: u16,
    ) -> Self {
        let mut progress = Self {
            kept: 0,
            recorded: 0,
        };
        if days == 0 {
            return progress;
        }
        let first = today.saturating_sub(i32::from(days) - 1);
        for (day, answer) in answers {
            if (first..=today).contains(&day) {
                progress.recorded += 1;
                if answer == CheckIn::Kept {
                    progress.kept += 1;
                }
            }
        }
        progress
    }
}

#[cfg(test)]
mod tests {
    use proptest::prelude::*;

    use super::*;

    #[test]
    fn a_setback_does_not_erase_progress() {
        let mut commitment = Commitment::new("Read before bed").unwrap();
        for day in 1..=6 {
            commitment.check_in(day, CheckIn::Kept);
        }
        commitment.check_in(7, CheckIn::Setback);
        assert_eq!(
            commitment.progress(7, 7),
            Progress {
                kept: 6,
                recorded: 7
            }
        );
    }

    #[test]
    fn missing_days_are_not_counted() {
        let mut commitment = Commitment::new("Walk").unwrap();
        commitment.check_in(10, CheckIn::Kept);
        assert_eq!(
            commitment.progress(12, 7),
            Progress {
                kept: 1,
                recorded: 1
            }
        );
        assert_eq!(commitment.progress(17, 7).recorded, 0);
        assert_eq!(commitment.progress(10, 0).recorded, 0);
    }

    #[test]
    fn a_day_can_be_corrected() {
        let mut commitment = Commitment::new("Walk").unwrap();
        commitment.check_in(1, CheckIn::Setback);
        commitment.check_in(1, CheckIn::Kept);
        assert_eq!(
            commitment.progress(1, 1),
            Progress {
                kept: 1,
                recorded: 1
            }
        );
    }

    #[test]
    fn titles_are_trimmed_and_required() {
        assert_eq!(Commitment::new("  "), Err(HabitError::EmptyTitle));
        assert_eq!(Commitment::new(" Walk ").unwrap().title(), "Walk");
    }

    proptest! {
        #[test]
        fn one_setback_costs_at_most_one_kept_day(
            days in prop::collection::btree_set(0i32..60, 1..40), pick: prop::sample::Index,
        ) {
            let mut commitment = Commitment::new("x").unwrap();
            for day in &days {
                commitment.check_in(*day, CheckIn::Kept);
            }
            let before = commitment.progress(60, 61);
            let hard_day = *days.iter().nth(pick.index(days.len())).unwrap();
            commitment.check_in(hard_day, CheckIn::Setback);
            let after = commitment.progress(60, 61);
            prop_assert_eq!(after.recorded, before.recorded);
            prop_assert_eq!(after.kept + 1, before.kept);
        }

        #[test]
        fn never_panics(today: i32, days: u16) {
            let _ = Commitment::new("x").unwrap().progress(today, days);
        }
    }
}
