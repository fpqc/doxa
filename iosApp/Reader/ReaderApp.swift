//
//  ReaderApp.swift
//  Reader
//
//  Created by Aryan Raj on 08/07/26.
//

import SwiftUI

@main
struct ReaderApp: App {
    init() {
        // Android selection-menu parity: the EPUB reader draws its own
        // selection menu inside the page, so WebKit's native edit menu is
        // suppressed app-wide (see IosEpubEditMenuSuppression).
        IosEpubEditMenuSuppression.install()
#if DEBUG
        // UI tests launch a fresh logical library without deleting user files.
        // Keep this debug-only so production launches never clear persisted
        // preferences or reader sessions.
        if ProcessInfo.processInfo.arguments.contains("-episteme.ui-testing-reset-state"),
           let bundleIdentifier = Bundle.main.bundleIdentifier {
            UserDefaults.standard.removePersistentDomain(forName: bundleIdentifier)
            UserDefaults.standard.synchronize()
        }
#endif
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
