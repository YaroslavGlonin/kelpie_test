import SwiftUI
import Shared

/// iOS host-scaffolding: показывает Kotlin-UI как UIViewController.
/// Логики нет: только точка входа в общий Compose-граф.
@main
struct MoneyAuditApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}

struct ContentView: View {
    var body: some View {
        MainViewControllerKt.MainViewController()
            .ignoresSafeArea()
    }
}
