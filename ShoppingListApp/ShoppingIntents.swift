import AppIntents
import Foundation

// Siri, Shortcuts and Spotlight: add, change, check off and remove items, and create, rename,
// open and delete lists. The actions run in the app (in the background unless they open it) and
// change `AppStore.shared`, so synced lists reach their server the same way as from the app.

// MARK: Entities

struct ShoppingListEntity: AppEntity, Identifiable, Sendable {
  static let typeDisplayRepresentation: TypeDisplayRepresentation = "List"
  static let defaultQuery = ShoppingListQuery()

  let id: UUID
  let name: String

  var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(name)") }

  init(_ list: ShoppingListDefinition) {
    id = list.id
    name = list.name
  }
}

struct ShoppingListQuery: EntityStringQuery {
  @MainActor func entities(for identifiers: [UUID]) async throws -> [ShoppingListEntity] {
    AppStore.shared.lists.filter { identifiers.contains($0.id) }.map(ShoppingListEntity.init)
  }

  @MainActor func suggestedEntities() async throws -> [ShoppingListEntity] {
    AppStore.shared.lists.map(ShoppingListEntity.init)
  }

  @MainActor func entities(matching string: String) async throws -> [ShoppingListEntity] {
    AppStore.shared.lists.filter { ShoppingIntents.matches($0.name, string) }
      .map(ShoppingListEntity.init)
  }
}

struct ShoppingItemEntity: AppEntity, Identifiable, Sendable {
  static let typeDisplayRepresentation: TypeDisplayRepresentation = "Item"
  static let defaultQuery = ShoppingItemQuery()

  let id: UUID
  let label: String
  let quantity: Int?
  let listID: UUID
  let listName: String

  var displayRepresentation: DisplayRepresentation {
    DisplayRepresentation(
      title: "\(ShoppingIntents.spoken(label, quantity))", subtitle: "\(listName)")
  }

  init(_ item: ShoppingItem, listID: UUID, listName: String) {
    id = item.id
    label = item.label
    quantity = item.quantity.map { Int($0) }
    self.listID = listID
    self.listName = listName
  }
}

struct ShoppingItemQuery: EntityStringQuery {
  @MainActor func entities(for identifiers: [UUID]) async throws -> [ShoppingItemEntity] {
    ShoppingIntents.allItems().filter { identifiers.contains($0.id) }
  }

  @MainActor func suggestedEntities() async throws -> [ShoppingItemEntity] {
    ShoppingIntents.allItems()
  }

  @MainActor func entities(matching string: String) async throws -> [ShoppingItemEntity] {
    ShoppingIntents.allItems().filter { ShoppingIntents.matches($0.label, string) }
  }
}

// MARK: Items

struct AddItemsIntent: AppIntent {
  static let title: LocalizedStringResource = "Add Items"
  static let description = IntentDescription("Separate several items with commas.")

  @Parameter(title: "Items", requestValueDialog: "What do you want to add?")
  var items: String

  @Parameter(title: "List")
  var list: ShoppingListEntity?

  init() {}

  init(items: String, list: ShoppingListEntity? = nil) {
    self.items = items
    self.list = list
  }

  @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
    let store = AppStore.shared
    let target = try ShoppingIntents.list(list) ?? store.activeList
    let labels = ShoppingIntents.split(items)
    guard !labels.isEmpty else {
      throw $items.needsValueError("What do you want to add?")
    }
    for label in labels { await store.addItem(label: label, to: target.id) }
    await ShoppingIntents.finish(store)
    let names = labels.formatted(.list(type: .and))
    return .result(dialog: "Added \(names) to \(target.name).")
  }
}

struct CheckOffItemIntent: AppIntent {
  static let title: LocalizedStringResource = "Check Off Item"

  @Parameter(title: "Item", requestValueDialog: "Which item?")
  var item: ShoppingItemEntity

  init() {}

  init(item: ShoppingItemEntity) { self.item = item }

  @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
    let store = AppStore.shared
    let (current, _) = try ShoppingIntents.item(item)
    await store.checkOff(current)
    await ShoppingIntents.finish(store)
    return .result(dialog: "Checked off \(current.label).")
  }
}

struct RemoveItemIntent: AppIntent {
  static let title: LocalizedStringResource = "Remove Item"

  @Parameter(title: "Item", requestValueDialog: "Which item?")
  var item: ShoppingItemEntity

  init() {}

  init(item: ShoppingItemEntity) { self.item = item }

  @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
    let store = AppStore.shared
    let (current, list) = try ShoppingIntents.item(item)
    await store.remove(current, from: list.id)
    await ShoppingIntents.finish(store)
    return .result(dialog: "Removed \(current.label) from \(list.name).")
  }
}

struct ChangeItemIntent: AppIntent {
  static let title: LocalizedStringResource = "Change Item"

  @Parameter(title: "Item", requestValueDialog: "Which item?")
  var item: ShoppingItemEntity

  @Parameter(title: "New Name", requestValueDialog: "What's the new name?")
  var name: String?

