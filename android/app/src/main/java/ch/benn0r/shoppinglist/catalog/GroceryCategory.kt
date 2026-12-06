package ch.benn0r.shoppinglist.catalog

import androidx.annotation.StringRes
import ch.benn0r.shoppinglist.R
import ch.benn0r.shoppinglist.model.ShoppingItem
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Aisles, in shopping order. [key] is shared with the Shopping List Server's `category` field. */
enum class GroceryCategory(@StringRes val title: Int) {
    fruitsVegetables(R.string.category_fruitsvegetables),
    bakery(R.string.category_bakery),
    breakfast(R.string.category_breakfast),
    dairyEggs(R.string.category_dairyeggs),
    cheese(R.string.category_cheese),
    meatPoultry(R.string.category_meatpoultry),
    fishSeafood(R.string.category_fishseafood),
    deliConvenience(R.string.category_deliconvenience),
    plantBased(R.string.category_plantbased),
    pastaRiceGrains(R.string.category_pastaricegrains),
    cannedJarred(R.string.category_cannedjarred),
    saucesCondiments(R.string.category_saucescondiments),
    bakingSpices(R.string.category_bakingspices),
    international(R.string.category_international),
    snacksSweets(R.string.category_snackssweets),
    coffeeTea(R.string.category_coffeetea),
    beverages(R.string.category_beverages),
    alcohol(R.string.category_alcohol),
    frozenFoods(R.string.category_frozenfoods),
    householdCleaning(R.string.category_householdcleaning),
    paperStorage(R.string.category_paperstorage),
    bathroomSupplies(R.string.category_bathroomsupplies),
    personalCare(R.string.category_personalcare),
    health(R.string.category_health),
    baby(R.string.category_baby),
    pets(R.string.category_pets),
    kitchenHome(R.string.category_kitchenhome),
    seasonal(R.string.category_seasonal),
    checkout(R.string.category_checkout),
    clothing(R.string.category_clothing),
    gardenDIY(R.string.category_gardendiy),
    electronics(R.string.category_electronics),
    officeSchool(R.string.category_officeschool),
    toysGames(R.string.category_toysgames),
    sportsOutdoor(R.string.category_sportsoutdoor),
    carBike(R.string.category_carbike),
    booksMagazines(R.string.category_booksmagazines),
    other(R.string.category_other);

    val key: String get() = name

    companion object {
        fun fromKey(key: String): GroceryCategory? = entries.firstOrNull { it.key == key }
    }
}

/** A port of GroceryCategoryCatalog.swift; its word lists are generated into [CategoryData]. */
object GroceryCategoryCatalog {
    private data class Alias(val phrase: String, val category: GroceryCategory)

    private val aliases: List<Alias> by lazy {
        CategoryData.vocabulary.flatMap { (category, phrases) ->
            phrases.map { Alias(normalize(it), category) }
        }.sortedByDescending { it.phrase.length }
    }

    fun category(label: String): GroceryCategory {
        val normalized = normalize(label)
        if (normalized.isEmpty()) return GroceryCategory.other
        val padded = " $normalized "
        aliases.firstOrNull { padded.contains(" ${it.phrase} ") }?.let { return it.category }
        // Retail labels frequently omit spaces in compounds (Toiletpaper, Kitchenroll, WC-Papier).
        // Only compact multi-word aliases to avoid substring false positives such as rice/licorice.
        val compact = normalized.replace(" ", "")
        aliases.firstOrNull {
            it.phrase.contains(" ") && compact.contains(it.phrase.replace(" ", ""))
        }?.let { return it.category }
        fuzzyCategory(normalized)?.let { return it }
        GroceryIconCatalog.imageName(label)?.let { icon ->
            CategoryData.iconCategories[icon]?.let { return it }
        }
        return GroceryCategory.other
    }

    fun category(item: ShoppingItem): GroceryCategory {
        item.barcode?.filter(Char::isDigit)?.let { barcode ->
            CategoryData.barcodeCorrections[barcode]?.let { return it }
        }
        val hints = item.categoryHints
        if (!hints.isNullOrEmpty()) {
            val normalizedHints = hints.map(::normalize).filter { it !in CategoryData.ignoredProviderTags }
            val metadata = normalizedHints.joinToString(" ")
            when (item.productType?.lowercase()) {
                "beauty" -> return GroceryCategory.personalCare
                "petfood", "pet-food" -> return GroceryCategory.pets
            }
            if (metadata.contains("non alcoholic") || metadata.contains("alcohol free")) {
                return GroceryCategory.beverages
            }
            for ((category, terms) in CategoryData.providerRules) {
                if (terms.any { metadata.contains(it) }) return category
            }
            for (hint in normalizedHints.reversed()) {
                val metadataCategory = category(hint)
                if (metadataCategory != GroceryCategory.other) return metadataCategory
            }
        }
        item.providerCategory?.let(GroceryCategory::fromKey)?.let {
            if (it != GroceryCategory.other) return it
        }
        return category(item.label)
    }

    private fun fuzzyCategory(normalized: String): GroceryCategory? {
        val words = normalized.split(" ")
        for (alias in aliases) {
            if (alias.phrase.length < 6) continue
            val aliasWords = alias.phrase.split(" ")
            if (aliasWords.size > words.size) continue
            for (start in 0..(words.size - aliasWords.size)) {
                val candidate = words.subList(start, start + aliasWords.size).joinToString(" ")
                val limit = typoLimit(max(candidate.length, alias.phrase.length))
                if (abs(candidate.length - alias.phrase.length) > limit) continue
                if (editDistance(candidate, alias.phrase, limit) <= limit) return alias.category
            }
        }
        return null
    }

    private fun typoLimit(length: Int) = when {
        length >= 9 -> 2
        length >= 6 -> 1
        else -> 0
    }

    /** A bounded Levenshtein distance keeps fuzzy lookup inexpensive during list rendering. */
    private fun editDistance(left: String, right: String, limit: Int): Int {
        var previous = IntArray(right.length + 1) { it }
        for (i in left.indices) {
            val current = IntArray(right.length + 1)
            current[0] = i + 1
            var rowMinimum = current[0]
            for (j in right.indices) {
                current[j + 1] = min(
                    min(current[j] + 1, previous[j + 1] + 1),
                    previous[j] + if (left[i] == right[j]) 0 else 1,
                )
                rowMinimum = min(rowMinimum, current[j + 1])
            }
            if (rowMinimum > limit) return limit + 1
            previous = current
        }
        return previous[right.length]
    }

    internal fun normalize(value: String): String = foldedWords(value)
}

/** Lowercase ASCII letters and digits, separated by single spaces ("Crème-fraîche" → "creme fraiche"). */
internal fun foldedWords(value: String): String {
    val folded = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .lowercase()
    val characters = folded.map { if (it in 'a'..'z' || it in '0'..'9') it else ' ' }
    return String(characters.toCharArray()).split(' ').filter { it.isNotEmpty() }.joinToString(" ")
}

object GroceryIconCatalog {
    /** The bundled icon (a PNG in assets/, shared with the Apple app) for a label, if any. */
    fun imageName(label: String): String? {
        val normalized = foldedWords(label)
        if (normalized.isEmpty()) return null
        val padded = " $normalized "
        return IconData.aliases.firstOrNull { padded.contains(" ${it.first} ") }?.second
    }
}
