package app.tree.shared

import uniffi.tree_ffi.AdminInfo
import uniffi.tree_ffi.ExceptionInfo
import uniffi.tree_ffi.GroupLook
import uniffi.tree_ffi.InviteLinkInfo
import uniffi.tree_ffi.TreeSession

// Wave 6b: admin rights, member permissions, exceptions, the group's look,
// invite link editing, topic icons and pins, channel post edits. Every
// check is in tree_client (rights.rs) and tree-core (group_rights.rs):
// every member's device judges each change.

/** The open group's rights (in [GroupsUi.rights]). */
data class RightsUi(
    val admins: List<AdminInfo> = emptyList(),
    /** Admin rights this device holds (empty: not an admin). */
    val mine: List<String> = emptyList(),
    /** What a new admin gets by default (reference: mine without add_admins/anonymous). */
    val defaults: List<String> = emptyList(),
    /** What members may not do. */
    val memberDeny: List<String> = emptyList(),
    val exceptions: List<ExceptionInfo> = emptyList(),
    val look: GroupLook? = null,
    val generalHidden: Boolean = false,
    /** The group's main invite link from this device (admins with invite rights; loaded on the type page). */
    val primary: InviteLinkInfo? = null,
)

/** Reads [RightsUi] for an open group ([loadGroups] calls it). */
internal fun loadRights(s: TreeSession, open: String): RightsUi = RightsUi(
    admins = s.admins(open),
    mine = s.myAdminRights(open),
    defaults = runCatching { s.defaultAdminRights(open) }.getOrDefault(emptyList()),
    memberDeny = s.memberPermissionsDenied(open),
    exceptions = s.exceptions(open),
    look = s.groupLook(open),
    generalHidden = s.generalHidden(open),
)

/** Admin right names in the engine's order. */
fun adminRightNames(): List<String> = uniffi.tree_ffi.adminRightNames()

/** Member permission names in the engine's order. */
fun memberRightNames(): List<String> = uniffi.tree_ffi.memberRightNames()

/** The reference's topic icon colours (0xRRGGBB). */
fun topicColors(): List<UInt> = uniffi.tree_ffi.topicColors()

suspend fun AppModel.setAdmin(group: String, member: String, rights: List<String>, title: String?): Boolean =
    (call { it.setAdmin(group, member, rights, title?.trim()?.ifEmpty { null }) } != null).also { refresh() }

suspend fun AppModel.dismissAdmin(group: String, member: String): Boolean =
    (call { it.dismissAdmin(group, member) } != null).also { refresh() }

suspend fun AppModel.setMemberPermissions(group: String, denied: List<String>): Boolean =
    (call { it.setMemberPermissions(group, denied) } != null).also { refresh() }

/** Restricts one member ("Add Exception"); `until` 0 = forever, empty `denied` lifts it. */
suspend fun AppModel.setException(group: String, member: String, denied: List<String>, until: Long): Boolean =
    (call { it.setException(group, member, denied, until) } != null).also { refresh() }

suspend fun AppModel.setGroupLook(group: String, look: GroupLook): Boolean =
    (call { it.setGroupLook(group, look) } != null).also { refresh() }

suspend fun AppModel.editInviteLink(group: String, id: String, name: String?, expiresAt: Long, maxUses: Int, approve: Boolean): Boolean =
    (call { it.editInviteLink(group, id, name?.takeIf { n -> n.isNotBlank() }, expiresAt, maxUses.toUInt(), approve) } != null).also { refresh() }

suspend fun AppModel.deleteRevokedLinks(group: String): Boolean =
    (call { it.deleteRevokedLinks(group) } != null).also { refresh() }

suspend fun AppModel.primaryInviteLink(group: String): InviteLinkInfo? = call { it.primaryInviteLink(group) }.also { refresh() }

suspend fun AppModel.replacePrimaryInviteLink(group: String): InviteLinkInfo? = call { it.replacePrimaryInviteLink(group) }.also { refresh() }

suspend fun AppModel.createTopicWith(group: String, name: String, color: UInt, icon: String?): String? =
    call { it.createTopicWith(group, name.trim(), color, icon?.ifBlank { null }) }.also { refresh() }

suspend fun AppModel.editTopic(group: String, id: String, name: String, color: UInt, icon: String?): Boolean =
    (call { it.editTopic(group, id, name.trim(), color, icon?.ifBlank { null }) } != null).also { refresh() }

suspend fun AppModel.pinTopic(group: String, id: String, pinned: Boolean): Boolean =
    (call { it.pinTopic(group, id, pinned) } != null).also { refresh() }

suspend fun AppModel.hideGeneralTopic(group: String, hidden: Boolean): Boolean =
    (call { it.hideGeneralTopic(group, hidden) } != null).also { refresh() }

suspend fun AppModel.deleteTopic(group: String, id: String): Boolean =
    (call { it.deleteTopic(group, id) } != null).also { refresh() }

suspend fun AppModel.markTopicRead(group: String, id: String): Boolean =
    (call { it.markTopicRead(group, id) } != null).also { refresh() }

/** Edits a channel post (own, or another admin's with "Edit Messages of Others"). */
suspend fun AppModel.editPost(group: String, id: String, text: String): Boolean =
    (call { it.editPost(group, id, text) } != null).also { refresh() }

/** Sets (null removes) the group photo (admins with change_info). */
suspend fun AppModel.setGroupPhoto(group: String, bytes: ByteArray?): Boolean =
    (call { it.setGroupPhoto(group, bytes) } != null).also { refresh() }

/** The newest message of each topic (TopicsFragment rows), and of the General topic under "". */
suspend fun AppModel.topicLast(group: String): Map<String, uniffi.tree_ffi.Message> = call { s ->
    val out = mutableMapOf<String, uniffi.tree_ffi.Message>()
    s.topics(group).forEach { t -> s.topicHistory(group, t.id, 1u).lastOrNull()?.let { out[t.id] = it } }
    s.topicHistory(group, null, 1u).lastOrNull()?.let { out[""] = it }
    out
} ?: emptyMap()
