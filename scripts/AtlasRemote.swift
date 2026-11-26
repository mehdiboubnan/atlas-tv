import AppKit
import CoreGraphics
import Foundation

// UI state stays on the main actor. ADB runs asynchronously, in click order.
enum RemoteAction: String, CaseIterable, Sendable {
  case up, down, left, right, ok, holdOK, back, home, menu, info, channelUp, channelDown, playPause,
    openAtlas

  var title: String {
    switch self {
    case .up: "Up"
    case .down: "Down"
    case .left: "Left"
    case .right: "Right"
    case .ok: "OK"
    case .holdOK: "Hold OK"
    case .back: "Back"
    case .home: "Home"
    case .menu: "Menu"
    case .info: "Info"
    case .channelUp: "Channel +"
    case .channelDown: "Channel −"
    case .playPause: "Play / Pause"
    case .openAtlas: "Open Atlas TV"
    }
  }

  var symbol: String? {
    switch self {
    case .up: "chevron.up"
    case .down: "chevron.down"
    case .left: "chevron.left"
    case .right: "chevron.right"
    case .back: "arrow.backward"
    case .home: "house"
    case .menu: "line.3.horizontal"
    case .info: "info.circle"
    case .channelUp: "plus"
    case .channelDown: "minus"
    case .playPause: "playpause.fill"
    case .openAtlas: "tv"
    default: nil
    }
  }

  var arguments: [String] {
    if self == .openAtlas { return ["shell", "am", "start", "-n", "ma.atlas.tv/.MainActivity"] }
    let key: String =
      switch self {
      case .up: "KEYCODE_DPAD_UP"
      case .down: "KEYCODE_DPAD_DOWN"
      case .left: "KEYCODE_DPAD_LEFT"
      case .right: "KEYCODE_DPAD_RIGHT"
      case .ok, .holdOK: "KEYCODE_DPAD_CENTER"
      case .back: "KEYCODE_BACK"
      case .home: "KEYCODE_HOME"
      case .menu: "KEYCODE_MENU"
      case .info: "KEYCODE_INFO"
      case .channelUp: "KEYCODE_CHANNEL_UP"
      case .channelDown: "KEYCODE_CHANNEL_DOWN"
      case .playPause: "KEYCODE_MEDIA_PLAY_PAUSE"
      case .openAtlas: preconditionFailure("Launch handled above")
      }
    return ["shell", "input", "keyevent"] + (self == .holdOK ? ["--longpress"] : []) + [key]
  }
}

struct CommandResult: Sendable {
  let status: Int32
  let output: String
  var succeeded: Bool { status == 0 }
}

@MainActor
final class ADBClient {
  let executable: URL
  let serial: String
  private var tail: Task<CommandResult, Never>?
  private(set) var pending = 0

  init(executable: URL, serial: String) {
    self.executable = executable
    self.serial = serial
  }

  // Pin every command, including connection checks, to an emulator serial.
  func enqueue(_ arguments: [String], completion: @escaping @MainActor (CommandResult) -> Void) {
    guard pending < 16 else {
      completion(CommandResult(status: 1, output: "Remote is busy. Try again in a moment."))
      return
    }
    pending += 1
    let previous = tail
    let executable = self.executable
    let arguments = ["-s", serial] + arguments
    let task = Task { @MainActor in
      if let previous { _ = await previous.value }
      return await Self.run(executable: executable, arguments: arguments)
    }
    tail = task
    Task { @MainActor [weak self] in
      let result = await task.value
      self?.pending -= 1
      completion(result)
    }
  }

  func flush() async { if let tail { _ = await tail.value } }

