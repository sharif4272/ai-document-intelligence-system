# DocIntel – Frontend (Next.js)

Web interface for the AI Document Intelligence System. It talks to the Spring Boot backend
(`../backend`) over its REST API.

| | |
|---|---|
| Framework | Next.js 16 (App Router), React 19, TypeScript |
| Styling | Tailwind CSS 4 (no component library) |
| Data | `fetch` to the backend REST API, polling for live progress |

## Features

- **Overview** – greeting banner, key numbers, drag-and-drop multi-file upload, invoice status breakdown, recent documents with live progress
- **Documents** – list with status filter; detail page with progress bar, processing timeline,
  extracted invoices, raw page text (with OCR confidence) and the original file in a document viewer
- **Invoices** – review queue with counts per status, filters (keyword, supplier, currency, date and amount range)
- **Invoice review screen** – summary card (total, supplier, findings, confidence); live "quick checks"
  (subtotal + tax = total, lines add up, qty × price); document viewer with zoom, rotate, pan, a
  "Clean copy" of the extracted invoice and the raw text; original document next to the extracted fields; confidence and evidence per
  field; validation issues highlighted on the field; AI suggestions that were rejected as "not in the
  document"; editable fields and line items; save (audited + re-validated) and approve; correction history
- **Search** – hybrid, keyword, semantic and full-text page search with highlighted snippets
- Backend connection indicator in the sidebar

## Run (Windows)

Requirements: **Node.js 20.9+** (`winget install OpenJS.NodeJS.LTS`), backend running on port 8080.

```powershell
cd frontend
copy .env.example .env.local     # only if the backend is not on http://localhost:8080
npm install                      # first time only
npm run dev                      # http://localhost:3000
```

Other scripts: `npm run build` (production build), `npm start` (serve the build), `npm run lint`, `npm run typecheck`.

## Configuration (`.env.local`)

| Variable | Default | Purpose |
|---|---|---|
| `NEXT_PUBLIC_API_URL` | `http://localhost:8080` | Backend address |
| `NEXT_PUBLIC_API_KEY` | empty | Only if the backend runs with `APP_API_KEY` |

The backend allows browser calls from `http://localhost:3000` (CORS, `app.security.allowed-origins`).

## Structure

```
src/
├── app/                      pages (one folder = one URL)
│   ├── layout.tsx            shell: sidebar + content area
│   ├── page.tsx              /                  dashboard
│   ├── documents/page.tsx    /documents
│   ├── documents/[id]/       /documents/:id     document detail
│   ├── invoices/page.tsx     /invoices          review queue + filters
│   ├── invoices/[id]/        /invoices/:id      review & correction screen
│   └── search/page.tsx       /search
├── components/               reusable UI pieces
└── lib/
    ├── api.ts                typed API client (all endpoints + response types)
    ├── usePolling.ts         live refresh while documents are processing
    └── format.ts             money / date / size formatting
```

A Bengali walkthrough of how everything works is in [GUIDE_BN.md](GUIDE_BN.md).
