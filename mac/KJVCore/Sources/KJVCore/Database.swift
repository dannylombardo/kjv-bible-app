import Foundation
#if canImport(SQLite3)
import SQLite3
#else
import CSQLite
#endif

public struct DatabaseError: Error, LocalizedError {
    public let message: String
    public var errorDescription: String? { message }
}

/// A value that can be bound to a `?` in a query.
public protocol Bindable {
    func bind(to statement: OpaquePointer, at index: Int32)
}

private let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

extension Int: Bindable {
    public func bind(to s: OpaquePointer, at i: Int32) { sqlite3_bind_int64(s, i, Int64(self)) }
}
extension Double: Bindable {
    public func bind(to s: OpaquePointer, at i: Int32) { sqlite3_bind_double(s, i, self) }
}
extension String: Bindable {
    public func bind(to s: OpaquePointer, at i: Int32) { sqlite3_bind_text(s, i, self, -1, transient) }
}

/// The current row of a query.
public struct Row {
    let statement: OpaquePointer
    public func int(_ i: Int32) -> Int { Int(sqlite3_column_int64(statement, i)) }
    public func double(_ i: Int32) -> Double { sqlite3_column_double(statement, i) }
    public func text(_ i: Int32) -> String {
        guard let p = sqlite3_column_text(statement, i) else { return "" }
        return String(cString: p)
    }
}

/// A small SQLite connection. Calls are serialized, so it can be used from any thread.
public final class Database: @unchecked Sendable {
    private var handle: OpaquePointer?
    private let lock = NSRecursiveLock()

    /// `readOnly` is for the Bible inside the app bundle: it never changes, so SQLite can skip all file locking.
    public init(path: String, readOnly: Bool) throws {
        let flags: Int32
        let name: String
        if readOnly {
            let escaped = path.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? path
            name = "file:\(escaped)?immutable=1"
            flags = SQLITE_OPEN_READONLY | SQLITE_OPEN_URI | SQLITE_OPEN_FULLMUTEX
        } else {
            name = path
            flags = SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX
        }
        guard sqlite3_open_v2(name, &handle, flags, nil) == SQLITE_OK else {
            let message = handle.map { String(cString: sqlite3_errmsg($0)) } ?? "Could not open the database"
            sqlite3_close(handle)
            throw DatabaseError(message: message)
        }
    }

    deinit { sqlite3_close(handle) }

    public func query<T>(_ sql: String, _ args: [Bindable] = [], _ map: (Row) -> T) throws -> [T] {
        lock.lock()
        defer { lock.unlock() }
        var statement: OpaquePointer?
        guard sqlite3_prepare_v2(handle, sql, -1, &statement, nil) == SQLITE_OK, let statement else { throw error() }
        defer { sqlite3_finalize(statement) }
        for (i, a) in args.enumerated() { a.bind(to: statement, at: Int32(i + 1)) }
        var out: [T] = []
        while true {
            switch sqlite3_step(statement) {
            case SQLITE_ROW: out.append(map(Row(statement: statement)))
            case SQLITE_DONE: return out
            default: throw error()
            }
        }
    }

    public func run(_ sql: String, _ args: [Bindable] = []) throws {
        _ = try query(sql, args) { _ in () }
    }

    /// Runs `body` as one transaction: all of its changes are saved, or none.
    public func transaction(_ body: () throws -> Void) throws {
        lock.lock()
        defer { lock.unlock() }
        try run("BEGIN IMMEDIATE")
        do {
            try body()
            try run("COMMIT")
        } catch {
            try? run("ROLLBACK")
            throw error
        }
    }

    private func error() -> DatabaseError { DatabaseError(message: String(cString: sqlite3_errmsg(handle))) }
}