  static func run(executable: URL, arguments: [String]) async -> CommandResult {
    await withCheckedContinuation { continuation in
      let process = Process()
      let output = Pipe()
      process.executableURL = executable
      process.arguments = arguments
      process.standardInput = FileHandle.nullDevice
      process.standardOutput = output
      process.standardError = output
      process.terminationHandler = { process in
        let text = String(
          decoding: output.fileHandleForReading.readDataToEndOfFile(), as: UTF8.self)
        continuation.resume(
          returning: CommandResult(status: process.terminationStatus, output: text))
      }
      do {
        try process.run()
        Task { @MainActor in
          try? await Task.sleep(for: .seconds(8))
          if process.isRunning { process.terminate() }
        }
      } catch {
        continuation.resume(returning: CommandResult(status: 1, output: error.localizedDescription))
      }
    }
  }
}

@MainActor
final class RemoteButton: NSButton {
  let remoteAction: RemoteAction
  weak var remote: RemoteController?

  init(_ action: RemoteAction, remote: RemoteController, iconOnly: Bool = false) {
    remoteAction = action
    self.remote = remote
    super.init(frame: .zero)
    title = iconOnly ? "" : action.title
    bezelStyle = .rounded
    controlSize = .large
    font = .systemFont(ofSize: 13, weight: .medium)
    if let symbol = action.symbol {
      image = NSImage(systemSymbolName: symbol, accessibilityDescription: action.title)
      symbolConfiguration = NSImage.SymbolConfiguration(
        pointSize: iconOnly ? 20 : 13, weight: .medium)
      imagePosition = iconOnly ? .imageOnly : .imageLeading
    }
    setAccessibilityLabel(action.title)
    toolTip =
      switch action {
      case .holdOK: "Long press OK: channel and group options"
      case .channelUp: "Previous page in a list; previous channel in full screen"
      case .channelDown: "Next page in a list; next channel in full screen"
      default: action.title
      }
    target = self
    self.action = #selector(pressed)
    translatesAutoresizingMaskIntoConstraints = false
    heightAnchor.constraint(equalToConstant: iconOnly || action == .ok ? 56 : 44).isActive = true
    if iconOnly || action == .ok { widthAnchor.constraint(equalToConstant: 64).isActive = true }
    if action == .ok {
      bezelColor = .controlAccentColor
      contentTintColor = .white
    }
  }

  override var alignmentRectInsets: NSEdgeInsets {
    NSEdgeInsets(top: 0, left: 0, bottom: 0, right: 0)
  }

  override func draw(_ dirtyRect: NSRect) {
    let area = bounds.insetBy(dx: 1, dy: 1)
    let shape = NSBezierPath(roundedRect: area, xRadius: 11, yRadius: 11)
    let base =
      remoteAction == .ok
      ? NSColor(calibratedRed: 0, green: 0.4, blue: 0.8, alpha: 1) : NSColor(calibratedWhite: isHighlighted ? 0.26 : 0.16, alpha: 1)
    (isHighlighted && remoteAction == .ok
      ? base.blended(withFraction: 0.2, of: .white) ?? base : base).setFill()
    shape.fill()
    if window?.firstResponder === self {
      NSColor.keyboardFocusIndicatorColor.setStroke()
      shape.lineWidth = 2
      shape.stroke()
    }
    let color = NSColor.white
    let titleFont = font ?? .systemFont(ofSize: 13)
    let attributes: [NSAttributedString.Key: Any] = [.font: titleFont, .foregroundColor: color]
    let size = (title as NSString).size(withAttributes: attributes)
    let iconSize: CGFloat = title.isEmpty ? 20 : 13
    let gap: CGFloat = image != nil && !title.isEmpty ? 7 : 0
    let iconWidth: CGFloat = image == nil ? 0 : iconSize
    let total = iconWidth + gap + size.width
    let start = (bounds.width - total) / 2
    if let image {
      let tinted =
        image.withSymbolConfiguration(NSImage.SymbolConfiguration(hierarchicalColor: color))
        ?? image
      tinted.draw(
        in: NSRect(x: start, y: (bounds.height - iconSize) / 2, width: iconSize, height: iconSize))
    }
    if !title.isEmpty {
      (title as NSString).draw(
        at: NSPoint(x: start + iconWidth + gap, y: (bounds.height - size.height) / 2),
        withAttributes: attributes)
    }
  }

