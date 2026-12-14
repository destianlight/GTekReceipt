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

## Build 2

- **Reports** (chart icon at the top of the receipts screen), per ledger, with the same date filters:
  total, receipts, average receipt, items, discounts, taxes; spending by day (ranges up to ~2 months) or by month
  (tap a bar to see its value); by store; by payment; top 10 items. Warns about receipts that aren't verified.
- **Export** (download icon on Reports) for the chosen ledger and period, then **Share** or **Save to phone**:
  - **Excel (.xlsx)**: sheets Receipts, Items and Summary. Real dates, R$ number formats, frozen header row, filters.
  - **CSV**: one row per item, Brazilian Excel style (`;` separator, `,` decimals, UTF-8 with BOM).
  - File name: `GTek-Recibo <ledger> <from>_<to>.xlsx`.
- Fix: allows plain `http://` SEFAZ QR links (e.g. `http://www4.fazenda.rj.gov.br/...`) for `*.gov.br` only.

Later: AI reading of receipt photos, manual entry.

## Delivering code as a zip

The repo's "Apply zip" workflow strips a zip's single top-level folder. Zips are therefore always wrapped in one folder
(`GTekReceipt/app/...`). A zip whose only top-level entry is `app/` would land in the wrong place. Apply-zip can't delete
files or add `.github/workflows` files (paste those by hand).

## Code map

| Folder | What |
|---|---|
| `nfce/` | `QrCheck` (QR → access key, state, problems), `QrFinder` (ML Kit + ZXing on images), `BrowserFetch` (WebView), `RjParser` (RJ page → data) |
| `data/` | SQLite database (`Db`), `Repo`, models. Receipt fields are optional so any source fits (NFC-e QR, AI scan, manual). |
| `ui/` | Compose screens, `AppViewModel`, theme |
| `report/` | Report totals and chart buckets (pure Kotlin) |
| `export/` | .xlsx writer (no library, plain zip + XML) and CSV writer (pure Kotlin) |
| `util/Format.kt` | R$ money, Brasília dates, date filter presets |

Dates are grouped and shown in Brasília time (America/Sao_Paulo). Money is stored in cents.

## Build

GitHub Actions → "Build GTekReceipt Android APK" (debug) or "Build GTekReceipt release APK". Download from the run's Artifacts.

Signed with the public test key `app/debug.p12` (password `android`), so each build installs over the last. Not for a store release.
