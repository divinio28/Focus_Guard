//! Turns what the platform saw happen into time spent in each application.

use focus_core::{AppId, CoreError, UsageEvent};

/// Something the platform saw happen, in the order it happened.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Change {
    /// A screen of an application came to the front.
    Opened(AppId, String),
    /// A screen of an application left the front.
    Left(AppId, String),
    /// The screen went dark: nothing is being used.
    ScreenOff,
}

/// What [`foreground`] found.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Foreground {
    /// The application at the front now.
    pub app: Option<AppId>,
    /// The stretches spent in the foreground between the two bounds.
    pub stretches: Vec<UsageEvent>,
}

/// Rebuilds the stretches spent in each application between `from_ms` and `now_ms`.
///
/// `changes` may start before `from_ms`, so that an application already open then is
/// counted from `from_ms`.
pub fn foreground(
    changes: impl IntoIterator<Item = (u64, Change)>,
    from_ms: u64,
    now_ms: u64,
) -> Result<Foreground, CoreError> {
    let mut open: Option<(AppId, String, u64)> = None;
    let mut stretches = Vec::new();
    let mut close = |app: AppId, since: u64, at: u64| -> Result<(), CoreError> {
        let (start, end) = (since.max(from_ms), at.min(now_ms));
        if end > start {
            stretches.push(UsageEvent::new(app, start, end)?);
        }
        Ok(())
    };
    for (at, change) in changes {
        match change {
            Change::Opened(app, screen) => {
                let since = match open.take() {
                    // Another screen of the same application: the stretch goes on.
                    Some((current, _, since)) if current == app => since,
                    Some((current, _, since)) => {
                        close(current, since, at)?;
                        at
                    }
                    None => at,
                };
                open = Some((app, screen, since));
            }
            Change::Left(app, screen) => {
                // A screen left after the next one opened says nothing.
                if open
                    .as_ref()
                    .is_some_and(|(a, s, _)| *a == app && *s == screen)
                    && let Some((current, _, since)) = open.take()
                {
                    close(current, since, at)?;
                }
            }
            Change::ScreenOff => {
                if let Some((current, _, since)) = open.take() {
                    close(current, since, at)?;
                }
            }
        }
    }
    let app = open.as_ref().map(|(app, _, _)| app.clone());
    if let Some((current, _, since)) = open {
        close(current, since, now_ms)?;
    }
    Ok(Foreground { app, stretches })
}

#[cfg(test)]
mod tests {
    use focus_core::total_usage;
    use proptest::prelude::*;

    use super::*;

    fn app(id: &str) -> AppId {
        AppId::new(id).unwrap()
    }

    fn opened(id: &str, screen: &str) -> Change {
        Change::Opened(app(id), screen.into())
    }

    fn left(id: &str, screen: &str) -> Change {
        Change::Left(app(id), screen.into())
    }

    #[test]
    fn counts_each_application_and_names_the_one_at_the_front() {
        let found = foreground(
            [
                (10, opened("a", "main")),
                (30, left("a", "main")),
                (30, opened("b", "main")),
                (50, Change::ScreenOff),
                (80, opened("a", "main")),
            ],
            0,
            100,
        )
        .unwrap();
        let totals = total_usage(&found.stretches);
        assert_eq!((totals[&app("a")], totals[&app("b")]), (40, 20));
        assert_eq!(found.app, Some(app("a")));
    }

    #[test]
    fn an_application_open_before_the_start_counts_from_the_start() {
        let found = foreground([(5, opened("a", "main"))], 20, 50).unwrap();
        assert_eq!(total_usage(&found.stretches)[&app("a")], 30);
    }

    #[test]
    fn moving_between_two_screens_of_one_application_is_one_stretch() {
        // The new screen can be reported before the old one is said to be left.
        let found = foreground(
            [
                (0, opened("a", "list")),
                (10, opened("a", "detail")),
                (11, left("a", "list")),
            ],
            0,
            40,
        )
        .unwrap();
        assert_eq!(found.app, Some(app("a")));
        assert_eq!(total_usage(&found.stretches)[&app("a")], 40);
    }

    #[test]
    fn nothing_is_at_the_front_after_leaving() {
        let found = foreground([(0, opened("a", "x")), (5, left("a", "x"))], 0, 40).unwrap();
        assert_eq!(found.app, None);
        assert_eq!(total_usage(&found.stretches)[&app("a")], 5);
    }

    proptest! {
        #[test]
        fn never_counts_more_than_the_time_elapsed(
            steps in prop::collection::vec((0u64..50, 0u8..3, 0u8..3), 0..40),
            from in 0u64..500, length in 0u64..1_000,
        ) {
            let mut at = 0;
            let changes: Vec<_> = steps.into_iter().map(|(gap, kind, id)| {
                at += gap;
                let id = ["a", "b", "c"][usize::from(id)];
                (at, match kind {
                    0 => opened(id, "s"),
                    1 => left(id, "s"),
                    _ => Change::ScreenOff,
                })
            }).collect();
            let found = foreground(changes, from, from + length).unwrap();
            let counted: u64 = total_usage(&found.stretches).values().sum();
            prop_assert!(counted <= length);
        }
    }
}