  @Parameter(title: "Quantity", inclusiveRange: (1, 99))
  var quantity: Int?

  init() {}

  init(item: ShoppingItemEntity, name: String? = nil, quantity: Int? = nil) {
    self.item = item
    self.name = name
    self.quantity = quantity
  }

  @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
    let store = AppStore.shared
    let (current, list) = try ShoppingIntents.item(item)
    if name == nil && quantity == nil {
      throw $name.needsValueError("What's the new name?")
    }
    let label = name?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty ?? current.label
    let newQuantity = quantity.map { $0 > 1 ? Double($0) : nil } ?? current.quantity
    await store.updateItem(current, in: list.id, label: label, quantity: newQuantity)
    await ShoppingIntents.finish(store)
    let spoken = ShoppingIntents.spoken(label, newQuantity.map { Int($0) })
    return .result(dialog: "Changed \(current.label) to \(spoken).")
  }
}

struct ReadListIntent: AppIntent {
  static let title: LocalizedStringResource = "Get Items"

  @Parameter(title: "List")
  var list: ShoppingListEntity?

  init() {}

  init(list: ShoppingListEntity? = nil) { self.list = list }

  @MainActor func perform() async throws
    -> some IntentResult & ReturnsValue<[ShoppingItemEntity]> & ProvidesDialog
  {
    let store = AppStore.shared
    let target = try ShoppingIntents.list(list) ?? store.activeList
    let entities = store.items[target.id, default: []].map {
      ShoppingItemEntity($0, listID: target.id, listName: target.name)
    }
    guard !entities.isEmpty else {
      return .result(value: entities, dialog: "\(target.name) is empty.")
    }
    let spoken = entities.map { ShoppingIntents.spoken($0.label, $0.quantity) }
      .formatted(.list(type: .and))
    return .result(value: entities, dialog: "On \(target.name): \(spoken).")
  }
}

// MARK: Lists

struct CreateListIntent: AppIntent {
  static let title: LocalizedStringResource = "Create List"

  @Parameter(title: "Name", requestValueDialog: "What should the list be called?")
  var name: String

  init() {}

  init(name: String) { self.name = name }

  @MainActor func perform() async throws
    -> some IntentResult & ReturnsValue<ShoppingListEntity> & ProvidesDialog
  {
    let store = AppStore.shared
    guard let value = name.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty else {
      throw $name.needsValueError("What should the list be called?")
    }
    // Online, new lists live in Shopping List Cloud, as when created in the app.
    if store.storageMode == .online {
      do {
        try await store.createCloudList(name: value)
      } catch {
        throw ShoppingIntentError.cloudUnavailable
      }
    } else {
      store.createList(name: value)
    }
    await ShoppingIntents.finish(store)
    let created = store.lists.last(where: { $0.name == value }) ?? store.activeList
    return .result(value: ShoppingListEntity(created), dialog: "Created \(value).")
  }
}

struct RenameListIntent: AppIntent {
  static let title: LocalizedStringResource = "Rename List"

  @Parameter(title: "List", requestValueDialog: "Which list?")
  var list: ShoppingListEntity

  @Parameter(title: "New Name", requestValueDialog: "What's the new name?")
  var name: String

  init() {}

  init(list: ShoppingListEntity, name: String) {
    self.list = list
    self.name = name
  }

  @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
    let store = AppStore.shared
    guard var current = try ShoppingIntents.list(list) else {
      throw ShoppingIntentError.listNotFound
    }
    guard let value = name.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty else {
      throw $name.needsValueError("What's the new name?")
    }
    let oldName = current.name
    current.name = value
    store.updateList(current)
    await ShoppingIntents.finish(store)
    return .result(dialog: "Renamed \(oldName) to \(value).")
  }
}

struct DeleteListIntent: AppIntent {
  static let title: LocalizedStringResource = "Delete List"

  @Parameter(title: "List", requestValueDialog: "Which list?")
  var list: ShoppingListEntity

  init() {}

  init(list: ShoppingListEntity) { self.list = list }

  @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
    let store = AppStore.shared
    guard let current = try ShoppingIntents.list(list) else {
      throw ShoppingIntentError.listNotFound
    }
    guard store.lists.count > 1 else { throw ShoppingIntentError.lastList }
    try await requestConfirmation(
      result: .result(dialog: "Delete \(current.name) and all its items?"))
    store.deleteList(current)
    await ShoppingIntents.finish(store)
    return .result(dialog: "Deleted \(current.name).")
  }
}

struct OpenListIntent: AppIntent {
  static let title: LocalizedStringResource = "Open List"
  static let openAppWhenRun = true

  @Parameter(title: "List", requestValueDialog: "Which list?")
  var list: ShoppingListEntity

  init() {}

  init(list: ShoppingListEntity) { self.list = list }

  @MainActor func perform() async throws -> some IntentResult {
    let store = AppStore.shared
    guard let current = try ShoppingIntents.list(list) else {
      throw ShoppingIntentError.listNotFound
    }
    store.activeListID = current.id
    store.save()
    return .result()
  }
}

// MARK: Siri phrases

