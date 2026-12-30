//! The rhythm of the breathing exercise: in for four seconds, out for six.
//!
//! A longer breath out than in, without holding it, is gentle enough for anyone to follow.

/// Time to breathe in, in milliseconds.
pub const BREATHE_IN_MS: u64 = 4_000;
/// Time to breathe out, in milliseconds.
pub const BREATHE_OUT_MS: u64 = 6_000;

/// Where the exercise stands.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Breath {
    /// Breathing in, rather than out.
    pub inhaling: bool,
    /// How full the lungs should be, from 0 to 1000.
    pub fill: u16,
    /// Time left before the next change.
    pub left_ms: u64,
}

/// The breath at `elapsed_ms` from the start of the exercise.
#[must_use]
pub fn breath_at(elapsed_ms: u64) -> Breath {
    let in_cycle = elapsed_ms % (BREATHE_IN_MS + BREATHE_OUT_MS);
    let inhaling = in_cycle < BREATHE_IN_MS;
    let (done, length) = if inhaling {
        (in_cycle, BREATHE_IN_MS)
    } else {
        (in_cycle - BREATHE_IN_MS, BREATHE_OUT_MS)
    };
    // `done` is below `length`, so the share fits in 0..=1000.
    let share = u16::try_from(done * 1_000 / length).unwrap_or(1_000);
    Breath {
        inhaling,
        fill: if inhaling { share } else { 1_000 - share },
        left_ms: length - done,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fills_while_breathing_in_and_empties_while_breathing_out() {
        assert_eq!(
            breath_at(0),
            Breath {
                inhaling: true,
                fill: 0,
                left_ms: 4_000
            }
        );
        assert_eq!(breath_at(2_000).fill, 500);
        assert_eq!(
            breath_at(4_000),
            Breath {
                inhaling: false,
                fill: 1_000,
                left_ms: 6_000
            }
        );
        assert_eq!(breath_at(7_000).fill, 500);
    }

    #[test]
    fn starts_again_after_each_cycle() {
        assert_eq!(breath_at(10_000), breath_at(0));
        assert_eq!(
            breath_at(u64::MAX).left_ms,
            breath_at(u64::MAX % 10_000).left_ms
        );
    }
}
