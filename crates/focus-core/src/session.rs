use serde::{Deserialize, Serialize};

use crate::CoreError;

/// Shortest session a user can plan: one minute.
pub const MIN_PLANNED_MS: u64 = 60_000;
/// Longest session a user can plan: four hours.
pub const MAX_PLANNED_MS: u64 = 4 * 60 * 60 * 1_000;

/// Where a session stands at a given moment.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SessionPhase {
    /// Time is being counted.
    Running,
    /// Counting is suspended and can resume.
    Paused,
    /// The full planned time was reached.
    Completed,
    /// The user stopped before the planned time. This is not a failure.
    EndedEarly,
}

/// Something a user can do to a session.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SessionAction {
    /// Suspend counting.
    Pause,
    /// Continue counting.
    Resume,
    /// Stop for good.
    End,
}

/// Plain representation of a session, used to store it or send it across FFI.
///
/// It carries no guarantees. Convert it to a [`FocusSession`] to validate it.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct SessionParts {
    /// Planned focus time.
    pub planned_ms: u64,
    /// Focus time counted before the current running stretch.
    pub accumulated_ms: u64,
    /// Start of the current running stretch, if one is in progress.
    pub running_since_ms: Option<u64>,
    /// Whether the session is over.
    pub ended: bool,
}

/// Values a UI needs to draw a session.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SessionSnapshot {
    /// Current phase.
    pub phase: SessionPhase,
    /// Planned focus time.
    pub planned_ms: u64,
    /// Focus time so far, never above `planned_ms`. Pauses are not counted.
    pub elapsed_ms: u64,
    /// Time left, so that `elapsed_ms + remaining_ms == planned_ms`.
    pub remaining_ms: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum State {
    Running { since_ms: u64 },
    Paused,
    Ended,
}

/// A focus session, as an immutable value.
///
/// All times are milliseconds on one monotonic clock chosen by the caller. On
/// Android that is `SystemClock.elapsedRealtime()`, which keeps counting while
/// the device sleeps and ignores wall-clock changes.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(try_from = "SessionParts", into = "SessionParts")]
pub struct FocusSession {
    planned_ms: u64,
    accumulated_ms: u64,
    state: State,
}

impl FocusSession {
    /// Starts a session of `planned_ms` at `now_ms`.
    pub fn start(planned_ms: u64, now_ms: u64) -> Result<Self, CoreError> {
        check_planned(planned_ms)?;
        Ok(Self {
            planned_ms,
            accumulated_ms: 0,
            state: State::Running { since_ms: now_ms },
        })
    }

    /// Suspends a running session.
    pub fn pause(self, now_ms: u64) -> Result<Self, CoreError> {
        let snapshot = self.snapshot(now_ms)?;
        match snapshot.phase {
            SessionPhase::Running => Ok(self.stopped(snapshot.elapsed_ms, State::Paused)),
            phase => Err(invalid(SessionAction::Pause, phase)),
        }
    }

    /// Continues a paused session.
    pub fn resume(self, now_ms: u64) -> Result<Self, CoreError> {
        match self.snapshot(now_ms)?.phase {
            SessionPhase::Paused => Ok(Self {
                state: State::Running { since_ms: now_ms },
                ..self
            }),
            phase => Err(invalid(SessionAction::Resume, phase)),
        }
    }

    /// Ends a running or paused session, keeping the time already focused.
    pub fn end(self, now_ms: u64) -> Result<Self, CoreError> {
        let snapshot = self.snapshot(now_ms)?;
        match snapshot.phase {
            SessionPhase::Running | SessionPhase::Paused => {
                Ok(self.stopped(snapshot.elapsed_ms, State::Ended))
            }
            phase => Err(invalid(SessionAction::End, phase)),
        }
    }

    /// Computes what the session looks like at `now_ms`.
    ///
    /// A running session is `Completed` as soon as its planned time is reached,
    /// even if nothing called this function at that exact moment.
    pub fn snapshot(&self, now_ms: u64) -> Result<SessionSnapshot, CoreError> {
        let elapsed_ms = match self.state {
            State::Running { since_ms } => {
                let stretch =
                    now_ms
                        .checked_sub(since_ms)
                        .ok_or(CoreError::ClockWentBackwards {
                            now_ms,
                            recorded_ms: since_ms,
                        })?;
                self.accumulated_ms
                    .saturating_add(stretch)
                    .min(self.planned_ms)
            }
            State::Paused | State::Ended => self.accumulated_ms,
        };
        let phase = if elapsed_ms == self.planned_ms {
            SessionPhase::Completed
        } else {
            match self.state {
                State::Running { .. } => SessionPhase::Running,
                State::Paused => SessionPhase::Paused,
                State::Ended => SessionPhase::EndedEarly,
            }
        };
        Ok(SessionSnapshot {
            phase,
            planned_ms: self.planned_ms,
            elapsed_ms,
            remaining_ms: self.planned_ms - elapsed_ms,
        })
    }

