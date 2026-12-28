package de.shyim.idea1password.action

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.MessageType
import com.intellij.openapi.ui.popup.Balloon
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.awt.RelativePoint
import de.shyim.idea1password.dict.VaultItemField
import de.shyim.idea1password.dict.VaultListItem
import javax.swing.JPasswordField

/** Shows the pickers and errors of [PasswordFill] at [field]. */
internal class PasswordPrompts(private val project: Project?, private val field: JPasswordField) : FillPrompts {
    override fun chooseItem(items: List<VaultListItem>, onPick: (VaultListItem) -> Unit) =
        itemPopup(project, items, onPick).showUnderneathOf(field)

    override fun chooseField(fields: List<VaultItemField>, onPick: (VaultItemField) -> Unit) =
        fieldPopup(fields, onPick).showUnderneathOf(field)

    override fun error(message: String) {
        JBPopupFactory.getInstance()
            .createHtmlTextBalloonBuilder(errorHintText(message), MessageType.ERROR, null)
            .createBalloon()
            .show(RelativePoint.getSouthOf(field), Balloon.Position.below)
    }
}
