# Teclingo — iOS

Teclado de iPhone (extensión nativa en Swift) + app principal en SwiftUI.
**Requiere una Mac con Xcode 15 o superior.** No se puede compilar en Windows.

## Cómo abrirlo

```bash
brew install xcodegen
cd ios
xcodegen            # genera Teclingo.xcodeproj a partir de project.yml
open Teclingo.xcodeproj
```

En Xcode:
1. Selecciona el target **Teclingo** › *Signing & Capabilities* › elige tu **Team**. Haz lo mismo con **TeclingoKeyboard**.
2. Si el App Group `group.com.teclingo.app` te da error, cámbialo por uno propio. Debes actualizarlo en `project.yml` y en `Shared/SharedStore.swift`.
3. Conecta tu iPhone y pulsa ▶︎ (Run) con el esquema **Teclingo**.

## Activar el teclado en el iPhone

1. Ajustes › General › Teclado › Teclados › **Añadir teclado nuevo** › Teclingo.
2. Entra en Teclingo y activa **Permitir acceso completo** (sin esto no puede usar internet).
3. En cualquier app, mantén pulsado 🌐 para cambiar a Teclingo.

## Estructura

| Carpeta | Contenido |
|---|---|
| `Teclingo/` | App principal (SwiftUI): guía de activación, idiomas, campo de prueba |
| `TeclingoKeyboard/` | Extensión de teclado (UIKit): teclas, barra de traducción, reemplazo |
| `Shared/` | Código compartido: idiomas, preferencias (App Group), motor de traducción |

## Importante

- El motor actual (`MyMemoryEngine`) es **solo para prototipo**: envía el texto a un servicio público gratuito con límite diario. Antes de publicar, cámbialo por tu propio backend o por el framework Translation de Apple (implementa `TranslationEngine`).
- Las extensiones de teclado tienen un límite de memoria de ~50 MB: el modo sin conexión en iOS requiere pruebas.
- Los campos de contraseña usan siempre el teclado del sistema.
