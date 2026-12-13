@preconcurrency import AVFoundation
import SwiftUI

struct ShoppingListScreen: View {
  @EnvironmentObject private var store: AppStore
  @State private var newItem = ""
  @State private var selectedItem: ShoppingItem?
  @State private var scannerPresented = false
  /// The item one-tap shopping just checked off, offered for undo for a few seconds.
  @State private var checkedOff: ShoppingItem?
  @State private var undoTimer: Task<Void, Never>?

  var body: some View {
    NavigationStack {
      ScrollView {
        if store.activeItems.isEmpty {
          EmptyListView().containerRelativeFrame(.vertical)
        } else {
          ItemCollection(
            items: store.activeItems, mode: store.viewMode,
            showCategoryLabels: store.showCategoryLabels,
            details: store.oneTapShopping ? { selectedItem = $0 } : nil
          ) { item in
            if store.oneTapShopping { checkOff(item) } else { selectedItem = item }
          }
          .padding(.horizontal, 16)
        }
      }
      .scrollDismissesKeyboard(.interactively)
      .refreshable { await store.sync() }
      .task {
        guard ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil else {
          return
        }
        while !Task.isCancelled {
          try? await Task.sleep(for: .seconds(60))
          guard !Task.isCancelled else { return }
          await store.backgroundSync()
        }
      }
      // While the server matches or draws icons, check that list every 3 s for 30 s, then every
      // 10 s for up to 3 minutes: drawing a new icon can take a minute or more.
      .task(
        id: PendingIconPoll(listID: store.activeListID, pending: store.activeListHasPendingIcons)
      ) {
        guard store.activeListHasPendingIcons,
          ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil
        else { return }
        for round in 0..<27 {
          try? await Task.sleep(for: .seconds(round < 10 ? 3 : 10))
          guard !Task.isCancelled else { return }
          await store.sync(reportErrors: false)
          if !store.activeListHasPendingIcons { return }
        }
      }
      .safeAreaInset(edge: .bottom) {
        VStack(spacing: 8) {
          if let checkedOff { undoBanner(checkedOff) }
          composer
        }
      }
      .navigationTitle(store.activeList.name)
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .topBarTrailing) {
          Menu {
            Picker("Shopping List", selection: $store.activeListID) {
              ForEach(store.lists) { Text($0.name).tag($0.id) }
            }
          } label: {
            Label("Choose list", systemImage: "list.bullet")
          }
          .onChange(of: store.activeListID) { store.save() }
        }
      }
      .sheet(item: $selectedItem) { ItemDetails(item: $0) }
      .sheet(isPresented: $scannerPresented) { ScannerSheet() }
      #if DEBUG
        .task {
          // Demo screenshots open the scanner or an item straight away.
          guard Demo.isActive else { return }
          try? await Task.sleep(for: .milliseconds(400))
          switch Demo.screen {
          case "scanner", "product": scannerPresented = true
          case "item": selectedItem = store.activeItems.first
          default: break
          }
        }
      #endif
      .alert(
        "Error",
        isPresented: Binding(
          get: { store.errorMessage != nil },
          set: { if !$0 { store.errorMessage = nil } })
      ) {
        Button("OK") { store.errorMessage = nil }
      } message: {
        Text(store.errorMessage ?? "")
      }
    }
  }

  private func checkOff(_ item: ShoppingItem) {
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
    withAnimation(.snappy) { checkedOff = item }
    Task { await store.checkOff(item) }
    undoTimer?.cancel()
    undoTimer = Task {
      try? await Task.sleep(for: .seconds(4))
      guard !Task.isCancelled else { return }
      withAnimation(.snappy) { checkedOff = nil }
    }
  }

  private func undoBanner(_ item: ShoppingItem) -> some View {
    HStack(spacing: 12) {
      Image(systemName: "checkmark.circle.fill").foregroundStyle(Color.shoppingAccent)
      Text("\(item.label) checked off").lineLimit(1)
      Spacer(minLength: 8)
      Button("Undo") {
        undoTimer?.cancel()
        withAnimation(.snappy) { checkedOff = nil }
        Task { await store.undoCheckOff(item) }
      }
      .fontWeight(.semibold)
      .accessibilityIdentifier("undo-check-off")
    }
    .font(.subheadline)
    .padding(.horizontal, 16).padding(.vertical, 12)
    .background(.regularMaterial, in: Capsule())
    .padding(.horizontal, 16)
    .transition(.move(edge: .bottom).combined(with: .opacity))
    .accessibilityElement(children: .contain)
    .accessibilityIdentifier("check-off-banner")
  }

  private var composer: some View {
    HStack(spacing: 10) {
      TextField("Add…", text: $newItem)
        .padding(.horizontal, 16)
        .frame(height: 46)
        .background(.background, in: Capsule())
        .overlay {
          Capsule().stroke(Color.shoppingAccent.opacity(0.16), lineWidth: 1)
        }
        .submitLabel(.done)
        .onSubmit {
          let label = newItem
          newItem = ""
          Task { await store.addItem(label: label) }
        }
        .accessibilityIdentifier("add-item-field")
      Button {
        scannerPresented = true
      } label: {
        Image(systemName: "camera.fill")
          .font(.system(size: 19, weight: .semibold))
          .frame(width: 46, height: 46)
      }
      .buttonStyle(.borderedProminent).buttonBorderShape(.circle).tint(.shoppingAccent)
      .accessibilityIdentifier("scan-item-button")
    }
    .padding(.horizontal, 16)
    .padding(.top, 12)
    .padding(.bottom, 10)
    .background {
      ZStack(alignment: .top) {
        Rectangle().fill(.regularMaterial)
        LinearGradient(
          colors: [.shoppingAccent.opacity(0.10), .shoppingMint.opacity(0.04), .clear],
          startPoint: .topLeading, endPoint: .bottomTrailing
        )
        Divider().overlay(Color.shoppingAccent.opacity(0.12))
      }
      .ignoresSafeArea(edges: .bottom)
    }
  }
}

