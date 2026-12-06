import XCTest

@testable import ShoppingList

@MainActor
final class ShoppingIntentsTests: XCTestCase {
  private var fileURL: URL!
  private var original: AppStore!
  private var store: AppStore!

  override func setUp() async throws {
    fileURL = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    original = AppStore.shared
    store = AppStore(storageURL: fileURL)
    AppStore.shared = store
  }

  override func tearDown() async throws {
    AppStore.shared = original
    try? FileManager.default.removeItem(at: fileURL)
  }

  private func entity(_ label: String) throws -> ShoppingItemEntity {
    try XCTUnwrap(ShoppingIntents.allItems().first { $0.label == label })
  }

  func testAddItemsSplitsTextAndAddsToTheChosenList() async throws {
    let weekend = store.createList(name: "Weekend")
    _ = try await AddItemsIntent(items: "Milk, Bread\n eggs ;", list: ShoppingListEntity(weekend))
      .perform()
    XCTAssertEqual(store.items[weekend.id]?.map(\.label), ["Milk", "Bread", "eggs"])
    XCTAssertTrue(store.activeItems.isEmpty)

    _ = try await AddItemsIntent(items: "Butter").perform()
    XCTAssertEqual(store.activeItems.map(\.label), ["Butter"])
  }

  func testCheckOffRemoveAndChangeItems() async throws {
    await store.addItem(label: "Milk")
    await store.addItem(label: "Bread")
    await store.addItem(label: "Eggs")

    _ = try await CheckOffItemIntent(item: entity("Milk")).perform()
    _ = try await RemoveItemIntent(item: entity("Bread")).perform()
    XCTAssertEqual(store.activeItems.map(\.label), ["Eggs"])

    let eggs = store.activeItems[0]
    _ = try await ChangeItemIntent(item: entity("Eggs"), quantity: 6).perform()
    XCTAssertEqual(store.activeItems[0].quantity, 6)
    XCTAssertEqual(store.activeItems[0].id, eggs.id)

    _ = try await ChangeItemIntent(item: entity("Eggs"), name: "Free-range eggs").perform()
    XCTAssertEqual(store.activeItems.map(\.label), ["Free-range eggs"])
    XCTAssertEqual(store.activeItems[0].quantity, 6)
  }

  func testAMissingItemIsReported() async throws {
    await store.addItem(label: "Milk")
    let milk = try entity("Milk")
    await store.remove(store.activeItems[0])
    do {
      _ = try await RemoveItemIntent(item: milk).perform()
      XCTFail("Expected an error")
    } catch ShoppingIntentError.itemNotFound {}
  }

  func testCreateRenameAndOpenLists() async throws {
    _ = try await CreateListIntent(name: "  Party ").perform()
    let party = try XCTUnwrap(store.lists.first { $0.name == "Party" })

    _ = try await RenameListIntent(list: ShoppingListEntity(party), name: "Birthday").perform()
    XCTAssertEqual(store.lists.first { $0.id == party.id }?.name, "Birthday")

    _ = try await OpenListIntent(list: ShoppingListEntity(party)).perform()
    XCTAssertEqual(store.activeListID, party.id)
  }

  func testTheLastListCannotBeDeleted() async throws {
    do {
      _ = try await DeleteListIntent(list: ShoppingListEntity(store.lists[0])).perform()
      XCTFail("Expected an error")
    } catch ShoppingIntentError.lastList {}
    XCTAssertEqual(store.lists.count, 1)
  }

  func testQueriesFindListsAndItemsByName() async throws {
    let weekend = store.createList(name: "Wochenende")
    await store.addItem(label: "Crème fraîche", to: weekend.id)
    let lists = try await ShoppingListQuery().entities(matching: "wochen")
    XCTAssertEqual(lists.map(\.id), [weekend.id])
    let items = try await ShoppingItemQuery().entities(matching: "creme")
    XCTAssertEqual(items.map(\.listName), ["Wochenende"])
    let suggested = try await ShoppingItemQuery().suggestedEntities()
    XCTAssertEqual(suggested.count, 1)
  }

  func testSplitAndSpokenQuantities() {
    XCTAssertEqual(ShoppingIntents.split(" a,,b ;c\n"), ["a", "b", "c"])
    XCTAssertEqual(ShoppingIntents.spoken("Eggs", 6), "6 × Eggs")
    XCTAssertEqual(ShoppingIntents.spoken("Eggs", 1), "Eggs")
  }
}
