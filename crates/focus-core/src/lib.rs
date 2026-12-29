//! Platform-independent domain models for FOCUS GUARD.
//!
//! This crate never reads a clock, touches storage, or produces text for users.
//! Callers pass time in, and errors are structured values the platform localizes.

mod error;
mod goal;
mod protection;
mod session;
mod usage;

pub use error::CoreError;
pub use goal::DailyFocusGoal;
pub use protection::{DegradedReason, Observation, ProtectionState, Witness};
pub use session::{
    FocusSession, MAX_PLANNED_MS, MIN_PLANNED_MS, SessionAction, SessionParts, SessionPhase,
    SessionSnapshot,
};
pub use usage::{AppId, UsageEvent, total_usage};
