use regex::Regex;
use std::sync::LazyLock;

static PHONE_MARKUP: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"<\|emotion_\d+\|>|</?en>").unwrap());

// The ONNX reference bounds phoneme characters before tokenization.
pub(crate) fn max_speech_frames(phonemes: &str) -> usize {
    let phones = PHONE_MARKUP.replace_all(phonemes, "");
    (24 + 2 * phones.chars().count()).min(300)
}

#[cfg(test)]
mod tests {
    use super::max_speech_frames;

    #[test]
    fn frame_ceiling_uses_phonemes_and_is_bounded() {
        assert_eq!(max_speech_frames("ba"), 28);
        assert_eq!(max_speech_frames("<en>ba</en>"), 28);
        assert_eq!(max_speech_frames("<|emotion_12|>ba"), 28);
        assert_eq!(max_speech_frames("ba ba ba ba ba"), 52);
        assert_eq!(max_speech_frames(&"ba ".repeat(100)), 300);
    }
}
