//! Reads a DNS query and says what to do with it.
//!
//! Only the header, the question and the presence of EDNS are read. A query that
//! is let through is forwarded unchanged: this module knows no DNS server, so
//! the platform keeps using the ones of the user's network. Nothing is logged.

use crate::{Decision, Domain, DomainPolicy};

const HEADER_LEN: usize = 12;
/// Longest name on the wire, length bytes and final zero included.
const MAX_WIRE_NAME: usize = 255;

const RESPONSE: u16 = 0x8000;
const OPCODE: u16 = 0x7800;
const RECURSION_DESIRED: u16 = 0x0100;
const RECURSION_AVAILABLE: u16 = 0x0080;

const FORMAT_ERROR: u16 = 1;
const SERVER_FAILURE: u16 = 2;
const NAME_ERROR: u16 = 3;
const NOT_IMPLEMENTED: u16 = 4;

/// An empty EDNS record: root name, type 41, 1232 bytes of UDP, no flag.
const EDNS_RECORD: [u8; 11] = [0, 0, 41, 0x04, 0xd0, 0, 0, 0, 0, 0, 0];

/// Firefox turns its own encrypted DNS on by default only if this name resolves.
const CANARY: &str = "use-application-dns.net";

/// What to do with a message received from an app.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Verdict {
    /// Send it, unchanged, to the network's own server.
    Forward,
    /// Send this back instead.
    Answer(Vec<u8>),
    /// It is not a query: ignore it.
    Drop,
}

/// Decides what to do with one DNS message, without its TCP length prefix.
///
/// A query that cannot be read is answered with an error, never forwarded.
pub fn handle_query(policy: &DomainPolicy, message: &[u8]) -> Verdict {
    let Some(header) = message.first_chunk::<HEADER_LEN>() else {
        return Verdict::Drop;
    };
    let &[_, _, f0, f1, q0, q1, an0, an1, ns0, ns1, ar0, ar1] = header;
    let flags = u16::from_be_bytes([f0, f1]);
    if flags & RESPONSE != 0 {
        return Verdict::Drop;
    }
    if flags & OPCODE != 0 {
        return Verdict::Answer(reply(header, NOT_IMPLEMENTED, None, false));
    }
    let question = match u16::from_be_bytes([q0, q1]) {
        1 => read_question(message),
        _ => None,
    };
    let Some(question) = question else {
        return Verdict::Answer(reply(header, FORMAT_ERROR, None, false));
    };
    if !is_blocked(policy, &question.labels) {
        return Verdict::Forward;
    }
    let other_records =
        usize::from(u16::from_be_bytes([an0, an1])) + usize::from(u16::from_be_bytes([ns0, ns1]));
    let additional = usize::from(u16::from_be_bytes([ar0, ar1]));
    let edns = has_edns(&message[question.end..], other_records, additional);
    Verdict::Answer(reply(
        header,
        NAME_ERROR,
        Some(&message[HEADER_LEN..question.end]),
        edns,
    ))
}

/// Whether `answer` can be the network's answer to `query`: a response with the
/// same identifier.
pub(crate) fn answers(answer: &[u8], query: &[u8]) -> bool {
    answer.len() >= HEADER_LEN && query.get(..2) == answer.get(..2) && answer[2] & 0x80 != 0
}

/// The error to give when the network did not answer a forwarded query.
pub(crate) fn server_failure(query: &[u8]) -> Vec<u8> {
    error_answer(query, SERVER_FAILURE)
}

fn error_answer(query: &[u8], code: u16) -> Vec<u8> {
    let question = read_question(query).map(|q| &query[HEADER_LEN..q.end]);
    match query.first_chunk::<HEADER_LEN>() {
        Some(header) => reply(header, code, question, false),
        None => Vec::new(),
    }
}

/// The longest valid parent of the name a query asks about.
pub(crate) fn question_domain(query: &[u8]) -> Option<Domain> {
    valid_parent(&read_question(query)?.labels).map(|(domain, _)| domain)
}

