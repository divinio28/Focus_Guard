//! The relay between an application that sends anything and a network that does anything.
#![no_main]

use std::io;
use std::net::{IpAddr, Ipv4Addr, SocketAddr};

use focus_protection::DomainPolicy;
use focus_protection::relay::{Datagrams, FlowId, Network, Protocol, Relay, Stream};
use libfuzzer_sys::fuzz_target;
use smoltcp::phy::ChecksumCapabilities;
use smoltcp::wire::{
    IpAddress, IpProtocol, Ipv4Packet, Ipv4Repr, TcpControl, TcpPacket, TcpRepr, TcpSeqNumber,
};

/// What the far end does, chosen by one byte of the input.
struct Far(u8);

fn failure<T>(mood: u8) -> io::Result<T> {
    Err(match mood % 3 {
        0 => io::ErrorKind::ConnectionReset,
        1 => io::ErrorKind::Interrupted,
        _ => io::ErrorKind::WouldBlock,
    }
    .into())
}

impl Stream for Far {
    fn connected(&mut self) -> io::Result<bool> {
        match self.0 % 4 {
            0 => failure(self.0 / 4),
            1 => Ok(false),
            _ => Ok(true),
        }
    }

    fn read(&mut self, buffer: &mut [u8]) -> io::Result<usize> {
        match self.0 % 8 {
            0 => Ok(0),
            1 => failure(self.0 / 8),
            _ => {
                let length = buffer.len().min(usize::from(self.0) * 16);
                buffer[..length].fill(self.0);
                // Each read says less, so that the far end runs dry.
                self.0 /= 2;
                Ok(length)
            }
        }
    }

    fn write(&mut self, data: &[u8]) -> io::Result<usize> {
        match self.0 % 5 {
            0 => failure(self.0 / 5),
            _ => Ok(data.len().min(usize::from(self.0) * 8)),
        }
    }

    fn shutdown(&mut self) {}
}

impl Datagrams for Far {
    fn send(&mut self, _data: &[u8]) -> io::Result<()> {
        if self.0 % 7 == 0 { failure(self.0) } else { Ok(()) }
    }

    fn receive(&mut self, buffer: &mut [u8]) -> io::Result<usize> {
        if self.0 % 2 == 0 {
            return failure(self.0 / 2);
        }
        let length = buffer.len().min(usize::from(self.0) * 8);
        buffer[..length].fill(0);
        self.0 /= 2;
        Ok(length)
    }
}

struct Net {
    mood: u8,
    cut: u8,
    last: Option<FlowId>,
}

impl Net {
    fn open(&mut self, id: FlowId) -> io::Result<Far> {
        self.last = Some(id);
        if self.mood % 11 == 0 {
            failure(self.mood)
        } else {
            Ok(Far(self.mood))
        }
    }
}

impl Network for Net {
    type Tcp = Far;
    type Udp = Far;

    fn allowed(&mut self, _: Protocol, source: SocketAddr, _: SocketAddr) -> bool {
        source.port() % 4 != u16::from(self.cut % 8)
    }

    fn connect(&mut self, id: FlowId, _: SocketAddr) -> io::Result<Far> {
        self.open(id)
    }

    fn udp(&mut self, id: FlowId, _: SocketAddr) -> io::Result<Far> {
        self.open(id)
    }

    fn ping(&mut self, id: FlowId, _: IpAddr) -> io::Result<Far> {
        self.open(id)
    }
}

const APP: Ipv4Addr = Ipv4Addr::new(10, 111, 0, 1);
const SERVER: Ipv4Addr = Ipv4Addr::new(192, 0, 2, 7);