  @objc private func pressed() { remote?.send(remoteAction) }
  required init?(coder: NSCoder) { fatalError("Programmatic button only") }
}

@MainActor
final class RemoteController: NSObject, NSApplicationDelegate, NSWindowDelegate {
  let client: ADBClient
  private(set) var window: NSWindow!
  private var buttons: [RemoteAction: RemoteButton] = [:]
  private let status = NSTextField(labelWithString: "Google TV emulator")
  private var monitor: Any?
  private var connectionTimer: Timer?

  init(client: ADBClient) { self.client = client }

  func applicationDidFinishLaunching(_ notification: Notification) {
    buildWindow()
    placeBesideEmulator()
    window.makeKeyAndOrderFront(nil)
    NSApp.activate(ignoringOtherApps: true)
    checkConnection()
    connectionTimer = Timer.scheduledTimer(withTimeInterval: 4, repeats: true) { [weak self] _ in
      Task { @MainActor [weak self] in self?.checkConnection() }
    }
    monitor = NSEvent.addLocalMonitorForEvents(matching: .keyDown) { [weak self] event in
      let consumed = MainActor.assumeIsolated {
        guard let self, event.modifierFlags.intersection([.command, .control, .option]).isEmpty
        else { return false }
        let action: RemoteAction? =
          switch event.keyCode {
          case 123: .left
          case 124: .right
          case 125: .down
          case 126: .up
          case 36, 76: .ok
          case 53: .back
          case 116: .channelUp
          case 121: .channelDown
          default: nil
          }
        guard let action else { return false }
        self.send(action)
        return true
      }
      return consumed ? nil : event
    }
  }

