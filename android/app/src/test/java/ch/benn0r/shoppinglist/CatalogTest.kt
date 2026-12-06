package ch.benn0r.shoppinglist

import ch.benn0r.shoppinglist.catalog.GroceryCategory
import ch.benn0r.shoppinglist.catalog.GroceryCategoryCatalog
import ch.benn0r.shoppinglist.catalog.GroceryIconCatalog
import ch.benn0r.shoppinglist.model.ShoppingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The same expectations as the Apple app's AppStoreTests, so both apps sort items alike. */
class CatalogTest {
    private fun category(label: String) = GroceryCategoryCatalog.category(label)

    @Test
    fun multilingualLabels() {
        assertEquals(GroceryCategory.householdCleaning, category("Waschmittel"))
        assertEquals(GroceryCategory.householdCleaning, category("liquide vaisselle"))
        assertEquals(GroceryCategory.bathroomSupplies, category("carta igienica"))
        assertEquals(GroceryCategory.baby, category("fraldas"))
        assertEquals(GroceryCategory.pets, category("croquettes chat"))
        assertEquals(GroceryCategory.frozenFoods, category("pizza surgelée"))
        assertEquals(GroceryCategory.other, category("unknown xyz"))
    }

    @Test
    fun retailSpellingsCompoundsAndTypos() {
        for (label in listOf(
            "WC Papier", "WC-Papier", "Toiletpaper", "Toilet Paper 4 ply", "Papier toilette",
            "Carta igienica", "Papel higiênico",
        )) {
            assertEquals(label, GroceryCategory.bathroomSupplies, category(label))
        }
        assertEquals(GroceryCategory.paperStorage, category("Küchenrolle"))
        assertEquals(GroceryCategory.paperStorage, category("Aluminium foil"))
        assertEquals(GroceryCategory.saucesCondiments, category("Mayonaise"))
        assertEquals(GroceryCategory.saucesCondiments, category("mayonaisse"))
        assertEquals(GroceryCategory.saucesCondiments, category("Mayonaisse light"))
        assertEquals(GroceryCategory.bathroomSupplies, category("toiletenpapier"))
        assertEquals(GroceryCategory.other, category("completely unknown xyz"))
        assertEquals(GroceryCategory.bakingSpices, category("Flohsamenschalen"))
    }

    @Test
    fun productMetadataAndProviderCategoryWin() {
        val juice = ShoppingItem(label = "Orange", categoryHints = listOf("en:orange-juices", "Juices"), sourceListID = "l")
        assertEquals(GroceryCategory.beverages, GroceryCategoryCatalog.category(juice))
        assertEquals(GroceryCategory.fruitsVegetables, category("Orange"))
        val beauty = ShoppingItem(label = "Cream", productType = "beauty", categoryHints = listOf("x"), sourceListID = "l")
        assertEquals(GroceryCategory.personalCare, GroceryCategoryCatalog.category(beauty))
        val provided = ShoppingItem(label = "Mystery", providerCategory = "electronics", sourceListID = "l")
        assertEquals(GroceryCategory.electronics, GroceryCategoryCatalog.category(provided))
        val corrected = ShoppingItem(label = "Pelati", barcode = "8002510020006", sourceListID = "l")
        assertEquals(GroceryCategory.cannedJarred, GroceryCategoryCatalog.category(corrected))
    }

    @Test
    fun bundledIcons() {
        assertEquals("apple", GroceryIconCatalog.imageName("Äpfel"))
        assertEquals("milk", GroceryIconCatalog.imageName("Whole milk"))
        assertEquals("potato", GroceryIconCatalog.imageName("Pommes de terre"))
        assertNull(GroceryIconCatalog.imageName("xyz"))
    }
}
