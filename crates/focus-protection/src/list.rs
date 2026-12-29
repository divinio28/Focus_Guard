//! A large, read-only blocklist kept as sorted 64-bit fingerprints.
//!
//! An entry costs 8 bytes whatever the length of the name. The price is that two
//! names could share a fingerprint: with 500,000 entries, the chance that a
//! given lookup is blocked by such a collision is below one in ten trillion.

use thiserror::Error;

use crate::Domain;

const MAGIC: &[u8; 4] = b"FGDL";
const VERSION: u8 = 1;
const HEADER_LEN: usize = MAGIC.len() + 1 + 4;
const ENTRY_LEN: usize = 8;

/// The only one-label entries a list may contain. Anything else, such as `com`,
/// would block a large part of the web because of one bad line.
const ADULT_TOP_LEVEL_DOMAINS: [&str; 4] = ["adult", "porn", "sex", "xxx"];

/// Names that hosts files declare for the machine itself.
const LOCAL_NAMES: [&str; 2] = ["localhost", "localhost.localdomain"];

/// Why a compiled list cannot be loaded.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Error)]
pub enum ListError {
    /// The data does not start like a compiled list.
    #[error("not a compiled domain list")]
    NotAList,
    /// The list was written in a format this version cannot read.
    #[error("unsupported list version {0}")]
    UnsupportedVersion(u8),
    /// The data is shorter or longer than its header announces.
    #[error("list length does not match its header")]
    WrongLength,
    /// The fingerprints are not in strictly increasing order.
    #[error("list is not sorted")]
    NotSorted,
}

/// What [`DomainList::from_text`] read.
#[derive(Debug)]
pub struct Compiled {
    /// The list.
    pub list: DomainList,
    /// Lines that held something which was not a usable entry.
    pub rejected: usize,
}

/// A set of blocked domains, each covering its subdomains.
#[derive(Debug, Clone, Default)]
pub struct DomainList {
    fingerprints: Box<[u64]>,
}

impl DomainList {
    /// Compiles a source list.
    ///
    /// Accepts one domain per line, `*.domain`, and hosts files that point to
    /// `0.0.0.0` or `127.0.0.1`. `#` and `!` start comments.
    pub fn from_text(text: &str) -> Compiled {
        let mut fingerprints = Vec::new();
        let mut rejected = 0;
        for line in text.lines() {
            let line = line.split('#').next().unwrap_or_default().trim();
            if line.is_empty() || line.starts_with('!') {
                continue;
            }
            let mut words = line.split_ascii_whitespace();
            let name = match (words.next(), words.next(), words.next()) {
                (Some(name), None, _) => name.strip_prefix("*.").unwrap_or(name),
                (Some("0.0.0.0" | "127.0.0.1"), Some(name), None) => name,
                _ => {
                    rejected += 1;
                    continue;
                }
            };
            match Domain::parse(name) {
                Ok(domain) if usable(domain.as_str()) => {
                    fingerprints.push(fingerprint(domain.as_str()));
                }
                _ => rejected += 1,
            }
        }
        fingerprints.sort_unstable();
        fingerprints.dedup();
        Compiled {
            list: Self {
                fingerprints: fingerprints.into_boxed_slice(),
            },
            rejected,
        }
    }

    /// Loads a list written by [`DomainList::to_bytes`].
    pub fn from_bytes(bytes: &[u8]) -> Result<Self, ListError> {
        let (header, body) = bytes
            .split_at_checked(HEADER_LEN)
            .ok_or(ListError::NotAList)?;
        let (magic, rest) = header.split_at(MAGIC.len());
        if magic != MAGIC {
            return Err(ListError::NotAList);
        }
        let &[version, a, b, c, d] = rest else {
            return Err(ListError::NotAList);
        };
        if version != VERSION {
            return Err(ListError::UnsupportedVersion(version));
        }
        let count = u32::from_le_bytes([a, b, c, d]);
        let (entries, remainder) = body.as_chunks::<ENTRY_LEN>();
        if !remainder.is_empty() || u32::try_from(entries.len()) != Ok(count) {
            return Err(ListError::WrongLength);
        }
        let fingerprints: Box<[u64]> = entries.iter().map(|e| u64::from_le_bytes(*e)).collect();
        if !fingerprints.is_sorted_by(|a, b| a < b) {
            return Err(ListError::NotSorted);
        }
        Ok(Self { fingerprints })
    }

    /// The compiled form, meant to be shipped with the app.
    pub fn to_bytes(&self) -> Vec<u8> {
        // A source file would need tens of gigabytes to exceed `u32`.
        let count = u32::try_from(self.fingerprints.len()).unwrap_or(u32::MAX);
        let mut bytes = Vec::with_capacity(HEADER_LEN + self.fingerprints.len() * ENTRY_LEN);
        bytes.extend_from_slice(MAGIC);
        bytes.push(VERSION);
        bytes.extend_from_slice(&count.to_le_bytes());
        for value in &self.fingerprints {
            bytes.extend_from_slice(&value.to_le_bytes());
        }
        bytes
    }