  func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }
  func applicationWillTerminate(_ notification: Notification) {
    if let monitor { NSEvent.removeMonitor(monitor) }
    connectionTimer?.invalidate()
  }

  func buildWindow() {
    window = NSWindow(
      contentRect: NSRect(x: 0, y: 0, width: 300, height: 580),
      styleMask: [.titled, .closable, .miniaturizable], backing: .buffered, defer: false)
    window.title = "Atlas Remote"
    window.delegate = self
    window.isReleasedWhenClosed = false
    window.level = .floating
    window.appearance = NSAppearance(named: .darkAqua)
    window.backgroundColor = NSColor(calibratedRed: 0.075, green: 0.08, blue: 0.10, alpha: 1)
    let content = NSView()
    content.wantsLayer = true
    content.layer?.backgroundColor = window.backgroundColor.cgColor
    window.contentView = content
    let stack = NSStackView()
    stack.orientation = .vertical
    stack.alignment = .centerX
    stack.spacing = 10
    stack.translatesAutoresizingMaskIntoConstraints = false
    content.addSubview(stack)
    NSLayoutConstraint.activate([
      stack.topAnchor.constraint(equalTo: content.topAnchor, constant: 20),
      stack.leadingAnchor.constraint(equalTo: content.leadingAnchor, constant: 24),
      stack.trailingAnchor.constraint(equalTo: content.trailingAnchor, constant: -24),
    ])
    let heading = NSTextField(labelWithString: "Atlas Remote")
    heading.font = .systemFont(ofSize: 23, weight: .semibold)
    stack.addArrangedSubview(heading)
    status.font = .systemFont(ofSize: 12)
    status.textColor = .secondaryLabelColor
    status.maximumNumberOfLines = 2
    status.alignment = .center
    status.lineBreakMode = .byWordWrapping
    status.translatesAutoresizingMaskIntoConstraints = false
    status.widthAnchor.constraint(equalToConstant: 252).isActive = true
    stack.addArrangedSubview(status)
    let dpad = NSGridView(views: [
      [NSView(), button(.up, iconOnly: true), NSView()],
      [button(.left, iconOnly: true), button(.ok), button(.right, iconOnly: true)],
      [NSView(), button(.down, iconOnly: true), NSView()],
    ])
    dpad.rowSpacing = 8
    dpad.columnSpacing = 8
    for i in 0..<3 {
      dpad.column(at: i).width = 64
      dpad.column(at: i).xPlacement = .center
    }
    stack.addArrangedSubview(dpad)
    stack.setCustomSpacing(18, after: status)
    stack.addArrangedSubview(row([.back, .home, .menu]))
    stack.addArrangedSubview(row([.holdOK, .info]))
    let caption = NSTextField(labelWithString: "CHANNEL / PAGE")
    caption.font = .systemFont(ofSize: 10, weight: .medium)
    caption.textColor = .secondaryLabelColor
    stack.addArrangedSubview(caption)
    stack.addArrangedSubview(row([.channelDown, .channelUp]))
    stack.addArrangedSubview(row([.playPause, .openAtlas]))
    let place = NSButton(
      title: "Place beside emulator", target: self, action: #selector(placeBesideEmulator))
    place.isBordered = false
    place.attributedTitle = NSAttributedString(
      string: "Place beside emulator",
      attributes: [
        .font: NSFont.systemFont(ofSize: 12), .foregroundColor: NSColor.linkColor,
      ])
    stack.addArrangedSubview(place)
    let menu = NSMenu()
    let appItem = NSMenuItem()
    let appMenu = NSMenu()
    appMenu.addItem(
      withTitle: "Quit Atlas Remote", action: #selector(NSApplication.terminate(_:)),
      keyEquivalent: "q")
    appItem.submenu = appMenu
    menu.addItem(appItem)
    NSApp.mainMenu = menu
  }

  private func button(_ action: RemoteAction, iconOnly: Bool = false) -> RemoteButton {
    let button = RemoteButton(action, remote: self, iconOnly: iconOnly)
    buttons[action] = button
    return button
  }

  private func row(_ actions: [RemoteAction]) -> NSView {
    let row = NSStackView(views: actions.map { button($0) })
    row.orientation = .horizontal
    row.spacing = 8
    row.distribution = .fillEqually
    row.translatesAutoresizingMaskIntoConstraints = false
    row.widthAnchor.constraint(equalToConstant: 252).isActive = true
    return row
  }

  func send(_ action: RemoteAction) {
    status.stringValue = "Sending \(action.title)…"
    status.textColor = .secondaryLabelColor
    client.enqueue(action.arguments) { [weak self] result in
      guard let self else { return }
      self.status.stringValue =
        result.succeeded ? "Sent \(action.title)" : "Start emulator to connect."
      self.status.textColor = result.succeeded ? .secondaryLabelColor : .systemOrange
    }
  }

  private func checkConnection() {
    guard client.pending == 0 else { return }
    client.enqueue(["get-state"]) { [weak self] result in
      guard let self else { return }
      self.status.stringValue =
        result.succeeded ? "Connected to Google TV emulator" : "Start emulator to connect."
      self.status.textColor = result.succeeded ? .secondaryLabelColor : .systemOrange
    }
  }

  @objc func placeBesideEmulator() {
    let screens = NSScreen.screens
    guard let primary = screens.first else { return }
    let ownSize = window.frame.size
    var screen = NSScreen.main ?? primary
    var origin = NSPoint(
      x: screen.visibleFrame.maxX - ownSize.width - 20,
      y: screen.visibleFrame.maxY - ownSize.height - 30)
    // Read bounds only, never window contents; no Accessibility or recording permission needed.
    if let windows = CGWindowListCopyWindowInfo(
      [.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]],
      let emulator = windows.first(where: { info in
        let owner = (info[kCGWindowOwnerName as String] as? String ?? "").lowercased()
        return (owner.contains("qemu") || owner.contains("emulator"))
          && (info[kCGWindowLayer as String] as? Int == 0)
      }),
      let bounds = emulator[kCGWindowBounds as String] as? [String: CGFloat],
      let x = bounds["X"], let y = bounds["Y"], let width = bounds["Width"],
      let height = bounds["Height"]
    {
      let frame = NSRect(x: x, y: primary.frame.maxY - y - height, width: width, height: height)
      screen = screens.first(where: { $0.frame.intersects(frame) }) ?? screen
      let available = screen.visibleFrame
      if frame.maxX + 16 + ownSize.width <= available.maxX {
        origin.x = frame.maxX + 16
      } else if frame.minX - 16 - ownSize.width >= available.minX {
        origin.x = frame.minX - 16 - ownSize.width
      } else {
        origin.x = available.maxX - ownSize.width - 12
      }
      origin.y = min(
        available.maxY - ownSize.height, max(available.minY, frame.maxY - ownSize.height))
    }
    window.setFrameOrigin(origin)
  }

  func renderPreview(to url: URL) throws {
    buildWindow()
    guard let view = window.contentView else { throw CocoaError(.fileReadUnknown) }
    view.layoutSubtreeIfNeeded()
    let appearance = NSAppearance(named: .darkAqua)!
    var png: Data?
    appearance.performAsCurrentDrawingAppearance {
      if let bitmap = view.bitmapImageRepForCachingDisplay(in: view.bounds) {
        view.cacheDisplay(in: view.bounds, to: bitmap)
        png = bitmap.representation(using: .png, properties: [:])
      }
    }
    guard let png else { throw CocoaError(.fileWriteUnknown) }
    try png.write(to: url)
  }

  func testAllButtons() async {
    buildWindow()
    for action in RemoteAction.allCases { buttons[action]?.performClick(nil) }
    await client.flush()
  }
}

