//! Rich chats, wave 2 part A: pins, polls, scheduled messages, forwarding,
//! reminders, export and storage clean-up (`tree_client::{pins, polls,
//! schedule, forward, storage_clean}`). Only type conversions.

use super::*;

/// A pinned message (newest pin first).
#[derive(Debug, Clone, uniffi::Record)]
pub struct PinnedMessage {
    pub message_id: String,
    /// Member id of who pinned it.
    pub by: String,
    pub pinned_at: i64,
    /// When it drops off on this device; null = until unpinned.
    pub until: Option<i64>,
    pub kind: String,
    pub text: Option<String>,
}

/// A pin expiry the apps offer (`24h`, `7d`, `30d`, `forever`).
#[derive(Debug, Clone, uniffi::Record)]
pub struct PinChoice {
    pub label: String,
    pub seconds: Option<i64>,
}

#[uniffi::export]
pub fn pin_choices() -> Vec<PinChoice> {
    tree_client::pins::PIN_CHOICES.iter().map(|(l, s)| PinChoice { label: l.to_string(), seconds: *s }).collect()
}

/// A poll with its tally as counted on this device.
#[derive(Debug, Clone, uniffi::Record)]
pub struct PollInfo {
    pub id: String,
    pub creator: String,
    pub question: String,
    pub options: Vec<String>,
    pub multi: bool,
    /// The apps do not show who voted. Votes still reach every member's
    /// device authenticated as their sender (see APP_PROTOCOL.md).
    pub anonymous: bool,
    pub closed: bool,
    pub closes_at: Option<i64>,
    pub counts: Vec<u32>,
    pub voters: u32,
    /// This device's own choices.
    pub mine: Vec<u32>,
    /// Member ids per option; empty lists for anonymous polls.
    pub voters_by_option: Vec<Vec<String>>,
    /// Quiz: the right answer, once this device answered or it closed.
    pub correct: Option<u32>,
    pub explanation: Option<String>,
    pub quiz: bool,
    /// Counts are hidden until the poll closes.
    pub results_hidden: bool,
    /// Votes cannot be changed once given.
    pub no_revote: bool,
    /// Option indexes in the order to show them on this device.
    pub order: Vec<u32>,
    /// Member id of who added each option; null for the creator's own.
    pub added_by: Vec<Option<String>>,
    /// This device may add an option now.
    pub may_add: bool,
}

/// A checklist with its state on this device.
#[derive(Debug, Clone, uniffi::Record)]
pub struct TodoInfo {
    pub id: String,
    pub creator: String,
    pub title: String,
    pub tasks: Vec<TodoTask>,
    pub others_add: bool,
    pub others_mark: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct TodoTask {
    pub text: String,
    /// Member id of who ticked it; null = open.
    pub done_by: Option<String>,
    pub done_at: Option<i64>,
}

impl From<tree_client::polls::PollView> for PollInfo {
    fn from(p: tree_client::polls::PollView) -> Self {
        PollInfo {
            id: p.id,
            creator: p.creator.to_hex(),
            question: p.question,
            options: p.options,
            multi: p.multi,
            anonymous: p.anonymous,
            closed: p.closed,
            closes_at: p.closes_at,
            counts: p.counts,
            voters: p.voters,
            mine: p.mine,
            voters_by_option: p.voters_by_option.into_iter().map(ids).collect(),
            correct: p.correct,
            explanation: p.explanation,
            quiz: p.quiz,
            results_hidden: p.results_hidden,
            no_revote: p.no_revote,
            order: p.order,
            added_by: p.added_by.into_iter().map(|m| m.map(|m| m.to_hex())).collect(),
            may_add: p.may_add,
        }
    }
}

/// A message waiting on this device for its time.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ScheduledMessage {
    pub id: String,
    pub group: String,
    pub text: String,
    pub at: i64,
    pub silent: bool,
    /// Goes out when the other person is next online (`at` is only the latest time).
    pub when_online: bool,
}

impl From<tree_client::schedule::Scheduled> for ScheduledMessage {
    fn from(s: tree_client::schedule::Scheduled) -> Self {
        ScheduledMessage { id: s.id, group: s.group, text: s.text, at: s.at, silent: s.silent, when_online: s.when_online }
    }
}

/// A reminder about a message (local only).
#[derive(Debug, Clone, uniffi::Record)]
pub struct ReminderInfo {
    pub id: String,
    pub group: String,
    pub message_id: String,
    pub at: i64,
    /// The message's text now; null if it is gone.
    pub text: Option<String>,
}

impl From<tree_client::schedule::Reminder> for ReminderInfo {
    fn from(r: tree_client::schedule::Reminder) -> Self {
        ReminderInfo { id: r.id, group: r.group, message_id: r.message_id, at: r.at, text: r.text }
    }
}

