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

## Build 3: AI categories

- Every item gets a **category** (one list shared by all ledgers, Portuguese names, starts with 12 seed categories).
- **AI providers** (Settings → AI providers), tried in this fixed order, skipped when they have no key:
  1. Google Gemini (free; default model `gemini-3.1-flash-lite`) 2. OpenRouter (free; `openrouter/free` picks a free model)
  3. DeepSeek (paid; `deepseek-flash`) 4. Anthropic Claude (paid; picks a Haiku model) 5. OpenAI (paid; picks a `gpt-*-mini`)
  6. Groq (`openai/gpt-oss-120b`; moved last, its free tier is too limited).
  Rate limit / error / timeout / no internet → next provider. Refused key → message, then next. All fail → items stay
  uncategorised and are retried later (app start, next receipt, or "Categorise now").
  Keys are AES-encrypted with an Android Keystore key. Model field optional. Test button and monthly request counter per provider.
- The AI gets the current category list, uses one when it fits, otherwise creates a new one (max 40 categories).
- **Memory**: each product (normalised name) is remembered, so it's never sent to the AI twice. A user's choice
  (tap the category chip on an item) becomes the rule for that product everywhere and is never overridden by the AI.
- **Categories screen**: status, "Categorise now", add, rename, recolour, delete (items go back to uncategorised).
- Reports: "By category" (item totals). Export: Category column in the Items sheet and the CSV.
- (Build 3 used database version 2.)

## Build 4: category groups + donut

- Two levels: **group → category**. Starts with 5 groups: Alimentação (Mercearia, Hortifruti, Carnes, Padaria,
  Laticínios, Bebidas), Casa (Limpeza, Casa), Cuidados pessoais (Higiene, Farmácia), Pet, Outros.
  ("Alimentos" is now "Mercearia".)
- Groups are **managed by the AI**: a new category comes back with a group (existing, or a new broad one when none fits,
  max 10 groups); categories without a group get one on the next run. The user can rename/recolour/delete groups and
  choose a category's group (then the AI never moves it). Deleting a group sends its categories back to the AI.
- Reports: **donut chart by group** (total in the middle, up to 6 slices + "Rest", legend with %). Tap a slice or row
  to filter "By category" to that group; tap again to clear.
- Categories screen is organised by group. Export: Group column next to Category.
- (Build 4 used database version 3, which is now the baseline.)

## Build 5: chat, drill-downs, AI busy indicators, AI log

- **Data is kept from now on.** Database version 4 upgrades version 3 in place (adds the AI log, chat history and two
  read-only views). Schema SQL lives in `data/Schema.kt`; each future version adds a list there and a step in `Db.onUpgrade`.
  The 3 → 4 upgrade was tested on a SQLite copy with data.
- **Chat ("Pergunte", sparkle icon on Home)**, per ledger, history kept (Conversations / New conversation):
  1. The AI writes one read-only SQL SELECT over two views (`recibos`, `itens`: Brasília dates, R$ values) from the schema
     only; no receipts are sent.
  2. The phone checks it (`SqlGuard`: one SELECT/WITH, no PRAGMA/ATTACH/writes) and runs it on a separate read-only
     connection where `recibos`/`itens` are temp views limited to the ledger (max 200 rows). One fix attempt on errors.
  3. The AI gets the small result and writes the answer + follow-up suggestions.
  Answers are shown as number, table, bars, line or donut (drawn from the query result, never from AI numbers), or as a
  button that opens an existing list. "How I got this", "See receipts", voice input (Android speech).
- **Drill-down everywhere in Reports**: category, "No category", group (from the donut), store, payment, top product →
  items or receipts list for the same period (own date filter, sort by recent/highest, combine identical products,
  change an item's category, price-over-time line for a product, tap to open the receipt).
- **AI busy indicators**: strip under the Home top bar ("Categorizando produtos: 8 de 23…" with progress, no key, AI
  unavailable → tap to retry), pulsing "Categorizando…" chip on items, "values may change" note on Reports and lists.
- **AI log + counters**: every AI call (categorise, chat, test) logged with provider, model, task, ✔/✖, time, tokens and
  error; filters, details, copy, share, clear; optional request/answer texts. Keeps 30 days / 1,000 entries.
  Provider cards show calls today / this month / total, ✔/✖ this month, tokens, last use, last error.
  Red dot on Settings → AI providers when there were errors in the last 24 h.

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
| `ai/` | Providers (plain HTTPS), fallback chain with logging, categorisation prompts, chat prompts + SQL guard, categoriser job, encrypted key storage |
| `export/` | .xlsx writer (no library, plain zip + XML) and CSV writer (pure Kotlin) |
| `util/Format.kt` | R$ money, Brasília dates, date filter presets |

Dates are grouped and shown in Brasília time (America/Sao_Paulo). Money is stored in cents.

## Build

GitHub Actions → "Build GTekReceipt Android APK" (debug) or "Build GTekReceipt release APK". Download from the run's Artifacts.

Signed with the public test key `app/debug.p12` (password `android`), so each build installs over the last. Not for a store release.
