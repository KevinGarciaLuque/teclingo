import Foundation

/// Idiomas disponibles (código → nombre).
let languages: [(code: String, name: String)] = [
    ("es", "Español"),
    ("en", "English"),
    ("pt", "Português"),
    ("fr", "Français"),
    ("de", "Deutsch"),
    ("it", "Italiano"),
]

/// Preferencias compartidas entre la app y el teclado mediante App Group.
enum SharedStore {
    static let appGroup = "group.com.teclingo.app"

    private static var defaults: UserDefaults {
        UserDefaults(suiteName: appGroup) ?? .standard
    }

    static var source: String {
        get { defaults.string(forKey: "source") ?? "es" }
        set { defaults.set(newValue, forKey: "source") }
    }

    static var target: String {
        get { defaults.string(forKey: "target") ?? "en" }
        set { defaults.set(newValue, forKey: "target") }
    }
}
