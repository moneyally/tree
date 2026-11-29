package app.tree.shared

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * Who a notification belongs to while several accounts are open (set by
 * [Accounts] on each model). Reference: NotificationsController.java:4341-4345
 * (the account's first name before the summary when more than one account is
 * activated) and :385/:1793 (`SharedConfig.showNotificationsForAllAccounts`:
 * off, only the selected account notifies).
 */
interface AccountContext {
    /** The account the screens show now. */
    val isActive: Boolean
    /** The account's name for its notifications; null while it is the only account. */
    val label: String?
    /** This account's own Notifications and Sounds settings (`<its profile>.notify`). */
    val notifyPrefs: NotifyPrefs
    /** "All Accounts" (NotificationsSettingsActivity.java:745-751). */
    val notifyWhenInactive: Boolean
}

/**
 * Several accounts on one device (reference UserConfig.java:28-29: 3 accounts,
 * 4 with Premium on any of them, `hasPremiumOnAccounts`).
 *
 * Every account is its own encrypted profile (`profile.db`, `profile-2.db` …,
 * SQLCipher + Argon2id), opened by its own [AppModel] with its own session,
 * receiving loop and per-profile device files (`<profile>.look`, `.notify`,
 * `.data`, `.autolock`). Nothing of one account is in another's database, model
 * state or screens: switching gives the screens the other model and a fresh
 * screen stack. The index file `accounts` holds only slot numbers, login times,
 * the selected slot and "All Accounts" (no names, no ids: those stay inside the
 * encrypted profiles).
 *
 * Unlocking: the passphrase that opened one profile is tried once on the
 * others (kept nowhere); profiles with another passphrase stay locked and show
 * as such in the switcher until opened with theirs.
 */
