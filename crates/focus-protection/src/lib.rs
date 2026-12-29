//! Decides whether a domain name should be blocked, and reads and answers the
//! DNS packets that ask for it.
//!
//! This crate only works on bytes. Intercepting and sending traffic is the
//! platform's job, and nothing in the project does it yet.
//!
//! Domain filtering is coarse by nature: it cannot see pages, images or videos,
//! and an app that uses its own encrypted DNS is not affected by it.

pub mod dns;
mod list;
pub mod packet;

use std::collections::HashSet;

use thiserror::Error;

pub use list::{Compiled, DomainList, ListError};

/// Why a string is not an acceptable domain name.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Error)]
pub enum DomainError {
    /// Nothing was supplied.
    #[error("domain is empty")]
    Empty,
    /// The name is longer than DNS allows.
    #[error("domain is longer than 253 characters")]
    TooLong,
    /// A label is empty, too long, or starts or ends with a hyphen.
    #[error("domain has an invalid label")]
    InvalidLabel,
    /// A character is not allowed. Internationalized names must be in Punycode.
    #[error("domain has an invalid character")]
    InvalidCharacter,
}

/// A normalized domain name: lowercase ASCII without a trailing dot.
#[derive(Debug, Clone, PartialEq, Eq, Hash)]
pub struct Domain(String);

impl Domain {
    /// Validates and normalizes a name.
    pub fn parse(input: &str) -> Result<Self, DomainError> {
        let name = input.trim();
        let name = name.strip_suffix('.').unwrap_or(name);
        if name.is_empty() {
            return Err(DomainError::Empty);
        }
        if name.len() > 253 {
            return Err(DomainError::TooLong);
        }
        for label in name.split('.') {
            // Underscores are not valid in host names but do occur in DNS queries.
            if !label
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
            {
                return Err(DomainError::InvalidCharacter);
            }
            if label.is_empty()
                || label.len() > 63
                || label.starts_with('-')
                || label.ends_with('-')
            {
                return Err(DomainError::InvalidLabel);
            }
        }
        Ok(Self(name.to_ascii_lowercase()))
    }

    /// The normalized name.
    pub fn as_str(&self) -> &str {
        &self.0
    }

    /// The name itself, then each parent: `a.b.c`, `b.c`, `c`.
    fn suffixes(&self) -> impl Iterator<Item = &str> {
        std::iter::successors(Some(self.as_str()), |name| {
            name.split_once('.').map(|(_, parent)| parent)
        })
    }
}

/// Result of checking a domain against a [`DomainPolicy`].
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Decision {
    /// Let the lookup through.
    Allow,
    /// Refuse the lookup.
    Block,
}

/// The user's blocklist and allowlist, over an optional shipped list.
///
/// An entry covers the domain and all its subdomains. The user's entries always
/// come before the shipped list. When two of them disagree the most specific one
/// wins, and an exact tie goes to the allowlist.
#[derive(Debug, Clone, Default)]
pub struct DomainPolicy {
    blocked: HashSet<String>,
    allowed: HashSet<String>,
    list: Option<DomainList>,
}

impl DomainPolicy {
    /// Creates a policy that allows everything.
    pub fn new() -> Self {
        Self::default()
    }

    /// Blocks a domain and its subdomains.
    pub fn block(&mut self, domain: Domain) {
        self.blocked.insert(domain.0);
    }

    /// Allows a domain and its subdomains.
    pub fn allow(&mut self, domain: Domain) {
        self.allowed.insert(domain.0);
    }

    /// Turns the shipped list on, or off with `None`.
    pub fn set_list(&mut self, list: Option<DomainList>) {
        self.list = list;
    }

    /// Decides what to do with a lookup for `domain`.
    pub fn decide(&self, domain: &Domain) -> Decision {
        for name in domain.suffixes() {
            if self.allowed.contains(name) {
                return Decision::Allow;
            }
            if self.blocked.contains(name) {
                return Decision::Block;
            }
        }
        match &self.list {
            Some(list) if list.covers(domain) => Decision::Block,
            _ => Decision::Allow,
        }
    }
}

