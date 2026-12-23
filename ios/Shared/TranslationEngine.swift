import Foundation

/// Motor de traducción. Cambia la implementación sin tocar el teclado.
protocol TranslationEngine {
    func translate(_ text: String, from source: String, to target: String) async throws -> String
}

enum TranslationError: Error {
    case tooLong
    case badResponse
}

/// ⚠️ SOLO PARA PROTOTIPO.
/// Usa la API pública gratuita de MyMemory (sin clave, con límite diario).
/// Envía el texto a un tercero: antes de publicar, reemplázala por tu propio
/// backend (con un LLM) o por el framework Translation de Apple.
struct MyMemoryEngine: TranslationEngine {

    private struct Response: Decodable {
        struct DataPart: Decodable { let translatedText: String }
        let responseData: DataPart
    }

    func translate(_ text: String, from source: String, to target: String) async throws -> String {
        // La API acepta como máximo ~500 bytes por consulta.
        guard text.utf8.count <= 480 else { throw TranslationError.tooLong }

        var components = URLComponents(string: "https://api.mymemory.translated.net/get")!
        components.queryItems = [
            URLQueryItem(name: "q", value: text),
            URLQueryItem(name: "langpair", value: "\(source)|\(target)"),
        ]
        guard let url = components.url else { throw TranslationError.badResponse }

        var request = URLRequest(url: url)
        request.timeoutInterval = 8

        let (data, _) = try await URLSession.shared.data(for: request)
        let decoded = try JSONDecoder().decode(Response.self, from: data)
        return Self.decodeEntities(decoded.responseData.translatedText)
    }

    private static func decodeEntities(_ s: String) -> String {
        s.replacingOccurrences(of: "&#39;", with: "'")
            .replacingOccurrences(of: "&quot;", with: "\"")
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "&lt;", with: "<")
            .replacingOccurrences(of: "&gt;", with: ">")
    }
}
