//! A running request stops once the device may no longer type: the panic switch, a revoke
//! or the loss of the scope it needs (`docs/DESIGN.md` 11.8). The fake keyboard's hook
//! changes the owner's grants while a part is in delivery; nothing sleeps.

use std::collections::BTreeSet;
use std::future::{Future, poll_fn};
use std::pin::pin;
use std::sync::Arc;
use std::task::Poll;

use swayconnect_protocol::{InputTarget, InputText, Key, KeyPress, Scope};
use tokio::sync::watch;

use super::tests::{Rig, this_device};
use super::{Grants, InputError};

const WINDOW: InputTarget = InputTarget::Window(42);
/// Two parts: 16 characters, then 4.
const TWO_PARTS: &str = "eeeeeeeeeeeeeeeeffff";

fn text(text: &str) -> InputText {
    InputText::parse(text).expect("valid text")
}

fn enter() -> KeyPress {
    KeyPress::new(Key::from_wire("Return").expect("key"), Vec::new(), 1).expect("press")
}

/// Removes `scope` from the device while the first part is in delivery.
fn deny_during_first_part(rig: &Rig, scope: Scope) {
    let owner = Arc::clone(&rig.owner);
    rig.keyboard.after_delivery(move |_| {
        owner.scopes.send_modify(|scopes| {
            scopes.remove(&scope);
        });
    });
}

async fn assert_nothing_armed(rig: &Rig) {
    assert_eq!(*rig.service.view().borrow(), None, "no session is armed");
    tokio::task::yield_now().await;
    assert_eq!(rig.notices(), 0);
}

/// A stop during the first part: its session was armed, with its notice, before the keys
/// went out, and the stop ended it.
async fn assert_session_ended_after_its_notice(rig: &Rig) {
    assert_eq!(
        *rig.service.view().borrow(),
        None,
        "the stop ended the session"
    );
    tokio::task::yield_now().await;
    assert_eq!(rig.notices(), 1);
}

#[tokio::test]
async fn a_revoke_during_a_part_stops_the_next_and_ends_the_session() {
    let rig = Rig::new();
    let owner = Arc::clone(&rig.owner);
    rig.keyboard.after_delivery(move |_| {
        owner.revoked.send_replace(true);
    });
    let input = rig.connection(this_device());

    let typed = input
        .type_text(input.epoch(), WINDOW, &text(TWO_PARTS))
        .await;

    assert_eq!(typed, Err(InputError::Aborted));
    assert_eq!(rig.keyboard.typed_parts(), ["eeeeeeeeeeeeeeee"]);
    assert_session_ended_after_its_notice(&rig).await;
}

#[tokio::test]
async fn a_request_waiting_on_the_turn_types_nothing_after_a_revoke() {
    let rig = Rig::new();
    let input = rig.connection(this_device());
    // Another device's typing holds the turn.
    let turn = rig.service.shared.turn.lock().await;
    let g = text("g");
    let mut typing = pin!(input.type_text(input.epoch(), WINDOW, &g));
    let first = poll_fn(|cx| Poll::Ready(typing.as_mut().poll(cx))).await;
    assert!(first.is_pending(), "the request waits on the turn");

    rig.owner.revoked.send_replace(true);
    drop(turn);

    assert_eq!(typing.await, Err(InputError::Aborted));
    assert!(rig.keyboard.deliveries().is_empty());
}

#[tokio::test]
async fn a_closed_revoke_signal_or_a_pending_pairing_types_nothing() {
    let rig = Rig::new();
    let closed = rig.service.connection(
        this_device(),
        Grants::new(watch::channel(false).1, Some(rig.owner.scopes.subscribe())),
    );
    assert_eq!(
        closed.type_text(closed.epoch(), WINDOW, &text("h")).await,
        Err(InputError::Aborted),
        "a dropped device entry closes its revoke signal"
    );
    let pending = rig.service.connection(
        this_device(),
        Grants::new(rig.owner.revoked.subscribe(), None),
    );
    assert_eq!(
        pending.type_text(pending.epoch(), WINDOW, &text("h")).await,
        Err(InputError::Aborted),
        "a pending pairing holds no scope"
    );
    assert!(rig.keyboard.deliveries().is_empty());
}

#[tokio::test]
async fn denying_input_text_mid_request_stops_it() {
    let rig = Rig::new();
    deny_during_first_part(&rig, Scope::InputText);
    let input = rig.connection(this_device());

    let typed = input
        .type_text(input.epoch(), WINDOW, &text(TWO_PARTS))
        .await;

    assert_eq!(typed, Err(InputError::Aborted));
    assert_eq!(rig.keyboard.typed_parts(), ["eeeeeeeeeeeeeeee"]);
    assert_session_ended_after_its_notice(&rig).await;
}

#[tokio::test]
async fn denying_input_keys_mid_press_stops_it_and_ends_the_session() {
    let rig = Rig::new();
    deny_during_first_part(&rig, Scope::InputKeys);
    let input = rig.connection(this_device());

    let pressed = input.press_key(input.epoch(), WINDOW, &enter()).await;

    assert_eq!(pressed, Err(InputError::Aborted));
    assert_session_ended_after_its_notice(&rig).await;
}

#[tokio::test]
async fn a_grant_or_an_unrelated_deny_lets_typing_finish() {
    let rig = Rig::new();
    let owner = Arc::clone(&rig.owner);
    rig.keyboard.after_delivery(move |_| {
        owner.scopes.send_modify(|scopes| {
            scopes.remove(&Scope::InputKeys);
            scopes.insert(Scope::Audio);
        });
    });
    let input = rig.connection(this_device());

    let typed = input
        .type_text(input.epoch(), WINDOW, &text(TWO_PARTS))
        .await;

    assert_eq!(typed.map(|result| result.delivered_chars), Ok(20));
    assert_eq!(
        rig.owner.scopes.borrow().clone(),
        BTreeSet::from([Scope::InputText, Scope::Audio])
    );
}

#[tokio::test]
async fn an_epoch_from_before_the_panic_switch_types_nothing() {
    let rig = Rig::new();
    let input = rig.connection(this_device());
    let epoch = input.epoch();

    rig.service.abort();

    assert_eq!(
        input.type_text(epoch, WINDOW, &text("i")).await,
        Err(InputError::Aborted)
    );
    assert_eq!(
        input.press_key(epoch, WINDOW, &enter()).await,
        Err(InputError::Aborted)
    );
    assert!(rig.keyboard.deliveries().is_empty());
    assert_nothing_armed(&rig).await;
}
