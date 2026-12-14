# GTekReceipt

App name on the phone: **GTek-Recibo**. Package `com.gtek.gtekreceipt`. Native Kotlin + Jetpack Compose, dark Material 3.

Scan the QR code on a Brazilian NFC-e receipt (camera or gallery image). The app opens the official SEFAZ page in a
WebView, reads the receipt and saves it in a **ledger** (Livro). Everything is stored only on the phone.
Rio de Janeiro (RJ) only for now.

## Build 1 (this version)

- Ledgers: create, switch (tap the name at the top), rename, colour, delete (type the name to confirm; deletes all its receipts).
- Add receipt: in-app camera scanner (yellow scan frame, flashlight) or pick an image from the gallery
  (or share a photo into the app). Duplicate warning by the 44-digit access key.
- Reading: WebView opens the QR link, waits for the receipt markers (about 15 s), parses the page, checks that the
  items add up to the total (**Verified**) and saves. "Show page" shows the live SEFAZ page for debugging.
  On errors, "Copy details" gives the full report.
- Receipts list: Today, This week, This month, Last month, This year, All, Custom range. Summary card with the total.
  Grouped by day.
- Receipt detail: store, CNPJ, address, items, subtotal/discount/total, payment, taxes, access key (copy), delete.
- English and Portuguese (Brazil): follows the phone, or choose in Settings.

Next: **Build 2** = reports and export (.xlsx + CSV). Later: AI reading of receipt photos, manual entry.

## Code map

| Folder | What |
|---|---|
| `nfce/` | `QrCheck` (QR → access key, state, problems), `QrFinder` (ML Kit + ZXing on images), `BrowserFetch` (WebView), `RjParser` (RJ page → data) |
| `data/` | SQLite database (`Db`), `Repo`, models. Receipt fields are optional so any source fits (NFC-e QR, AI scan, manual). |
| `ui/` | Compose screens, `AppViewModel`, theme |
| `util/Format.kt` | R$ money, Brasília dates, date filter presets |

Dates are grouped and shown in Brasília time (America/Sao_Paulo). Money is stored in cents.

## Build

GitHub Actions → "Build GTekReceipt Android APK" (debug) or "Build GTekReceipt release APK". Download from the run's Artifacts.

Signed with the public test key `app/debug.p12` (password `android`), so each build installs over the last. Not for a store release.