class Accounts(
    parent: CoroutineScope,
    val dir: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Wires a new model to the platform (notifier, download folder...). */
    private val setup: (AppModel) -> Unit = {},
) {
    companion object {
        /** UserConfig.MAX_ACCOUNT_DEFAULT_COUNT (UserConfig.java:28). */
        const val MAX_DEFAULT = 3
        /** UserConfig.MAX_ACCOUNT_COUNT (UserConfig.java:29), with Premium. */
        const val MAX = 4
        const val INDEX = "accounts"

        fun fileName(slot: Int) = if (slot == 0) "profile.db" else "profile-${slot + 1}.db"
    }

    /** One account in the switcher. `name`/`account` are null while its profile is locked. */
    data class Row(val slot: Int, val path: String, val name: String?, val account: String?, val unlocked: Boolean, val unread: Int, val active: Boolean, val premium: Boolean)

    data class Ui(
        val active: Int = 0,
        val rows: List<Row> = emptyList(),
        /** A slot being signed up / linked into ("Add Account", LoginActivity(availableAccount)). */
        val adding: Int? = null,
        /** The slot the app came from while adding (back returns to it). */
        val addingFrom: Int? = null,
        val allAccounts: Boolean = true,
    ) {
        /** UserConfig.getActivatedAccountsCount(). */
        val count: Int get() = rows.size
    }

    /** Everything the accounts run (receiving loops, the switcher's watchers) ends with [close]. */
    private val scope = CoroutineScope(parent.coroutineContext + kotlinx.coroutines.SupervisorJob(parent.coroutineContext[kotlinx.coroutines.Job]))
    private val models = mutableMapOf<Int, AppModel>()
    private val loginTimes = mutableMapOf<Int, Long>()
    private var selected = 0
    private var allAccounts = true

    private val _active: MutableStateFlow<AppModel>
    /** The model the screens show. */
    val active: StateFlow<AppModel>

    private val _state = MutableStateFlow(Ui())
    val state: StateFlow<Ui> = _state.asStateFlow()

    init {
        dir.mkdirs()
        readIndex()
        // Profiles made before several accounts existed: slot 0 with no index entry.
        for (s in 0 until MAX) if (File(dir, fileName(s)).exists() && s !in loginTimes) loginTimes[s] = File(dir, fileName(s)).lastModified()
        if (selected !in loginTimes) selected = loginTimes.keys.minOrNull() ?: 0
        _active = MutableStateFlow(modelOf(selected))
        active = _active.asStateFlow()
        publish()
    }

    fun pathOf(slot: Int): String = File(dir, fileName(slot)).path

    /** The slot of a model this manager made (null: not one of ours). */
    fun slotOf(model: AppModel): Int? = models.entries.firstOrNull { it.value === model }?.key

    fun model(slot: Int): AppModel? = models[slot]

    private fun modelOf(slot: Int): AppModel = models.getOrPut(slot) {
        AppModel(scope, io).also { m ->
            setup(m)
            m.accountContext = context(slot, m)
            m.onClosed = { why -> scope.launch { closed(slot, why) } }
            // Names, unread counts and premium of every open account for the switcher.
            scope.launch { m.state.collect { publish() } }
        }
    }

    private fun context(slot: Int, m: AppModel) = object : AccountContext {
        override val isActive get() = _active.value === m
        override val label get() = if (_state.value.rows.count { it.unlocked } > 1) m.state.value.name.takeIf { it.isNotBlank() }?.substringBefore(' ') else null
        override val notifyPrefs get() = if (isActive) Notifies.state.value else Notifies.read(pathOf(slot))
        override val notifyWhenInactive get() = allAccounts
    }

    /** Free slots that may be used now (UserInfoActivity.java:474-486). */
    fun freeSlot(): Int? {
        val premium = _state.value.rows.any { it.premium }
        val used = loginTimes.keys + listOfNotNull(_state.value.adding)
        var free = (0 until MAX).count { it !in used }
        if (!premium) free -= MAX - MAX_DEFAULT
        // The reference takes a free account number; ours is the lowest free profile file.
        return if (free > 0) (0 until MAX).firstOrNull { it !in used && !File(dir, fileName(it)).exists() } else null
    }

    /** UserConfig.getActivatedAccountsCount() < MAX_ACCOUNT_COUNT: the "Add Account" row shows. */
    val canShowAdd: Boolean get() = loginTimes.size < MAX

    /** "Add Account": a new slot, shown as the sign-up / link screens. Null: the limit (LimitReachedBottomSheet TYPE_ACCOUNTS). */
    fun startAdding(): Int? {
        val slot = freeSlot() ?: return null
        val from = selected
        val m = modelOf(slot)
        _state.update { it.copy(adding = slot, addingFrom = from) }
        if (_active.value !== m) { _active.value.foreground = false; _active.value = m }
        return slot
    }

    /** Back from the add-account screens before the new account exists. */
    fun cancelAdding() {
        val st = _state.value
        val slot = st.adding ?: return
        if (models[slot]?.state?.value?.signedIn == true) { finishAdding(); return }
        models.remove(slot)
        _state.update { it.copy(adding = null, addingFrom = null) }
        (st.addingFrom ?: selected).let { back -> _active.value = modelOf(back); selected = back }
        publish()
    }

    /** The new account signed in: it becomes the selected one (LoginActivity → switchToAccount). */
    private fun finishAdding() {
        val slot = _state.value.adding ?: return
        loginTimes[slot] = System.currentTimeMillis()
        selected = slot
        _state.update { it.copy(adding = null, addingFrom = null) }
        writeIndex()
        publish()
    }

    /** LaunchActivity.switchToAccount: the screens show [slot]'s model. */
    fun switchTo(slot: Int) {
        if (slot !in loginTimes || slot == selected && _active.value === models[slot]) return
        _active.value.foreground = false
        selected = slot
        _active.value = modelOf(slot)
        writeIndex()
        publish()
    }

    /**
     * A profile opened with [passphrase]: the same passphrase is tried once
     * on every other locked profile; those that open start receiving in the
     * background. Returns how many more opened.
     */
    suspend fun unlockOthers(passphrase: String): Int {
        var n = 0
        for (slot in loginTimes.keys.sorted()) {
            val m = modelOf(slot)
            if (m.session != null || m === _active.value) continue
            if (m.openQuietly(pathOf(slot), passphrase)) { m.foreground = false; m.startSyncLoop(); n++ }
        }
        publish()
        return n
    }

    /** Opens one locked account with its own passphrase (from the switcher). */
    suspend fun unlock(slot: Int, passphrase: String): Boolean {
        val m = modelOf(slot)
        if (m.session != null) return true
        val ok = m.openProfile(pathOf(slot), passphrase)
        if (ok) { if (m !== _active.value) m.foreground = false; m.startSyncLoop() }
        publish()
        return ok
    }

    fun setAllAccounts(on: Boolean) {
        allAccounts = on
        writeIndex()
        publish()
    }

    /**
     * A model closed its profile. App lock: every account locks (the
     * reference passcode locks the whole app). Log out: the next open account
     * is shown (LogoutActivity → switchToAccount). Deleted: its slot is free.
     */
    private suspend fun closed(slot: Int, why: String) {
        when (why) {
            "lock" -> for ((s, m) in models.toMap()) if (s != slot) m.closeQuietly()
            "logout", "delete" -> {
                if (why == "delete") { loginTimes.remove(slot); models.remove(slot) }
                val next = loginTimes.keys.filter { it != slot }.sortedBy { loginTimes[it] }.firstOrNull { models[it]?.session != null }
                if (next != null) { selected = next; _active.value = modelOf(next) }
                else if (why == "delete") { selected = loginTimes.keys.minOrNull() ?: 0; _active.value = modelOf(selected) }
                writeIndex()
            }
        }
        publish()
    }

    /** Stops every account's loops (the app quits; tests). */
    fun close() {
        models.values.forEach { it.stop() }
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    private fun publish() {
        val rows = loginTimes.keys.sortedBy { loginTimes[it] }.map { s ->
            val m = models[s]
            val st = m?.state?.value
            val open = st?.signedIn == true
            Row(
                s, pathOf(s), st?.name?.takeIf { open }, st?.account?.takeIf { open }, open,
                if (open) st!!.chats.count { (it.unread > 0 || it.markedUnread) && !it.muted && !it.archived } else 0,
                s == selected && _state.value.adding == null, st?.premium?.active == true,
            )
        }
        // A model signed in to a new profile (first run, or "Add Account"): it is an account now.
        val fresh = models.entries.firstOrNull { (s, m) -> s !in loginTimes && m.state.value.signedIn }?.key
        if (fresh != null) {
            if (fresh == _state.value.adding) finishAdding()
            else { loginTimes[fresh] = System.currentTimeMillis(); writeIndex(); publish() }
            return
        }
        _state.update { it.copy(active = selected, rows = rows, allAccounts = allAccounts) }
    }

    private fun readIndex() {
        val f = File(dir, INDEX)
        if (!f.exists()) return
        runCatching {
            f.readLines().forEach { line ->
                val (k, v) = line.split('=', limit = 2).takeIf { it.size == 2 } ?: return@forEach
                when {
                    k == "active" -> selected = v.toIntOrNull()?.coerceIn(0, MAX - 1) ?: 0
                    k == "allAccounts" -> allAccounts = v != "false"
                    k.startsWith("slot") -> {
                        val s = k.removePrefix("slot").toIntOrNull() ?: return@forEach
                        if (s in 0 until MAX && File(dir, fileName(s)).exists()) loginTimes[s] = v.toLongOrNull() ?: 0L
                    }
                }
            }
        }
    }

    private fun writeIndex() {
        runCatching {
            File(dir, INDEX).writeText(buildString {
                appendLine("active=$selected")
                appendLine("allAccounts=$allAccounts")
                loginTimes.forEach { (s, t) -> appendLine("slot$s=$t") }
            })
        }
    }
}

/** HintsController.Hint.AccountSwitchHint ("accountswitchhint", shown at most 3 times), in the accounts folder. */
object AccountHints {
    private const val LIMIT = 3
    private fun file(dir: File) = File(dir, "hints")
    private fun count(dir: File): Int = runCatching { file(dir).readText().trim().toInt() }.getOrDefault(0)
    fun shouldShow(dir: File): Boolean = count(dir) < LIMIT
    fun increment(dir: File) { runCatching { file(dir).writeText("${count(dir) + 1}") } }
    /** The selector was opened: doNotShowAgain. */
    fun doNotShowAgain(dir: File) { runCatching { file(dir).writeText("$LIMIT") } }
}
