package de.shyim.idea1password.action

import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.PopupChooserBuilder
import com.intellij.ui.components.JBList
import de.shyim.idea1password.dict.VaultItemField

internal fun fieldPopup(fields: List<VaultItemField>, onPick: (VaultItemField) -> Unit): JBPopup {
    val list = JBList(fields)
    list.cellRenderer = itemRenderer(VaultItemField::class.java) { it.label }

    return PopupChooserBuilder(list)
        .setTitle("Select Item")
        .setFilteringEnabled { (it as VaultItemField).label }
        .setItemChosenCallback { _ -> list.selectedValue?.let(onPick) }
        .createPopup()
}
