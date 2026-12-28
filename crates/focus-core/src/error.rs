use thiserror::Error;

use crate::session::{SessionAction, SessionPhase};

/// Everything that can go wrong in the core domain.
///
/// The `Display` text is for developers and logs. User-facing wording belongs to
/// the platform, which matches on the variant.
#[derive(Debug, Clone, PartialEq, Eq, Error)]
pub enum CoreError {
    /// The requested duration is outside the supported range.
    #[error("duration {actual_ms} ms is outside {min_ms}..={max_ms} ms")]
    DurationOutOfRange {
        /// Smallest accepted value.
        min_ms: u64,
        /// Largest accepted value.
        max_ms: u64,
        /// Value that was supplied.
        actual_ms: u64,
    },
    /// The action makes no sense in the session's current phase.
    #[error("cannot {action:?} a session that is {phase:?}")]
    InvalidTransition {
        /// What was attempted.
        action: SessionAction,
        /// Phase the session was in.
        phase: SessionPhase,
    },
    /// The supplied time precedes a time the session already recorded.
    #[error("clock went backwards: {now_ms} ms is before {recorded_ms} ms")]
    ClockWentBackwards {
        /// Time supplied by the caller.
        now_ms: u64,
        /// Time recorded earlier.
        recorded_ms: u64,
    },
    /// Stored session data contradicts itself.
    #[error("stored session data is inconsistent")]
    InconsistentSession,
    /// An application identifier was empty.
    #[error("application identifier is empty")]
    EmptyAppId,
    /// A usage event ends before it starts.
    #[error("usage event ends before it starts")]
    InvalidUsageInterval,
}