/// The answer that says the name asked about does not exist.
pub(crate) fn name_error(query: &[u8]) -> Vec<u8> {
    error_answer(query, NAME_ERROR)
}

struct Question<'a> {
    labels: Vec<&'a [u8]>,
    /// Offset of the first byte after the question.
    end: usize,
}

/// A question name is never compressed, so a pointer is an error.
fn read_question(message: &[u8]) -> Option<Question<'_>> {
    let mut labels = Vec::new();
    let mut offset = HEADER_LEN;
    loop {
        let length = usize::from(*message.get(offset)?);
        offset += 1;
        if length == 0 {
            break;
        }
        if length > 63 {
            return None;
        }
        labels.push(message.get(offset..offset + length)?);
        offset += length;
        if offset - HEADER_LEN >= MAX_WIRE_NAME {
            return None;
        }
    }
    let end = offset + 4; // Type and class.
    message.get(offset..end)?;
    Some(Question { labels, end })
}

/// Checks the longest parent of the name that is a valid domain.
///
/// DNS allows any byte in a label. Judging only fully valid names would let
/// `any thing.blocked.com` through.
fn is_blocked(policy: &DomainPolicy, labels: &[&[u8]]) -> bool {
    let Some((domain, whole)) = valid_parent(labels) else {
        return false;
    };
    (domain.as_str() == CANARY && whole) || policy.decide(&domain) == Decision::Block
}

/// The longest run of valid labels at the end of a name, and whether it is all of it.
fn valid_parent(labels: &[&[u8]]) -> Option<(Domain, bool)> {
    let mut valid: Vec<&str> = labels
        .iter()
        .rev()
        .map_while(|label| std::str::from_utf8(label).ok().filter(|l| is_host_label(l)))
        .collect();
    valid.reverse();
    let domain = Domain::parse(&valid.join(".")).ok()?;
    Some((domain, valid.len() == labels.len()))
}