#[cfg(test)]
mod tests {
    use proptest::prelude::*;

    use super::*;

    fn domain(name: &str) -> Domain {
        Domain::parse(name).unwrap()
    }

    #[test]
    fn normalizes_names() {
        assert_eq!(domain(" WWW.Example.COM. ").as_str(), "www.example.com");
    }

    #[test]
    fn rejects_invalid_names() {
        let long_label = format!("{}.com", "a".repeat(64));
        let long_name = ["a".repeat(60).as_str(); 5].join(".");
        for (input, error) in [
            ("", DomainError::Empty),
            (".", DomainError::Empty),
            ("a..com", DomainError::InvalidLabel),
            ("-a.com", DomainError::InvalidLabel),
            (long_label.as_str(), DomainError::InvalidLabel),
            (long_name.as_str(), DomainError::TooLong),
            ("https://example.com", DomainError::InvalidCharacter),
            ("exämple.com", DomainError::InvalidCharacter),
        ] {
            assert_eq!(Domain::parse(input), Err(error), "{input}");
        }
    }

    #[test]
    fn covers_subdomains_but_not_lookalikes() {
        let mut policy = DomainPolicy::new();
        policy.block(domain("example.com"));
        assert_eq!(policy.decide(&domain("example.com")), Decision::Block);
        assert_eq!(policy.decide(&domain("a.b.example.com")), Decision::Block);
        assert_eq!(policy.decide(&domain("notexample.com")), Decision::Allow);
        assert_eq!(policy.decide(&domain("example.com.org")), Decision::Allow);
        assert_eq!(policy.decide(&domain("com")), Decision::Allow);
    }

    #[test]
    fn the_most_specific_entry_wins() {
        let mut policy = DomainPolicy::new();
        policy.block(domain("example.com"));
        policy.allow(domain("help.example.com"));
        policy.block(domain("ads.help.example.com"));
        assert_eq!(policy.decide(&domain("x.example.com")), Decision::Block);
        assert_eq!(policy.decide(&domain("help.example.com")), Decision::Allow);
        assert_eq!(
            policy.decide(&domain("x.ads.help.example.com")),
            Decision::Block
        );

        policy.allow(domain("example.com"));
        assert_eq!(policy.decide(&domain("example.com")), Decision::Allow);
    }

    #[test]
    fn the_users_entries_come_before_the_shipped_list() {
        let mut policy = DomainPolicy::new();
        let list = DomainList::from_text("listed.com\nsub.other.com\n").list;
        policy.set_list(Some(list));
        assert_eq!(policy.decide(&domain("a.listed.com")), Decision::Block);

        // An exception covers its subdomains, even against a narrower list entry.
        policy.allow(domain("other.com"));
        assert_eq!(policy.decide(&domain("sub.other.com")), Decision::Allow);

        policy.allow(domain("listed.com"));
        assert_eq!(policy.decide(&domain("a.listed.com")), Decision::Allow);
        policy.block(domain("a.listed.com"));
        assert_eq!(policy.decide(&domain("a.listed.com")), Decision::Block);

        policy.set_list(None);
        assert_eq!(policy.decide(&domain("sub.other.com")), Decision::Allow);
    }

    proptest! {
        #[test]
        fn parsing_never_panics_and_is_idempotent(input in ".{0,300}") {
            if let Ok(parsed) = Domain::parse(&input) {
                prop_assert_eq!(Domain::parse(parsed.as_str()), Ok(parsed.clone()));
            }
        }

        #[test]
        fn blocking_covers_every_subdomain(
            base in "[a-z]{1,10}\\.[a-z]{2,5}", sub in "([a-z0-9]{1,8}\\.){0,4}",
        ) {
            let mut policy = DomainPolicy::new();
            policy.block(domain(&base));
            prop_assert_eq!(policy.decide(&domain(&format!("{sub}{base}"))), Decision::Block);
        }
    }
}
