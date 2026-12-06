package ch.benn0r.shoppinglist

import ch.benn0r.shoppinglist.data.ProviderError
import ch.benn0r.shoppinglist.data.ShoppingProvider
import ch.benn0r.shoppinglist.model.ProviderItem
import ch.benn0r.shoppinglist.model.ProviderList
import ch.benn0r.shoppinglist.model.ShoppingItem

/** An in-memory provider: lists and their open items, keyed by remote list ID. */
class FakeProvider : ShoppingProvider {
    val lists = mutableListOf<ProviderList>()
    val items = mutableMapOf<String, MutableList<ProviderItem>>()
    val removed = mutableListOf<String>()
    var failing = false
    private var next = 0

    private fun check() {
        if (failing) throw ProviderError.RequestFailed(503)
    }

    override suspend fun lists(): List<ProviderList> {
        check()
        return lists.toList()
    }

    override suspend fun items(listID: String): List<ProviderItem> {
        check()
        return items[listID].orEmpty().toList()
    }

    override suspend fun addItem(item: ShoppingItem, listID: String): ProviderItem {
        check()
        val added = ProviderItem("r${++next}", item.label, item.barcode, item.quantity, icon = "milk".takeIf { item.label == "Milk" })
        items.getOrPut(listID) { mutableListOf() } += added
        return added
    }

    override suspend fun removeItem(item: ShoppingItem, listID: String) {
        check()
        removed += item.label
        items[listID]?.removeAll { it.id == item.remoteItemID }
    }

    override suspend fun createList(name: String): ProviderList {
        check()
        return ProviderList("c${++next}", name).also { lists += it }
    }
}
