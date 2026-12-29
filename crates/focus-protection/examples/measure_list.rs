//! Measures the memory and time a list costs, compact and as a set of strings.
//!
//! `cargo run --release -p focus-protection --example measure_list -- source.txt`

// Counting allocations needs a custom allocator, which is unsafe by definition.
#![allow(unsafe_code)]

use std::alloc::{GlobalAlloc, Layout, System};
use std::error::Error;
use std::hint::black_box;
use std::sync::atomic::{AtomicUsize, Ordering::Relaxed};
use std::time::Instant;

use focus_protection::{Domain, DomainList, DomainPolicy};

static LIVE: AtomicUsize = AtomicUsize::new(0);
static PEAK: AtomicUsize = AtomicUsize::new(0);

struct Counting;

// SAFETY: every call is forwarded unchanged to the system allocator.
unsafe impl GlobalAlloc for Counting {
    unsafe fn alloc(&self, layout: Layout) -> *mut u8 {
        PEAK.fetch_max(
            LIVE.fetch_add(layout.size(), Relaxed) + layout.size(),
            Relaxed,
        );
        unsafe { System.alloc(layout) }
    }

    unsafe fn dealloc(&self, pointer: *mut u8, layout: Layout) {
        LIVE.fetch_sub(layout.size(), Relaxed);
        unsafe { System.dealloc(pointer, layout) }
    }
}

#[global_allocator]
static ALLOCATOR: Counting = Counting;

/// Runs `load` and prints what its result keeps and what it needed meanwhile.
fn measure<T>(
    label: &str,
    load: impl FnOnce() -> Result<T, Box<dyn Error>>,
) -> Result<T, Box<dyn Error>> {
    let before = LIVE.load(Relaxed);
    PEAK.store(before, Relaxed);
    let start = Instant::now();
    let value = load()?;
    let time = start.elapsed();
    println!(
        "{label}: kept {:.1} MB, peak {:.1} MB, loaded in {time:.0?}",
        (LIVE.load(Relaxed) - before) as f64 / 1e6,
        (PEAK.load(Relaxed) - before) as f64 / 1e6,
    );
    Ok(value)
}

fn main() -> Result<(), Box<dyn Error>> {
    let source = std::env::args()
        .nth(1)
        .ok_or("usage: measure_list <source>")?;
    let text = std::fs::read_to_string(source)?;
    let bytes = DomainList::from_text(&text).list.to_bytes();

    let compact = measure("compact", || {
        // As the app will do it: read the whole asset, then load it.
        let asset = bytes.clone();
        Ok(DomainList::from_bytes(&asset)?)
    })?;
    println!("{} entries, {} bytes on disk", compact.len(), bytes.len());

    measure("set of strings", || {
        let mut policy = DomainPolicy::new();
        for line in text.lines().filter(|l| !l.starts_with('#')) {
            let name = line
                .split_ascii_whitespace()
                .next_back()
                .unwrap_or_default();
            if let Ok(domain) = Domain::parse(name) {
                policy.block(domain);
            }
        }
        Ok(policy)
    })?;

    let lookup = Domain::parse("www.a-rather-ordinary-site.example.org")?;
    let start = Instant::now();
    for _ in 0..1_000_000 {
        black_box(compact.covers(black_box(&lookup)));
    }
    println!("lookup: {:?} each", start.elapsed() / 1_000_000);
    Ok(())
}