/// A well-formed TCP segment, so that the fuzzer gets past the checksums.
fn segment(port: u16, control: u8, seq: u32, ack: Option<u32>, payload: &[u8]) -> Vec<u8> {
    let tcp = TcpRepr {
        src_port: port,
        dst_port: 443,
        control: match control % 5 {
            0 => TcpControl::Syn,
            1 => TcpControl::Fin,
            2 => TcpControl::Rst,
            3 => TcpControl::Psh,
            _ => TcpControl::None,
        },
        seq_number: TcpSeqNumber(seq.cast_signed()),
        ack_number: ack.map(|a| TcpSeqNumber(a.cast_signed())),
        window_len: u16::from(control).wrapping_mul(257),
        window_scale: None,
        max_seg_size: None,
        sack_permitted: false,
        sack_ranges: [None; 3],
        timestamp: None,
        payload,
    };
    let ip = Ipv4Repr {
        src_addr: APP,
        dst_addr: SERVER,
        next_header: IpProtocol::Tcp,
        payload_len: tcp.buffer_len(),
        hop_limit: 64,
    };
    let checks = ChecksumCapabilities::default();
    let mut bytes = vec![0; ip.buffer_len() + tcp.buffer_len()];
    ip.emit(&mut Ipv4Packet::new_unchecked(&mut bytes), &checks);
    tcp.emit(
        &mut TcpPacket::new_unchecked(&mut bytes[ip.buffer_len()..]),
        &IpAddress::Ipv4(APP),
        &IpAddress::Ipv4(SERVER),
        &checks,
    );
    bytes
}

/// The number the relay expects to be acknowledged, taken from what it sends.
fn next_seq(packets: &[Vec<u8>], seen: &mut u32) {
    for packet in packets {
        if let Ok(ip) = Ipv4Packet::new_checked(packet.as_slice())
            && ip.next_header() == IpProtocol::Tcp
            && let Ok(tcp) = TcpPacket::new_checked(ip.payload())
        {
            let length = tcp.payload().len() + usize::from(tcp.syn()) + usize::from(tcp.fin());
            *seen = tcp.seq_number().0.cast_unsigned().wrapping_add(length as u32);
        }
    }
}

fuzz_target!(|data: &[u8]| {
    let mut net = Net {
        mood: 2,
        cut: 7,
        last: None,
    };
    let mut relay: Relay<Net> = Relay::new(DomainPolicy::new(), 1, 0);
    let mut now = 0_u64;
    let mut seq = 1000_u32;
    let mut server_seq = 0_u32;
    let mut rest = data;
    for _ in 0..200 {
        let [op, argument, length, tail @ ..] = rest else {
            break;
        };
        let (op, argument) = (*op, *argument);
        let (body, after) = tail.split_at(usize::from(*length).min(tail.len()));
        rest = after;
        let port = 40_000 + u16::from(argument % 4);
        let output = match op % 8 {
            0 => relay.packet(body, now, &mut net),
            1 => {
                net.mood = argument;
                let opening = segment(port, 0, seq, None, &[]);
                seq = seq.wrapping_add(1);
                relay.packet(&opening, now, &mut net)
            }
            2 => {
                let ack = Some(server_seq.wrapping_add(u32::from(op / 64)));
                let packet = segment(port, argument / 4, seq, ack, body);
                seq = seq.wrapping_add(body.len() as u32 + u32::from(argument / 4 % 5 == 1));
                relay.packet(&packet, now, &mut net)
            }
            3 => {
                let from = SocketAddr::new(IpAddr::V4(APP), port);
                let to = SocketAddr::new(IpAddr::V4(SERVER), u16::from(argument));
                match focus_protection::packet::build_udp(from, to, body) {
                    Some(packet) => {
                        net.mood = argument;
                        relay.packet(&packet, now, &mut net)
                    }
                    None => continue,
                }
            }
            4 => {
                now += u64::from(argument) * u64::from(argument) * (u64::from(*length) + 1);
                relay.pump(now)
            }
            5 => {
                if let Some(id) = net.last {
                    relay.ready(id);
                }
                relay.pump(now)
            }
            6 => {
                net.cut = argument;
                relay.recheck(now, &mut net)
            }
            _ => relay.answer(u64::from(argument % 8), Some(body), now),
        };
        next_seq(&output.packets, &mut server_seq);
        let _ = relay.next_tick(now);
        assert!(relay.flows() <= 256 + 256 + 16);
    }
});
