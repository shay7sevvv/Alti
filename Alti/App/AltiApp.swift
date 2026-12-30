import SwiftUI

@main
struct AltiApp: App {
    @State private var viewModel = AltimeterViewModel.makeDefault()

    var body: some Scene {
        WindowGroup {
            ContentView(viewModel: viewModel)
        }
    }
}
