//! The `launcher` target: only the launcher's holder types into it, only while its child
//! lives, and only once it holds the keyboard.

use std::sync::Arc;

use swayconnect_protocol::{InputTarget, InputTextResult};
use tokio::sync::watch;

use super::guard::LAUNCHER_GRAB_WAIT;
use super::tests::{Grab, Rig, other_device, press, text, this_device};
use super::{InputError, InputRefusal};
use crate::apps::Launcher;
use crate::proc::fake::FakeRunner;
use crate::proc::{Exit, ProgramArgv};

#[tokio::test]
async fn an_ended_launcher_child_is_closed_before_its_view_clears() {
    let rig = Rig::new();
    let input = rig.connection(this_device());
    let a = text("a");
    rig.scene.set_launcher(Some((this_device(), Some(42))));
    rig.scene.set_grab(Grab::Launcher);
    rig.scene.hold_keyboard_in_launcher(42);
    assert_eq!(
        input
            .type_text(input.epoch(), InputTarget::Launcher, &a)
            .await,
        Ok(InputTextResult { delivered_chars: 1 })
    );
    rig.scene.end_launcher_child();
    assert_eq!(
        input
            .type_text(input.epoch(), InputTarget::Launcher, &a)
            .await,
        Err(InputError::Refused(InputRefusal::LauncherClosed {
            delivered_chars: 0
        })),
        "focus is still on the window recorded at open, so only the exit tells"
    );
    assert_eq!(rig.keyboard.typed_parts(), ["a"]);
}

/// `launcher.open` answers before fuzzel maps its layer surface: a part sent at once waits
/// until the launcher holds the keyboard, and goes nowhere before.
#[tokio::test]
async fn a_launcher_part_waits_until_the_launcher_holds_the_keyboard() {
    let rig = Rig::new();
    let input = rig.connection(this_device());
    rig.scene.set_launcher(Some((this_device(), Some(42))));
    rig.scene.set_grab(Grab::Launcher);
    rig.scene.focus(Some(42));
    let scene = rig.scene.clone();
    let mapped = tokio::spawn(async move {
        tokio::time::sleep(LAUNCHER_GRAB_WAIT / 4).await;
        scene.hold_keyboard_in_launcher(42);
    });

    let typed = input
        .type_text(input.epoch(), InputTarget::Launcher, &text("a"))
        .await;

    mapped.await.expect("the launcher mapped");
    assert_eq!(typed, Ok(InputTextResult { delivered_chars: 1 }));
    assert_eq!(rig.keyboard.typed_parts(), ["a"]);
}

#[tokio::test]
async fn the_launcher_target_is_only_for_its_holder_while_the_child_lives() {
    let launcher_runner = FakeRunner::default();
    let argv = ProgramArgv::try_from(vec!["/fake/fuzzel".to_owned()]).expect("argv");
    let launcher = Launcher::new(argv, Arc::new(launcher_runner.clone()));
    let rig = Rig::with_launcher(watch::channel(None).0, launcher.view());
    launcher.open(&this_device(), Some(42)).expect("opened");
    let pid = launcher.view().borrow().as_ref().expect("open").pid;
    rig.scene.set_process(pid, "fuzzel", true);
    rig.scene.hold_keyboard_in_launcher(42);

    let other = rig.connection(other_device());
    let closed: Result<(), InputError> = Err(InputError::Refused(InputRefusal::LauncherClosed {
        delivered_chars: 0,
    }));
    assert_eq!(
        other
            .press_key(
                other.epoch(),
                InputTarget::Launcher,
                &press("Return", Vec::new(), 1)
            )
            .await,
        closed
    );
    let mine = rig.connection(this_device());
    let escape = press("Escape", Vec::new(), 1);
    mine.press_key(mine.epoch(), InputTarget::Launcher, &escape)
        .await
        .expect("holder types into its launcher");

    launcher_runner.end_child(0, Exit::Code(0));
    let mut view = launcher.view();
    view.wait_for(Option::is_none).await.expect("view");
    rig.scene.set_process(pid, "fuzzel", false);
    assert_eq!(
        mine.press_key(mine.epoch(), InputTarget::Launcher, &escape)
            .await,
        closed
    );
}
