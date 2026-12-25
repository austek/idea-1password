package de.shyim.idea1password

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.shyim.idea1password.action.ItemTableModel
import de.shyim.idea1password.action.itemSorter
import de.shyim.idea1password.action.nameOrVaultFilter
import de.shyim.idea1password.dict.VaultListItem

class ItemTableModelTest : BasePlatformTestCase() {
    private val items = listOf(
        VaultListItem("1", "db", "Work"),
        VaultListItem("2", "Api", "Private"),
        VaultListItem("3", "db", "Private"),
        VaultListItem("4", "mail (old)", "Work"),
    )

    fun testOpensSortedByNameIgnoringCase() {
        assertEquals(listOf("Api/Private", "db/Private", "db/Work", "mail (old)/Work"), visible(""))
    }

    fun testALowerCaseNameSortsBeforeALaterUpperCaseName() {
        val mixed = listOf(VaultListItem("5", "Banana", "Work"), VaultListItem("6", "apple", "Work"))
        val sorter = itemSorter(ItemTableModel(mixed))

        assertEquals(1, sorter.convertRowIndexToModel(0))
    }

    fun testSearchMatchesNameOrVaultIgnoringCase() {
        assertEquals(listOf("db/Private", "db/Work"), visible("DB"))
        assertEquals(listOf("db/Work", "mail (old)/Work"), visible("work"))
    }

    fun testSearchTextIsLiteral() {
        assertEquals(listOf("mail (old)/Work"), visible("("))
        assertEquals(emptyList<String>(), visible("["))
    }

    private fun visible(query: String): List<String> {
        val sorter = itemSorter(ItemTableModel(items))
        sorter.rowFilter = nameOrVaultFilter(query)
        return (0 until sorter.viewRowCount).map { row(items[sorter.convertRowIndexToModel(it)]) }
    }

    private fun row(item: VaultListItem) = "${item.title}/${item.vaultName}"
}
