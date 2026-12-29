//! A damaged compiled list, or an arbitrary source list.
#![no_main]

use focus_protection::DomainList;
use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    if let Ok(list) = DomainList::from_bytes(data) {
        assert_eq!(list.to_bytes(), data);
    }
    if let Ok(text) = std::str::from_utf8(data) {
        let _ = DomainList::from_text(text);
    }
});
