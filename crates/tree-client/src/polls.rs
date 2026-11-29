//! Polls (`chat.polls`, APP_PROTOCOL.md 1 `poll`, `vote`, `poll_close`).
//!
//! A poll is a chat message (kind `poll` in the history, franked like a
//! text so it can be reported). Votes are MLS application messages; every
//! device counts them itself from what it received:
//!
//! * one vote state per person: the latest `vote` of a member replaces its
//!   earlier one, an empty one takes it back, and the devices of one
//!   account count once (F-030): a vote from a device this device knows
//!   as the same account (its own linked devices, or devices pinned for a
//!   contact) replaces that account's earlier vote from another device.
//!   Devices this device cannot tie to an account (strangers, devices only
//!   a roster claimed) count each on their own, so counts can differ
//!   between devices that know different accounts;
//! * a vote must fit the poll (option indexes in range, no repeats, at most
//!   one unless the poll allows several) and arrive before the poll closed
//!   on this device; anything else is dropped;
//! * only the poll's creator closes it; a close time is a duration from
//!   when each device received the poll (its own clock);
//! * `chat.polls` released: polls, votes and closes are refused when sent
//!   and dropped when received.
//!
//! **Anonymous polls, honestly.** `anon` only means the apps do not show
//! who voted for what. Every vote is still an MLS message authenticated as
//! its sender and delivered to every member's device, so each device knows
//! who voted for what (and a modified app can show it). Only members see
//! votes; the server sees ciphertext as for any message. A truly anonymous
//! poll needs a different cryptographic protocol, which Tree does not have.

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};
use tree_core::MemberId;

use crate::messages::{new_id, now};
use crate::payload::{PollDef, Payload};
use crate::{Error, Event, GroupStatus, Session};

pub const MAX_QUESTION: usize = 300;
pub const MAX_OPTION: usize = 100;
pub const MIN_OPTIONS: usize = 2;
pub const MAX_OPTIONS: usize = 10;
/// Longest close time: 30 days.
pub const MAX_CLOSE_IN: i64 = 30 * 86400;

/// How a poll is made.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct PollOptions {
    /// Several options may be chosen.
    pub multi: bool,
    /// Apps do not show who voted (see the module notes for what this
    /// does not hide).
    pub anonymous: bool,
    /// Closes this many seconds after arrival (1 s to 30 days).
    pub close_in: Option<i64>,
    /// Quiz: the right answer's index; one answer each, final.
    pub correct: Option<u32>,
    /// Quiz: an explanation shown after answering.
    pub explanation: Option<String>,
    /// Results hidden until the poll closes (reference "Hide Results").
    pub hide_results: bool,
    /// Votes cannot be changed (reference "Allow Revoting" off; always so for quizzes).
    pub no_revote: bool,
    /// Options in a random order for each voter.
    pub shuffle: bool,
    /// Members may add options (not with quizzes or anonymous polls).
    pub add_options: bool,
}

pub const MAX_EXPLANATION: usize = 200;

/// What the history keeps with a poll message.
#[derive(Serialize, Deserialize)]
struct StoredPoll {
    def: PollDef,
    #[serde(default)]
    closes_at: Option<i64>,
}

/// Votes and state of one poll on this device.
#[derive(Default, Serialize, Deserialize)]
struct Votes {
    /// Member id (hex) -> chosen options.
    votes: BTreeMap<String, Vec<u32>>,
    #[serde(default)]
    closed: bool,
    /// Options members added: text and who (member hex).
    #[serde(default)]
    added: Vec<(String, String)>,
}

