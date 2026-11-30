package app.tree.android

import android.app.Application
import app.tree.shared.AppModel
import app.tree.shared.Accounts
import app.tree.shared.Lang
import app.tree.shared.Strings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Holds the one [AppModel] of the process, so the open profile survives the
 * activity being recreated, and a push wake-up arriving while the app is in
 * the background can sync with it ([Wake]). When the app lock closes the
 * profile, or the system ends the process, the database key is gone from
 * memory and a wake-up can only say that something arrived.
 */
class TreeApplication : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Every account on this phone, each its own encrypted profile and model (Accounts.kt). */
    val accounts: Accounts by lazy {
        Accounts(scope, filesDir) { m ->
            m.notifier = { title, text -> Notifier.show(this, title, text) }
            m.accountNotifier = { title, text, account -> Notifier.show(this, title, text, account) }
            m.calls.devices = AndroidCallDevices(this)
        }
    }

    /** The account the screens show now. */
    val model: AppModel get() = accounts.active.value

    /** The selected account's profile file. */
    val profile: String get() = accounts.pathOf(accounts.slotOf(model) ?: 0)

    override fun onCreate() {
        super.onCreate()
        Strings.lang = if (resources.configuration.locales[0].language == "ko") Lang.KO else Lang.EN
        Notifier.channel(this)
    }
}