@main
struct AtlasRemote {
  @MainActor static func main() async {
    let arguments = Array(CommandLine.arguments.dropFirst())
    func option(_ name: String) -> String? {
      guard let i = arguments.firstIndex(of: name), i + 1 < arguments.count else { return nil }
      return arguments[i + 1]
    }
    let serial = option("--serial") ?? "emulator-5556"
    guard serial.range(of: #"^emulator-[0-9]+$"#, options: .regularExpression) != nil else {
      print("Atlas Remote accepts emulator serials only.")
      exit(2)
    }
    let project = Bundle.main.bundleURL.deletingLastPathComponent().deletingLastPathComponent()
    let properties =
      (try? String(contentsOf: project.appendingPathComponent("local.properties"), encoding: .utf8))
      ?? ""
    let configuredSDK = properties.split(separator: "\n").first(where: { $0.hasPrefix("sdk.dir=") })
      .map { String($0.dropFirst(8)) }
    let sdk =
      ProcessInfo.processInfo.environment["ANDROID_HOME"] ?? configuredSDK ?? NSHomeDirectory()
      + "/Library/Android/sdk"
    let adb = option("--adb") ?? sdk + "/platform-tools/adb"
    guard FileManager.default.isExecutableFile(atPath: adb) else {
      print("Pass --adb with the SDK platform-tools/adb executable.")
      exit(2)
    }
    let client = ADBClient(executable: URL(fileURLWithPath: adb), serial: serial)
    if let value = option("--send") {
      guard let action = RemoteAction(rawValue: value) else {
        print("Unknown remote action")
        exit(2)
      }
      let result = await ADBClient.run(
        executable: client.executable, arguments: ["-s", serial] + action.arguments)
      print(result.output)
      exit(result.succeeded ? 0 : 1)
    }
    let application = NSApplication.shared
    application.appearance = NSAppearance(named: .darkAqua)
    let controller = RemoteController(client: client)
    if let path = option("--render-preview") {
      application.setActivationPolicy(.prohibited)
      do { try controller.renderPreview(to: URL(fileURLWithPath: path)) } catch {
        print(error.localizedDescription)
        exit(1)
      }
      return
    }
    if arguments.contains("--self-test") {
      application.setActivationPolicy(.prohibited)
      await controller.testAllButtons()
      print("Clicked all \(RemoteAction.allCases.count) native remote buttons.")
      return
    }
    application.setActivationPolicy(.regular)
    application.delegate = controller
    withExtendedLifetime(controller) { application.run() }
  }
}
