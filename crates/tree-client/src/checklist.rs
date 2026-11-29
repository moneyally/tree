//! Contact cards, checklists and deleting a message on this device only
//! (docs/PARITY_SCREENS.md 26.4, 26.8; reference "Contact", "Checklist",
//! "Delete for me").
//!
//! * `contact`: a person shared in the chat (account id and the name the
//!   sender knows), kind `contact` in the history. Receivers can open a
//!   chat with that account or add it as a contact; the name is the
//!   sender's word for it, not verified.
//! * `todo`: a checklist (title, 1 to 30 tasks), kind `todo`. `todo_mark`
//!   ticks or unticks a task, `todo_add` adds tasks. The creator always
//!   may; others only while the list allows it (`add`, `mark`). Every
//!   device keeps the state it received (`todo/<group>/<id>`), as for polls.
//! * Deleting for me removes the message from this device's history only.

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};
use tree_core::MemberId;

use crate::messages::{new_id, now};
use crate::payload::Payload;
use crate::{Error, Event, Session};

pub const MAX_TASKS: usize = 30;
pub const MAX_TASK: usize = 200;
pub const MAX_TITLE: usize = 200;

/// A checklist as made.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TodoDef {
    pub title: String,
    pub tasks: Vec<String>,
    /// Others may add tasks.
    #[serde(default)]
    pub add: bool,
    /// Others may tick tasks.
    #[serde(default)]
    pub mark: bool,
}

/// A checklist with its state on this device.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TodoView {
    pub id: String,
    pub creator: MemberId,
    pub title: String,
    /// Each task: text, who ticked it (member hex) and when.
    pub tasks: Vec<(String, Option<(String, i64)>)>,
    pub others_add: bool,
    pub others_mark: bool,
}

#[derive(Default, Serialize, Deserialize)]
struct TodoState {
    #[serde(default)]
    added: Vec<String>,
    /// Task index -> (member hex, when).
    #[serde(default)]
    done: BTreeMap<u32, (String, i64)>,
}

fn todo_key(gid: &[u8], id: &str) -> String {
    format!("todo/{}/{id}", hex::encode(gid))
}

fn n(s: &str) -> usize {
    s.chars().count()
}

fn valid(d: &TodoDef) -> bool {
    !d.title.trim().is_empty() && n(&d.title) <= MAX_TITLE && !d.tasks.is_empty() && d.tasks.len() <= MAX_TASKS && d.tasks.iter().all(|t| !t.trim().is_empty() && n(t) <= MAX_TASK)
}

impl Session {
    // --- contact cards ---

    /// Shares a person (account id, and the name to show) in the chat.
    pub fn send_contact(&mut self, gid: &[u8], account: &str, name: &str) -> Result<String, Error> {
        if account.is_empty() || account.len() > 64 || name.trim().is_empty() || n(name) > 64 {
            return Err(Error::Usage("a contact has an account id and a name of at most 64 characters".into()));
        }
        let id = new_id();
        let me = self.member_id();
        let data = serde_json::to_vec(&serde_json::json!({ "account": account })).expect("JSON");
        let p = Payload::Contact { id: id.clone(), account: account.to_string(), name: name.trim().to_string() };
        let name = name.trim().to_string();
        self.queue_payload(gid, &p, Some(&id), |s| s.store(gid, &id, &me, "contact", Some(name), Some(data), None).map(|_| ()))?;
        Ok(id)
    }

    // --- checklists ---

    /// Makes a checklist (`chat.polls` governs it, as the reference app's
    /// poll permission covers checklists); returns its message id.
    pub fn create_todo(&mut self, gid: &[u8], def: &TodoDef) -> Result<String, Error> {
        if !self.chat_on(gid, "chat.polls")? {
            return Err(Error::Feature("LOCKED_BY_CHAT".into()));
        }
        let def = TodoDef { title: def.title.trim().into(), tasks: def.tasks.iter().map(|t| t.trim().to_string()).collect(), ..def.clone() };
        if !valid(&def) {
            return Err(Error::Usage(format!("a checklist has a title and 1 to {MAX_TASKS} tasks of at most {MAX_TASK} characters")));
        }
        let id = new_id();
        let me = self.member_id();
        let data = serde_json::to_vec(&def).expect("JSON");
        let title = def.title.clone();
        self.queue_payload(gid, &Payload::Todo { id: id.clone(), def }, Some(&id), |s| s.store(gid, &id, &me, "todo", Some(title), Some(data), None).map(|_| ()))?;
        Ok(id)
    }

