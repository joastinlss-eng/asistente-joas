# Asistente Cobra (Android)

App de voz para Android según el documento "Asistente Cobra - Funciones y especificaciones v1.0".
Kotlin + API de Claude con tool calling.

## Obtener el APK (sin instalar nada): GitHub Actions
1. Crea un repositorio nuevo en github.com y sube todo el contenido de esta carpeta (incluida `.github`).
2. Ve a la pestaña **Actions** > "Compilar APK" > **Run workflow** (también corre solo al subir).
3. Al terminar (unos 5-8 min), abre la ejecución y descarga el artefacto **AsistenteCobra-apk**: dentro está `app-debug.apk`.
4. Pásalo al teléfono e instálalo (permite "instalar apps desconocidas").

## Obtener el APK con Android Studio
Abre esta carpeta, espera la sincronización y usa **Build > Build APK(s)**.
El APK queda en `app/build/outputs/apk/debug/app-debug.apk`.

## Primer uso
1. Abre la app y pulsa los botones del paso 1 (permisos, superposición, accesibilidad, notificaciones, batería).
   En Android 13+ puede hacer falta "Permitir ajustes restringidos" (Ajustes > Apps > Asistente Cobra > ⋮).
2. En Ajustes pega tu clave de API de Claude. Modelo por defecto: `claude-sonnet-5-5` (editable).
   Lo ideal es un servidor propio que guarde la clave; pon su dirección en "Dirección del servidor".
3. Pulsa **Iniciar Cobra**. Toca la cobra y habla. Toque largo = menú rápido.

## Estructura
- `Assistant.kt`: máquina de estados + bucle de tool calling. `Tools.kt`: herramientas para Claude.
- `Actions.kt`, `Calls.kt`, `Routes.kt`, `Apps.kt`, `Contacts.kt`: música, llamadas, mensajes, navegación, apps, ajustes.
- `CobraService.kt` + `BubbleView.kt`: avatar flotante. `CameraActivity.kt`: foto y video (CameraX).
- `Ui.kt`: servicio de accesibilidad. `Voice.kt`: reconocimiento y síntesis de voz.

## Pendiente / limitaciones
- Ocultar la cobra automáticamente en video a pantalla completa (opción de ajustes) no está implementado.
- WhatsApp, Telegram, etc. pueden cambiar su diseño y romper los pasos por accesibilidad.
- Código escrito sin compilar en el entorno de Claude: si el primer build falla, el error exacto sale en el log.
