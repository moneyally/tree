package app.tree.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import app.tree.shared.ContactRow
import app.tree.shared.Looks

/**
 * Contacts tab sorting (reference ContactsActivity.toggleSort:883 and
 * ContactsAdapter.sortOnlineContacts): by name, or by last seen with the
 * most recent first and the unknown ones last (names break ties).
 */
fun sortContacts(list: List<ContactRow>, byName: Boolean): List<ContactRow> =
    if (byName) list.sortedBy { it.name.lowercase() }
    else list.sortedWith(compareByDescending<ContactRow> { it.seen ?: Long.MIN_VALUE }.thenBy { it.name.lowercase() })

/**
 * The sort button in the title bar (ContactsActivity.java:342): it shows the
 * other order's icon (sorted by name → the clock), "Change sorting".
 */
@Composable
internal fun ContactSortButton(byName: Boolean) {
    IconButton(onClick = { Looks.update { it.copy(contactsByName = !it.contactsByName) } }) {
        Icon(if (byName) Icons.Rounded.Schedule else Icons.Rounded.SortByAlpha,
            t("정렬 바꾸기", "Change sorting"), tint = extra.muted)
    }
}
