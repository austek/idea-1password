package de.shyim.idea1password

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.shyim.idea1password.action.ItemPickerPanel
import de.shyim.idea1password.dict.VaultListItem
import java.awt.Container
import java.awt.event.MouseEvent
import javax.swing.JLabel
import javax.swing.JTable
import javax.swing.plaf.basic.BasicHTML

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

    fun testSearchingScrollsToTheSelectedRow() {
        val panel = shown(panel(*manyItems(60)))
        select(panel.table, panel.table.rowCount - 1)

        panel.search.text = "entry"

        assertSelectionVisible(panel.table)
    }

    fun testSortingScrollsToTheSelectedRow() {
        val panel = shown(panel(*manyItems(60)))

        panel.table.rowSorter.toggleSortOrder(0)

        assertSelectionVisible(panel.table)
    }

    fun testDoubleClickOnARowPicksIt() {
        val table = shown(panel()).table

        doubleClick(table, table.rowHeight / 2)

        assertEquals(listOf("Api"), picked.map { it.title })
    }

    fun testDoubleClickBelowTheRowsPicksNothing() {
        val table = shown(panel(), extraHeight = 200).table
        val belowTheRows = table.rowCount * table.rowHeight + table.rowHeight
        assertTrue(belowTheRows < table.height)

        doubleClick(table, belowTheRows)

        assertTrue(picked.isEmpty())
    }

    private fun shown(panel: ItemPickerPanel, extraHeight: Int = 0): ItemPickerPanel {
        panel.setSize(panel.preferredSize.width, panel.preferredSize.height + extraHeight)
        layOut(panel)
        return panel
    }

    private fun layOut(container: Container) {
        container.doLayout()
        container.components.filterIsInstance<Container>().forEach(::layOut)
    }

    private fun select(table: JTable, row: Int) {
        table.setRowSelectionInterval(row, row)
        table.scrollRectToVisible(table.getCellRect(row, 0, true))
    }

    private fun assertSelectionVisible(table: JTable) {
        val cell = table.getCellRect(table.selectedRow, 0, true)
        assertTrue("row ${table.selectedRow} is off screen", table.visibleRect.contains(cell))
    }

    private fun doubleClick(table: JTable, y: Int) {
        // Swing's look-and-feel handler throws HeadlessException on a row press, and CI is headless.
        table.mouseListeners
            .filter { it.javaClass.name.startsWith("javax.swing.plaf") }
            .forEach(table::removeMouseListener)
        val at = System.currentTimeMillis()
        for (clicks in 1..2) {
            for (id in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED)) {
                table.dispatchEvent(MouseEvent(table, id, at, 0, 5, y, clicks, false, MouseEvent.BUTTON1))
            }
        }
    }

    private fun manyItems(count: Int = 20) = Array(count) { item("entry $it", "Private") }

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