private struct ItemDetails: View {
  @EnvironmentObject private var store: AppStore
  @Environment(\.dismiss) private var dismiss
  let item: ShoppingItem
  private var category: GroceryCategory { GroceryCategoryCatalog.category(for: item) }
  var body: some View {
    NavigationStack {
      List {
        if let imageURL = item.imageURL {
          Section {
            AsyncImage(url: imageURL) { image in
              image.resizable().scaledToFit()
            } placeholder: {
              ProgressView()
            }
            .frame(maxWidth: .infinity).frame(height: 180)
            .listRowBackground(Color.clear)
          }
        }
        Section {
          LabeledContent("Added", value: item.addedAt.formatted())
          if let barcode = item.barcode { LabeledContent("Barcode", value: barcode) }
          if let brand = item.brand { LabeledContent("Brand", value: brand) }
          LabeledContent {
            HStack(spacing: 6) {
              Image(systemName: category.symbol)
                .font(.caption.weight(.semibold))
                .frame(width: 16, height: 16)
              Text(category.title)
                .lineLimit(1)
                .minimumScaleFactor(0.72)
                .layoutPriority(1)
            }
            .fixedSize(horizontal: false, vertical: true)
            .foregroundStyle(category.accent)
          } label: {
            Text("Category")
          }
          if let quantity = item.quantity {
            LabeledContent(
              "Quantity", value: "\(quantity.formatted())\(item.unit.map { " \($0)" } ?? "")")
          }
          if let source = item.productSource { LabeledContent("Source", value: source) }
          if let type = item.productType { LabeledContent("Product Type", value: type) }
          if let specification = item.remoteSpecification, !specification.isEmpty {
            LabeledContent("Provider Details", value: specification)
          }
          if let list = store.lists.first(where: { $0.id == item.sourceListID }) {
            LabeledContent("Shopping List", value: list.name)
          }
        }
        Section("Stores") {
          Text(item.stores.isEmpty ? "Unknown" : item.stores.joined(separator: ", "))
        }
        Section {
          Button("Remove", role: .destructive) {
            Task {
              await store.remove(item)
              dismiss()
            }
          }
        }
      }.navigationTitle(item.label).toolbar { Button("Done") { dismiss() } }
    }
  }
}

private struct ScannerSheet: View {
  @EnvironmentObject private var store: AppStore
  @Environment(\.dismiss) private var dismiss
  @State private var code: String?
  @State private var product: ScannedProduct?
  @State private var isLookingUp = false
  @State private var lookupError: LookupFailure?

