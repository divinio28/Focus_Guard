//! Time spent in applications, and when a reminder the user asked for is due.

use focus_core::{AppId, total_usage};
use focus_rules::{Change, Schedule, TimeWindow, UsageRule, foreground};

/// What happened to a screen.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum UsageKind {
    /// It came to the front.
    Opened,
    /// It left the front.
    Left,
    /// The whole display went dark.
    ScreenOff,
}

/// One change the platform saw, in the order it happened.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct UsageChange {
    /// The application, empty for a change of the display.
    pub app: String,
    /// Which of its screens.
    pub screen: String,
    /// When, on the wall clock.
    pub at_ms: u64,
    /// What happened.
    pub kind: UsageKind,
}

/// The time spent in one application.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct AppTime {
    /// The application.
    pub app: String,
    /// Time in the foreground.
    pub used_ms: u64,
}

/// Where today stands.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct UsageToday {
    /// The application at the front now.
    pub front: Option<String>,
    /// Totals since the start of the day.
    pub totals: Vec<AppTime>,
}

/// Adds up the time spent in each application from `from_ms` to `now_ms`.
#[uniffi::export]
pub fn usage_today(changes: Vec<UsageChange>, from_ms: u64, now_ms: u64) -> UsageToday {
    let changes = changes.into_iter().filter_map(|change| {
        let seen = match change.kind {
            UsageKind::ScreenOff => Change::ScreenOff,
            UsageKind::Opened => Change::Opened(AppId::new(change.app).ok()?, change.screen),
            UsageKind::Left => Change::Left(AppId::new(change.app).ok()?, change.screen),
        };
        Some((change.at_ms, seen))
    });
    // The stretches are built within the bounds, so this cannot fail.
    let Ok(found) = foreground(changes, from_ms, now_ms) else {
        return UsageToday {
            front: None,
            totals: Vec::new(),
        };
    };
    UsageToday {
        front: found.app.map(String::from),
        totals: total_usage(&found.stretches)
            .into_iter()
            .map(|(app, used_ms)| AppTime {
                app: app.into(),
                used_ms,
            })
            .collect(),
    }
}

/// Whether a reminder is due for an application open now: it has been used for `limit_ms` today,
/// and `minute_of_day` is inside the hours chosen, if any. Hours that make no sense remind never.
#[uniffi::export]
pub fn reminder_due(
    limit_ms: u64,
    from_minute: Option<u16>,
    to_minute: Option<u16>,
    minute_of_day: u16,
    used_ms: u64,
) -> bool {
    let schedule = match (from_minute, to_minute) {
        (Some(from), Some(to)) => match TimeWindow::new(from, to) {
            Ok(window) => Schedule::Daily(window),
            Err(_) => return false,
        },
        _ => Schedule::Always,
    };
    // Which application does not matter to the rule once it is the one asked about.
    let Ok(app) = AppId::new("app") else {
        return false;
    };
    UsageRule::new(app, schedule, limit_ms, 100)
        .is_ok_and(|rule| rule.is_due(minute_of_day, used_ms))
}