    /// Number of distinct entries.
    pub fn len(&self) -> usize {
        self.fingerprints.len()
    }

    /// Whether the list has no entry.
    pub fn is_empty(&self) -> bool {
        self.fingerprints.is_empty()
    }

    /// Whether `domain` or one of its parents is listed.
    pub fn covers(&self, domain: &Domain) -> bool {
        domain
            .suffixes()
            .any(|name| self.fingerprints.binary_search(&fingerprint(name)).is_ok())
    }
}

fn usable(name: &str) -> bool {
    if name.contains('.') {
        !LOCAL_NAMES.contains(&name)
    } else {
        ADULT_TOP_LEVEL_DOMAINS.contains(&name)
    }
}

/// 64-bit FNV-1a. It is part of the file format: changing it needs a new version.
fn fingerprint(name: &str) -> u64 {
    name.bytes().fold(0xcbf2_9ce4_8422_2325, |hash, byte| {
        (hash ^ u64::from(byte)).wrapping_mul(0x0100_0000_01b3)
    })
}

#[cfg(test)]
mod tests {
    use proptest::prelude::*;

    use super::*;

    fn domain(name: &str) -> Domain {
        Domain::parse(name).unwrap()
    }

    #[test]
    fn fingerprints_match_the_published_fnv_1a_values() {
        assert_eq!(fingerprint(""), 0xcbf2_9ce4_8422_2325);
        assert_eq!(fingerprint("a"), 0xaf63_dc4c_8601_ec8c);
        assert_eq!(fingerprint("foobar"), 0x8594_4171_f739_67e8);
    }

    #[test]
    fn reads_plain_wildcard_and_hosts_lines() {
        let compiled = DomainList::from_text(
            "# comment\n! comment\n\none.example\n*.two.example\n\
             0.0.0.0 three.example # why\n127.0.0.1\tFour.Example.\nxxx\none.example\n",
        );
        assert_eq!(compiled.rejected, 0);
        assert_eq!(compiled.list.len(), 5);
        for name in [
            "one.example",
            "a.two.example",
            "three.example",
            "four.example",
            "anything.xxx",
        ] {
            assert!(compiled.list.covers(&domain(name)), "{name}");
        }
        assert!(!compiled.list.covers(&domain("notone.example")));
        assert!(!compiled.list.covers(&domain("example")));
    }

    #[test]
    fn refuses_lines_that_would_block_too_much() {
        let compiled = DomainList::from_text(
            "com\n0.0.0.0 localhost\n127.0.0.1 localhost.localdomain\n::1 ip6-localhost\n\
             0.0.0.0 0.0.0.0 extra\nhttps://a.example\n",
        );
        assert_eq!(compiled.rejected, 6);
        assert!(compiled.list.is_empty());
    }

    #[test]
    fn refuses_damaged_data() {
        let good = DomainList::from_text("a.example\nb.example\n")
            .list
            .to_bytes();
        let load = |bytes: &[u8]| DomainList::from_bytes(bytes).map(|list| list.len());
        assert_eq!(load(&good), Ok(2));
        assert_eq!(load(b""), Err(ListError::NotAList));
        assert_eq!(load(b"FGDLx"), Err(ListError::NotAList));
        assert_eq!(load(&good[..good.len() - 1]), Err(ListError::WrongLength));
        assert_eq!(
            load(&[good.as_slice(), &[0; 8]].concat()),
            Err(ListError::WrongLength)
        );

        let mut newer = good.clone();
        newer[4] = 2;
        assert_eq!(load(&newer), Err(ListError::UnsupportedVersion(2)));

        let mut swapped = good.clone();
        swapped[HEADER_LEN..].rotate_left(ENTRY_LEN);
        assert_eq!(load(&swapped), Err(ListError::NotSorted));
    }

    proptest! {
        #[test]
        fn loading_arbitrary_bytes_never_panics(bytes in prop::collection::vec(any::<u8>(), 0..200)) {
            let _ = DomainList::from_bytes(&bytes);
            let _ = DomainList::from_bytes(&[b"FGDL\x01".as_slice(), &bytes].concat());
        }

        #[test]
        fn compiling_arbitrary_text_never_panics(text in ".{0,400}") {
            let _ = DomainList::from_text(&text);
        }

        #[test]
        fn a_saved_list_covers_the_same_names(
            names in prop::collection::vec("[a-z0-9]{1,12}\\.[a-z]{2,6}", 0..50),
        ) {
            let compiled = DomainList::from_text(&names.join("\n"));
            let loaded = DomainList::from_bytes(&compiled.list.to_bytes()).unwrap();
            prop_assert_eq!(loaded.len(), compiled.list.len());
            for name in &names {
                prop_assert!(loaded.covers(&domain(name)));
                let subdomain = format!("www.{}", name);
                prop_assert!(loaded.covers(&domain(&subdomain)));
            }
        }
    }
}
