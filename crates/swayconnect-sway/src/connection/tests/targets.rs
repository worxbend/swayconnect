//! Commands that re-read the tree first: scratchpad show, floating and move scratchpad.

use super::*;

const HIDDEN_SCRATCH: &[u8] = br#"{"id":1,"type":"root","nodes":[
    {"id":3,"type":"output","name":"__i3","nodes":[
        {"id":20,"type":"workspace","name":"__i3_scratch","nodes":[],"floating_nodes":[
            {"id":16,"type":"floating_con","app_id":"music","nodes":[],"floating_nodes":[]}
        ]}
    ],"floating_nodes":[]}
],"floating_nodes":[]}"#;

const VISIBLE_SCRATCH: &[u8] = br#"{"id":1,"type":"root","nodes":[
    {"id":2,"type":"output","name":"TEST-1","nodes":[
        {"id":4,"type":"workspace","name":"1","focused":true,"nodes":[],"floating_nodes":[
            {"id":16,"type":"floating_con","app_id":"music","nodes":[],"floating_nodes":[]}
        ]}
    ],"floating_nodes":[]}
],"floating_nodes":[]}"#;

#[tokio::test]
async fn scratchpad_show_of_a_visible_window_sends_nothing_and_is_not_found() {
    let socket = TestSocket::bind();
    let sway = async {
        let mut peer = socket.accept().await;
        drive(&mut peer, b"[]", &[VISIBLE_SCRATCH]).await
    };
    let client = async {
        let connection = Connection::connect(socket.path()).await.expect("connect");
        connection.run(Command::ScratchpadShow { con_id: 16 }).await
    };
    let (seen, outcome) = tokio::join!(sway, client);

    assert_eq!(run_commands(&seen), Vec::<String>::new());
    let error = outcome.expect_err("no longer hidden in the scratchpad");
    assert!(matches!(error, Error::NotFound), "{error}");
}

#[tokio::test]
async fn scratchpad_show_is_sent_when_the_window_is_still_hidden() {
    let socket = TestSocket::bind();
    let sway = async {
        let mut peer = socket.accept().await;
        drive(&mut peer, b"[]", &[HIDDEN_SCRATCH]).await
    };
    let command = Command::ScratchpadShow { con_id: 16 };
    let client = async {
        let connection = Connection::connect(socket.path()).await.expect("connect");
        connection.run(command).await
    };
    let (seen, outcome) = tokio::join!(sway, client);

    assert_eq!(run_commands(&seen), [command.render()]);
    outcome.expect("still hidden, so show is sent");
}

const FLOATING_SPLIT: &[u8] = br#"{"id":1,"type":"root","nodes":[
    {"id":2,"type":"output","nodes":[
        {"id":4,"type":"workspace","name":"1","nodes":[],"floating_nodes":[
            {"id":20,"type":"floating_con","nodes":[
                {"id":21,"type":"con","app_id":"a","pid":1,"nodes":[],"floating_nodes":[]},
                {"id":22,"type":"con","app_id":"b","pid":2,"nodes":[],"floating_nodes":[]}
            ],"floating_nodes":[]}
        ]}
    ],"floating_nodes":[]}
],"floating_nodes":[]}"#;

const LONE_FLOAT: &[u8] = br#"{"id":1,"type":"root","nodes":[
    {"id":2,"type":"output","nodes":[
        {"id":4,"type":"workspace","name":"1","nodes":[
            {"id":6,"type":"con","app_id":"notes","nodes":[],"floating_nodes":[]}
        ],"floating_nodes":[
            {"id":30,"type":"floating_con","nodes":[
                {"id":31,"type":"con","app_id":"calc","pid":3,"nodes":[],"floating_nodes":[]}
            ],"floating_nodes":[]}
        ]}
    ],"floating_nodes":[]}
],"floating_nodes":[]}"#;

#[tokio::test]
async fn floating_and_scratchpad_move_refuse_a_split_with_sibling_windows() {
    for command in [
        Command::Floating {
            con_id: 21,
            enabled: false,
        },
        Command::MoveScratchpad { con_id: 22 },
    ] {
        let socket = TestSocket::bind();
        let sway = async {
            let mut peer = socket.accept().await;
            drive(&mut peer, b"[]", &[FLOATING_SPLIT]).await
        };
        let client = async {
            let connection = Connection::connect(socket.path()).await.expect("connect");
            connection.run(command).await
        };
        let (seen, outcome) = tokio::join!(sway, client);
        assert_eq!(run_commands(&seen), Vec::<String>::new(), "{command:?}");
        let error = outcome.expect_err("group");
        assert!(matches!(error, Error::FloatingGroup), "{error}");
    }
}

#[tokio::test]
async fn a_window_missing_from_the_tree_sends_nothing_and_is_not_found() {
    for command in [
        Command::Floating {
            con_id: 99,
            enabled: true,
        },
        Command::MoveScratchpad { con_id: 99 },
        Command::ScratchpadShow { con_id: 99 },
    ] {
        let socket = TestSocket::bind();
        let sway = async {
            let mut peer = socket.accept().await;
            drive(&mut peer, b"[]", &[LONE_FLOAT]).await
        };
        let client = async {
            let connection = Connection::connect(socket.path()).await.expect("connect");
            connection.run(command).await
        };
        let (seen, outcome) = tokio::join!(sway, client);
        assert_eq!(run_commands(&seen), Vec::<String>::new(), "{command:?}");
        let error = outcome.expect_err("gone");
        assert!(matches!(error, Error::NotFound), "{error}");
    }
}

#[tokio::test]
async fn a_lone_floating_window_is_commanded_at_its_floating_root() {
    let socket = TestSocket::bind();
    let sway = async {
        let mut peer = socket.accept().await;
        drive(&mut peer, b"[]", &[LONE_FLOAT]).await
    };
    let command = Command::Floating {
        con_id: 31,
        enabled: false,
    };
    let client = async {
        let connection = Connection::connect(socket.path()).await.expect("connect");
        connection.run(command).await
    };
    let (seen, outcome) = tokio::join!(sway, client);

    assert_eq!(run_commands(&seen), [command.render_at(30)]);
    outcome.expect("the root is the only window");
}

#[tokio::test]
async fn a_tiled_window_moves_to_the_scratchpad_as_itself() {
    let socket = TestSocket::bind();
    let sway = async {
        let mut peer = socket.accept().await;
        drive(&mut peer, b"[]", &[LONE_FLOAT]).await
    };
    let command = Command::MoveScratchpad { con_id: 6 };
    let client = async {
        let connection = Connection::connect(socket.path()).await.expect("connect");
        connection.run(command).await
    };
    let (seen, outcome) = tokio::join!(sway, client);

    assert_eq!(run_commands(&seen), [command.render()]);
    outcome.expect("tiled, so the id is unchanged");
}
