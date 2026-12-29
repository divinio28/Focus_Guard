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
    /// The filter is set up and its effect is being verified.
    Checking,
    /// Filtering is working.
    Active,
    /// Turned on but not fully working.
    Degraded(DegradedReason),
}

/// Why protection is not fully working.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum DegradedReason {
    /// Another VPN is active in place of ours.
    OtherVpn,
    /// The user withdrew consent or removed the VPN in the system's settings.
    TurnedOff,
    /// The system stopped the filtering service.
    ServiceStopped,
    /// The device sends its lookups to a private DNS server of its own choosing.
    StrictPrivateDns,
    /// The witness site was not refused.
    NotVerified,
    /// The system blocks every connection that does not go through the VPN, so
    /// there is no internet beyond the lookups.
    InternetBlocked,
}

/// Whether the witness site was refused by the filter.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Witness {
    /// Not known yet, or there is no network to ask.
    Pending,
    /// Refused by the filter.
    Blocked,
    /// It was not the filter that answered.
    NotBlocked,
}

/// What the platform has observed.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Observation {
    /// The user turned protection on.
    pub wanted: bool,
    /// The system took our VPN away.
    pub revoked: bool,
    /// A VPN that is not ours is active.
    pub other_vpn: bool,
    /// The system's consent for the VPN is in place.
    pub consent: bool,
    /// Strict private DNS is set.
    pub strict_private_dns: bool,
    /// The VPN is established and the filter reads it.
    pub tunnel_up: bool,
    /// Connections outside the VPN are blocked.
    pub lockdown: bool,
    /// The last verification.
    pub witness: Witness,
}

impl ProtectionState {
    /// What to tell the user. `Active` requires every condition.
    pub fn observe(seen: Observation) -> Self {
        use DegradedReason as Reason;
        if !seen.wanted {
            Self::Off
        } else if seen.other_vpn && !seen.tunnel_up {
            Self::Degraded(Reason::OtherVpn)
        } else if seen.revoked {
            Self::Degraded(Reason::TurnedOff)
        } else if !seen.consent {
            Self::NeedsConsent
        } else if seen.strict_private_dns {
            Self::Degraded(Reason::StrictPrivateDns)
        } else if !seen.tunnel_up {
            Self::Degraded(Reason::ServiceStopped)
        } else if seen.lockdown {
            Self::Degraded(Reason::InternetBlocked)
        } else {
            match seen.witness {
                Witness::Pending => Self::Checking,
                Witness::Blocked => Self::Active,
                Witness::NotBlocked => Self::Degraded(Reason::NotVerified),
            }
        }
    }

    /// Whether the UI may tell the user that they are protected.
    pub fn is_filtering(self) -> bool {
        self == Self::Active
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const WORKING: Observation = Observation {
        wanted: true,
        revoked: false,
        other_vpn: false,
        consent: true,
        strict_private_dns: false,
        tunnel_up: true,
        lockdown: false,
        witness: Witness::Blocked,
    };

    #[test]
    fn only_active_counts_as_filtering() {
        assert!(ProtectionState::Active.is_filtering());
        for state in [
            ProtectionState::Off,
            ProtectionState::NeedsConsent,
            ProtectionState::Checking,
            ProtectionState::Degraded(DegradedReason::ServiceStopped),
        ] {
            assert!(!state.is_filtering());
        }
    }

    #[test]
    fn says_replaced_only_when_another_vpn_is_active() {
        let gone = Observation {
            revoked: true,
            tunnel_up: false,
            ..WORKING
        };
        assert_eq!(
            ProtectionState::observe(gone),
            ProtectionState::Degraded(DegradedReason::TurnedOff)
        );
        assert_eq!(
            ProtectionState::observe(Observation {
                other_vpn: true,
                ..gone
            }),
            ProtectionState::Degraded(DegradedReason::OtherVpn)
        );
    }

    #[test]
    fn active_requires_every_condition() {
        assert_eq!(ProtectionState::observe(WORKING), ProtectionState::Active);
        for broken in [
            Observation {
                wanted: false,
                ..WORKING
            },
            Observation {
                revoked: true,
                ..WORKING
            },
            Observation {
                consent: false,
                ..WORKING
            },
            Observation {
                strict_private_dns: true,
                ..WORKING
            },
            Observation {
                tunnel_up: false,
                ..WORKING
            },
            Observation {
                lockdown: true,
                ..WORKING
            },
            Observation {
                witness: Witness::Pending,
                ..WORKING
            },
            Observation {
                witness: Witness::NotBlocked,
                ..WORKING
            },
        ] {
            assert!(
                !ProtectionState::observe(broken).is_filtering(),
                "{broken:?}"
            );
        }
    }
}