  var body: some View {
    NavigationStack {
      ZStack {
        #if DEBUG
          if Self.isScreenshotMode {
            FakeScannerCameraView {
              product = Self.demoProduct
            }
            .ignoresSafeArea(edges: .bottom)
          } else {
            BarcodeScanner(code: $code).ignoresSafeArea(edges: .bottom)
          }
        #else
          BarcodeScanner(code: $code).ignoresSafeArea(edges: .bottom)
        #endif
        ScannerOverlay(isLookingUp: isLookingUp)
      }
      .navigationTitle("Scan Product").navigationBarTitleDisplayMode(.inline)
      .toolbar { Button("Cancel") { dismiss() } }
      #if DEBUG
        .task {
          guard Demo.isActive, Demo.screen == "product" else { return }
          try? await Task.sleep(for: .milliseconds(600))
          product = Self.demoProduct
        }
      #endif
      .onChange(of: code) { _, value in
        guard let value, !isLookingUp, product == nil else { return }
        isLookingUp = true
        Task {
          do {
            guard
              let metadata = try await ProductLookup().find(
                barcode: value, preferences: store.lookupPreferences,
                customBarcodes: store.customBarcodes)
            else {
              lookupError = LookupFailure(
                title: "Product Not Found",
                message: "No product was found for this barcode.")
              code = nil
              isLookingUp = false
              return
            }
            product = ScannedProduct(barcode: value, metadata: metadata)
          } catch {
            lookupError = LookupFailure(
              title: "Product Lookup Failed",
              message: "Check your connection and try again.")
            code = nil
          }
          isLookingUp = false
        }
      }
      .sheet(item: $product) { value in
        ProductConfirmationSheet(product: value) { label, quantity in
          Task {
            await store.addItem(
              label: label, barcode: value.barcode, imageURL: value.metadata?.imageURL,
              brand: value.metadata?.brand, stores: value.metadata?.stores ?? [],
              quantity: quantity, exactLabel: value.metadata?.exactLabel,
              genericLabel: value.metadata?.genericLabel,
              productSource: value.metadata?.source, productType: value.metadata?.productType,
              categoryHints: value.metadata?.categoryHints,
              metadataResolved: true)
            dismiss()
          }
        } onRescan: {
          code = nil
        }
        .presentationDetents([.large])
      }
      .alert(item: $lookupError) { failure in
        Alert(
          title: Text(LocalizedStringKey(failure.title)),
          message: Text(LocalizedStringKey(failure.message)),
          dismissButton: .default(Text("Try Again")) {
            lookupError = nil
            code = nil
          })
      }
    }
  }

  fileprivate static var isScreenshotMode: Bool {
    #if DEBUG
      Demo.isActive || UserDefaults.standard.bool(forKey: "screenshotMode")
        || ProcessInfo.processInfo.arguments.contains { $0.contains("screenshotMode") }
        || ProcessInfo.processInfo.environment["screenshotMode"] == "true"
    #else
      false
    #endif
  }

  #if DEBUG
    private static var demoProduct: ScannedProduct {
      ScannedProduct(
        barcode: "7612345678901",
        metadata: ProductMetadata(
          label: Demo.isActive ? Demo.productLabel : "Raspberry Oat Yogurt",
          exactLabel: "Alpen Gut Raspberry Oat Yogurt",
          genericLabel: Demo.isActive ? Demo.productLabel : "Raspberry Oat Yogurt",
          brand: "Alpen Gut",
          imageURL: nil, stores: [Demo.isActive ? Demo.storeTitle : "Alpine Market"],
          source: "Open Food Facts",
          productType: "Yogurt",
          categoryHints: ["Yogurts"]))
    }
  #endif
}

#if DEBUG
  private struct FakeScannerCameraView: View {
    let onScan: () -> Void

    var body: some View {
      GeometryReader { geometry in
        let frameTop = min(CGFloat(154), max(112, geometry.size.height * 0.28))
        ZStack {
          // A loose bundle PNG (copied in Debug builds only): SwiftUI's Image(_:) no longer finds
          // these, UIImage(named:) does.
          Image(uiImage: UIImage(named: "DemoFridge") ?? UIImage())
            .resizable().scaledToFill()
            .frame(width: geometry.size.width, height: geometry.size.height)
            .scaleEffect(1.75)
            .offset(y: -220)
            .clipped()
            .accessibilityLabel("Demo refrigerator camera view")
            .accessibilityIdentifier("demo-fridge-camera")
          Color.black.opacity(0.05)
          Button(action: onScan) {
            Color.clear
              .contentShape(Rectangle())
          }
          .buttonStyle(.plain)
          .frame(width: 230, height: 126)
          .accessibilityLabel("Scan demo barcode")
          .accessibilityIdentifier("demo-barcode")
          .position(x: geometry.size.width / 2, y: frameTop + 63)
        }
      }
    }
  }