/// The label rules of [`Domain::parse`], for a label that may contain anything.
fn is_host_label(label: &str) -> bool {
    !label.starts_with('-')
        && !label.ends_with('-')
        && label
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

/// Looks for an OPT record among the additional records that follow the question.
fn has_edns(mut records: &[u8], other_records: usize, additional: usize) -> bool {
    for index in 0..other_records + additional {
        let Some((kind, rest)) = skip_record(records) else {
            return false;
        };
        if kind == 41 && index >= other_records {
            return true;
        }
        records = rest;
    }
    false
}

/// Returns the type of the first record and what follows it.
fn skip_record(mut bytes: &[u8]) -> Option<(u16, &[u8])> {
    loop {
        let (&length, rest) = bytes.split_first()?;
        match length {
            0 => {
                bytes = rest;
                break;
            }
            1..=63 => bytes = rest.get(usize::from(length)..)?,
            // A compression pointer ends the name.
            192.. => {
                bytes = rest.get(1..)?;
                break;
            }
            _ => return None,
        }
    }
    let (&[t0, t1, _, _, _, _, _, _, l0, l1], rest) = bytes.split_first_chunk::<10>()?;
    let data_length = usize::from(u16::from_be_bytes([l0, l1]));
    Some((u16::from_be_bytes([t0, t1]), rest.get(data_length..)?))
}

fn reply(query: &[u8; HEADER_LEN], code: u16, question: Option<&[u8]>, edns: bool) -> Vec<u8> {
    let asked = u16::from_be_bytes([query[2], query[3]]);
    let flags = RESPONSE | (asked & (OPCODE | RECURSION_DESIRED)) | RECURSION_AVAILABLE | code;
    let mut message = Vec::with_capacity(HEADER_LEN + MAX_WIRE_NAME + 4 + EDNS_RECORD.len());
    message.extend_from_slice(&query[..2]);
    message.extend_from_slice(&flags.to_be_bytes());
    message.extend_from_slice(&[
        0,
        u8::from(question.is_some()),
        0,
        0,
        0,
        0,
        0,
        u8::from(edns),
    ]);
    message.extend_from_slice(question.unwrap_or_default());
    if edns {
        message.extend_from_slice(&EDNS_RECORD);
    }
    message
}

/// Splits a TCP stream into DNS messages, each preceded by its length.
///
/// Call [`TcpMessages::next_message`] until it returns `None` after every
/// [`TcpMessages::push`]; the buffer then holds at most one incomplete message.
#[derive(Debug, Default)]
pub struct TcpMessages {
    buffer: Vec<u8>,
}

impl TcpMessages {
    /// Adds bytes received from the stream.
    pub fn push(&mut self, bytes: &[u8]) {
        self.buffer.extend_from_slice(bytes);
    }

    /// The next complete message, without its length prefix.
    pub fn next_message(&mut self) -> Option<Vec<u8>> {
        let &[high, low] = self.buffer.first_chunk::<2>()?;
        let end = 2 + usize::from(u16::from_be_bytes([high, low]));
        let message = self.buffer.get(2..end)?.to_vec();
        self.buffer.drain(..end);
        Some(message)
    }

    /// Prefixes a message with its length, or `None` if it is too long for TCP.
    pub fn frame(message: &[u8]) -> Option<Vec<u8>> {
        let length = u16::try_from(message.len()).ok()?;
        Some([&length.to_be_bytes(), message].concat())
    }
}

#[cfg(test)]
mod tests {
    use proptest::prelude::*;

    use super::*;

    const A: u16 = 1;
    const AAAA: u16 = 28;

    fn policy() -> DomainPolicy {
        let mut policy = DomainPolicy::new();
        policy.block(Domain::parse("blocked.com").unwrap());
        policy.allow(Domain::parse("ok.blocked.com").unwrap());
        policy
    }

    fn query_of(labels: &[&[u8]], kind: u16) -> Vec<u8> {
        let mut message = vec![0xab, 0xcd, 0x01, 0, 0, 1, 0, 0, 0, 0, 0, 0];
        for label in labels {
            message.push(u8::try_from(label.len()).unwrap());
            message.extend_from_slice(label);
        }
        message.push(0);
        message.extend_from_slice(&kind.to_be_bytes());
        message.extend_from_slice(&[0, 1]);
        message
    }

    fn query(name: &str, kind: u16) -> Vec<u8> {
        let labels: Vec<&[u8]> = name.split('.').map(str::as_bytes).collect();
        query_of(&labels, kind)
    }

    fn verdict(name: &str) -> Verdict {
        handle_query(&policy(), &query(name, A))
    }

    fn answer(message: &[u8]) -> Vec<u8> {
        match handle_query(&policy(), message) {
            Verdict::Answer(answer) => answer,
            other => panic!("expected an answer, got {other:?}"),
        }
    }

    fn code(message: &[u8]) -> u8 {
        answer(message)[3] & 0x0f
    }

    #[test]
    fn answers_a_blocked_name_with_name_error() {
        for kind in [A, AAAA, 65] {
            let asked = query("WWW.Blocked.COM", kind);
            let answer = answer(&asked);
            assert_eq!(answer[..2], [0xab, 0xcd]);
            assert_eq!(answer[2..4], [0x81, 0x83]);
            assert_eq!(answer[4..12], [0, 1, 0, 0, 0, 0, 0, 0]);
            // The question comes back with its original case.
            assert_eq!(answer[12..], asked[12..]);
        }
    }

    #[test]
    fn forwards_what_is_not_blocked() {
        for name in ["example.com", "ok.blocked.com", "a.ok.blocked.com"] {
            assert_eq!(verdict(name), Verdict::Forward, "{name}");
        }
        assert_eq!(handle_query(&policy(), &query_of(&[], 2)), Verdict::Forward);
    }

    #[test]
    fn odd_labels_do_not_hide_a_blocked_parent() {
        for label in [&b"two words"[..], b"a.b", b"-x", &[0xff, 0x00]] {
            assert_eq!(code(&query_of(&[label, b"blocked", b"com"], A)), 3);
            assert_eq!(
                handle_query(&policy(), &query_of(&[label, b"example", b"com"], A)),
                Verdict::Forward
            );
        }
        // A dot inside a label is not a label separator.
        assert_eq!(
            handle_query(&policy(), &query_of(&[b"blocked.com"], A)),
            Verdict::Forward
        );
    }

    #[test]
    fn refuses_the_firefox_canary() {
        assert_eq!(code(&query("use-application-dns.net", A)), 3);
        assert_eq!(code(&query("use-application-dns.net", AAAA)), 3);
        assert_eq!(verdict("www.use-application-dns.net"), Verdict::Forward);
        assert_eq!(
            handle_query(
                &policy(),
                &query_of(&[b"a b", b"use-application-dns", b"net"], A)
            ),
            Verdict::Forward
        );
    }

    #[test]
    fn echoes_edns_only_when_it_was_asked() {
        let mut asked = query("blocked.com", A);
        asked[11] = 1;
        asked.extend_from_slice(&[0, 0, 41, 0x10, 0, 0, 0, 0x80, 0, 0, 0]);
        let answer = answer(&asked);
        assert_eq!(answer[11], 1);
        assert!(answer.ends_with(&EDNS_RECORD));

        // A count without its record is ignored.
        let mut lying = query("blocked.com", A);
        lying[11] = 9;
        assert_eq!(self::answer(&lying)[11], 0);
    }

    #[test]
    fn never_forwards_an_unreadable_query() {
        let good = query("example.com", A);
        for length in HEADER_LEN..good.len() {
            assert_eq!(code(&good[..length]), 1, "cut at {length}");
        }
        let mut two_questions = good.clone();
        two_questions[5] = 2;
        assert_eq!(code(&two_questions), 1);

        let mut pointer = good.clone();
        pointer[12] = 0xc0;
        assert_eq!(code(&pointer), 1);

        let long = [b'a'; 63];
        assert_eq!(code(&query_of(&[&long[..]; 4], A)), 1);

        let mut status = good.clone();
        status[2] = 0x10;
        assert_eq!(code(&status), 4);
    }

    #[test]
    fn drops_what_is_not_a_query() {
        let mut response = query("blocked.com", A);
        response[2] |= 0x80;
        assert_eq!(handle_query(&policy(), &response), Verdict::Drop);
        assert_eq!(handle_query(&policy(), &response[..11]), Verdict::Drop);
        assert_eq!(handle_query(&policy(), &[]), Verdict::Drop);
    }

    #[test]
    fn rebuilds_messages_however_the_stream_is_cut() {
        let first = query("example.com", A);
        let second = query("blocked.com", AAAA);
        let stream = [&first, &second]
            .map(|m| TcpMessages::frame(m).unwrap())
            .concat();
        for cut in 0..=stream.len() {
            let mut tcp = TcpMessages::default();
            let mut messages = Vec::new();
            for part in [&stream[..cut], &stream[cut..]] {
                tcp.push(part);
                messages.extend(std::iter::from_fn(|| tcp.next_message()));
            }
            assert_eq!(messages, [first.clone(), second.clone()], "cut at {cut}");
        }
        assert_eq!(TcpMessages::frame(&vec![0; 65536]), None);
    }

    proptest! {
        #![proptest_config(ProptestConfig::with_cases(4096))]

        #[test]
        fn arbitrary_messages_never_panic(message in prop::collection::vec(any::<u8>(), 0..600)) {
            let _ = handle_query(&policy(), &message);
        }

        #[test]
        fn damaged_queries_never_panic(
            changes in prop::collection::vec((0..64usize, any::<u8>()), 1..6),
            length in 0..64usize,
        ) {
            let mut message = query("www.blocked.com", A);
            message[11] = 1;
            message.extend_from_slice(&EDNS_RECORD);
            for (at, value) in changes {
                let at = at % message.len();
                message[at] = value;
            }
            message.truncate(length);
            if let Verdict::Answer(answer) = handle_query(&policy(), &message) {
                // An answer is itself a response, so it cannot loop.
                prop_assert_eq!(handle_query(&policy(), &answer), Verdict::Drop);
            }
        }
    }
}
