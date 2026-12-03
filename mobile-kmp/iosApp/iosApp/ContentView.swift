import SwiftUI
import ComposeApp

struct ComposeView: UIViewControllerRepresentable {
    let bridge: IosFirebaseNativeBridge

    func makeUIViewController(context: Context) -> UIViewController {
        return IosCloudBridgeKt.MainViewController(bridge: bridge)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    let bridge: IosFirebaseNativeBridge

    var body: some View {
        ComposeView(bridge: bridge)
            .ignoresSafeArea(.all, edges: .bottom)
    }
}