#endif

private struct LookupFailure: Identifiable {
  let id = UUID()
  let title: String
  let message: String
}

private struct ScannedProduct: Identifiable {
  let id = UUID()
  let barcode: String
  let metadata: ProductMetadata?
}

private struct ScannerOverlay: View {
  let isLookingUp: Bool

  var body: some View {
    GeometryReader { geometry in
      let horizontalInset: CGFloat = 28
      let frameHeight: CGFloat = 126
      let frameTop = min(CGFloat(154), max(112, geometry.size.height * 0.28))
      ZStack(alignment: .top) {
        Color.black.opacity(0.46).frame(height: 92)
        Text("Align the barcode inside the frame")
          .font(.subheadline.weight(.semibold)).foregroundStyle(.white).padding(.top, 35)
        RoundedRectangle(cornerRadius: 12)
          .stroke(Color.teal, lineWidth: 3)
          .frame(width: geometry.size.width - horizontalInset * 2, height: frameHeight)
          .offset(y: frameTop)
        Text("EAN-8, EAN-13, UPC-A and UPC-E")
          .font(.footnote).foregroundStyle(.white.opacity(0.9))
          .padding(.horizontal, 12).padding(.vertical, 7)
          .background(.black.opacity(0.48), in: Capsule())
          .offset(y: frameTop + frameHeight + 14)
        if isLookingUp {
          Rectangle().fill(.black.opacity(0.56)).ignoresSafeArea()
          VStack(spacing: 12) {
            ProgressView().tint(.white).controlSize(.large)
            Text("Looking up product…").font(.subheadline.weight(.semibold))
          }.foregroundStyle(.white).frame(maxWidth: .infinity, maxHeight: .infinity)
        }
      }
    }.allowsHitTesting(false)
  }
}

private struct ProductConfirmationSheet: View {
  @Environment(\.dismiss) private var dismiss
  let product: ScannedProduct
  let onAdd: (String, Double?) -> Void
  let onRescan: () -> Void
  @State private var label: String
  @State private var quantity: Int?

  init(
    product: ScannedProduct, onAdd: @escaping (String, Double?) -> Void,
    onRescan: @escaping () -> Void
  ) {
    self.product = product
    self.onAdd = onAdd
    self.onRescan = onRescan
    _label = State(initialValue: product.metadata?.label ?? "EAN \(product.barcode)")
  }

  var body: some View {
    NavigationStack {
      Form {
        Section {
          VStack(spacing: 10) {
            productImage.frame(maxWidth: .infinity).frame(height: 140)
            if let brand = product.metadata?.brand, !brand.isEmpty {
              Text(brand).font(.subheadline).foregroundStyle(.secondary)
            }
          }.listRowBackground(Color.clear)
        }
        Section("Item") {
          TextField("Label", text: $label)
          HStack {
            Text("Quantity")
            Spacer()
            Button {
              if let quantity { self.quantity = quantity > 1 ? quantity - 1 : nil }
            } label: {
              Image(systemName: "minus.circle.fill")
            }
            .buttonStyle(.borderless)
            .disabled(quantity == nil)
            Text(quantity.map(String.init) ?? "—").monospacedDigit().frame(minWidth: 28)
            Button {
              quantity = min(99, (quantity ?? 0) + 1)
            } label: {
              Image(systemName: "plus.circle.fill")
            }
            .buttonStyle(.borderless)
            .disabled(quantity == 99)
          }
        }
        Section("Product information") {
          LabeledContent("Barcode", value: product.barcode)
          LabeledContent("Source", value: product.metadata?.source ?? "No match found")
          if let stores = product.metadata?.stores, !stores.isEmpty {
            LabeledContent("Stores", value: stores.joined(separator: ", "))
          }
        }
      }
      .navigationTitle("Add Item").navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) {
          Button("Rescan") {
            dismiss()
            onRescan()
          }
        }
        ToolbarItem(placement: .confirmationAction) {
          Button("Add") { onAdd(label, quantity.map(Double.init)) }
            .disabled(label.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
      }
    }
  }

  @ViewBuilder private var productImage: some View {
    #if DEBUG
      if ScannerSheet.isScreenshotMode, let demoImage = UIImage(named: "DemoProduct") {
        Image(uiImage: demoImage).resizable().scaledToFit()
      } else {
        remoteProductImage
      }
    #else
      remoteProductImage
    #endif
  }