    fn stopped(self, accumulated_ms: u64, state: State) -> Self {
        Self {
            accumulated_ms,
            state,
            ..self
        }
    }
}

impl TryFrom<SessionParts> for FocusSession {
    type Error = CoreError;

    fn try_from(parts: SessionParts) -> Result<Self, CoreError> {
        check_planned(parts.planned_ms)?;
        if parts.accumulated_ms > parts.planned_ms {
            return Err(CoreError::InconsistentSession);
        }
        let state = match (parts.running_since_ms, parts.ended) {
            (Some(since_ms), false) => State::Running { since_ms },
            (None, false) => State::Paused,
            (None, true) => State::Ended,
            (Some(_), true) => return Err(CoreError::InconsistentSession),
        };
        Ok(Self {
            planned_ms: parts.planned_ms,
            accumulated_ms: parts.accumulated_ms,
            state,
        })
    }
}

impl From<FocusSession> for SessionParts {
    fn from(session: FocusSession) -> Self {
        Self {
            planned_ms: session.planned_ms,
            accumulated_ms: session.accumulated_ms,
            running_since_ms: match session.state {
                State::Running { since_ms } => Some(since_ms),
                State::Paused | State::Ended => None,
            },
            ended: session.state == State::Ended,
        }
    }
}

fn check_planned(planned_ms: u64) -> Result<(), CoreError> {
    if (MIN_PLANNED_MS..=MAX_PLANNED_MS).contains(&planned_ms) {
        Ok(())
    } else {
        Err(CoreError::DurationOutOfRange {
            min_ms: MIN_PLANNED_MS,
            max_ms: MAX_PLANNED_MS,
            actual_ms: planned_ms,
        })
    }
}

fn invalid(action: SessionAction, phase: SessionPhase) -> CoreError {
    CoreError::InvalidTransition { action, phase }
}

#[cfg(test)]
mod tests {
    use proptest::prelude::*;

    use super::*;

    const MINUTE: u64 = 60_000;

    fn started() -> FocusSession {
        FocusSession::start(25 * MINUTE, 1_000).unwrap()
    }

    #[test]
    fn counts_time_while_running() {
        let snapshot = started().snapshot(1_000 + 10 * MINUTE).unwrap();
        assert_eq!(
            snapshot,
            SessionSnapshot {
                phase: SessionPhase::Running,
                planned_ms: 25 * MINUTE,
                elapsed_ms: 10 * MINUTE,
                remaining_ms: 15 * MINUTE,
            }
        );
    }

    #[test]
    fn does_not_count_pauses() {
        let resumed = started()
            .pause(1_000 + 5 * MINUTE)
            .unwrap()
            .resume(1_000 + 60 * MINUTE)
            .unwrap();
        let snapshot = resumed.snapshot(1_000 + 62 * MINUTE).unwrap();
        assert_eq!(snapshot.elapsed_ms, 7 * MINUTE);
    }

    #[test]
    fn completes_exactly_at_the_planned_time() {
        let session = started();
        let end = 1_000 + 25 * MINUTE;
        assert_eq!(
            session.snapshot(end - 1).unwrap().phase,
            SessionPhase::Running
        );
        assert_eq!(
            session.snapshot(end).unwrap().phase,
            SessionPhase::Completed
        );
        let late = session.snapshot(end + 90 * MINUTE).unwrap();
        assert_eq!(late.elapsed_ms, 25 * MINUTE);
        assert_eq!(late.remaining_ms, 0);
    }

    #[test]
    fn ending_early_keeps_the_focused_time() {
        let ended = started().end(1_000 + 3 * MINUTE).unwrap();
        let snapshot = ended.snapshot(1_000 + 500 * MINUTE).unwrap();
        assert_eq!(snapshot.phase, SessionPhase::EndedEarly);
        assert_eq!(snapshot.elapsed_ms, 3 * MINUTE);
    }

