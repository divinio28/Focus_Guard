//! The contract between the Rust core and platform code.
//!
//! Functions are stateless: the caller holds a [`Session`] value and passes it
//! back. Every value coming in is validated again, and failures are structured
//! [`FocusError`] codes, never text meant for users.
#![allow(unsafe_code)] // Required by the code UniFFI generates; none is hand-written.

mod filter;
mod relay;
mod usage;

pub use filter::{
    CompiledList, DnsFilter, FilterAddresses, FilterOutput, Protection, ProtectionObservation,
    UpstreamQuery,
};
use focus_analytics as analytics;
use focus_core as core;
use focus_habits as habits;
pub use relay::{PacketRelay, RelayHost, start_relay};
use serde::{Deserialize, Serialize};
pub use usage::{AppTime, UsageChange, UsageKind, UsageToday, reminder_due, usage_today};

uniffi::setup_scaffolding!();

/// Version of the stored session format. Raise it on incompatible changes.
const STORAGE_VERSION: u32 = 1;

/// Where the breathing exercise stands.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct BreathingMoment {
    /// Breathing in, rather than out.
    pub inhaling: bool,
    /// How full the lungs should be, from 0 to 1000.
    pub fill: u16,
    /// Time left before the next change.
    pub left_ms: u64,
}

/// The breath at `elapsed_ms` from the start of the exercise.
#[uniffi::export]
pub fn breathing_at(elapsed_ms: u64) -> BreathingMoment {
    let breath = core::breath_at(elapsed_ms);
    BreathingMoment {
        inhaling: breath.inhaling,
        fill: breath.fill,
        left_ms: breath.left_ms,
    }
}

/// What the user answered for one day of a commitment.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct DayAnswer {
    /// Days since 1970-01-01 in the user's local calendar.
    pub day: i32,
    /// Kept, rather than a hard moment.
    pub kept: bool,
}

/// How a commitment has been going over a window of days.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct HabitProgress {
    /// Days the commitment was kept.
    pub kept: u32,
    /// Days with an answer. The others are unknown, not failures.
    pub recorded: u32,
}

/// The title as it is stored, or nothing when it is blank.
#[uniffi::export]
pub fn commitment_title(title: String) -> Option<String> {
    habits::Commitment::new(&title)
        .ok()
        .map(|commitment| commitment.title().to_owned())
}

/// Progress over the `days` days that end with `today`.
#[uniffi::export]
pub fn habit_progress(answers: Vec<DayAnswer>, today: i32, days: u16) -> HabitProgress {
    let progress = habits::Progress::over(
        answers.into_iter().map(|answer| {
            let check_in = if answer.kept {
                habits::CheckIn::Kept
            } else {
                habits::CheckIn::Setback
            };
            (answer.day, check_in)
        }),
        today,
        days,
    );
    HabitProgress {
        kept: progress.kept,
        recorded: progress.recorded,
    }
}

/// A focus session. Treat the fields as opaque and use the functions below.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Session {
    /// Planned focus time.
    pub planned_ms: u64,
    /// Focus time counted before the current running stretch.
    pub accumulated_ms: u64,
    /// Start of the current running stretch.
    pub running_since_ms: Option<u64>,
    /// Whether the session is over.
    pub ended: bool,
}

/// Values a UI needs to draw a session.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SessionSnapshot {
    /// Current phase.
    pub phase: SessionPhase,
    /// Planned focus time.
    pub planned_ms: u64,
    /// Focus time so far.
    pub elapsed_ms: u64,
    /// Focus time left.
    pub remaining_ms: u64,
}

/// Range of durations a session accepts.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SessionLimits {
    /// Shortest duration.
    pub min_ms: u64,
    /// Longest duration.
    pub max_ms: u64,
}

/// Where a session stands.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SessionPhase {
    /// Time is being counted.
    Running,
    /// Counting is suspended.
    Paused,
    /// The planned time was reached.
    Completed,
    /// The user stopped before the planned time.
    EndedEarly,
}

