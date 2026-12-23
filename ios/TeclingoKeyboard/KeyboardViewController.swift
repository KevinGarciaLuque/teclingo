import UIKit

final class KeyboardViewController: UIInputViewController {

    // MARK: - Constantes

    private let debounce: TimeInterval = 0.35
    private let minChars = 2
    private let letterRows = ["qwertyuiop", "asdfghjklñ", "zxcvbnm"]
    private let symbolRows = ["1234567890", "-/:;()$&@\"", ".,?!'"]

    private let orange = UIColor(red: 1.0, green: 0.42, blue: 0.10, alpha: 1)
    private let keyColor = UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(white: 0.36, alpha: 1) : UIColor.white }
    private let specialColor = UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(white: 0.22, alpha: 1) : UIColor(white: 0.68, alpha: 1) }

    // MARK: - Estado

    private let engine: TranslationEngine = MyMemoryEngine()

    private let suggestionLabel = UILabel()
    private let replaceButton = UIButton(type: .system)
    private let keysStack = UIStackView()

    private var shift = false
    private var symbols = false

    private var pendingWork: DispatchWorkItem?
    private var currentTask: Task<Void, Never>?
    private var requestId = 0
    private var pendingSource: String?
    private var pendingTranslation: String?
    private var lastReplaced: String?
    private var deleteTimer: Timer?

    // MARK: - Ciclo de vida

    override func viewDidLoad() {
        super.viewDidLoad()
        setupLayout()
        buildKeys()
        showHint()
    }

    override func textDidChange(_ textInput: UITextInput?) {
        scheduleTranslate()
    }

    override func selectionDidChange(_ textInput: UITextInput?) {
        scheduleTranslate()
    }

    // MARK: - Layout

    private func setupLayout() {
        let height = view.heightAnchor.constraint(equalToConstant: 290)
        height.priority = UILayoutPriority(999)
        height.isActive = true

        // Barra de traducción
        suggestionLabel.font = .systemFont(ofSize: 16)
        suggestionLabel.numberOfLines = 2
        suggestionLabel.textColor = .secondaryLabel
        suggestionLabel.setContentHuggingPriority(.defaultLow, for: .horizontal)

        var config = UIButton.Configuration.filled()
        config.title = "Reemplazar"
        config.baseBackgroundColor = orange
        config.baseForegroundColor = .white
        config.cornerStyle = .medium
        replaceButton.configuration = config
        replaceButton.isHidden = true
        replaceButton.setContentHuggingPriority(.required, for: .horizontal)
        replaceButton.setContentCompressionResistancePriority(.required, for: .horizontal)
        replaceButton.addAction(UIAction { [weak self] _ in self?.replaceWithTranslation() }, for: .touchUpInside)

        let bar = UIStackView(arrangedSubviews: [suggestionLabel, replaceButton])
        bar.axis = .horizontal
        bar.spacing = 8
        bar.alignment = .center
        bar.heightAnchor.constraint(greaterThanOrEqualToConstant: 40).isActive = true

        keysStack.axis = .vertical
        keysStack.spacing = 8
        keysStack.distribution = .fillEqually

        let root = UIStackView(arrangedSubviews: [bar, keysStack])
        root.axis = .vertical
        root.spacing = 6
        root.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(root)
        NSLayoutConstraint.activate([
            root.topAnchor.constraint(equalTo: view.topAnchor, constant: 6),
            root.bottomAnchor.constraint(equalTo: view.bottomAnchor, constant: -6),
            root.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 4),
            root.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -4),
        ])
    }

    // MARK: - Teclas

    private func buildKeys() {
        keysStack.arrangedSubviews.forEach { $0.removeFromSuperview() }
        let rows = symbols ? symbolRows : letterRows

        keysStack.addArrangedSubview(makeRow(rows[0].map { (charKey($0), 1) }))
        keysStack.addArrangedSubview(makeRow(rows[1].map { (charKey($0), 1) }))

        var third: [(UIView, CGFloat)] = []
        if !symbols { third.append((shiftKey(), 1.5)) }
        third += rows[2].map { (charKey($0), 1) }
        third.append((backspaceKey(), 1.5))
        keysStack.addArrangedSubview(makeRow(third))

        var bottom: [(UIView, CGFloat)] = []
        if needsInputModeSwitchKey { bottom.append((globeKey(), 1.2)) }
        bottom.append((specialKey(symbols ? "ABC" : "?123") { [weak self] in
            self?.symbols.toggle(); self?.buildKeys()
        }, 1.4))
        bottom.append((specialKey("espacio") { [weak self] in self?.insert(" ") }, 4))
        bottom.append((charKey("."), 1))
        bottom.append((returnKey(), 1.6))
        keysStack.addArrangedSubview(makeRow(bottom))
    }

    /// Fila con anchos proporcionales al peso de cada tecla.
    private func makeRow(_ keys: [(view: UIView, weight: CGFloat)]) -> UIView {
        let row = UIStackView()
        row.axis = .horizontal
        row.spacing = 5
        row.distribution = .fill
        let total = keys.reduce(0) { $0 + $1.weight }
        let gaps = CGFloat(keys.count - 1) * row.spacing

        for (i, key) in keys.enumerated() {
            row.addArrangedSubview(key.view)
            if i < keys.count - 1 { // la última tecla ocupa el espacio restante
                let share = key.weight / total
                key.view.widthAnchor.constraint(
                    equalTo: row.widthAnchor, multiplier: share, constant: -gaps * share
                ).isActive = true
            }
        }
        return row
    }

    private func baseKey(_ title: String, color: UIColor, font: CGFloat = 22) -> UIButton {
        let b = UIButton(type: .custom)
        b.setTitle(title, for: .normal)
        b.setTitleColor(.label, for: .normal)
        b.titleLabel?.font = .systemFont(ofSize: font)
        b.backgroundColor = color
        b.layer.cornerRadius = 6
        return b
    }

    private func charKey(_ c: Character) -> UIView {
        let shown = (shift && !symbols) ? String(c).uppercased() : String(c)
        let b = baseKey(shown, color: keyColor)
        b.addAction(UIAction { [weak self] _ in
            guard let self else { return }
            self.insert(shown)
            if self.shift { self.shift = false; self.buildKeys() }
        }, for: .touchUpInside)
        return b
    }

    private func specialKey(_ title: String, action: @escaping () -> Void) -> UIView {
        let b = baseKey(title, color: specialColor, font: 15)
        b.addAction(UIAction { _ in action() }, for: .touchUpInside)
        return b
    }

    private func shiftKey() -> UIView {
        let b = baseKey(shift ? "⇧" : "⇪", color: shift ? keyColor : specialColor, font: 18)
        b.addAction(UIAction { [weak self] _ in
            self?.shift.toggle(); self?.buildKeys()
        }, for: .touchUpInside)
        return b
    }

    private func returnKey() -> UIView {
        let b = baseKey("↵", color: orange, font: 20)
        b.setTitleColor(.white, for: .normal)
        b.addAction(UIAction { [weak self] _ in self?.insert("\n") }, for: .touchUpInside)
        return b
    }

    private func globeKey() -> UIView {
        let b = baseKey("🌐", color: specialColor, font: 18)
        b.addTarget(self, action: #selector(handleInputModeList(from:with:)), for: .allTouchEvents)
        return b
    }

    /// Borrar: mantener pulsado repite el borrado.
    private func backspaceKey() -> UIView {
        let b = baseKey("⌫", color: specialColor, font: 18)
        b.addAction(UIAction { [weak self] _ in self?.startDeleting() }, for: .touchDown)
        let stop = UIAction { [weak self] _ in self?.stopDeleting() }
        b.addAction(stop, for: [.touchUpInside, .touchUpOutside, .touchCancel])
        return b
    }

    private func startDeleting() {
        deleteOnce()
        deleteTimer?.invalidate()
        deleteTimer = Timer.scheduledTimer(withTimeInterval: 0.4, repeats: false) { [weak self] _ in
            self?.deleteTimer = Timer.scheduledTimer(withTimeInterval: 0.08, repeats: true) { _ in
                self?.deleteOnce()
            }
        }
    }

    private func stopDeleting() {
        deleteTimer?.invalidate()
        deleteTimer = nil
    }

    private func deleteOnce() {
        textDocumentProxy.deleteBackward()
        scheduleTranslate()
    }

    private func insert(_ text: String) {
        textDocumentProxy.insertText(text)
        scheduleTranslate()
    }

    // MARK: - Traducción

    private func scheduleTranslate() {
        pendingWork?.cancel()
        let work = DispatchWorkItem { [weak self] in self?.translateNow() }
        pendingWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + debounce, execute: work)
    }

    private func translateNow() {
        let text = textDocumentProxy.documentContextBeforeInput ?? ""
        let source = SharedStore.source
        let target = SharedStore.target

        guard text.trimmingCharacters(in: .whitespacesAndNewlines).count >= minChars,
              text != lastReplaced,
              source != target else {
            clearSuggestion()
            return
        }

        guard hasFullAccess else {
            setStatus("Activa «Permitir acceso completo» en Ajustes › Teclingo")
            return
        }

        currentTask?.cancel()
        requestId += 1
        let myId = requestId

        currentTask = Task { [weak self] in
            guard let self else { return }
            do {
                let translated = try await self.engine.translate(text, from: source, to: target)
                await MainActor.run {
                    guard myId == self.requestId else { return } // llegó una petición más nueva
                    self.pendingSource = text
                    self.pendingTranslation = translated
                    self.suggestionLabel.textColor = .label
                    self.suggestionLabel.text = translated
                    self.replaceButton.isHidden = false
                }
            } catch TranslationError.tooLong {
                await MainActor.run {
                    guard myId == self.requestId else { return }
                    self.setStatus("Texto demasiado largo para traducir")
                }
            } catch is CancellationError {
                // petición reemplazada; no hacemos nada
            } catch {
                await MainActor.run {
                    guard myId == self.requestId else { return }
                    self.setStatus("No se pudo traducir (¿sin conexión?)")
                }
            }
        }
    }

    private func replaceWithTranslation() {
        guard let source = pendingSource, let translation = pendingTranslation else { return }

        // Solo reemplazamos si el texto no cambió desde que se tradujo.
        let before = textDocumentProxy.documentContextBeforeInput ?? ""
        guard before == source else {
            scheduleTranslate()
            return
        }

        lastReplaced = translation
        for _ in 0..<before.count { textDocumentProxy.deleteBackward() }
        textDocumentProxy.insertText(translation)
        clearSuggestion()
    }

    private func clearSuggestion() {
        requestId += 1 // invalida peticiones en curso
        currentTask?.cancel()
        pendingSource = nil
        pendingTranslation = nil
        replaceButton.isHidden = true
        showHint()
    }

    private func showHint() {
        suggestionLabel.textColor = .secondaryLabel
        suggestionLabel.text =
            "Escribe y verás la traducción aquí  (\(SharedStore.source.uppercased()) → \(SharedStore.target.uppercased()))"
    }

    private func setStatus(_ message: String) {
        pendingSource = nil
        pendingTranslation = nil
        replaceButton.isHidden = true
        suggestionLabel.textColor = .secondaryLabel
        suggestionLabel.text = message
    }
}
