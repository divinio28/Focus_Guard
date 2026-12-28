use serde::{Deserialize, Serialize};

use crate::CoreError;

const MIN_GOAL_MS: u64 = 60_000;
const MAX_GOAL_MS: u64 = 24 * 60 * 60 * 1_000;

/// How much focus time a user wants per day.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(try_from = "u64", into = "u64")]
pub struct DailyFocusGoal(u64);

impl DailyFocusGoal {
    /// Creates a goal between one minute and 24 hours.
    pub fn new(target_ms: u64) -> Result<Self, CoreError> {
        if (MIN_GOAL_MS..=MAX_GOAL_MS).contains(&target_ms) {
            Ok(Self(target_ms))
        } else {
            Err(CoreError::DurationOutOfRange {
                min_ms: MIN_GOAL_MS,
                max_ms: MAX_GOAL_MS,
                actual_ms: target_ms,
            })
        }
    }

    /// The target in milliseconds.
    pub fn target_ms(self) -> u64 {
        self.0
    }

    /// Whether `focused_ms` reaches the goal.
    pub fn is_reached(self, focused_ms: u64) -> bool {
        focused_ms >= self.0
    }
}

impl TryFrom<u64> for DailyFocusGoal {
    type Error = CoreError;

    fn try_from(target_ms: u64) -> Result<Self, CoreError> {
        Self::new(target_ms)
    }
}

impl From<DailyFocusGoal> for u64 {
    fn from(goal: DailyFocusGoal) -> Self {
        goal.0
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_and_compares() {
        assert!(DailyFocusGoal::new(0).is_err());
        assert!(DailyFocusGoal::new(MAX_GOAL_MS + 1).is_err());
        let goal = DailyFocusGoal::new(3_600_000).unwrap();
        assert!(!goal.is_reached(3_599_999));
        assert!(goal.is_reached(3_600_000));
    }

    #[test]
    fn stored_goals_are_validated() {
        assert!(serde_json::from_str::<DailyFocusGoal>("0").is_err());
        let goal: DailyFocusGoal = serde_json::from_str("60000").unwrap();
        assert_eq!(goal.target_ms(), 60_000);
    }
}