    fn todo_def(&self, gid: &[u8], id: &str) -> Result<Option<(String, TodoDef)>, Error> {
        let Some(m) = self.client.message(gid, id)? else { return Ok(None) };
        if m.kind != "todo" || m.deleted {
            return Ok(None);
        }
        Ok(m.data.as_deref().and_then(|d| serde_json::from_slice(d).ok()).map(|d| (m.sender, d)))
    }

    fn todo_state(&self, gid: &[u8], id: &str) -> Result<TodoState, Error> {
        Ok(self.client.app_data(&todo_key(gid, id))?.and_then(|v| serde_json::from_slice(&v).ok()).unwrap_or_default())
    }

    fn save_todo_state(&self, gid: &[u8], id: &str, st: &TodoState) -> Result<(), Error> {
        Ok(self.client.set_app_data(&todo_key(gid, id), Some(&serde_json::to_vec(st).expect("JSON")))?)
    }

    /// Whether `who` may tick (`mark`) or add to the list.
    fn todo_may(creator: &str, who: &str, allowed: bool) -> bool {
        creator == who || allowed
    }

    /// Ticks or unticks task `task`.
    pub fn mark_todo(&mut self, gid: &[u8], id: &str, task: u32, done: bool) -> Result<(), Error> {
        let (creator, def) = self.todo_def(gid, id)?.ok_or_else(|| Error::Usage("no such checklist".into()))?;
        let me = self.member_id().to_hex();
        if !Self::todo_may(&creator, &me, def.mark) {
            return Err(Error::Usage("only the creator ticks tasks in this checklist".into()));
        }
        let total = def.tasks.len() + self.todo_state(gid, id)?.added.len();
        if task as usize >= total {
            return Err(Error::Usage("no such task".into()));
        }
        let id2 = id.to_string();
        self.queue_payload(gid, &Payload::TodoMark { id: id.into(), task, done }, None, |s| s.apply_mark(gid, &id2, task, done, &me))?;
        Ok(())
    }

    /// Adds tasks to a checklist.
    pub fn add_todo_tasks(&mut self, gid: &[u8], id: &str, tasks: &[String]) -> Result<(), Error> {
        let (creator, def) = self.todo_def(gid, id)?.ok_or_else(|| Error::Usage("no such checklist".into()))?;
        let me = self.member_id().to_hex();
        if !Self::todo_may(&creator, &me, def.add) {
            return Err(Error::Usage("only the creator adds tasks to this checklist".into()));
        }
        let tasks: Vec<String> = tasks.iter().map(|t| t.trim().to_string()).collect();
        let st = self.todo_state(gid, id)?;
        if tasks.is_empty() || tasks.iter().any(|t| t.is_empty() || n(t) > MAX_TASK) || def.tasks.len() + st.added.len() + tasks.len() > MAX_TASKS {
            return Err(Error::Usage(format!("a checklist has at most {MAX_TASKS} tasks of at most {MAX_TASK} characters")));
        }
        let id2 = id.to_string();
        let t2 = tasks.clone();
        self.queue_payload(gid, &Payload::TodoAdd { id: id.into(), tasks }, None, |s| s.apply_add(gid, &id2, t2))?;
        Ok(())
    }

    fn apply_mark(&self, gid: &[u8], id: &str, task: u32, done: bool, who: &str) -> Result<(), Error> {
        let mut st = self.todo_state(gid, id)?;
        if done {
            st.done.insert(task, (who.to_string(), now()));
        } else {
            st.done.remove(&task);
        }
        self.save_todo_state(gid, id, &st)
    }

    fn apply_add(&self, gid: &[u8], id: &str, tasks: Vec<String>) -> Result<(), Error> {
        let mut st = self.todo_state(gid, id)?;
        st.added.extend(tasks);
        self.save_todo_state(gid, id, &st)
    }

