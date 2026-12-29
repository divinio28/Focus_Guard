//! Focus summaries computed on the device.
//!
//! Input is limited to a day and a duration. Nothing here knows which apps or
//! sites were used, so a summary cannot reveal them.

use std::collections::BTreeMap;

use focus_core::DailyFocusGoal;

/// Days since 1970-01-01 in the user's local calendar, computed by the platform.
pub type LocalDay = i32;

/// Focus time from one session.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct FocusRecord {
    /// Day the session belongs to.
    pub day: LocalDay,
    /// Time focused, whether or not the session was completed.
    pub focused_ms: u64,
}

/// Focus over a period.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Summary {
    /// Focus time for each day, oldest first. Days without focus are zero.
    pub daily_ms: Vec<u64>,
    /// Focus time over the whole period.
    pub total_ms: u64,
    /// Days that reached the goal. Zero when there is no goal.
    pub days_goal_reached: u32,
}

/// Summarizes the `days` days that end with `today`.
///
/// Use 1 for a daily summary and 7 for a weekly one.
pub fn summarize(
    records: &[FocusRecord],
    today: LocalDay,
    days: u8,
    goal: Option<DailyFocusGoal>,
) -> Summary {
    let mut per_day: BTreeMap<LocalDay, u64> = BTreeMap::new();
    for record in records {
        let total = per_day.entry(record.day).or_default();
        *total = total.saturating_add(record.focused_ms);
    }
    let daily_ms: Vec<u64> = (0..i32::from(days))
        .rev()
        .map(|ago| {
            today
                .checked_sub(ago)
                .and_then(|day| per_day.get(&day).copied())
                .unwrap_or(0)
        })
        .collect();
    Summary {
        total_ms: daily_ms.iter().fold(0, |sum, ms| sum.saturating_add(*ms)),
        days_goal_reached: daily_ms
            .iter()
            .map(|ms| u32::from(goal.is_some_and(|goal| goal.is_reached(*ms))))
            .sum(),
        daily_ms,
    }
}

#[cfg(test)]
mod tests {
    use proptest::prelude::*;

    use super::*;

    const HOUR: u64 = 3_600_000;

    fn record(day: LocalDay, focused_ms: u64) -> FocusRecord {
        FocusRecord { day, focused_ms }
    }

    #[test]
    fn summarizes_a_week() {
        let records = [
            record(100, HOUR),
            record(100, HOUR),
            record(98, HOUR / 2),
            record(93, 9 * HOUR), // Eight days ago: outside the window.
        ];
        let summary = summarize(&records, 100, 7, DailyFocusGoal::new(2 * HOUR).ok());
        assert_eq!(summary.daily_ms, [0, 0, 0, 0, HOUR / 2, 0, 2 * HOUR]);
        assert_eq!(summary.total_ms, 2 * HOUR + HOUR / 2);
        assert_eq!(summary.days_goal_reached, 1);
    }

    #[test]
    fn a_day_with_no_focus_is_zero_and_no_goal_is_never_reached() {
        let summary = summarize(&[record(5, HOUR)], 6, 2, None);
        assert_eq!(summary.daily_ms, [HOUR, 0]);
        assert_eq!(summary.days_goal_reached, 0);
    }

    proptest! {
        #[test]
        fn totals_match_the_daily_values(
            records in prop::collection::vec((0i32..20, 0u64..HOUR), 0..50), days: u8, today: i32,
        ) {
            let records: Vec<_> = records.into_iter().map(|(day, ms)| record(day, ms)).collect();
            let summary = summarize(&records, today, days, DailyFocusGoal::new(HOUR).ok());
            prop_assert_eq!(summary.daily_ms.len(), usize::from(days));
            prop_assert_eq!(summary.daily_ms.iter().sum::<u64>(), summary.total_ms);
            prop_assert!(summary.days_goal_reached <= u32::from(days));
        }
    }
}
