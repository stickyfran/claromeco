# AGENTS.md — Directivas para `claromeco` (Mi Claro Manager)

Este documento define los criterios técnicos, de UX y de scraping que deben respetarse en cualquier cambio futuro sobre este repositorio.

## 1. Arquitectura y seguridad
- **100% local / sin backend con credenciales**: la app habla directo con `m-miclaro.claro.com.ar` y `simple.claro.com.ar` desde el dispositivo del usuario. Nunca enviar cookies, contraseñas ni tokens a servidores externos.
- **No usar navegadores headless pre-alpha (ej. Blood) para logins o pagos**: en Android usar `OkHttp` + `WebView` nativo; en GitHub Actions para páginas públicas usar **Playwright + Chromium**.
- **`WebView` seguro**:
  - `ClaroBridge` (`@JavascriptInterface`) solo se adjunta durante login (`!isQuickWebView`), nunca en páginas de terceros (`botmaker.com`, etc.).
  - Escapar siempre strings inyectados en JS con `JSONObject.quote(...)`.
  - Mantener `WebSettings.MIXED_CONTENT_NEVER_ALLOW` y destruir siempre todo `WebView` en `DisposableEffect`.
- **Aislamiento de cookies SSO por línea**: en `ClaroApiClient`, cada operación/línea que navegue a `simple.claro.com.ar` debe usar un `CookieJar` aislado por línea (nunca compartir un único jar entre líneas al listar o comprar).

## 2. Criterio de scraping y reglas remotas
- **Separar siempre la lógica de extracción de la APK**:
  - Toda versión de header (`x-mimo-version`), mapeo de códigos de pack (`packCodeNames`), selectores del DOM SSR y patrones de íconos/apps (`appIconPatterns`) viven en `config/claro-rules.json` (fuente única de verdad para Kotlin y Python).
- **Scraper resiliente (`scripts/scrape_claro.py`)**:
  - No depender de nombres de clases CSS hasheadas; anclar tarjetas en elementos semánticos/CTAs (`"Lo quiero"`).
  - Leer también atributos de imágenes/SVGs (`img[alt]`, `img[src]`, `title`, `aria-label`) porque Claro suele mostrar beneficios como íconos sin texto (WhatsApp, Instagram, TikTok, Spotify, YouTube, Prime Video, Disney+, Free Fire, etc.) y textos de GB extra.
  - Mantener actualizado el scraping de **planes**, **packs (prepago + pospago con paginación)**, **promos de recarga** (`asistencia.claro.com.ar/.../que-promociones-tengo-cuando-recargo`) y **tarifas prepago oficiales**.
  - Si con Playwright `planes == 0` o `packs == 0`, marcar `alert: true` y salir con código `2` para detectar roturas temprano.
  - Preservar `updatedAt` cuando el contenido no cambia para evitar commits vacíos en `data/`.
- **El catálogo público nunca debe mostrarse como "scrap" al usuario**:
  - En la UI, cruzar y fusionar silenciosamente los datos públicos con los packs autenticados (`PackCatalogMerger`) para enriquecer apps, GB exclusivos, descuentos y badges.
  - Jamás mostrar términos internos como *"scrap"*, *"scraper"*, *"JSON"* o *"fallback"* en pantallas orientadas al usuario.

## 3. Criterio de UI / UX
- **Tema único (`ClaroTheme`)**: toda la app (Dashboard, BottomSheets, Dialogs) debe usar `ClaroTheme(darkTheme = isDarkMode)` con `darkColorScheme` / `lightColorScheme` consistentes y números tabulares (`tnum`). Prohibido dejar sheets blancos/violetas de Material 3 por defecto en modo oscuro.
- **Ordenamiento por Mejor Valor (default)**:
  - Priorizar arriba los packs de mejor relación valor/precio (especialmente **ÉPICO**, combos con descuento y menor `$/GB` para vigencias mensuales).
  - Separar o etiquetar packs nocturnos / voz / SMS para no distorsionar el ranking de datos mensuales.
- **Recargas con promos destacadas**:
  - Resaltar visualmente el tramo que otorga **Gigas de regalo** (ej. hoy desde `$9.000`, leído dinámicamente desde `rechargePromos[]` en el catálogo público).
  - Cuando el usuario no tiene saldo suficiente para un pack, ofrecer **"Recargar"** (pre-resaltando el monto mínimo necesario o la promo recomendada) o **"Pagar con tarjeta / Préstamo"**.
- **Auto-actualización sin fricción**:
  - Aplicar *stale-while-revalidate* silencioso al abrir Packs (especialmente si hay `<= 2` packs directos). No obligar al usuario a apretar "Actualizar" manualmente.
- **Compra y activación en 1 toque**:
  - Para packs con `packId` y saldo suficiente, usar `POST /inicio/buy/pack` con `paymentType: "SALDO"` (que acredita y activa al instante en Claro prepago) y **refrescar automáticamente** los consumos de la línea al terminar.
  - Antes de confirmar compra con saldo, mostrar siempre **saldo actual → saldo estimado restante**.

## 4. Build, tests y releases
- **Solo Release en CI**: `.github/workflows/android.yml` debe correr `gradle testReleaseUnitTest assembleRelease` (no generar ni publicar APKs de debug).
- **No disparar APKs en commits de datos**: mantener `paths-ignore` para `data/**`, `scripts/**`, `config/**` y `*.md`.
- **Auto-updater resiliente (`AppUpdater.kt`)**: enviar siempre `User-Agent` en requests a GitHub y mantener el fallback al redirect `302` de `/releases/latest` para evitar `403` por rate limit en IPs móviles compartidas.
- **Tests obligatorios** para helpers puros (`ClaroRules`, `PackValueRanker`, `PackCatalogMerger`, `parseCurrencyAmount`, `AlarmHelper.parseExpirationDate`).
- **Memoria de mejoras futuras**:
  - Widget de inicio (Glance) con saldo, GB restantes y próximo vencimiento de la línea principal.
  - Nuevas secciones con APIs ya relevadas en `MI_CLARO_API_DOCS.md`: Mi Plan (`/myplan`), Inbox (`/inbox`), Estado de SIM (`/simmanagement`), Historial de consumos (`/myconsumption/back/producto/actions`).
  - Refactor incremental de `MainActivity.kt` → `MainViewModel` (`StateFlow`) y división de `DashboardScreen.kt` en componentes pequeños.
  - Activar `isMinifyEnabled = true` con reglas ProGuard verificadas.
  - Verificación SHA-256 en descargas de `AppUpdater.kt`.