  @ViewBuilder private var remoteProductImage: some View {
    if let imageURL = product.metadata?.imageURL {
      AsyncImage(url: imageURL) { image in
        image.resizable().scaledToFit()
      } placeholder: {
        ProgressView()
      }
    } else {
      Image(systemName: "barcode.viewfinder")
        .font(.system(size: 54)).foregroundStyle(.teal)
    }
  }
}

private struct BarcodeScanner: UIViewControllerRepresentable {
  @Binding var code: String?
  func makeCoordinator() -> Coordinator { Coordinator(code: $code) }
  func makeUIViewController(context: Context) -> UIViewController {
    let controller = ScannerViewController()
    let session = controller.captureSession
    session.beginConfiguration()
    session.sessionPreset = .high
    defer { session.commitConfiguration() }
    guard let device = AVCaptureDevice.default(for: .video),
      let input = try? AVCaptureDeviceInput(device: device), session.canAddInput(input)
    else { return controller }
    if device.isFocusModeSupported(.continuousAutoFocus) {
      try? device.lockForConfiguration()
      device.focusMode = .continuousAutoFocus
      if device.isExposureModeSupported(.continuousAutoExposure) {
        device.exposureMode = .continuousAutoExposure
      }
      device.unlockForConfiguration()
    }
    session.addInput(input)
    let output = AVCaptureMetadataOutput()
    guard session.canAddOutput(output) else { return controller }
    session.addOutput(output)
    output.setMetadataObjectsDelegate(context.coordinator, queue: .main)
    let desiredTypes: [AVMetadataObject.ObjectType] = [
      .ean8, .ean13, .upce, .code128, .code39, .code93, .itf14,
    ]
    output.metadataObjectTypes = desiredTypes.filter(output.availableMetadataObjectTypes.contains)
    let preview = AVCaptureVideoPreviewLayer(session: session)
    preview.videoGravity = .resizeAspectFill
    controller.previewLayer = preview
    controller.metadataOutput = output
    controller.view.layer.addSublayer(preview)
    return controller
  }
  func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
  final class Coordinator: NSObject, AVCaptureMetadataOutputObjectsDelegate {
    @Binding var code: String?
    init(code: Binding<String?>) { _code = code }
    func metadataOutput(
      _ output: AVCaptureMetadataOutput, didOutput objects: [AVMetadataObject],
      from connection: AVCaptureConnection
    ) {
      guard code == nil else { return }
      code = (objects.first as? AVMetadataMachineReadableCodeObject)?.stringValue
    }
  }
}

private final class ScannerViewController: UIViewController {
  let captureSession = AVCaptureSession()
  var previewLayer: AVCaptureVideoPreviewLayer?
  var metadataOutput: AVCaptureMetadataOutput?

  override func viewWillAppear(_ animated: Bool) {
    super.viewWillAppear(animated)
    startCapture()
  }

  override func viewDidDisappear(_ animated: Bool) {
    super.viewDidDisappear(animated)
    stopCapture()
  }

  func startCapture() {
    let session = captureSession
    guard !session.isRunning, !session.inputs.isEmpty else { return }
    DispatchQueue.global(qos: .userInitiated).async { session.startRunning() }
  }

  private func stopCapture() {
    let session = captureSession
    guard session.isRunning else { return }
    DispatchQueue.global(qos: .userInitiated).async { session.stopRunning() }
  }

  override func viewDidLayoutSubviews() {
    super.viewDidLayoutSubviews()
    previewLayer?.frame = view.bounds
  }
}

private struct PendingIconPoll: Equatable {
  let listID: UUID
  let pending: Bool
}

/// Shown instead of the items when the list is empty: the tote bag from the start-up artwork and
/// where to add the first item.
struct EmptyListView: View {
  var body: some View {
    VStack(spacing: 10) {
      Image("EmptyList")
        .resizable().scaledToFit().frame(height: 170)
        .accessibilityHidden(true)
        .padding(.bottom, 6)
      Text("Your list is empty").font(.title3.bold())
      Text("Add items below or scan a barcode.")
        .font(.subheadline).foregroundStyle(.secondary)
        .multilineTextAlignment(.center)
    }
    .padding(.horizontal, 32)
    .accessibilityElement(children: .combine)
    .accessibilityIdentifier("empty-list")
  }
}