struct ShoppingListShortcuts: AppShortcutsProvider {
  static var appShortcuts: [AppShortcut] {
    AppShortcut(
      intent: AddItemsIntent(),
      phrases: [
        "Add to \(.applicationName)",
        "Add items to \(.applicationName)",
        "Add something to \(\.$list) in \(.applicationName)",
      ],
      shortTitle: "Add Items", systemImageName: "plus.circle")
    AppShortcut(
      intent: CheckOffItemIntent(),
      phrases: [
        "Check off \(\.$item) in \(.applicationName)",
        "Check off an item in \(.applicationName)",
      ],
      shortTitle: "Check Off Item", systemImageName: "checkmark.circle")
    AppShortcut(
      intent: RemoveItemIntent(),
      phrases: [
        "Remove \(\.$item) from \(.applicationName)",
        "Remove an item from \(.applicationName)",
      ],
      shortTitle: "Remove Item", systemImageName: "minus.circle")
    AppShortcut(
      intent: ChangeItemIntent(),
      phrases: [
        "Change \(\.$item) in \(.applicationName)",
        "Change an item in \(.applicationName)",
      ],
      shortTitle: "Change Item", systemImageName: "pencil")
    AppShortcut(
      intent: ReadListIntent(),
      phrases: [
        "What's on my \(.applicationName)",
        "What's on \(\.$list) in \(.applicationName)",
      ],
      shortTitle: "Get Items", systemImageName: "list.bullet")
    AppShortcut(
      intent: OpenListIntent(),
      phrases: ["Open \(\.$list) in \(.applicationName)"],
      shortTitle: "Open List", systemImageName: "checklist")
    AppShortcut(
      intent: CreateListIntent(),
      phrases: ["Create a list in \(.applicationName)"],
      shortTitle: "Create List", systemImageName: "plus.rectangle.on.rectangle")
    AppShortcut(
      intent: RenameListIntent(),
      phrases: ["Rename \(\.$list) in \(.applicationName)"],
      shortTitle: "Rename List", systemImageName: "character.cursor.ibeam")
    AppShortcut(
      intent: DeleteListIntent(),
      phrases: ["Delete \(\.$list) in \(.applicationName)"],
      shortTitle: "Delete List", systemImageName: "trash")
  }
}

// MARK: Helpers

enum ShoppingIntentError: Error, CustomLocalizedStringResourceConvertible {
  case listNotFound, itemNotFound, lastList, cloudUnavailable

  var localizedStringResource: LocalizedStringResource {
    switch self {
    case .listNotFound: "This list no longer exists."
    case .itemNotFound: "This item is no longer on the list."
    case .lastList: "The last list can't be deleted."
    case .cloudUnavailable: "Couldn't reach Shopping List Cloud. Please try again."
    }
  }
}

@MainActor
enum ShoppingIntents {
  /// Every item on every list, for Siri to match spoken names against.
  static func allItems() -> [ShoppingItemEntity] {
    let store = AppStore.shared
    return store.lists.flatMap { list in
      store.items[list.id, default: []].map {
        ShoppingItemEntity($0, listID: list.id, listName: list.name)
      }
    }
  }

  /// The list as it is now; nil when no list was given.
  static func list(_ entity: ShoppingListEntity?) throws -> ShoppingListDefinition? {
    guard let entity else { return nil }
    guard let list = AppStore.shared.lists.first(where: { $0.id == entity.id }) else {
      throw ShoppingIntentError.listNotFound
    }
    return list
  }

  /// The item as it is now, and the list it is on.
  static func item(_ entity: ShoppingItemEntity) throws -> (ShoppingItem, ShoppingListDefinition) {
    let store = AppStore.shared
    for list in store.lists {
      if let item = store.items[list.id]?.first(where: { $0.id == entity.id }) {
        return (item, list)
      }
    }
    throw ShoppingIntentError.itemNotFound
  }

  /// Saves at once (the app may be suspended right after) and tells Siri about the new names.
  static func finish(_ store: AppStore) async {
    await store.flushPersistence()
    ShoppingListShortcuts.updateAppShortcutParameters()
  }

  /// "Milk, bread\neggs" → ["Milk", "bread", "eggs"].
  nonisolated static func split(_ text: String) -> [String] {
    text.split(whereSeparator: { $0 == "," || $0 == "\n" || $0 == ";" })
      .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
      .filter { !$0.isEmpty }
  }

  nonisolated static func matches(_ name: String, _ query: String) -> Bool {
    let query = query.trimmingCharacters(in: .whitespacesAndNewlines)
    guard !query.isEmpty else { return true }
    return name.range(of: query, options: [.caseInsensitive, .diacriticInsensitive]) != nil
      || query.range(of: name, options: [.caseInsensitive, .diacriticInsensitive]) != nil
  }

  nonisolated static func spoken(_ label: String, _ quantity: Int?) -> String {
    guard let quantity, quantity > 1 else { return label }
    return "\(quantity) × \(label)"
  }
}

extension String {
  fileprivate var nilIfEmpty: String? { isEmpty ? nil : self }
}