/// A poll as the apps show it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PollView {
    pub id: String,
    pub creator: MemberId,
    pub question: String,
    pub options: Vec<String>,
    pub multi: bool,
    pub anonymous: bool,
    /// Closed by its creator or past its close time.
    pub closed: bool,
    pub closes_at: Option<i64>,
    /// Votes per option.
    pub counts: Vec<u32>,
    /// Members who voted.
    pub voters: u32,
    /// This device's own choices.
    pub mine: Vec<u32>,
    /// Who chose each option (member ids); empty for anonymous polls.
    pub voters_by_option: Vec<Vec<MemberId>>,
    /// Quiz: the right answer, once this device answered or the quiz closed.
    pub correct: Option<u32>,
    pub explanation: Option<String>,
    /// A quiz (one final answer).
    pub quiz: bool,
    /// Results are hidden now (counts are zero here until it closes).
    pub results_hidden: bool,
    /// Votes cannot be changed once given.
    pub no_revote: bool,
    /// Indexes of `options` in the order to show them here (shuffled per voter, or as made).
    pub order: Vec<u32>,
    /// Who added each option; `None` for the creator's own.
    pub added_by: Vec<Option<MemberId>>,
    /// This device may add an option now.
    pub may_add: bool,
}

fn votes_key(gid: &[u8], id: &str) -> String {
    format!("poll/{}/{id}", hex::encode(gid))
}

/// A poll definition within the limits.
fn valid_def(d: &PollDef) -> bool {
    let n = |s: &str| s.chars().count();
    !d.q.trim().is_empty()
        && n(&d.q) <= MAX_QUESTION
        && (MIN_OPTIONS..=MAX_OPTIONS).contains(&d.opts.len())
        && d.opts.iter().all(|o| !o.trim().is_empty() && n(o) <= MAX_OPTION)
        && d.close_in.is_none_or(|c| (1..=MAX_CLOSE_IN).contains(&c))
        && d.correct.is_none_or(|c| (c as usize) < d.opts.len() && !d.multi)
        && d.expl.as_ref().is_none_or(|e| d.correct.is_some() && n(e) <= MAX_EXPLANATION)
        && !(d.addopt && (d.correct.is_some() || d.anon))
        && !d.id.is_empty()
        && d.id.len() <= 64
}

/// A vote that fits the poll: indexes in range, no repeats, one unless
/// the poll allows several (empty = take the vote back).
fn valid_vote(def: &PollDef, options: usize, choices: &[u32]) -> bool {
    let mut c = choices.to_vec();
    c.sort_unstable();
    c.dedup();
    c.len() == choices.len() && choices.iter().all(|&i| (i as usize) < options) && (def.multi || choices.len() <= 1)
}

/// Votes are final: quizzes, and polls made without revoting.
fn final_votes(def: &PollDef) -> bool {
    def.correct.is_some() || def.norevote
}

/// A stable random order of `n` options for one voter (hash of voter and poll).
fn shuffled(n: usize, voter: &str, poll: &str) -> Vec<u32> {
    use sha2::{Digest, Sha256};
    let mut idx: Vec<u32> = (0..n as u32).collect();
    idx.sort_by_key(|i| Sha256::digest(format!("{voter}/{poll}/{i}").as_bytes()).to_vec());
    idx
}

impl Session {
    fn stored_poll(&self, gid: &[u8], id: &str) -> Result<Option<(String, StoredPoll)>, Error> {
        let Some(m) = self.client.message(gid, id)? else { return Ok(None) };
        if m.kind != "poll" || m.deleted {
            return Ok(None);
        }
        Ok(m.data.as_deref().and_then(|d| serde_json::from_slice(d).ok()).map(|p| (m.sender, p)))
    }

    fn votes(&self, gid: &[u8], id: &str) -> Result<Votes, Error> {
        Ok(self.client.app_data(&votes_key(gid, id))?.and_then(|v| serde_json::from_slice(&v).ok()).unwrap_or_default())
    }

    fn save_votes(&self, gid: &[u8], id: &str, v: &Votes) -> Result<(), Error> {
        Ok(self.client.set_app_data(&votes_key(gid, id), Some(&serde_json::to_vec(v).expect("JSON")))?)
    }

    fn poll_closed(&self, gid: &[u8], id: &str, p: &StoredPoll) -> Result<bool, Error> {
        Ok(self.votes(gid, id)?.closed || p.closes_at.is_some_and(|t| t <= now()))
    }

