//! Settings wave B5 in the engine, with a real server: the Devices screen
//! (each device describes itself to the account's other devices through the
//! self group, "if inactive for", terminate all other sessions) and the
//! Storage Usage screen (downloaded files with their chat and type, removed
//! on request).

mod common;

use common::Env;
use tree_client::{Event, LinkStatus, NewDevice, Session};

fn code(s: &LinkStatus) -> String {
    match s {
        LinkStatus::Code { code } | LinkStatus::Confirmed { code } => code.clone(),
        other => panic!("no code: {other:?}"),
    }
}

fn link(env: &Env, phone: &mut Session, name: &str) -> Session {
    let mut nd: NewDevice = Session::start_link_new_device(&env.profile(&format!("{name}-2")), "second pw", name, &env.url).unwrap();
    phone.scan_link(&nd.link()).unwrap();
    let a = nd.poll().unwrap();
    assert_eq!(code(&a), code(&phone.link_status().unwrap()));
    phone.confirm_link(true).unwrap();
    nd.confirm(true).unwrap();
    assert!(matches!(phone.link_status().unwrap(), LinkStatus::Linked { .. }));
    assert!(matches!(nd.poll().unwrap(), LinkStatus::Linked { .. }));
    let mut desk = nd.finish().unwrap();
    desk.sync(0).unwrap();
    phone.sync(0).unwrap();
    desk.sync(0).unwrap();
    desk
}

#[test]
fn devices_describe_themselves_and_old_ones_are_signed_out() {
    let env = Env::new("sessions");
    let mut phone = env.device("alice");
    let mut desk = link(&env, &mut phone, "alice");
    phone.set_device_info("Pixel 8", "Android", "14", "Secretgram Android", "1.0.0").unwrap();
    desk.set_device_info("Linux PC", "Linux", "6.8", "Secretgram Desktop", "1.0.0").unwrap();
    phone.sync(0).unwrap();
    desk.sync(0).unwrap();
    phone.sync(0).unwrap();

    // Both see both, the own device first, with what the other said.
    for (s, mine, other) in [(&phone, "Pixel 8", "Linux PC"), (&desk, "Linux PC", "Pixel 8")] {
        let list = s.device_infos().unwrap();
        assert_eq!(list.len(), 2);
        assert_eq!(list[0].device_id, s.device_id());
        assert_eq!(list[0].model, mine);
        assert_eq!(list[1].model, other, "synced through the self group");
        assert!(list[1].active > 0 && list[1].created > 0);
    }
    assert_eq!(phone.device_infos().unwrap()[1].app, "Secretgram Desktop");

    // "If inactive for": the reference choices only; synced.
    assert_eq!(phone.session_ttl_days().unwrap(), 183);
    assert!(phone.set_session_ttl_days(30).is_err());
    phone.set_session_ttl_days(7).unwrap();
    phone.sync(0).unwrap();
    desk.sync(0).unwrap();
    assert_eq!(desk.session_ttl_days().unwrap(), 7);

    // Inactive for more than a week: listed; not yet: not.
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_secs() as i64;
    assert!(phone.inactive_devices_at(now).unwrap().is_empty());
    assert_eq!(phone.inactive_devices_at(now + 8 * 86_400).unwrap(), vec![desk.device_id().to_string()]);
    assert!(phone.inactive_devices().unwrap().is_empty());
    assert!(phone.terminate_inactive_devices().unwrap().is_empty(), "nobody is old yet");

    // Terminate all other sessions: only this device stays.
    let desk_id = desk.device_id().to_string();
    assert_eq!(phone.terminate_other_devices().unwrap(), vec![desk_id.clone()]);
    let left = phone.device_infos().unwrap();
    assert_eq!(left.len(), 1);
    assert_eq!(left[0].device_id, phone.device_id());
}

#[test]
fn storage_usage_lists_files_by_chat_and_removes_them() {
    let env = Env::new("usage");
    let mut alice = env.device("alice");
    let mut bob = env.device("bob");
    bob.confirm_contact(alice.account_id()).unwrap();
    let g = alice.create_group().unwrap();
    alice.invite(&g, bob.account_id()).unwrap();
    bob.sync(0).unwrap();
    alice.send_file(&g, b"holiday photo", "photo.jpg", "image/jpeg", false).unwrap();
    alice.send_file(&g, b"minutes", "notes.pdf", "application/pdf", false).unwrap();
    let ev = bob.sync(0).unwrap();
    let files: Vec<_> = ev.iter().filter_map(|e| match e { Event::File { file, .. } => Some(file.clone()), _ => None }).collect();
    assert_eq!(files.len(), 2);
    let dir = env.dir.join("bob-media").display().to_string();
    let paths: Vec<String> = files.iter().map(|f| bob.download_to_cache(f, &dir).unwrap()).collect();

    let info = bob.cached_media_info().unwrap();
    assert_eq!(info.len(), 2);
    for i in &info {
        assert_eq!(i.group.as_deref(), Some(g.as_slice()), "the chat it came from");
        assert!(i.size > 0);
    }
    assert!(info.iter().any(|i| i.mime == "image/jpeg" && i.name == "photo.jpg"));
    assert!(info.iter().any(|i| i.mime == "application/pdf"));

    // Only the photo goes; a path that is not a download is ignored.
    let photo = info.iter().find(|i| i.mime == "image/jpeg").unwrap().path.clone();
    let r = bob.remove_cached_media(&[photo.clone(), "/etc/hostname".into()]).unwrap();
    assert_eq!((r.files, r.bytes), (1, b"holiday photo".len() as u64));
    assert!(!std::path::Path::new(&photo).exists());
    let left = bob.cached_media_info().unwrap();
    assert_eq!(left.len(), 1);
    assert_eq!(left[0].mime, "application/pdf");
    assert!(paths.contains(&left[0].path));
    // The photo can be opened again (the message and its reference stay).
    let again = bob.download_to_cache(&files[0], &dir).unwrap();
    assert_eq!(std::fs::read(&again).unwrap(), b"holiday photo");
}