/// A chat's history as plain text and JSON.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ChatExportFiles {
    pub text: String,
    pub json: String,
}

/// What a storage clean-up deleted.
#[derive(Debug, Clone, uniffi::Record)]
pub struct StorageCleanReport {
    pub files: u32,
    pub bytes: u64,
}

#[uniffi::export]
impl TreeSession {
    // --- pins (chat.pins) ---

    /// Pins a message for everyone; `ttl_secs` from `pin_choices` (null:
    /// until unpinned). Admins, or either person in a 1:1.
    pub fn pin_message(&self, group: String, id: String, ttl_secs: Option<i64>) -> R<()> {
        Ok(self.s().pin_message(&unhex(&group, "group")?, &id, ttl_secs)?)
    }

    pub fn unpin_message(&self, group: String, id: String) -> R<()> {
        Ok(self.s().unpin_message(&unhex(&group, "group")?, &id)?)
    }

    /// The chat's pins, newest first (expired ones dropped).
    pub fn pins(&self, group: String) -> R<Vec<PinnedMessage>> {
        Ok(self
            .s()
            .pins(&unhex(&group, "group")?)?
            .into_iter()
            .map(|p| PinnedMessage {
                message_id: p.message_id,
                by: p.by.to_hex(),
                pinned_at: p.pinned_at,
                until: p.until,
                kind: p.kind,
                text: p.text,
            })
            .collect())
    }

    /// Whether to show the pin action in this chat.
    pub fn may_pin(&self, group: String) -> R<bool> {
        Ok(self.s().may_pin(&unhex(&group, "group")?)?)
    }

    // --- polls (chat.polls) ---

    /// Starts a poll; `close_in_secs` null = open until its creator closes it.
    #[allow(clippy::too_many_arguments)]
    pub fn create_poll(
        &self,
        group: String,
        question: String,
        options: Vec<String>,
        multi: bool,
        anonymous: bool,
        close_in_secs: Option<i64>,
        correct: Option<u32>,
        explanation: Option<String>,
        hide_results: bool,
        no_revote: bool,
        shuffle: bool,
        add_options: bool,
    ) -> R<String> {
        let o = tree_client::polls::PollOptions { multi, anonymous, close_in: close_in_secs, correct, explanation, hide_results, no_revote, shuffle, add_options };
        Ok(self.s().create_poll(&unhex(&group, "group")?, &question, &options, &o)?)
    }

    /// This member's whole vote (option indexes); empty takes it back.
    pub fn vote(&self, group: String, poll: String, choices: Vec<u32>) -> R<()> {
        Ok(self.s().vote(&unhex(&group, "group")?, &poll, &choices)?)
    }

    /// Adds an option to a poll that takes them.
    pub fn add_poll_option(&self, group: String, poll: String, option: String) -> R<()> {
        Ok(self.s().add_poll_option(&unhex(&group, "group")?, &poll, &option)?)
    }

    pub fn close_poll(&self, group: String, poll: String) -> R<()> {
        Ok(self.s().close_poll(&unhex(&group, "group")?, &poll)?)
    }

    pub fn poll(&self, group: String, poll: String) -> R<Option<PollInfo>> {
        Ok(self.s().poll(&unhex(&group, "group")?, &poll)?.map(Into::into))
    }

    // --- checklists, contact cards, delete for me ---

    pub fn create_todo(&self, group: String, title: String, tasks: Vec<String>, others_add: bool, others_mark: bool) -> R<String> {
        let d = tree_client::checklist::TodoDef { title, tasks, add: others_add, mark: others_mark };
        Ok(self.s().create_todo(&unhex(&group, "group")?, &d)?)
    }

    pub fn mark_todo(&self, group: String, id: String, task: u32, done: bool) -> R<()> {
        Ok(self.s().mark_todo(&unhex(&group, "group")?, &id, task, done)?)
    }

    pub fn add_todo_tasks(&self, group: String, id: String, tasks: Vec<String>) -> R<()> {
        Ok(self.s().add_todo_tasks(&unhex(&group, "group")?, &id, &tasks)?)
    }

    pub fn todo(&self, group: String, id: String) -> R<Option<TodoInfo>> {
        Ok(self.s().todo(&unhex(&group, "group")?, &id)?.map(|t| TodoInfo {
            id: t.id,
            creator: t.creator.to_hex(),
            title: t.title,
            tasks: t.tasks.into_iter().map(|(text, d)| TodoTask { text, done_by: d.as_ref().map(|x| x.0.clone()), done_at: d.map(|x| x.1) }).collect(),
            others_add: t.others_add,
            others_mark: t.others_mark,
        }))
    }

