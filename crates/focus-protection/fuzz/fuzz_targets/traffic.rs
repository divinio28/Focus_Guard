//! Everything an app can send: a packet, a DNS message, a TCP stream.
#![no_main]

use focus_protection::dns::{TcpMessages, Verdict, handle_query};
use focus_protection::packet::{build_udp, parse_udp};
use focus_protection::{Domain, DomainPolicy};
use libfuzzer_sys::fuzz_target;

fn policy() -> DomainPolicy {
    let mut policy = DomainPolicy::new();
    if let Ok(domain) = Domain::parse("com") {
        policy.block(domain);
    }
    policy
}

fuzz_target!(|data: &[u8]| {
    let policy = policy();

    if let Some(datagram) = parse_udp(data)
        && let Verdict::Answer(answer) = handle_query(&policy, datagram.payload)
    {
        let packet = build_udp(datagram.destination, datagram.source, &answer);
        assert!(packet.is_some_and(|p| parse_udp(&p).is_some()));
    }

    if let Verdict::Answer(answer) = handle_query(&policy, data) {
        assert_eq!(handle_query(&policy, &answer), Verdict::Drop);
    }

    let mut tcp = TcpMessages::default();
    for part in data.chunks(7) {
        tcp.push(part);
        while let Some(message) = tcp.next_message() {
            let _ = handle_query(&policy, &message);
        }
    }
});
