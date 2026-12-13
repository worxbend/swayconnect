//! Tests of `actions.rs` `failure`: what each sway failure becomes on the wire.

use super::*;

#[test]
fn the_error_text_of_sway_is_cleaned_and_cut_to_200_characters() {
    let hostile = format!("bad\u{1b}[2J\u{202e}{}", "é".repeat(300));
    let refused = swayconnect_sway::Error::CommandFailed(hostile);

    let ActionError::SwayError(text) = failure(&refused) else {
        panic!("a refused command is a sway error");
    };

    assert_eq!(text.chars().count(), 200);
    assert!(text.starts_with("bad\u{fffd}[2J\u{fffd}éé"), "{text:?}");
}

#[test]
fn a_reply_without_text_or_without_the_expected_shape_is_a_sway_error() {
    let no_text = swayconnect_sway::Error::CommandFailed(String::new());
    assert_eq!(
        failure(&no_text),
        ActionError::SwayError(NO_ERROR_TEXT.to_owned())
    );
    let quoted = serde_json::from_str::<u64>(r#""a window title""#).expect_err("not a u64");
    assert_eq!(
        failure(&quoted.into()),
        ActionError::SwayError(NOT_A_COMMAND_RESULT.to_owned())
    );
}

#[test]
fn a_refusal_before_send_keeps_its_own_meaning() {
    use swayconnect_sway::Error;
    assert_eq!(
        failure(&Error::UnsupportedTarget),
        ActionError::UnsupportedTarget
    );
    assert_eq!(failure(&Error::NotFound), ActionError::NotFound);
    let group = ActionError::SwayError(FLOATING_GROUP.to_owned());
    assert_eq!(failure(&Error::FloatingGroup), group);
}

#[test]
fn a_lost_connection_is_unavailable_and_no_answer_is_a_timeout() {
    use swayconnect_sway::Error;
    assert_eq!(failure(&Error::Timeout), ActionError::Timeout);
    let broken_pipe = std::io::Error::from(std::io::ErrorKind::BrokenPipe);
    for lost in [Error::Closed, Error::Io(broken_pipe), Error::BadMagic] {
        assert_eq!(failure(&lost), ActionError::SwayUnavailable, "{lost}");
    }
}