    /// Shares a person (account id and the name shown) in the chat.
    pub fn send_contact(&self, group: String, account: String, name: String) -> R<String> {
        Ok(self.s().send_contact(&unhex(&group, "group")?, &account, &name)?)
    }

    /// Removes a message from this device only.
    pub fn delete_for_me(&self, group: String, id: String) -> R<()> {
        Ok(self.s().delete_for_me(&unhex(&group, "group")?, &id)?)
    }

    // --- scheduled messages (device only) ---

    /// Sends `text` at `at` (unix seconds) from this device: the app must be
    /// running then, or the next sync sends it.
    pub fn schedule_text(&self, group: String, text: String, at: i64, silent: bool) -> R<String> {
        Ok(self.s().schedule_text(&unhex(&group, "group")?, &text, at, silent)?)
    }

    /// Sends `text` when the other person is next seen online ("Send When Online").
    pub fn schedule_when_online(&self, group: String, text: String, silent: bool) -> R<String> {
        Ok(self.s().schedule_when_online(&unhex(&group, "group")?, &text, silent)?)
    }

    pub fn scheduled(&self, group: Option<String>) -> R<Vec<ScheduledMessage>> {
        let g = group.map(|g| unhex(&g, "group")).transpose()?;
        Ok(self.s().scheduled(g.as_deref())?.into_iter().map(Into::into).collect())
    }

    pub fn edit_scheduled(&self, id: String, text: Option<String>, at: Option<i64>) -> R<ScheduledMessage> {
        Ok(self.s().edit_scheduled(&id, text.as_deref(), at)?.into())
    }

    pub fn cancel_scheduled(&self, id: String) -> R<()> {
        Ok(self.s().cancel_scheduled(&id)?)
    }

    /// Sends what is due now (sync does it too).
    pub fn send_due_scheduled(&self) -> R<Vec<TreeEvent>> {
        Ok(self.s().send_due_scheduled()?.into_iter().map(Into::into).collect())
    }

    // --- forwarding (chat.forwarding) and export (chat.export) ---

    /// Forwards a text or file to another chat as "forwarded"; returns the
    /// new message id.
    pub fn forward(&self, from_group: String, id: String, to_group: String) -> R<String> {
        Ok(self.s().forward(&unhex(&from_group, "group")?, &id, &unhex(&to_group, "group")?)?)
    }

    /// False: hide forward, save and copy for this chat's messages.
    pub fn forwarding_allowed(&self, group: String) -> R<bool> {
        Ok(self.s().forwarding_allowed(&unhex(&group, "group")?)?)
    }

    pub fn export_allowed(&self, group: String) -> R<bool> {
        Ok(self.s().export_allowed(&unhex(&group, "group")?)?)
    }

    pub fn export_chat(&self, group: String) -> R<ChatExportFiles> {
        let e = self.s().export_chat(&unhex(&group, "group")?)?;
        Ok(ChatExportFiles { text: e.text, json: e.json })
    }

    /// Writes `<path_prefix>.txt` and `<path_prefix>.json`; returns the paths.
    pub fn export_chat_to(&self, group: String, path_prefix: String) -> R<Vec<String>> {
        let (t, j) = self.s().export_chat_to(&unhex(&group, "group")?, &path_prefix)?;
        Ok(vec![t, j])
    }

    // --- reminders (device only) ---

    pub fn remind_me(&self, group: String, message_id: String, at: i64) -> R<String> {
        Ok(self.s().remind_me(&unhex(&group, "group")?, &message_id, at)?)
    }

    pub fn reminders(&self) -> R<Vec<ReminderInfo>> {
        Ok(self.s().reminders()?.into_iter().map(Into::into).collect())
    }

    pub fn cancel_reminder(&self, id: String) -> R<()> {
        Ok(self.s().cancel_reminder(&id)?)
    }

    /// Reminders that came due, each once: show a local notification.
    pub fn due_reminders(&self) -> R<Vec<ReminderInfo>> {
        Ok(self.s().due_reminders()?.into_iter().map(Into::into).collect())
    }

    // --- downloaded media and user.storage_clean ---

    /// Opens a file into the app's media folder `dir`; returns its path.
    pub fn download_to_cache(&self, file: Attachment, dir: String) -> R<String> {
        Ok(self.s().download_to_cache(&file.into(), &dir)?)
    }

    /// Deletes downloaded files older than the `user.storage_clean` period.
    pub fn clean_storage(&self) -> R<StorageCleanReport> {
        let r = self.s().clean_storage()?;
        Ok(StorageCleanReport { files: r.files, bytes: r.bytes })
    }

    /// Paths of downloaded files kept on this device.
    pub fn cached_media(&self) -> R<Vec<String>> {
        Ok(self.s().cached_media()?.into_iter().map(|c| c.path).collect())
    }
}
