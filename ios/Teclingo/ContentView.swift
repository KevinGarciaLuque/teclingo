import SwiftUI

struct ContentView: View {
    @State private var source = SharedStore.source
    @State private var target = SharedStore.target
    @State private var testText = ""

    private let orange = Color(red: 1.0, green: 0.42, blue: 0.10)

    var body: some View {
        NavigationView {
            Form {
                Section {
                    Text("Escribe en tu idioma y mira la traducción sobre el teclado.")
                        .foregroundColor(.secondary)
                }

                Section(header: Text("1. Activa el teclado")) {
                    Text("Ajustes › General › Teclado › Teclados › Añadir teclado nuevo › Teclingo.\nLuego entra en Teclingo y activa «Permitir acceso completo» (necesario para traducir con internet).")
                        .font(.footnote)
                    Button("Abrir ajustes") {
                        if let url = URL(string: UIApplication.openSettingsURLString) {
                            UIApplication.shared.open(url)
                        }
                    }
                    .foregroundColor(orange)
                }

                Section(header: Text("2. Idiomas")) {
                    Picker("Escribo en", selection: $source) {
                        ForEach(languages, id: \.code) { Text($0.name).tag($0.code) }
                    }
                    Picker("Traducir a", selection: $target) {
                        ForEach(languages, id: \.code) { Text($0.name).tag($0.code) }
                    }
                }

                Section(header: Text("3. Pruébalo aquí"),
                        footer: Text("Mantén pulsado 🌐 en el teclado para cambiar a Teclingo.")) {
                    TextField("Escribe una frase…", text: $testText, axis: .vertical)
                        .lineLimit(3...5)
                }
            }
            .navigationTitle("Teclingo")
            .onChange(of: source) { SharedStore.source = $0 }
            .onChange(of: target) { SharedStore.target = $0 }
        }
        .navigationViewStyle(.stack)
    }
}