    fn polls_on(&mut self, gid: &[u8]) -> Result<(), Error> {
        if self.chat_on(gid, "chat.polls")? {
            Ok(())
        } else {
            Err(Error::Feature("LOCKED_BY_CHAT".into()))
        }
    }

    /// Starts a poll (`chat.polls`); returns its message id.
    pub fn create_poll(&mut self, gid: &[u8], question: &str, options: &[String], o: &PollOptions) -> Result<String, Error> {
        self.polls_on(gid)?;
        let def = PollDef {
            id: new_id(),
            q: question.trim().to_string(),
            opts: options.iter().map(|s| s.trim().to_string()).collect(),
            multi: o.multi,
            anon: o.anonymous,
            close_in: o.close_in,
            correct: o.correct,
            expl: o.explanation.clone().filter(|e| !e.trim().is_empty()),
            hide: o.hide_results,
            norevote: o.no_revote && o.correct.is_none(),
            shuffle: o.shuffle,
            addopt: o.add_options, bx: None };
        if !valid_def(&def) {
            return Err(Error::Usage(format!(
                "a poll has a question (at most {MAX_QUESTION} characters), {MIN_OPTIONS} to {MAX_OPTIONS} options (at most {MAX_OPTION} each) and closes within 30 days"
            )));
        }
        let me = self.member_id();
        let id = def.id.clone();
        let stored = StoredPoll { closes_at: def.close_in.map(|c| now() + c), def: def.clone() };
        let data = serde_json::to_vec(&stored).expect("JSON");
        let q = def.q.clone();
        self.queue_payload(gid, &Payload::Poll(def), Some(&id), |s| {
            s.store(gid, &id, &me, "poll", Some(q), Some(data), None).map(|_| ())
        })?;
        Ok(id)
    }

    /// Votes in a poll (replaces this member's earlier vote); empty
    /// `choices` takes the vote back.
    pub fn vote(&mut self, gid: &[u8], poll: &str, choices: &[u32]) -> Result<(), Error> {
        self.polls_on(gid)?;
        let (_, p) = self.stored_poll(gid, poll)?.ok_or_else(|| Error::Usage("no such poll".into()))?;
        if self.poll_closed(gid, poll, &p)? {
            return Err(Error::Usage("the poll is closed".into()));
        }
        let v = self.votes(gid, poll)?;
        if !valid_vote(&p.def, p.def.opts.len() + v.added.len(), choices) {
            return Err(Error::Usage("that vote does not fit the poll".into()));
        }
        // A quiz answer, or any vote in a poll without revoting, is final.
        if final_votes(&p.def) && v.votes.contains_key(&self.member_id().to_hex()) {
            return Err(Error::Usage("a vote in this poll cannot be changed".into()));
        }
        let me = self.member_id().to_hex();
        let choices = choices.to_vec();
        self.queue_payload(gid, &Payload::Vote { id: poll.into(), choices: choices.clone() }, None, |s| {
            s.record_vote(gid, poll, &me, choices)
        })?;
        Ok(())
    }

    /// Adds an option (polls that allow it; 1 to 100 characters, 10 options in all).
    pub fn add_poll_option(&mut self, gid: &[u8], poll: &str, option: &str) -> Result<(), Error> {
        self.polls_on(gid)?;
        let (_, p) = self.stored_poll(gid, poll)?.ok_or_else(|| Error::Usage("no such poll".into()))?;
        let opt = option.trim().to_string();
        if let Some(why) = self.option_refused(gid, poll, &p, &opt)? {
            return Err(Error::Usage(why.into()));
        }
        let me = self.member_id().to_hex();
        let o2 = opt.clone();
        self.queue_payload(gid, &Payload::PollOption { id: poll.into(), opt }, None, |s| s.record_option(gid, poll, o2, &me))?;
        Ok(())
    }

