// swift-tools-version: 5.9
import PackageDescription

// Everything in the Mac app that isn't user interface: the Bible database, the reader's own data, reading plans,
// the timeline's geometry and the study assistant's lookups. It has no Apple-only code, so its tests also run on Linux.
#if os(Linux)
let sqlite: [Target] = [.systemLibrary(name: "CSQLite", path: "Sources/CSQLite", providers: [.apt(["libsqlite3-dev"])])]
let sqliteDependency: [Target.Dependency] = ["CSQLite"]
#else
let sqlite: [Target] = []
let sqliteDependency: [Target.Dependency] = []
#endif

let package = Package(
    name: "KJVCore",
    platforms: [.macOS(.v14)],
    products: [.library(name: "KJVCore", targets: ["KJVCore"])],
    targets: sqlite + [
        .target(name: "KJVCore", dependencies: sqliteDependency, linkerSettings: [.linkedLibrary("sqlite3")]),
        .testTarget(name: "KJVCoreTests", dependencies: ["KJVCore"]),
    ]
)
