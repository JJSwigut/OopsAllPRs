import SwiftUI
import UIKit
import shared

struct ContentView: View {
    private let activeWorkoutOpenRequest = ActiveWorkoutOpenRequest()

    var body: some View {
        SharedAppView(activeWorkoutOpenRequest: activeWorkoutOpenRequest)
            .ignoresSafeArea()
            .onOpenURL { url in
                guard url.scheme == "oopsallprs", url.host == "active-workout" else { return }
                activeWorkoutOpenRequest.request()
            }
    }
}

struct SharedAppView: UIViewControllerRepresentable {
    let activeWorkoutOpenRequest: ActiveWorkoutOpenRequest

    func makeUIViewController(context: Context) -> UIViewController {
        let developerToolsEnabled: Bool
        let localRoutineRelayToken: String?
        #if DEBUG
        developerToolsEnabled = true
        #else
        developerToolsEnabled = false
        #endif
        #if DEBUG && targetEnvironment(simulator)
        let process = ProcessInfo.processInfo
        if let token = process.environment["OOPS_LOCAL_ROUTINE_RELAY_TOKEN"],
           token.range(of: "^[A-Za-z0-9_-]{32,128}$", options: .regularExpression) != nil {
            localRoutineRelayToken = token
        } else {
            localRoutineRelayToken = process.arguments.contains("--local-routine-relay") ? "1" : nil
        }
        #else
        localRoutineRelayToken = nil
        #endif
        let container = UIViewController()
        let billingAdapter: FullAccessBillingAdapter?
        if #available(iOS 15.0, *) {
            billingAdapter = StoreKitFullAccessBillingAdapter()
        } else {
            billingAdapter = nil
        }
        let restAlertScheduler = RestLiveActivityCoordinator()
        let sharedController = IosAppViewControllerFactory().create(
            context: container,
            developerToolsEnabled: developerToolsEnabled,
            fullAccessBilling: billingAdapter,
            restAlertScheduler: restAlertScheduler,
            activeWorkoutOpenRequest: activeWorkoutOpenRequest,
            localRoutineRelayToken: localRoutineRelayToken
        )
        container.addChild(sharedController)
        container.view.addSubview(sharedController.view)
        sharedController.view.translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([
            sharedController.view.leadingAnchor.constraint(equalTo: container.view.leadingAnchor),
            sharedController.view.trailingAnchor.constraint(equalTo: container.view.trailingAnchor),
            sharedController.view.topAnchor.constraint(equalTo: container.view.topAnchor),
            sharedController.view.bottomAnchor.constraint(equalTo: container.view.bottomAnchor)
        ])
        sharedController.didMove(toParent: container)
        return container
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
