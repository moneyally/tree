package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uniffi.tree_ffi.DeviceInfo
import java.io.File

// Devices (reference SessionsActivity + SessionBottomSheet) and the
// passcode's auto-lock (PasscodeActivity). The engine keeps the device
// descriptions and "if inactive for" (tree-client sessions.rs).

/** The Devices screen's data. */
data class SessionsUi(val devices: List<DeviceInfo> = emptyList(), val ttlDays: Int = 183, val loaded: Boolean = false)

/** What this device is, told once the profile is open (the platform sets it). */
data class ThisDevice(val model: String, val platform: String, val system: String, val app: String, val version: String)

class SessionsModel internal constructor(private val model: AppModel) {
    private val _state = MutableStateFlow(SessionsUi())
    val state: StateFlow<SessionsUi> = _state.asStateFlow()

    /** Set by the platform (DesktopPlatform / MainActivity). */
    @Volatile var thisDevice: ThisDevice? = null

    suspend fun load() {
        val list = model.call { it.deviceInfos() } ?: return
        val ttl = model.call { it.sessionTtlDays() }?.toInt() ?: 183
        _state.value = SessionsUi(list, ttl, true)
    }

    /** "If inactive for": one of [choices] (days). */
    suspend fun setTtl(days: Int): Boolean = (model.call { it.setSessionTtlDays(days.toUInt()) } != null).also { load() }

    fun choices(): List<Int> = uniffi.tree_ffi.sessionTtlChoices().map { it.toInt() }

    /** "Terminate Session" in the sheet. */
    suspend fun terminate(deviceId: String): Boolean = model.removeDevice(deviceId).also { load() }

    /** "Terminate All Other Sessions"; how many went. */
    suspend fun terminateOthers(): Int? = model.call { it.terminateOtherDevices() }?.size.also { model.loadDevices(); load() }

    private var described = false
    private var lastCheck = 0L

    /** From each sync: describe this device once, renew "last active" (hourly), sign out old devices (daily). */
    internal suspend fun housekeeping(now: Long) {
        val d = thisDevice
        if (!described && d != null) {
            described = model.call { it.setDeviceInfo(d.model, d.platform, d.system, d.app, d.version) } != null
        } else {
            model.call { it.touchDevice() }
        }
        if (now - lastCheck >= 86_400) {
            lastCheck = now
            val gone = model.call { it.terminateInactiveDevices() } ?: return
            if (gone.isNotEmpty()) { model.loadDevices(); load() }
        }
    }
}

/**
 * Passcode → Auto-lock (reference PasscodeActivity.java:341-385,
 * SharedConfig.autoLockIn): Disabled, in 1 minute, 5 minutes, 1 hour, 5
 * hours; default 1 hour (SharedConfig.java:236). The profile closes once
 * the app has been away that long (AndroidUtilities.java:3568:
 * lastPauseTime + autoLockIn <= now). Kept on the device in `<profile>.autolock`.
 */
object AutoLock {
    /** Seconds; 0 = Disabled. */
    val CHOICES = listOf(0, 60, 5 * 60, 60 * 60, 5 * 60 * 60)
    const val DEFAULT = 60 * 60
    private val flow = MutableStateFlow(DEFAULT)
    val state: StateFlow<Int> = flow
    private var file: File? = null

    fun open(profilePath: String) {
        val f = File("$profilePath.autolock")
        if (f == file) return
        file = f
        flow.value = runCatching { f.readText().trim().toInt() }.getOrNull()?.takeIf { it in CHOICES } ?: DEFAULT
    }

    fun set(seconds: Int) {
        if (seconds !in CHOICES) return
        flow.value = seconds
        file?.let { f -> runCatching { f.parentFile?.mkdirs(); f.writeText(seconds.toString()) } }
    }

    /** Whether the app, away since `pausedAt` (ms), must lock at `now` (ms). */
    fun due(pausedAt: Long?, now: Long, seconds: Int = flow.value): Boolean =
        seconds != 0 && pausedAt != null && pausedAt + seconds * 1000L <= now
}

/** When the app went to the background (ms); null while in front. */
@Volatile private var awaySince: Long? = null

/** The app left the foreground: the auto-lock time starts. */
fun AppModel.wentAway(now: Long = System.currentTimeMillis()) { if (awaySince == null) awaySince = now }

/**
 * The app is back (or its timer fired): locks if it was away at least the
 * auto-lock time and `user.app_lock` is on. Returns true if it locked.
 */
suspend fun AppModel.cameBack(now: Long = System.currentTimeMillis()): Boolean {
    val due = AutoLock.due(awaySince, now)
    if (due && lockIfEnabled()) { awaySince = null; return true }
    return false
}

/** The app is in front again (after [cameBack]): the timer stops. */
fun AppModel.inFront() { awaySince = null }

private var lastKeep = 0L

/** Called from each sync: devices and media housekeeping (wave B5). */
internal suspend fun AppModel.housekeepingB5() {
    val now = System.currentTimeMillis() / 1000
    sessions.housekeeping(now)
    // Keep media / maximum cache size, at most hourly (storage_clean also runs hourly).
    if (now - lastKeep >= 3600) { lastKeep = now; applyKeepMedia(now) }
}
