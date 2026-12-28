package de.shyim.idea1password.action

import com.intellij.openapi.actionSystem.CommonShortcuts
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import de.shyim.idea1password.OnePassword
import de.shyim.idea1password.dict.VaultListItem
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.event.DocumentEvent
import javax.swing.table.DefaultTableCellRenderer

private const val DEFAULT_WIDTH = 600
private const val VISIBLE_ROWS = 15

internal class ItemPickerPanel(
    items: List<VaultListItem>,
    private val onPick: (VaultListItem) -> Unit,
) : JPanel(BorderLayout()) {
    private val model = ItemTableModel(items)
    private val sorter = itemSorter(model)
    val search = SearchTextField(false)
    val table = JBTable(model)

    init {
        setUpTable()
        installDoubleClick()
        search.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = filter()
        })
        add(search, BorderLayout.NORTH)
        add(scrollPane(), BorderLayout.CENTER)
        selectFirstRow()
        installKeys()
    }

    // Not ScrollingUtil: it counts model rows, so its keys select rows that a search has hidden.
    private fun installKeys() {
        onSearchKey(KeyEvent.VK_UP) { Math.floorMod(table.selectedRow.coerceAtLeast(0) - 1, table.rowCount) }
        onSearchKey(KeyEvent.VK_DOWN) { Math.floorMod(table.selectedRow + 1, table.rowCount) }
        onSearchKey(KeyEvent.VK_PAGE_UP) { (table.selectedRow - rowsOnScreen()).coerceAtLeast(0) }
        onSearchKey(KeyEvent.VK_PAGE_DOWN) { (table.selectedRow + rowsOnScreen()).coerceAtMost(table.rowCount - 1) }
        DumbAwareAction.create { pickSelected() }.registerCustomShortcutSet(CommonShortcuts.ENTER, this)
    }

    private fun rowsOnScreen() = (table.visibleRect.height / table.rowHeight).coerceAtLeast(1)

    private fun onSearchKey(key: Int, target: () -> Int) {
        DumbAwareAction.create { if (table.rowCount > 0) select(target()) }
            .registerCustomShortcutSet(CustomShortcutSet(key), search.textEditor)
    }

    private fun select(row: Int) {
        table.setRowSelectionInterval(row, row)
        revealSelection()
    }

    // JTable installs its header only in addNotify, after the popup takes its size, so set it here.
    private fun scrollPane() = JBScrollPane(table).apply { setColumnHeaderView(table.tableHeader) }

    fun pickSelected() {
        val row = table.selectedRow
        if (row >= 0) onPick(model.items[table.convertRowIndexToModel(row)])
    }

    private fun setUpTable() {
        table.visibleRowCount = VISIBLE_ROWS
        // Sorter listeners run newest first. Adding this before `table.rowSorter` runs it after the rows move.
        sorter.addRowSorterListener { revealSelection() }
        table.rowSorter = sorter
        table.selectionModel.selectionMode = ListSelectionModel.SINGLE_SELECTION
        table.emptyText.text = OnePassword.message("itemNoMatch")
        val renderer = DefaultTableCellRenderer()
        renderer.putClientProperty("html.disable", true)
        table.setDefaultRenderer(Any::class.java, renderer)
    }

    private fun installDoubleClick() {
        object : DoubleClickListener() {
            override fun onDoubleClick(event: MouseEvent): Boolean {
                if (table.rowAtPoint(event.point) < 0) return false
                pickSelected()
                return true
            }
        }.installOn(table)
    }

    private fun filter() {
        sorter.rowFilter = nameOrVaultFilter(search.text)
        selectFirstRow()
    }

    private fun selectFirstRow() {
        if (table.rowCount > 0) table.setRowSelectionInterval(0, 0)
        revealSelection()
    }

    private fun revealSelection() {
        val row = table.selectedRow
        if (row >= 0) table.scrollRectToVisible(table.getCellRect(row, 0, true))
    }
}

internal fun showItemPopup(project: Project, editor: Editor, items: List<VaultListItem>, onPick: (VaultListItem) -> Unit) =
    itemPopup(project, items, onPick).showInBestPositionFor(editor)

internal fun itemPopup(project: Project?, items: List<VaultListItem>, onPick: (VaultListItem) -> Unit): JBPopup {
    lateinit var popup: JBPopup
    val panel = ItemPickerPanel(items) {
        popup.closeOk(null)
        onPick(it)
    }
    popup = popupFor(project, panel)
    return popup
}

private fun popupFor(project: Project?, panel: ItemPickerPanel): JBPopup {
    panel.preferredSize = Dimension(JBUI.scale(DEFAULT_WIDTH), panel.preferredSize.height)
    return JBPopupFactory.getInstance()
        .createComponentPopupBuilder(panel, panel.search.textEditor)
        .setTitle("Select Item")
        .setResizable(true)
        .setMovable(true)
        .setRequestFocus(true)
        .setDimensionServiceKey(project, "1password.item.popup", false)
        .createPopup()
}
