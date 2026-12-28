package de.shyim.idea1password.action

import de.shyim.idea1password.OnePassword
import de.shyim.idea1password.dict.VaultListItem
import javax.swing.RowFilter
import javax.swing.RowSorter
import javax.swing.SortOrder
import javax.swing.table.AbstractTableModel
import javax.swing.table.TableRowSorter

private const val NAME = 0
private const val VAULT = 1

internal class ItemTableModel(val items: List<VaultListItem>) : AbstractTableModel() {
    override fun getRowCount() = items.size

    override fun getColumnCount() = 2

    override fun getColumnName(column: Int) =
        OnePassword.message(if (column == NAME) "itemColumnName" else "itemColumnVault")

    override fun getValueAt(row: Int, column: Int): String =
        if (column == NAME) items[row].title else items[row].vaultName
}

internal fun itemSorter(model: ItemTableModel) = TableRowSorter(model).apply {
    setComparator(NAME, String.CASE_INSENSITIVE_ORDER)
    setComparator(VAULT, String.CASE_INSENSITIVE_ORDER)
    sortKeys = listOf(RowSorter.SortKey(NAME, SortOrder.ASCENDING), RowSorter.SortKey(VAULT, SortOrder.ASCENDING))
}

internal fun nameOrVaultFilter(query: String) = object : RowFilter<ItemTableModel, Int>() {
    override fun include(entry: Entry<out ItemTableModel, out Int>) =
        listOf(NAME, VAULT).any { entry.getStringValue(it).contains(query, ignoreCase = true) }
}
