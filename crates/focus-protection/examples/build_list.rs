//! Compiles a source list into the form the app loads.
//!
//! `cargo run --release -p focus-protection --example build_list -- source.txt list.bin`

use std::error::Error;

use focus_protection::DomainList;

fn main() -> Result<(), Box<dyn Error>> {
    let mut args = std::env::args().skip(1);
    let (Some(source), Some(output)) = (args.next(), args.next()) else {
        return Err("usage: build_list <source> <output>".into());
    };
    let compiled = DomainList::from_text(&std::fs::read_to_string(source)?);
    let bytes = compiled.list.to_bytes();
    std::fs::write(output, &bytes)?;
    println!(
        "{} entries, {} lines rejected, {} bytes",
        compiled.list.len(),
        compiled.rejected,
        bytes.len()
    );
    Ok(())
}