    fn option_refused(&self, gid: &[u8], poll: &str, p: &StoredPoll, opt: &str) -> Result<Option<&'static str>, Error> {
        let v = self.votes(gid, poll)?;
        Ok(if !p.def.addopt {
            Some("this poll does not take new options")
        } else if self.poll_closed(gid, poll, p)? {
            Some("the poll is closed")
        } else if opt.trim().is_empty() || opt.chars().count() > MAX_OPTION {
            Some("an option is 1 to 100 characters")
        } else if p.def.opts.len() + v.added.len() >= MAX_OPTIONS {
            Some("the poll has the most options it can")
        } else if p.def.opts.iter().chain(v.added.iter().map(|a| &a.0)).any(|o| o.trim() == opt.trim()) {
            Some("the poll has that option already")
        } else {
            None
        })
    }

    fn record_option(&self, gid: &[u8], poll: &str, opt: String, by: &str) -> Result<(), Error> {
        let mut v = self.votes(gid, poll)?;
        v.added.push((opt, by.to_string()));
        self.save_votes(gid, poll, &v)
    }

    pub(crate) fn on_poll_option(&mut self, gid: &[u8], from: MemberId, id: String, opt: String, events: &mut Vec<Event>) -> Result<(), Error> {
        let why = if !self.chat_on(gid, "chat.polls")? {
            Some("polls are released in this group (chat.polls)")
        } else {
            match self.stored_poll(gid, &id)? {
                None => Some("option for an unknown poll"),
                Some((_, p)) => self.option_refused(gid, &id, &p, &opt)?,
            }
        };
        if let Some(why) = why {
            events.push(Event::Dropped { reason: why.into() });
            return Ok(());
        }
        self.record_option(gid, &id, opt.trim().to_string(), &from.to_hex())?;
        events.push(Event::PollUpdated { group: gid.to_vec(), id });
        Ok(())
    }

    /// Takes this member's vote back.
    pub fn retract_vote(&mut self, gid: &[u8], poll: &str) -> Result<(), Error> {
        self.vote(gid, poll, &[])
    }

    /// The creator closes the poll for everyone.
    pub fn close_poll(&mut self, gid: &[u8], poll: &str) -> Result<(), Error> {
        self.polls_on(gid)?;
        let (creator, _) = self.stored_poll(gid, poll)?.ok_or_else(|| Error::Usage("no such poll".into()))?;
        if creator != self.member_id().to_hex() {
            return Err(Error::Usage("only the poll's creator closes it".into()));
        }
        self.queue_payload(gid, &Payload::PollClose { id: poll.into() }, None, |s| s.mark_closed(gid, poll))?;
        Ok(())
    }

    /// Who a vote counts for: the account, if this device ties the member
    /// to one it trusts (`own/members`, or pinned for a contact; never a
    /// roster label alone), otherwise the member (device) itself.
    fn voter_key(&self, gid: &[u8], member: &str) -> Result<String, Error> {
        let Some(m) = MemberId::from_hex(member) else { return Ok(format!("device:{member}")) };
        Ok(match self.vouched_account(gid, &m)? {
            Some(a) => format!("account:{a}"),
            None => format!("device:{member}"),
        })
    }

    fn record_vote(&self, gid: &[u8], poll: &str, member: &str, choices: Vec<u32>) -> Result<(), Error> {
        let mut v = self.votes(gid, poll)?;
        // The newest vote of an account replaces its other devices' votes.
        let key = self.voter_key(gid, member)?;
        let others: Vec<String> = v.votes.keys().filter(|m| *m != member).cloned().collect();
        for m in others {
            if self.voter_key(gid, &m)? == key {
                v.votes.remove(&m);
            }
        }
        if choices.is_empty() {
            v.votes.remove(member);
        } else {
            v.votes.insert(member.to_string(), choices);
        }
        self.save_votes(gid, poll, &v)
    }

    fn mark_closed(&self, gid: &[u8], poll: &str) -> Result<(), Error> {
        let mut v = self.votes(gid, poll)?;
        v.closed = true;
        self.save_votes(gid, poll, &v)
    }

    /// A poll with its tally as counted on this device, or `None` if this
    /// device does not have it (any more).
    pub fn poll(&mut self, gid: &[u8], poll: &str) -> Result<Option<PollView>, Error> {
        let Some((creator, p)) = self.stored_poll(gid, poll)? else { return Ok(None) };
        let closed = self.poll_closed(gid, poll, &p)?;
        let v = self.votes(gid, poll)?;
        let current: Vec<String> = self.group(gid)?.members().iter().map(MemberId::to_hex).collect();
        let me = self.member_id().to_hex();
        let mut options = p.def.opts.clone();
        options.extend(v.added.iter().map(|a| a.0.clone()));
        let n = options.len();
        let mut counts = vec![0u32; n];
        let mut by: Vec<Vec<MemberId>> = vec![vec![]; n];
        let mut voters = 0;
        let mut counted = std::collections::HashSet::new();
        // This device's own vote first, then one vote per account (F-030).
        let mut order: Vec<(&String, &Vec<u32>)> = v.votes.iter().collect();
        order.sort_by_key(|(m, _)| **m != me);
        for (m, c) in order {
            // A member who left no longer counts (as on every device).
            if !current.contains(m) && *m != me {
                continue;
            }
            if !counted.insert(self.voter_key(gid, m)?) {
                continue;
            }
            voters += 1;
            for &i in c {
                if let Some(x) = counts.get_mut(i as usize) {
                    *x += 1;
                    if let (false, Some(id)) = (p.def.anon, MemberId::from_hex(m)) {
                        by[i as usize].push(id);
                    }
                }
            }
        }
        if p.def.anon {
            by = vec![vec![]; n];
        }
        let answered = v.votes.contains_key(&me);
        let hidden = p.def.hide && !closed && creator != me;
        if hidden {
            counts = vec![0; n];
            by = vec![vec![]; n];
        }
        Ok(Some(PollView {
            id: poll.to_string(),
            creator: MemberId::from_hex(&creator).ok_or_else(|| Error::Protocol("damaged poll".into()))?,
            question: p.def.q.clone(),
            order: if p.def.shuffle { shuffled(n, &me, poll) } else { (0..n as u32).collect() },
            added_by: std::iter::repeat_n(None, p.def.opts.len()).chain(v.added.iter().map(|a| MemberId::from_hex(&a.1))).collect(),
            may_add: p.def.addopt && !closed && n < MAX_OPTIONS,
            no_revote: final_votes(&p.def),
            options,
            multi: p.def.multi,
            anonymous: p.def.anon,
            closed,
            closes_at: p.closes_at,
            counts,
            voters,
            mine: v.votes.get(&me).cloned().unwrap_or_default(),
            voters_by_option: by,
            // Its creator set the answer and always sees it.
            correct: p.def.correct.filter(|_| answered || closed || creator == me),
            explanation: p.def.expl.clone().filter(|_| answered || closed || creator == me),
            quiz: p.def.correct.is_some(),
            results_hidden: hidden,
        }))
    }

    pub(crate) fn on_poll(
        &mut self,
        gid: &[u8],
        from: MemberId,
        def: PollDef,
        franking: Option<Vec<u8>>,
        events: &mut Vec<Event>,
    ) -> Result<(), Error> {
        if !self.chat_on(gid, "chat.polls")? {
            events.push(Event::Dropped { reason: "polls are released in this group (chat.polls)".into() });
            return Ok(());
        }
        if !valid_def(&def) {
            events.push(Event::Dropped { reason: "malformed poll".into() });
            return Ok(());
        }
        let id = def.id.clone();
        let q = def.q.clone();
        let stored = StoredPoll { closes_at: def.close_in.map(|c| now() + c), def };
        if !self.store(gid, &id, &from, "poll", Some(q.clone()), Some(serde_json::to_vec(&stored).expect("JSON")), franking)? {
            events.push(Event::Dropped { reason: "duplicate message id".into() });
            return Ok(());
        }
        self.on_new_message(gid, false)?;
        let request = matches!(self.group_status(gid)?, GroupStatus::Request { .. });
        let name = self.names(gid)?.get(&from.to_hex()).cloned();
        events.push(Event::Poll { group: gid.to_vec(), id, from, name, question: q, request });
        Ok(())
    }

    pub(crate) fn on_vote(&mut self, gid: &[u8], from: MemberId, id: String, choices: Vec<u32>, events: &mut Vec<Event>) -> Result<(), Error> {
        let why = if !self.chat_on(gid, "chat.polls")? {
            Some("polls are released in this group (chat.polls)")
        } else {
            match self.stored_poll(gid, &id)? {
                None => Some("vote in an unknown poll"),
                Some((_, p)) if self.poll_closed(gid, &id, &p)? => Some("vote after the poll closed"),
                Some((_, p)) if !valid_vote(&p.def, p.def.opts.len() + self.votes(gid, &id)?.added.len(), &choices) => Some("vote does not fit the poll"),
                Some((_, p)) if final_votes(&p.def) && self.votes(gid, &id)?.votes.contains_key(&from.to_hex()) => Some("a vote in this poll cannot be changed"),
                Some(_) => None,
            }
        };
        if let Some(why) = why {
            events.push(Event::Dropped { reason: why.into() });
            return Ok(());
        }
        self.record_vote(gid, &id, &from.to_hex(), choices)?;
        events.push(Event::PollUpdated { group: gid.to_vec(), id });
        Ok(())
    }

    pub(crate) fn on_poll_close(&mut self, gid: &[u8], from: MemberId, id: String, events: &mut Vec<Event>) -> Result<(), Error> {
        let why = if !self.chat_on(gid, "chat.polls")? {
            Some("polls are released in this group (chat.polls)")
        } else {
            match self.stored_poll(gid, &id)? {
                None => Some("close of an unknown poll"),
                Some((creator, _)) if creator != from.to_hex() => Some("only the poll's creator closes it"),
                Some(_) => None,
            }
        };
        if let Some(why) = why {
            events.push(Event::Dropped { reason: why.into() });
            return Ok(());
        }
        self.mark_closed(gid, &id)?;
        events.push(Event::PollUpdated { group: gid.to_vec(), id });
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn def(multi: bool) -> PollDef {
        PollDef { id: "01".into(), q: "Where?".into(), opts: vec!["a".into(), "b".into(), "c".into()], multi, anon: false, close_in: None, correct: None, expl: None, hide: false, norevote: false, shuffle: false, addopt: false, bx: None }
    }

    #[test]
    fn limits() {
        assert!(valid_def(&def(false)));
        let mut d = def(false);
        d.opts.truncate(1);
        assert!(!valid_def(&d), "two options at least");
        d.opts = (0..11).map(|i| i.to_string()).collect();
        assert!(!valid_def(&d), "ten at most");
        let mut d = def(false);
        d.q = "x".repeat(MAX_QUESTION + 1);
        assert!(!valid_def(&d));
        let mut d = def(false);
        d.opts[1] = " ".into();
        assert!(!valid_def(&d), "no empty option");
        let mut d = def(false);
        d.close_in = Some(0);
        assert!(!valid_def(&d));
        d.close_in = Some(MAX_CLOSE_IN);
        assert!(valid_def(&d));
    }

    #[test]
    fn votes_fit_the_poll() {
        assert!(valid_vote(&def(false), 3, &[]));
        assert!(valid_vote(&def(false), 3, &[2]));
        assert!(!valid_vote(&def(false), 3, &[0, 1]), "single choice");
        assert!(valid_vote(&def(true), 3, &[0, 2]));
        assert!(!valid_vote(&def(true), 3, &[1, 1]), "no repeats");
        assert!(!valid_vote(&def(true), 3, &[3]), "in range");
    }
}
