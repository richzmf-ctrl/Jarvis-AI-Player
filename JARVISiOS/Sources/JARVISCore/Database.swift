import Foundation
import SQLite3

private let SQLITE_TRANSIENT = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

/// Thin, thread-safe SQLite wrapper used for all JARVIS local persistence.
final class Database {
    static let shared: Database = {
        let url = AppPaths.root.appendingPathComponent("jarvis.sqlite")
        return Database(url: url)
    }()

    private var handle: OpaquePointer?
    private let lock = NSRecursiveLock()
    let url: URL

    init(url: URL) {
        self.url = url
        if sqlite3_open_v2(url.path, &handle, SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX, nil) != SQLITE_OK {
            NSLog("JARVIS: failed to open database at \(url.path)")
        }
        exec("PRAGMA journal_mode=WAL;")
        exec("PRAGMA foreign_keys=ON;")
        migrate()
    }

    deinit { sqlite3_close(handle) }

    private func migrate() {
        exec("""
        CREATE TABLE IF NOT EXISTS players (id TEXT PRIMARY KEY, json TEXT NOT NULL, updated REAL NOT NULL);
        CREATE TABLE IF NOT EXISTS servers (id TEXT PRIMARY KEY, json TEXT NOT NULL, updated REAL NOT NULL);
        CREATE TABLE IF NOT EXISTS memories (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            player_id TEXT NOT NULL,
            kind TEXT NOT NULL,
            text TEXT NOT NULL,
            subject TEXT,
            importance REAL NOT NULL DEFAULT 0.5,
            server TEXT,
            x INTEGER, y INTEGER, z INTEGER,
            created REAL NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_mem_player ON memories(player_id, created DESC);
        CREATE TABLE IF NOT EXISTS relationships (
            player_id TEXT NOT NULL,
            other TEXT NOT NULL,
            affinity REAL NOT NULL DEFAULT 0,
            interactions INTEGER NOT NULL DEFAULT 0,
            updated REAL NOT NULL,
            PRIMARY KEY (player_id, other)
        );
        CREATE TABLE IF NOT EXISTS kv (key TEXT PRIMARY KEY, value TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS episodes (id TEXT PRIMARY KEY, player_id TEXT, json TEXT NOT NULL, created REAL NOT NULL);
        CREATE TABLE IF NOT EXISTS mods (id TEXT PRIMARY KEY, json TEXT NOT NULL, created REAL NOT NULL);
        """)
    }

    @discardableResult
    func exec(_ sql: String) -> Bool {
        lock.lock(); defer { lock.unlock() }
        var err: UnsafeMutablePointer<CChar>?
        let rc = sqlite3_exec(handle, sql, nil, nil, &err)
        if rc != SQLITE_OK {
            NSLog("JARVIS SQL error: \(err.map { String(cString: $0) } ?? "?")")
            sqlite3_free(err)
            return false
        }
        return true
    }

    enum Value {
        case text(String), int(Int64), real(Double), null
    }

    @discardableResult
    func run(_ sql: String, _ params: [Value] = []) -> Bool {
        lock.lock(); defer { lock.unlock() }
        guard let stmt = prepare(sql, params) else { return false }
        defer { sqlite3_finalize(stmt) }
        let rc = sqlite3_step(stmt)
        return rc == SQLITE_DONE || rc == SQLITE_ROW
    }

    func query(_ sql: String, _ params: [Value] = []) -> [[String: Value]] {
        lock.lock(); defer { lock.unlock() }
        guard let stmt = prepare(sql, params) else { return [] }
        defer { sqlite3_finalize(stmt) }
        var rows: [[String: Value]] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            var row: [String: Value] = [:]
            for i in 0..<sqlite3_column_count(stmt) {
                let name = String(cString: sqlite3_column_name(stmt, i))
                switch sqlite3_column_type(stmt, i) {
                case SQLITE_INTEGER: row[name] = .int(sqlite3_column_int64(stmt, i))
                case SQLITE_FLOAT: row[name] = .real(sqlite3_column_double(stmt, i))
                case SQLITE_TEXT: row[name] = .text(sqlite3_column_text(stmt, i).map { String(cString: $0) } ?? "")
                default: row[name] = .null
                }
            }
            rows.append(row)
        }
        return rows
    }

    private func prepare(_ sql: String, _ params: [Value]) -> OpaquePointer? {
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(handle, sql, -1, &stmt, nil) == SQLITE_OK else {
            NSLog("JARVIS SQL prepare error: \(String(cString: sqlite3_errmsg(handle)))")
            return nil
        }
        for (i, p) in params.enumerated() {
            let idx = Int32(i + 1)
            switch p {
            case .text(let s): sqlite3_bind_text(stmt, idx, s, -1, SQLITE_TRANSIENT)
            case .int(let v): sqlite3_bind_int64(stmt, idx, v)
            case .real(let v): sqlite3_bind_double(stmt, idx, v)
            case .null: sqlite3_bind_null(stmt, idx)
            }
        }
        return stmt
    }

    // MARK: JSON document helpers

    func saveDocument<T: Encodable>(_ table: String, id: String, _ value: T) {
        guard let data = try? JSONEncoder.jarvis.encode(value), let json = String(data: data, encoding: .utf8) else { return }
        run("INSERT OR REPLACE INTO \(table) (id, json, updated) VALUES (?, ?, ?)",
            [.text(id), .text(json), .real(Date().timeIntervalSince1970)])
    }

    func loadDocuments<T: Decodable>(_ table: String, as type: T.Type) -> [T] {
        query("SELECT json FROM \(table) ORDER BY updated ASC").compactMap { row in
            guard case .text(let s)? = row["json"], let d = s.data(using: .utf8) else { return nil }
            return try? JSONDecoder.jarvis.decode(T.self, from: d)
        }
    }

    func deleteDocument(_ table: String, id: String) {
        run("DELETE FROM \(table) WHERE id = ?", [.text(id)])
    }

    func setValue(_ value: String, for key: String) {
        run("INSERT OR REPLACE INTO kv (key, value) VALUES (?, ?)", [.text(key), .text(value)])
    }

    func value(for key: String) -> String? {
        if case .text(let s)? = query("SELECT value FROM kv WHERE key = ?", [.text(key)]).first?["value"] { return s }
        return nil
    }
}

extension Database.Value {
    var string: String? { if case .text(let s) = self { return s }; return nil }
    var int: Int64? { if case .int(let v) = self { return v }; return nil }
    var double: Double? {
        switch self { case .real(let v): return v; case .int(let v): return Double(v); default: return nil }
    }
}

extension JSONEncoder {
    static let jarvis: JSONEncoder = {
        let e = JSONEncoder()
        e.dateEncodingStrategy = .secondsSince1970
        return e
    }()
}

extension JSONDecoder {
    static let jarvis: JSONDecoder = {
        let d = JSONDecoder()
        d.dateDecodingStrategy = .secondsSince1970
        return d
    }()
}

enum AppPaths {
    static let root: URL = {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: docs, withIntermediateDirectories: true)
        return docs
    }()

    static func dir(_ name: String) -> URL {
        let u = root.appendingPathComponent(name, isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        return u
    }

    static var recordings: URL { dir("Recordings") }
    static var videos: URL { dir("Episodes") }
    static var skins: URL { dir("Skins") }
    static var mods: URL { dir("Mods") }
    static var forge: URL { dir("ModForge") }
    static var serverPackages: URL { dir("ServerPackages") }
    static var models: URL { dir("Models") }
    static var worlds: URL { dir("Worlds") }
    static var backups: URL { dir("Backups") }
}
