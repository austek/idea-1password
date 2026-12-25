package de.shyim.idea1password

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.shyim.idea1password.action.ItemPickerPanel
import de.shyim.idea1password.dict.VaultListItem
import javax.swing.JLabel
import javax.swing.plaf.basic.BasicHTML

/** Checks what the item picker selects and how it renders names. */
class ItemPickerPanelTest : BasePlatformTestCase() {
    private val picked = mutableListOf<VaultListItem>()

    fun testEnterPicksTheFirstVisibleMatch() {
        val panel = panel()

        panel.search.text = "mail"
        panel.pickSelected()

        assertEquals(listOf("mail (old)"), picked.map { it.title })
    }

    fun testNoMatchPicksNothing() {
        val panel = panel()

        panel.search.text = "zzz"
        panel.pickSelected()

        assertTrue(picked.isEmpty())
    }

    fun testAResortedRowPicksWhatIsShown() {
        val panel = panel()

        panel.table.rowSorter.toggleSortOrder(1)
        panel.table.setRowSelectionInterval(0, 0)
        panel.pickSelected()

        assertEquals(panel.table.getValueAt(0, 0), picked.single().title)
    }

    fun testNamesAreNeverRenderedAsHtml() {
        val label = renderedCell("<html><b>x</b>")

        assertEquals("<html><b>x</b>", label.text)
        assertNull(label.getClientProperty(BasicHTML.propertyKey))
    }

    fun testOpensWithRoomForTenRows() {
        val panel = panel(*manyItems())

        assertTrue(panel.preferredSize.height >= 10 * panel.table.rowHeight)
    }

    fun testHeightIncludesTheHeader() {
        val panel = panel()
        val content = panel.search.preferredSize.height +
            panel.table.tableHeader.preferredSize.height +
            panel.table.rowCount * panel.table.rowHeight

        assertTrue(panel.preferredSize.height >= content)
    }

    private fun manyItems() = Array(20) { item("entry $it", "Private") }

    private fun panel(vararg extra: VaultListItem): ItemPickerPanel {
        val items = listOf(
            item("db", "Work"),
            item("Api", "Private"),
            item("db", "Private"),
            item("mail (old)", "Work"),
        )
        return ItemPickerPanel(items + extra) { picked.add(it) }
    }

    private fun renderedCell(title: String): JLabel {
        val table = panel(item(title, "Private")).table
        val row = (0 until table.rowCount).first { table.getValueAt(it, 0) == title }
        return table.prepareRenderer(table.getCellRenderer(row, 0), row, 0) as JLabel
    }

    private fun item(title: String, vault: String) = VaultListItem("$title-$vault", title, vault)
}
