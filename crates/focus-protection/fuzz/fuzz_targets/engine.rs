//! A whole TCP conversation with the filter, with fuzzed segments and answers.
//!
//! The checksums are computed here: a fuzzer cannot guess them, and without them
//! every segment would be refused before reaching anything of interest.
#![no_main]

use focus_protection::engine::{DEVICE_V4, Engine, Output, SERVER_V4, policy_of};
use libfuzzer_sys::fuzz_target;
use smoltcp::phy::ChecksumCapabilities;
use smoltcp::wire::{
    IpAddress, IpProtocol, Ipv4Packet, Ipv4Repr, TcpControl, TcpPacket, TcpRepr, TcpSeqNumber,
};

fn segment(
    control: TcpControl,
    seq: TcpSeqNumber,
    ack: Option<TcpSeqNumber>,
    payload: &[u8],
) -> Vec<u8> {
    let tcp = TcpRepr {
        src_port: 40000,
        dst_port: 53,
        control,
        seq_number: seq,
        ack_number: ack,
        window_len: 4096,
        window_scale: None,
        max_seg_size: None,
        sack_permitted: false,
        sack_ranges: [None; 3],
        timestamp: None,
        payload,
    };
    let ip = Ipv4Repr {
        src_addr: DEVICE_V4,
        dst_addr: SERVER_V4,
        next_header: IpProtocol::Tcp,
        payload_len: tcp.buffer_len(),
        hop_limit: 64,
    };
    let mut bytes = vec![0; ip.buffer_len() + tcp.buffer_len()];
    let checksums = ChecksumCapabilities::default();
    let mut packet = Ipv4Packet::new_unchecked(&mut bytes[..]);
    ip.emit(&mut packet, &checksums);
    tcp.emit(
        &mut TcpPacket::new_unchecked(packet.payload_mut()),
        &IpAddress::Ipv4(DEVICE_V4),
        &IpAddress::Ipv4(SERVER_V4),
        &checksums,
    );
    bytes
}

/// The server's sequence number, read from one of its packets.
fn server_sequence(output: &Output) -> Option<TcpSeqNumber> {
    let packet = Ipv4Packet::new_checked(output.packets.first()?.as_slice()).ok()?;
    let tcp = TcpPacket::new_checked(packet.payload()).ok()?;
    Some(tcp.seq_number() + tcp.segment_len())
}

fuzz_target!(|data: &[u8]| {
    let mut engine = Engine::new(policy_of(&["com"], &[]), 1, 0);
    let mut seq = TcpSeqNumber(1000);
    let opened = engine.packet(&segment(TcpControl::Syn, seq, None, &[]), 1);
    let Some(mut ack) = server_sequence(&opened) else {
        return;
    };
    seq += 1;
    engine.packet(&segment(TcpControl::None, seq, Some(ack), &[]), 2);

    let mut now = 2;
    let mut bytes = data;
    while let [choice, length, rest @ ..] = bytes {
        let (payload, rest) = rest.split_at(usize::from(*length).min(rest.len()));
        bytes = rest;
        now += u64::from(*choice) * 50;
        let control = match choice % 8 {
            0 => TcpControl::Fin,
            1 => TcpControl::Rst,
            2 => TcpControl::Syn,
            _ => TcpControl::None,
        };
        // Now and then, a segment out of order.
        let at = if choice % 16 == 7 { seq + 3 } else { seq };
        let output = engine.packet(&segment(control, at, Some(ack), payload), now);
        if at == seq {
            seq += payload.len();
        }
        ack = server_sequence(&output).unwrap_or(ack);
        for query in output.queries {
            let mut answer = query.message.clone();
            if let Some(flags) = answer.get_mut(2) {
                *flags |= 0x80;
            }
            answer.extend_from_slice(payload);
            let output = engine.answer(query.token, Some(&answer), now);
            ack = server_sequence(&output).unwrap_or(ack);
        }
        engine.tick(now);
    }
});