/// Structured error codes. Platforms map each one to localized text.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error, uniffi::Error)]
pub enum FocusError {
    /// The planned duration is outside the accepted range.
    #[error("duration out of range")]
    DurationOutOfRange {
        /// Shortest accepted duration.
        min_ms: u64,
        /// Longest accepted duration.
        max_ms: u64,
    },
    /// The action does not fit the session's phase.
    #[error("invalid transition")]
    InvalidTransition {
        /// Phase the session was in.
        phase: SessionPhase,
    },
    /// The clock reads earlier than before, typically after a reboot.
    #[error("clock went backwards")]
    ClockWentBackwards,
    /// Stored data is damaged or from an unknown version.
    #[error("invalid stored session")]
    InvalidStoredSession,
    /// An error this interface should never produce. Report it as a bug.
    #[error("internal error")]
    Internal,
}

/// Starts a session.
#[uniffi::export]
pub fn start_session(planned_ms: u64, now_ms: u64) -> Result<Session, FocusError> {
    Ok(core::FocusSession::start(planned_ms, now_ms)?.into())
}

/// Pauses a running session.
#[uniffi::export]
pub fn pause_session(session: Session, now_ms: u64) -> Result<Session, FocusError> {
    Ok(validated(session)?.pause(now_ms)?.into())
}

/// Resumes a paused session.
#[uniffi::export]
pub fn resume_session(session: Session, now_ms: u64) -> Result<Session, FocusError> {
    Ok(validated(session)?.resume(now_ms)?.into())
}

/// Ends a running or paused session.
#[uniffi::export]
pub fn end_session(session: Session, now_ms: u64) -> Result<Session, FocusError> {
    Ok(validated(session)?.end(now_ms)?.into())
}

/// Computes what a session looks like at `now_ms`.
#[uniffi::export]
pub fn session_snapshot(session: Session, now_ms: u64) -> Result<SessionSnapshot, FocusError> {
    let snapshot = validated(session)?.snapshot(now_ms)?;
    Ok(SessionSnapshot {
        phase: snapshot.phase.into(),
        planned_ms: snapshot.planned_ms,
        elapsed_ms: snapshot.elapsed_ms,
        remaining_ms: snapshot.remaining_ms,
    })
}

/// The accepted range of durations.
#[uniffi::export]
pub fn session_limits() -> SessionLimits {
    SessionLimits {
        min_ms: core::MIN_PLANNED_MS,
        max_ms: core::MAX_PLANNED_MS,
    }
}

/// Focus time from one session, on the local day it belongs to.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FocusRecord {
    /// Days since 1970-01-01 in the user's local calendar.
    pub day: i32,
    /// Time focused.
    pub focused_ms: u64,
}

/// Focus over a period ending today.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FocusSummary {
    /// Focus time for each day, oldest first.
    pub daily_ms: Vec<u64>,
    /// Focus time over the whole period.
    pub total_ms: u64,
    /// Days that reached the goal. Zero when there is no goal.
    pub days_goal_reached: u32,
}

/// Summarizes the `days` days that end with `today`.
#[uniffi::export]
pub fn summarize_focus(
    records: Vec<FocusRecord>,
    today: i32,
    days: u8,
    goal_ms: Option<u64>,
) -> Result<FocusSummary, FocusError> {
    let goal = goal_ms.map(core::DailyFocusGoal::new).transpose()?;
    let records: Vec<_> = records
        .into_iter()
        .map(|record| analytics::FocusRecord {
            day: record.day,
            focused_ms: record.focused_ms,
        })
        .collect();
    let summary = analytics::summarize(&records, today, days, goal);
    Ok(FocusSummary {
        daily_ms: summary.daily_ms,
        total_ms: summary.total_ms,
        days_goal_reached: summary.days_goal_reached,
    })
}

#[derive(Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
struct Stored {
    version: u32,
    session: core::FocusSession,
}

/// Encodes a session for storage.
#[uniffi::export]
pub fn encode_session(session: Session) -> Result<String, FocusError> {
    let stored = Stored {
        version: STORAGE_VERSION,
        session: validated(session)?,
    };
    serde_json::to_string(&stored).map_err(|_| FocusError::Internal)
}

