package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import uniffi.tree_ffi.BirthdayDate
import uniffi.tree_ffi.MemberAboutInfo
import uniffi.tree_ffi.MyProfileInfo
import uniffi.tree_ffi.PrivacyRuleInfo

/**
 * Wave B4: the account's profile (UserInfoActivity), privacy rules with
 * exceptions (PrivacySettingsActivity / PrivacyControlActivity), the default
 * auto-delete timer (AutoDeleteMessagesActivity) and recent searches
 * (DialogsSearchAdapter "Recent"). The engine keeps all of it
 * (`crates/tree-client/src/account.rs`).
 */
class AccountPrivacy internal constructor(private val model: AppModel) {
    data class Ui(
        val profile: MyProfileInfo? = null,
        /** Rule kind (`last_seen`, `photo`, ...) -> rule. */
        val rules: Map<String, PrivacyRuleInfo> = emptyMap(),
        /** Default auto-delete timer for new chats (seconds), null = off. */
        val defaultTtl: Long? = null,
        /** Chats opened from search, newest first. */
        val recent: List<String> = emptyList(),
    )

    private val _state = MutableStateFlow(Ui())
    val state: StateFlow<Ui> = _state.asStateFlow()

    suspend fun load() {
        val p = model.call { it.myProfile() }
        val rules = model.call { s -> (KINDS + HIDDEN_KINDS).associateWith { s.privacyRule(it) } } ?: emptyMap()
        val ttl = model.call { it.defaultTtl() }
        val recent = model.call { it.searchRecent() } ?: emptyList()
        _state.update { Ui(p, rules, ttl, recent) }
    }

    /** Saves the Edit Profile screen; the new name shows everywhere. */
    suspend fun saveProfile(first: String, last: String, bio: String, birthday: BirthdayDate?): Boolean {
        val ok = model.call { it.setMyProfile(first, last, bio, birthday) } != null
        if (ok) {
            val name = model.call { it.name() }
            if (name != null) model._state.update { it.copy(name = name) }
            load()
        }
        return ok
    }

    suspend fun setRule(kind: String, audience: String, always: List<String>, never: List<String>): Boolean {
        val r = model.call { it.setPrivacyRule(kind, audience, always, never) } ?: return false
        _state.update { it.copy(rules = it.rules + (kind to r)) }
        model.loadFeatures()
        return true
    }

    suspend fun setDefaultTtl(seconds: Long?): Boolean {
        val ok = model.call { it.setDefaultTtl(seconds?.takeIf { s -> s > 0 }) } != null
        if (ok) _state.update { it.copy(defaultTtl = seconds?.takeIf { s -> s > 0 }) }
        return ok
    }

    /** "Apply this setting for your existing chats": the timer (or off) in each chosen chat. */
    suspend fun applyTtlTo(chats: List<String>, seconds: Long?): Int {
        var n = 0
        for (c in chats) {
            val ok = if (seconds != null && seconds > 0) model.call { it.setChatFeature(c, "chat.disappearing", true, ttlOption(seconds)) } != null
            else model.call { it.setChatFeature(c, "chat.disappearing", false, null) } != null
            if (ok) n++
        }
        model.refresh()
        return n
    }

    /** A chat's own timer (AutoDeletePopupWrapper): seconds, or null to disable. */
    suspend fun setChatTtl(chat: String, seconds: Long?): Boolean = applyTtlTo(listOf(chat), seconds) == 1

    /** "Hide Read Time" of the last-seen rule. */
    suspend fun hideReadTime(): Boolean? = model.call { it.hideReadTime() }

    suspend fun setHideReadTime(on: Boolean): Boolean = model.call { it.setHideReadTime(on) } != null

    suspend fun memberAbout(group: String, member: String): MemberAboutInfo? = model.call { it.memberAbout(group, member) }

    suspend fun noteRecent(group: String) {
        model.call { it.noteSearchRecent(group) }
        _state.update { it.copy(recent = model.call { s -> s.searchRecent() } ?: it.recent) }
    }

    suspend fun clearRecent(group: String?) {
        model.call { it.clearSearchRecent(group) }
        _state.update { it.copy(recent = model.call { s -> s.searchRecent() } ?: emptyList()) }
    }

    /** Every chat's history on this device, newest first (search tabs Media, Links, Files, Music, Voice). */
    suspend fun allMessages(limit: Int = 500): List<uniffi.tree_ffi.Message> {
        val chats = model._state.value.chats.filter { it.status != "request" && it.status != "declined" }.map { it.id }
        return model.call { s -> chats.flatMap { g -> runCatching { s.history(g, limit.toUInt()) }.getOrDefault(emptyList()) } }
            ?.filter { !it.deleted }?.sortedByDescending { it.receivedAt } ?: emptyList()
    }

