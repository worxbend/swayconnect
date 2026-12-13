//! Input sessions (`docs/DESIGN.md` 11.7 item 6): arming, the notice, and their end.

use std::time::Duration;

use swayconnect_protocol::InputTarget;

use super::InputError;
use super::session::{SESSION_IDLE, Sessions};
use super::tests::{Rig, other_device, press, text, this_device};

const WINDOW: InputTarget = InputTarget::Window(42);

#[tokio::test]
async fn the_first_delivered_input_arms_a_session_with_one_notice() {
    let rig = Rig::new();
    let view = rig.service.view();
    let input = rig.connection(this_device());
    rig.scene.set_locked(Some(true));
    let _ = input.type_text(input.epoch(), WINDOW, &text("a")).await;
    assert_eq!(*view.borrow(), None, "a refused request arms nothing");

    rig.scene.set_locked(Some(false));
    input
        .type_text(input.epoch(), WINDOW, &text("a"))
        .await
        .expect("typed");
    input
        .press_key(input.epoch(), WINDOW, &press("Return", Vec::new(), 1))
        .await
        .expect("pressed");
    assert_eq!(*view.borrow(), Some(this_device()));
    tokio::task::yield_now().await;
    assert_eq!(rig.notices(), 1);
    assert_eq!(
        rig.runner.argvs()[0].last().map(String::as_str),
        Some("Remote keyboard active (device AQEB)")
    );

    drop(input);
    assert_eq!(*view.borrow(), None, "disconnect ends the session");
}

#[tokio::test]
async fn the_panic_switch_stops_input_and_ends_sessions() {
    let rig = Rig::new();
    let service = rig.service.clone();
    rig.keyboard.after_delivery(move |_| service.abort());
    let input = rig.connection(this_device());
    let error = input
        .type_text(input.epoch(), WINDOW, &text("dddddddddddddddddddd"))
        .await
        .expect_err("aborted");
    assert_eq!(error, InputError::Aborted);
    assert_eq!(rig.keyboard.typed_parts(), ["dddddddddddddddd"]);
    assert_eq!(*rig.service.view().borrow(), None);
}

#[tokio::test(start_paused = true)]
async fn a_session_ends_after_ten_idle_minutes() {
    let sessions = Sessions::default();
    let view = sessions.view();
    let (first, second) = (sessions.next_id(), sessions.next_id());
    assert!(sessions.touch(first, &this_device()));
    sessions.spawn_expiry(first);
    tokio::time::advance(Duration::from_secs(60)).await;
    assert!(sessions.touch(second, &other_device()));
    sessions.spawn_expiry(second);
    tokio::time::advance(Duration::from_secs(1)).await;
    assert!(
        !sessions.touch(first, &this_device()),
        "input refreshes the session"
    );
    assert_eq!(
        *view.borrow(),
        Some(this_device()),
        "the newest input holds it"
    );

    tokio::time::sleep(SESSION_IDLE - Duration::from_secs(1)).await;
    assert_eq!(*view.borrow(), Some(this_device()));
    tokio::time::sleep(Duration::from_secs(2)).await;
    assert_eq!(*view.borrow(), None, "both sessions idled out");
}
