//! The contract between the Rust core and platform code.
//!
//! Functions are stateless: the caller holds a [`Session`] value and passes it
//! back. Every value coming in is validated again, and failures are structured
//! [`FocusError`] codes, never text meant for users.
#![allow(unsafe_code)] // Required by the code UniFFI generates; none is hand-written.

use focus_core as core;
use serde::{Deserialize, Serialize};

uniffi::setup_scaffolding!();

/// Version of the stored session format. Raise it on incompatible changes.
const STORAGE_VERSION: u32 = 1;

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