    /// A checklist with its state on this device.
    pub fn todo(&self, gid: &[u8], id: &str) -> Result<Option<TodoView>, Error> {
        let Some((creator, def)) = self.todo_def(gid, id)? else { return Ok(None) };
        let st = self.todo_state(gid, id)?;
        let tasks = def.tasks.iter().chain(st.added.iter()).enumerate().map(|(i, t)| (t.clone(), st.done.get(&(i as u32)).cloned())).collect();
        Ok(Some(TodoView {
            id: id.to_string(),
            creator: MemberId::from_hex(&creator).ok_or_else(|| Error::Protocol("damaged checklist".into()))?,
            title: def.title,
            tasks,
            others_add: def.add,
            others_mark: def.mark,
        }))
    }

    /// Receives `contact`, `todo`, `todo_mark` and `todo_add`.
    pub(crate) fn on_checklist(&mut self, gid: &[u8], from: MemberId, p: Payload, events: &mut Vec<Event>) -> Result<(), Error> {
        let drop = |events: &mut Vec<Event>, why: &str| events.push(Event::Dropped { reason: why.into() });
        match p {
            Payload::Contact { id, account, name } => {
                if id.is_empty() || id.len() > 64 || account.is_empty() || account.len() > 64 || name.trim().is_empty() || n(&name) > 64 {
                    drop(events, "malformed contact card");
                    return Ok(());
                }
                let data = serde_json::to_vec(&serde_json::json!({ "account": account })).expect("JSON");
                if self.store(gid, &id, &from, "contact", Some(name.clone()), Some(data), None)? {
                    self.on_new_message(gid, false)?;
                    events.push(Event::Text { group: gid.to_vec(), id, from, name: None, text: name, request: false, formatted: false, mentions_me: false, preview: None, silent: false, bot: false, buttons: vec![], entities: vec![] });
                }
            }
            Payload::Todo { id, def } => {
                if !self.chat_on(gid, "chat.polls")? {
                    drop(events, "checklists are released in this group (chat.polls)");
                    return Ok(());
                }
                if id.is_empty() || id.len() > 64 || !valid(&def) {
                    drop(events, "malformed checklist");
                    return Ok(());
                }
                let title = def.title.clone();
                if self.store(gid, &id, &from, "todo", Some(title.clone()), Some(serde_json::to_vec(&def).expect("JSON")), None)? {
                    self.on_new_message(gid, false)?;
                    events.push(Event::Text { group: gid.to_vec(), id, from, name: None, text: title, request: false, formatted: false, mentions_me: false, preview: None, silent: false, bot: false, buttons: vec![], entities: vec![] });
                }
            }
            Payload::TodoMark { id, task, done } => {
                let Some((creator, def)) = self.todo_def(gid, &id)? else {
                    drop(events, "tick in an unknown checklist");
                    return Ok(());
                };
                let total = def.tasks.len() + self.todo_state(gid, &id)?.added.len();
                if !Self::todo_may(&creator, &from.to_hex(), def.mark) || task as usize >= total {
                    drop(events, "tick not allowed in this checklist");
                    return Ok(());
                }
                self.apply_mark(gid, &id, task, done, &from.to_hex())?;
                events.push(Event::PollUpdated { group: gid.to_vec(), id });
            }
            Payload::TodoAdd { id, tasks } => {
                let Some((creator, def)) = self.todo_def(gid, &id)? else {
                    drop(events, "tasks for an unknown checklist");
                    return Ok(());
                };
                let st = self.todo_state(gid, &id)?;
                if !Self::todo_may(&creator, &from.to_hex(), def.add) || tasks.is_empty() || tasks.iter().any(|t| t.trim().is_empty() || n(t) > MAX_TASK) || def.tasks.len() + st.added.len() + tasks.len() > MAX_TASKS {
                    drop(events, "tasks not allowed in this checklist");
                    return Ok(());
                }
                self.apply_add(gid, &id, tasks)?;
                events.push(Event::PollUpdated { group: gid.to_vec(), id });
            }
            _ => drop(events, "not a checklist or contact"),
        }
        Ok(())
    }

    // --- delete for me ---

    /// Deletes a message from this device's history only (the others keep it).
    pub fn delete_for_me(&mut self, gid: &[u8], id: &str) -> Result<(), Error> {
        if !self.client.remove_message(gid, id)? {
            return Err(Error::Usage("no such message".into()));
        }
        Ok(())
    }
}
