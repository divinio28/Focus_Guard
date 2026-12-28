use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::CoreError;

/// Opaque application identifier supplied by the platform.
#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(try_from = "String", into = "String")]
pub struct AppId(String);

impl AppId {
    /// Wraps a non-empty identifier.
    pub fn new(id: impl Into<String>) -> Result<Self, CoreError> {
        let id = id.into();
        if id.trim().is_empty() {
            Err(CoreError::EmptyAppId)
        } else {
            Ok(Self(id))
        }
    }

    /// The identifier as text.
    pub fn as_str(&self) -> &str {
        &self.0
    }
}

impl TryFrom<String> for AppId {
    type Error = CoreError;

    fn try_from(id: String) -> Result<Self, CoreError> {
        Self::new(id)
    }
}

impl From<AppId> for String {
    fn from(id: AppId) -> Self {
        id.0
    }
}

/// One stretch during which an application was in the foreground.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UsageEvent {
    app: AppId,
    duration_ms: u64,
}

impl UsageEvent {
    /// Creates an event from its bounds.
    pub fn new(app: AppId, started_ms: u64, ended_ms: u64) -> Result<Self, CoreError> {
        let duration_ms = ended_ms
            .checked_sub(started_ms)
            .ok_or(CoreError::InvalidUsageInterval)?;
        Ok(Self { app, duration_ms })
    }
}

/// Adds up foreground time per application.
pub fn total_usage<'a>(events: impl IntoIterator<Item = &'a UsageEvent>) -> BTreeMap<AppId, u64> {
    let mut totals = BTreeMap::new();
    for event in events {
        let total: &mut u64 = totals.entry(event.app.clone()).or_default();
        *total = total.saturating_add(event.duration_ms);
    }
    totals
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn totals_are_per_application() {
        let a = AppId::new("a").unwrap();
        let b = AppId::new("b").unwrap();
        let events = [
            UsageEvent::new(a.clone(), 0, 10).unwrap(),
            UsageEvent::new(b.clone(), 10, 15).unwrap(),
            UsageEvent::new(a.clone(), 20, 50).unwrap(),
        ];
        let totals = total_usage(&events);
        assert_eq!(totals[&a], 40);
        assert_eq!(totals[&b], 5);
    }

    #[test]
    fn rejects_bad_input() {
        assert_eq!(AppId::new("  "), Err(CoreError::EmptyAppId));
        let app = AppId::new("a").unwrap();
        assert_eq!(
            UsageEvent::new(app, 2, 1),
            Err(CoreError::InvalidUsageInterval)
        );
    }
}
