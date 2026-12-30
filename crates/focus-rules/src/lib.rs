//! Evaluation of rules the user wrote about their own usage.
//!
//! A score here is arithmetic over explicit conditions: the sum of the weights
//! the user gave to the rules that match. It is not a prediction, and it says
//! nothing about what a person feels or is tempted to do.

mod foreground;

use std::collections::BTreeMap;

pub use foreground::{Change, Foreground, foreground};

use focus_core::AppId;
use thiserror::Error;

const MINUTES_PER_DAY: u16 = 24 * 60;

/// Why a rule could not be created or evaluated.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Error)]
pub enum RuleError {
    /// A minute of the day was 1440 or more.
    #[error("minute of day {0} is not below 1440")]
    InvalidMinute(u16),
    /// A window started and ended at the same minute.
    #[error("time window is empty")]
    EmptyWindow,
    /// A weight or threshold was outside 1..=100.
    #[error("value {0} is outside 1..=100")]
    InvalidPercentage(u8),
}

/// When a rule applies.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Schedule {
    /// All day.
    Always,
    /// During a daily window.
    Daily(TimeWindow),
}

/// A daily window in local time. It may cross midnight, such as 22:00 to 06:00.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct TimeWindow {
    start: u16,
    end: u16,
}

impl TimeWindow {
    /// Creates a window from minutes since midnight; `end` is exclusive.
    pub fn new(start: u16, end: u16) -> Result<Self, RuleError> {
        check_minute(start)?;
        check_minute(end)?;
        if start == end {
            return Err(RuleError::EmptyWindow);
        }
        Ok(Self { start, end })
    }

    fn contains(self, minute: u16) -> bool {
        if self.start < self.end {
            (self.start..self.end).contains(&minute)
        } else {
            minute >= self.start || minute < self.end
        }
    }
}

/// "Tell me when I have used this app for this long, at these times."
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UsageRule {
    app: AppId,
    schedule: Schedule,
    limit_ms: u64,
    weight: u8,
}

impl UsageRule {
    /// Creates a rule. `weight` (1 to 100) is how much it matters to the user.
    pub fn new(
        app: AppId,
        schedule: Schedule,
        limit_ms: u64,
        weight: u8,
    ) -> Result<Self, RuleError> {
        check_percentage(weight)?;
        Ok(Self {
            app,
            schedule,
            limit_ms,
            weight,
        })
    }

    /// Whether this rule alone calls for a reminder now, after `used_ms` in its application today.
    pub fn is_due(&self, minute_of_day: u16, used_ms: u64) -> bool {
        let usage = BTreeMap::from([(self.app.clone(), used_ms)]);
        minute_of_day < MINUTES_PER_DAY && self.matches(minute_of_day, &usage)
    }

    fn matches(&self, minute: u16, usage: &BTreeMap<AppId, u64>) -> bool {
        let scheduled = match self.schedule {
            Schedule::Always => true,
            Schedule::Daily(window) => window.contains(minute),
        };
        scheduled
            && usage
                .get(&self.app)
                .is_some_and(|used| *used >= self.limit_ms)
    }
}

/// Outcome of evaluating a set of rules.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Evaluation {
    /// Positions of the matching rules, so the UI can explain an alert.
    pub matched: Vec<usize>,
    /// Sum of the matching weights, capped at 100.
    pub score: u8,
    /// Whether the score reached the user's threshold.
    pub alert: bool,
}

/// Evaluates `rules` at a local minute of the day against today's usage.
pub fn evaluate(
    rules: &[UsageRule],
    minute_of_day: u16,
    usage: &BTreeMap<AppId, u64>,
    alert_threshold: u8,
) -> Result<Evaluation, RuleError> {
    check_minute(minute_of_day)?;
    check_percentage(alert_threshold)?;
    let mut matched = Vec::new();
    let mut score = 0u8;
    for (index, rule) in rules.iter().enumerate() {
        if rule.matches(minute_of_day, usage) {
            matched.push(index);
            score = score.saturating_add(rule.weight).min(100);
        }
    }
    Ok(Evaluation {
        matched,
        score,
        alert: score >= alert_threshold,
    })
}

fn check_minute(minute: u16) -> Result<(), RuleError> {
    if minute < MINUTES_PER_DAY {
        Ok(())
    } else {
        Err(RuleError::InvalidMinute(minute))
    }
}

fn check_percentage(value: u8) -> Result<(), RuleError> {
    if (1..=100).contains(&value) {
        Ok(())
    } else {
        Err(RuleError::InvalidPercentage(value))
    }
}

#[cfg(test)]
mod tests {
    use proptest::prelude::*;

    use super::*;

    fn app(id: &str) -> AppId {
        AppId::new(id).unwrap()
    }

    #[test]
    fn windows_can_cross_midnight() {
        let night = TimeWindow::new(22 * 60, 6 * 60).unwrap();
        for inside in [22 * 60, 23 * 60 + 59, 0, 6 * 60 - 1] {
            assert!(night.contains(inside));
        }
        for outside in [6 * 60, 12 * 60, 22 * 60 - 1] {
            assert!(!night.contains(outside));
        }
    }

    #[test]
    fn alerts_only_when_the_threshold_is_reached() {
        let evening = Schedule::Daily(TimeWindow::new(20 * 60, 23 * 60).unwrap());
        let rules = [
            UsageRule::new(app("social"), Schedule::Always, 1_000, 40).unwrap(),
            UsageRule::new(app("social"), evening, 1_000, 40).unwrap(),
            UsageRule::new(app("video"), Schedule::Always, 1, 100).unwrap(),
        ];
        let usage = BTreeMap::from([(app("social"), 1_000)]);

        let noon = evaluate(&rules, 12 * 60, &usage, 60).unwrap();
        assert_eq!((noon.matched, noon.score, noon.alert), (vec![0], 40, false));

        let night = evaluate(&rules, 21 * 60, &usage, 60).unwrap();
        assert_eq!(
            (night.matched, night.score, night.alert),
            (vec![0, 1], 80, true)
        );
    }

    #[test]
    fn rejects_invalid_values() {
        assert_eq!(
            TimeWindow::new(1440, 0),
            Err(RuleError::InvalidMinute(1440))
        );
        assert_eq!(TimeWindow::new(5, 5), Err(RuleError::EmptyWindow));
        assert!(UsageRule::new(app("a"), Schedule::Always, 0, 0).is_err());
        assert!(evaluate(&[], 0, &BTreeMap::new(), 101).is_err());
    }

    proptest! {
        #[test]
        fn a_window_and_its_reverse_split_the_day(a in 0u16..1440, b in 0u16..1440, m in 0u16..1440) {
            prop_assume!(a != b);
            let window = TimeWindow::new(a, b).unwrap();
            let reverse = TimeWindow::new(b, a).unwrap();
            prop_assert_ne!(window.contains(m), reverse.contains(m));
        }

        #[test]
        fn more_usage_never_lowers_the_score(
            limits in prop::collection::vec((0u64..1_000, 1u8..=100), 0..10),
            used in 0u64..1_000, extra in 0u64..1_000,
        ) {
            let rules: Vec<_> = limits.into_iter()
                .map(|(limit, weight)| UsageRule::new(app("a"), Schedule::Always, limit, weight).unwrap())
                .collect();
            let score = |ms| evaluate(&rules, 0, &BTreeMap::from([(app("a"), ms)]), 50).unwrap().score;
            prop_assert!(score(used + extra) >= score(used));
            prop_assert!(score(used + extra) <= 100);
        }
    }
}
