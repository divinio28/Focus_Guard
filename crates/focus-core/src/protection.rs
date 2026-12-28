use serde::{Deserialize, Serialize};

/// What domain protection is really doing right now.
///
/// Platforms must report the observed state, not the one the user asked for, so
/// the UI never says "protected" when nothing is being filtered.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum ProtectionState {
    /// Not turned on.
    Off,
    /// Turned on, but the system still needs the user's consent.
    NeedsConsent,
    /// Filtering is working.
    Active,
    /// Turned on but not fully working.
    Degraded(DegradedReason),
}

/// Why protection is not fully working.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum DegradedReason {
    /// The user withdrew consent, or another app took over the VPN slot.
    ConsentRevoked,
    /// The system stopped the filtering service.
    ServiceStopped,
    /// The blocklist could not be loaded.
    BlocklistUnavailable,
}

impl ProtectionState {
    /// Whether the UI may tell the user that they are protected.
    pub fn is_filtering(self) -> bool {
        self == Self::Active
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_active_counts_as_filtering() {
        assert!(ProtectionState::Active.is_filtering());
        for state in [
            ProtectionState::Off,
            ProtectionState::NeedsConsent,
            ProtectionState::Degraded(DegradedReason::ServiceStopped),
        ] {
            assert!(!state.is_filtering());
        }
    }
}