/// Decodes a session written by [`encode_session`].
#[uniffi::export]
pub fn decode_session(data: String) -> Result<Session, FocusError> {
    match serde_json::from_str::<Stored>(&data) {
        Ok(stored) if stored.version == STORAGE_VERSION => Ok(stored.session.into()),
        _ => Err(FocusError::InvalidStoredSession),
    }
}

fn validated(session: Session) -> Result<core::FocusSession, FocusError> {
    let parts = core::SessionParts {
        planned_ms: session.planned_ms,
        accumulated_ms: session.accumulated_ms,
        running_since_ms: session.running_since_ms,
        ended: session.ended,
    };
    Ok(core::FocusSession::try_from(parts)?)
}

impl From<core::FocusSession> for Session {
    fn from(session: core::FocusSession) -> Self {
        let parts = core::SessionParts::from(session);
        Self {
            planned_ms: parts.planned_ms,
            accumulated_ms: parts.accumulated_ms,
            running_since_ms: parts.running_since_ms,
            ended: parts.ended,
        }
    }
}

impl From<core::SessionPhase> for SessionPhase {
    fn from(phase: core::SessionPhase) -> Self {
        match phase {
            core::SessionPhase::Running => Self::Running,
            core::SessionPhase::Paused => Self::Paused,
            core::SessionPhase::Completed => Self::Completed,
            core::SessionPhase::EndedEarly => Self::EndedEarly,
        }
    }
}

impl From<core::CoreError> for FocusError {
    fn from(error: core::CoreError) -> Self {
        use core::CoreError as E;
        match error {
            E::DurationOutOfRange { min_ms, max_ms, .. } => {
                Self::DurationOutOfRange { min_ms, max_ms }
            }
            E::InvalidTransition { phase, .. } => Self::InvalidTransition {
                phase: phase.into(),
            },
            E::ClockWentBackwards { .. } => Self::ClockWentBackwards,
            E::InconsistentSession => Self::InvalidStoredSession,
            E::EmptyAppId | E::InvalidUsageInterval => Self::Internal,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const MINUTE: u64 = 60_000;

    #[test]
    fn a_session_survives_storage() {
        let session = start_session(25 * MINUTE, 7).unwrap();
        let data = encode_session(session.clone()).unwrap();
        assert_eq!(
            data,
            r#"{"version":1,"session":{"planned_ms":1500000,"accumulated_ms":0,"running_since_ms":7,"ended":false}}"#
        );
        assert_eq!(decode_session(data), Ok(session));
    }

    #[test]
    fn damaged_storage_is_an_error() {
        let valid = encode_session(start_session(MINUTE, 0).unwrap()).unwrap();
        for data in [
            String::new(),
            "{}".to_owned(),
            valid.replace("\"version\":1", "\"version\":2"),
            valid.replace("\"accumulated_ms\":0", "\"accumulated_ms\":60001"),
        ] {
            assert_eq!(decode_session(data), Err(FocusError::InvalidStoredSession));
        }
    }

    #[test]
    fn incoming_sessions_are_validated() {
        let mut session = start_session(MINUTE, 0).unwrap();
        session.ended = true;
        assert_eq!(
            session_snapshot(session, 1),
            Err(FocusError::InvalidStoredSession)
        );
    }

    #[test]
    fn summarizes_records_and_refuses_a_bad_goal() {
        let records = vec![FocusRecord {
            day: 10,
            focused_ms: MINUTE,
        }];
        let summary = summarize_focus(records, 10, 2, Some(MINUTE)).unwrap();
        assert_eq!(summary.daily_ms, [0, MINUTE]);
        assert_eq!(summary.days_goal_reached, 1);
        assert!(summarize_focus(Vec::new(), 10, 1, Some(0)).is_err());
    }

    #[test]
    fn errors_keep_their_details() {
        assert_eq!(
            start_session(0, 0),
            Err(FocusError::DurationOutOfRange {
                min_ms: MINUTE,
                max_ms: 240 * MINUTE
            })
        );
    }
}