    #[test]
    fn rejects_durations_out_of_range() {
        for planned in [0, MIN_PLANNED_MS - 1, MAX_PLANNED_MS + 1, u64::MAX] {
            assert!(matches!(
                FocusSession::start(planned, 0),
                Err(CoreError::DurationOutOfRange { actual_ms, .. }) if actual_ms == planned
            ));
        }
        assert!(FocusSession::start(MIN_PLANNED_MS, 0).is_ok());
        assert!(FocusSession::start(MAX_PLANNED_MS, 0).is_ok());
    }

    #[test]
    fn rejects_actions_that_do_not_fit_the_phase() {
        let done = 1_000 + 25 * MINUTE;
        assert_eq!(
            started().resume(2_000),
            Err(invalid(SessionAction::Resume, SessionPhase::Running))
        );
        assert_eq!(
            started().pause(done),
            Err(invalid(SessionAction::Pause, SessionPhase::Completed))
        );
        assert_eq!(
            started().end(done),
            Err(invalid(SessionAction::End, SessionPhase::Completed))
        );
        let ended = started().end(2_000).unwrap();
        assert_eq!(
            ended.resume(3_000),
            Err(invalid(SessionAction::Resume, SessionPhase::EndedEarly))
        );
    }

    #[test]
    fn reports_a_clock_that_went_backwards() {
        assert_eq!(
            started().snapshot(999),
            Err(CoreError::ClockWentBackwards {
                now_ms: 999,
                recorded_ms: 1_000
            })
        );
    }

    #[test]
    fn rejects_inconsistent_stored_data() {
        let good = SessionParts::from(started());
        let too_long = SessionParts {
            accumulated_ms: good.planned_ms + 1,
            ..good
        };
        let ended_but_running = SessionParts {
            ended: true,
            ..good
        };
        for bad in [too_long, ended_but_running] {
            assert_eq!(
                FocusSession::try_from(bad),
                Err(CoreError::InconsistentSession)
            );
            let json = serde_json::to_string(&bad).unwrap();
            assert!(serde_json::from_str::<FocusSession>(&json).is_err());
        }
    }

    proptest! {
        /// Whatever the user does, time adds up and focus never shrinks.
        #[test]
        fn invariants_hold_for_any_history(
            planned in MIN_PLANNED_MS..=MAX_PLANNED_MS,
            start in 0u64..1_000_000_000,
            steps in prop::collection::vec((0u8..3, 0u64..3_600_000), 0..40),
        ) {
            let mut now = start;
            let mut session = FocusSession::start(planned, now).unwrap();
            let mut previous = 0;
            let mut wall = 0;
            for (action, delta) in steps {
                now += delta;
                wall += delta;
                let next = match action {
                    0 => session.pause(now),
                    1 => session.resume(now),
                    _ => session.end(now),
                };
                let before = session.snapshot(now).unwrap();
                if let Ok(next) = next {
                    // An action changes the phase, never the time already focused.
                    prop_assert_eq!(next.snapshot(now).unwrap().elapsed_ms, before.elapsed_ms);
                    session = next;
                }
                let snapshot = session.snapshot(now).unwrap();
                prop_assert_eq!(snapshot.elapsed_ms + snapshot.remaining_ms, planned);
                prop_assert!(snapshot.elapsed_ms >= previous);
                prop_assert!(snapshot.elapsed_ms <= wall);
                prop_assert_eq!(snapshot.phase == SessionPhase::Completed, snapshot.remaining_ms == 0);
                previous = snapshot.elapsed_ms;

                let json = serde_json::to_string(&session).unwrap();
                prop_assert_eq!(serde_json::from_str::<FocusSession>(&json).unwrap(), session);
            }
        }

        /// Arbitrary stored data is either rejected or usable, never a panic.
        #[test]
        fn never_panics_on_arbitrary_parts(
            planned_ms: u64, accumulated_ms: u64, running_since_ms: Option<u64>, ended: bool, now: u64,
        ) {
            let parts = SessionParts { planned_ms, accumulated_ms, running_since_ms, ended };
            if let Ok(session) = FocusSession::try_from(parts) {
                let _ = session.snapshot(now);
                let _ = session.pause(now);
                let _ = session.resume(now);
                let _ = session.end(now);
            }
        }
    }
}
