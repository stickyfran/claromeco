# Mi Claro Argentina — Documentación Completa de APIs

Documentación relevada en vivo sobre `https://m-miclaro.claro.com.ar`, `https://simple.claro.com.ar` y `https://functions.botmaker.com`.

---

## 1. Autenticación y Headers Comunes
- **Autenticación**: Cookies de sesión OAuth2/Keycloak (`ingreso.claro.com.ar` -> `m-miclaro.claro.com.ar/login/oauth2/code/idp`).
- **Headers estándar**:
  - `x-mimo-canal`: `MIMO`
  - `x-mimo-producto`: `<billNumber>` (ej. `1168573433`)
  - `x-mimo-producto-bn`: `<billNumber>` (usado en `/inbox/back/*` y `/portal-de-compras/back/*`)
  - `X-Mimo-Session-Id`: `<uuid>` (requerido en `/myconsumption/back/producto/*`)
  - `x-mimo-version`: `3.0.0` (`marco`), `7.6.0` (`myconsumption`), `2.25.1` (`myplan`), `8.7.0` (`factura`), `6.4.0` (`simmanagement`), `2.1.1` (`claims`)

---

## 2. Usuario, Líneas Vinculadas y Perfil (`/marco/back/*`)
- `GET /marco/back/usuario/detalle` (`x-mimo-version: 3.0.0`)
  - Devuelve `productosVinculados[]` con `billNumber`, `alias`, `negocioClave` (`pp`), `estado`.
- `GET /marco/back/perfil?billNumber=<double-url-encoded-base64(billNumber)>`
  - Devuelve `accountId`, `clientId`, `lineType`, `lineStatus`, `habilidades[]`.
- `GET /marco/back/GA4/user?billNumber=<billNumber>`
  - Devuelve `gci`, `gciHashSha256`, `accountId`, `clientId`.
- **Perfil Digital externo**: `https://miusuario.claro.com.ar/?c=MiClaro&f=nc`

---

## 3. Consumos, Saldos, Packs y Beneficios (`/myconsumption/back/*`)
Todos requieren `x-mimo-canal: MIMO`, `x-mimo-producto: <billNumber>`, `x-mimo-version: 7.6.0`, `X-Mimo-Session-Id: <uuid>`:
- `GET /myconsumption/back/producto/accumulatedData`
  - Devuelve `{ amount, formattedAmount, unit }`.
- `GET /myconsumption/back/producto/packageConsumption`
  - Headers extra: `businesstype: PP`, `packagetype: DATA | VOICE | SMS`.
  - Devuelve `packages[]` con `additionalInfo.description`, `available`, `availableUnit`, `included`, `includedUnit`, `availablePercentage`, `endDate`, `inactive`, `depleted`, `packagesItems[]`.
- `GET /myconsumption/back/producto/rechargeInformation`
  - Headers extra: `operation: BALANCES_CREDITS` (o `BALANCES_PROMOTIONAL`), `packagetype: RECHARGE`.
  - Devuelve `{ amount, amountUnit, expirationDate, lastRechargeDate, details[] }`.
- `GET /myconsumption/back/producto/benefitsStatus`
  - Headers extra: `packagetype: BENEFITS`, `service: SERVICE_WHATSAPP`.
  - Devuelve `lineBenefits[]` con `expirationDate`, `status`, `title`.
- `GET /myconsumption/back/producto/initialsParams` y `GET /myconsumption/back/producto/actions`
  - Detalle de consumo por período (`action: INTERNET | CALLS | SMS | OTHERS`, `fromdate`, `todate`).

---

## 4. Packs Disponibles, Compra con Saldo y Recargas
- `GET /portal-de-compras/back/producto/packs/recommended` (`x-mimo-producto-bn: <billNumber>`)
- `GET /portal-de-compras/back/producto/portal/redirect-url?redirectTo=<encodedPath>` (`x-mimo-producto-bn: <billNumber>`)
  - Devuelve `{"url": "https://simple.claro.com.ar/inicio/login/external-auth?..."}`.
- **Catálogo SSR en `https://simple.claro.com.ar/inicio/?sessionOrigin=mimoPdc`**:
  - `<div id="home-links" data-gprs-packs="..." data-sms-packs="..." data-credit-to-show="...">`
- **Compra nativa con saldo**:
  - `POST https://simple.claro.com.ar/inicio/buy/pack?sessionOrigin=mimoPdc`
  - Body JSON: `{ packId, packOfferType, packageDescription, packageFamily, packageValue, packageValueAmount, hasCashback, isRenewable, isNightPack, loanAmount, paymentType: "SALDO", pixelTransactionId, mcc, roamingOfferApplies }`
  - Respuesta: `{"success": true, "response": {}}`
- **Ofertas de recarga**:
  - `GET https://simple.claro.com.ar/inicio/recharge-with-credit-card/amounts-offer?sessionOrigin=mimoPdc`
  - App Claro Pay: `com.ar.claropay.app`

---

## 5. Chat de Atención al Cliente (Botmaker)
- `POST /marco/back/producto/datosChat`
  - Headers: `x-mimo-canal: MIMO`, `x-mimo-producto: <billNumber>`, `x-mimo-version: 3.0.0`, `Content-Type: application/json`
  - Body: `{"s1_origin":"O.MICLAROWEB","origen":"O.MICLAROWEB"}` (o `O.VENTAS`, `O.BAJAARREPENTIMIENTO`, etc.)
  - Respuesta: `{"chatData":"<payload>"}`
- **URL del chat**:
  - `https://functions.botmaker.com/rest/public_code_actions/claroarmasivo/ventana_nueva_v3?autosubmit=1&enc_data=<chatData>`

---

## 6. Otras Secciones (`/myplan`, `/factura`, `/simmanagement`, `/claims`, `/help-center`, `/inbox`)
- **Mi Plan** (`/myplan/back/*`, `x-mimo-version: 2.25.1`):
  - `POST /myplan/back/producto/infoPlan` (`x-mimo-businesstype: PP`, `x-mimo-clientcategory: M`, `x-mimo-country: AR`, `x-mimo-producto`)
  - `GET /myplan/back/producto/commercialPlans` (`x-mimo-businesstype: PP`, `x-mimo-producto`)
- **Factura** (`/factura/back/*`, `x-mimo-version: 8.7.0`):
  - `POST /factura/back/cuenta/estado` (`x-mimo-cuenta`, `x-mimo-meta-producto`)
  - `GET /factura/back/producto/facturasEventuales` (`x-mimo-producto`)
- **Mi SIM** (`/simmanagement/back/*`, `x-mimo-version: 6.4.0`):
  - `GET /simmanagement/back/producto/getSimStatus` (`x-mimo-producto`)
- **Reclamos** (`/claims/back/*`, `x-mimo-version: 2.1.1`):
  - `GET /claims/back/producto/claims` (`x-mimo-account`, `x-mimo-producto`)
- **Centro de ayuda** (`/help-center/back/*`):
  - `GET /help-center/back/producto/getCategories` (`x-mimo-linetype: PP`, `x-mimo-producto`)
- **Inbox / Notificaciones** (`/inbox/back/*`):
  - `GET /inbox/back/public/ff`
  - `GET /inbox/back/producto/notifications` (`x-mimo-producto-bn`)
  - `GET /inbox/back/socket/handler/info?productobn=<billNumber>&globalUserId=<uuid>`
