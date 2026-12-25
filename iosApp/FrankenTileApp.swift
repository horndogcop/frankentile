// SPDX-License-Identifier: Apache-2.0 OR Unlicense

import SwiftUI

/// Best-effort SwiftUI shell for FrankenTile (CI-compiled only; no local macOS/iOS device).
@main
struct FrankenTileApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
