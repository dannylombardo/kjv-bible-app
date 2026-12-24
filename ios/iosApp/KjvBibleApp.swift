// Only the names used here: the shared code also exports its own App, Context and so on, which would clash.
import class KjvShared.MainViewControllerKt
import class KjvShared.ModelDownloads
import class KjvShared.StudyModel
import SwiftUI
import UIKit

@main
struct KjvBibleApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var fullScreen = false

    var body: some Scene {
        WindowGroup {
            // The app draws behind the status bar and home indicator and handles the keyboard itself.
            AppView(fullScreen: $fullScreen).ignoresSafeArea().statusBarHidden(fullScreen)
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        StudyModel.shared.runtime = LiteRtRuntime()
        return true
    }

    // iOS finished downloading a study assistant model while the app was in the background.
    func application(
        _ application: UIApplication,
        handleEventsForBackgroundURLSession identifier: String,
        completionHandler: @escaping () -> Void
    ) {
        ModelDownloads.shared.handleWake(done: completionHandler)
    }
}

private struct AppView: UIViewControllerRepresentable {
    /// The reader hides the status bar while you scroll through a chapter.
    @Binding var fullScreen: Bool

    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.mainViewController(onFullScreen: { hide in withAnimation { fullScreen = hide.boolValue } })
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