    companion object {
        /**
         * Which shared-media tab a message belongs in (SharedMediaLayout tabs,
         * 6836-6876; FiltersView.filters 75-81): media (photos and videos),
         * files, links, music, voice (voice and round video), gifs; null: none.
         */
        fun sharedKind(m: uniffi.tree_ffi.Message, file: uniffi.tree_ffi.Attachment? = m.file): String? {
            if (m.deleted) return null
            if (m.kind == "text") return if (LINK.containsMatchIn(m.text ?: "")) "links" else null
            if (m.kind != "file" || file == null) return null
            return when {
                file.gif -> "gifs"
                file.voice || file.videoNote -> "voice"
                file.mime.startsWith("image/") || file.mime.startsWith("video/") -> "media"
                file.mime.startsWith("audio/") -> "music"
                else -> "files"
            }
        }

        val LINK = Regex("https?://[^\\s]+")


        /** Rules the engine supports, in the reference's order (PrivacySettingsActivity.updateRows:751-769). */
        // PrivacySettingsActivity.java:755-756: Calls right after Forwarded Messages.
        val KINDS = listOf("last_seen", "photo", "forwards", "calls", "messages", "birthday", "bio", "invites")
        /** Loaded too, shown inside "Calls" (PrivacyControlActivity p2pRow). */
        val HIDDEN_KINDS = listOf("p2p")

        /** `chat.disappearing` option for a number of seconds (`1d`, `7d`, or seconds). */
        fun ttlOption(seconds: Long): String = if (seconds % 86400 == 0L) "${seconds / 86400}d" else "$seconds"

        /** Seconds in a `chat.disappearing` option (`90`, `30m`, `1h`, `1d`, `2w`). */
        fun optionSeconds(o: String?): Long? {
            val s = o?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val unit = s.last()
            val num = (if (unit.isLetter()) s.dropLast(1) else s).toLongOrNull() ?: return null
            return num * when (unit) { 'm' -> 60L; 'h' -> 3600L; 'd' -> 86400L; 'w' -> 604800L; else -> 1L }
        }

        /** Reference timer choices (AutoDeleteMessagesActivity.java:42-44: 1 day, 1 week, 31 days). */
        const val DAY = 86400L
        const val WEEK = 7 * 86400L
        const val MONTH = 31 * 86400L

        /** The custom picker's values (AlertsCreator.createAutoDeleteDatePickerDialog, 5933-5951), seconds; 0 = never. */
        val CUSTOM = listOf(0L, 1, 2, 3, 4, 5, 6, 7, 14, 21, 31, 62, 93, 124, 155, 186, 365).map { it * DAY }

        private fun plural(n: Long, ko: String, one: String, other: String) =
            if (Strings.lang == Lang.KO) "$n$ko" else "$n ${if (n == 1L) one else other}"

        /** LocaleController.formatTTLString (1726-1747). */
        fun ttlLabel(seconds: Long): String = when {
            seconds < 60 -> plural(seconds, "초", "second", "seconds")
            seconds < 3600 -> plural(seconds / 60, "분", "minute", "minutes")
            seconds < DAY -> plural(seconds / 3600, "시간", "hour", "hours")
            seconds < WEEK -> plural(seconds / DAY, "일", "day", "days")
            seconds < 31 * DAY -> {
                val days = seconds / DAY
                if (days % 7 == 0L) plural(days / 7, "주", "week", "weeks")
                else plural(days / 7, "주", "week", "weeks") + " " + plural(days % 7, "일", "day", "days")
            }
            seconds >= 365 * DAY && seconds % (365 * DAY) == 0L -> plural(seconds / (365 * DAY), "년", "year", "years")
            else -> plural(seconds / (30 * DAY), "개월", "month", "months")
        }

        /** Picker labels (AlertsCreator 5974-5983): Never, n days / weeks / months / years. */
        fun pickerLabel(seconds: Long): String = when {
            seconds == 0L -> if (Strings.lang == Lang.KO) "안 함" else "Never"
            seconds < WEEK -> plural(seconds / DAY, "일", "day", "days")
            seconds < 31 * DAY -> plural(seconds / WEEK, "주", "week", "weeks")
            seconds < 365 * DAY -> plural(seconds / (31 * DAY), "개월", "month", "months")
            else -> plural(seconds / (365 * DAY), "년", "year", "years")
        }

        /**
         * A rule's value on the privacy screen (PrivacySettingsActivity.formatRulesString, 880-1010):
         * Everybody (-n), My Contacts (-n, +m), Nobody (+m).
         */
        fun ruleLabel(r: PrivacyRuleInfo?): String {
            if (r == null) return ""
            val plus = r.always.size
            val minus = r.never.size
            val ko = Strings.lang == Lang.KO
            return when (r.audience) {
                "everybody" -> (if (ko) "모든 사람" else "Everybody") + if (minus > 0) " (-$minus)" else ""
                "contacts" -> (if (ko) "내 연락처" else "My Contacts") + when {
                    plus > 0 && minus > 0 -> " (-$minus, +$plus)"
                    minus > 0 -> " (-$minus)"
                    plus > 0 -> " (+$plus)"
                    else -> ""
                }
                else -> (if (ko) "아무도" else "Nobody") + if (plus > 0) " (+$plus)" else ""
            }
        }

        private val MONTHS_EN = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        fun monthName(m: Int): String = if (Strings.lang == Lang.KO) "${m}월" else MONTHS_EN[(m - 1).coerceIn(0, 11)]

        /** UserInfoActivity.birthdayString (453-468): with a year "Mar 5, 1990", without "Mar 5". */
        fun birthdayLabel(b: BirthdayDate?): String {
            if (b == null) return "—"
            val ko = Strings.lang == Lang.KO
            val m = b.month.toInt()
            val d = b.day.toInt()
            return if (ko) listOfNotNull(b.year?.let { "${it}년" }, "${m}월 ${d}일").joinToString(" ")
            else MONTHS_EN[(m - 1).coerceIn(0, 11)].take(3) + " $d" + (b.year?.let { ", $it" } ?: "")
        }

        /** Days in a month; without a year February has 29 (the picker uses a leap year). */
        fun daysIn(month: Int, year: Int?): Int = when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            else -> if (year == null || (year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
        }
    }
}
