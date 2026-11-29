import SwiftUI
import shared

/// Main ContentView that hosts the Compose Multiplatform UI
struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea(.container)
    }
}

/// UIViewControllerRepresentable wrapper for Compose Multiplatform
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        #if DEBUG
        let partnerSetupEnabled = ProcessInfo.processInfo.arguments.contains("--partnerSetupEnabled")
        #else
        let partnerSetupEnabled = false
        #endif
        return MainViewControllerKt.MainViewController(partnerSetupEnabled: partnerSetupEnabled)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {
    }
}
