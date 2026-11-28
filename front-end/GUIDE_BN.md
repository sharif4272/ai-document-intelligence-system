# Frontend গাইড (বাংলা): কোনটা কী, কীভাবে আর কখন কাজ করে

## ১. বড় ছবি: frontend আর backend কীভাবে কথা বলে

```
আপনার ব্রাউজার (http://localhost:3000)
        │  পেজ দেখায়, বাটন চাপলে request পাঠায়
        ▼
Next.js frontend (এই ফোল্ডার)  ──fetch──►  Spring Boot backend (http://localhost:8080/api/...)
                                              │
                                              ▼
                                         PostgreSQL, OCR, OpenAI
```

- **Frontend শুধু দেখায় আর পাঠায়।** কোনো ডেটা নিজে রাখে না, কোনো AI-ও চালায় না।
- সব কাজ backend করে। frontend শুধু backend-এর API-কে (যেমন `GET /api/documents`) জিজ্ঞেস করে, আর উত্তরটা সুন্দর করে দেখায়।
- তাই **frontend চালানোর আগে backend চালু থাকতে হবে।** বাঁ দিকের sidebar-এর নিচে সবুজ বিন্দু "Backend connected" দেখালে বুঝবেন সংযোগ ঠিক আছে।

## ২. Next.js-এর তিনটা মূল ধারণা (এটুকু জানলেই হবে)

**ক) ফোল্ডারই URL।** `src/app`-এর ভেতরে প্রতিটা ফোল্ডারের `page.tsx` একটা পেজ:

| ফাইল | URL | কী দেখায় |
|---|---|---|
| `app/page.tsx` | `/` | Dashboard |
| `app/documents/page.tsx` | `/documents` | সব ডকুমেন্টের তালিকা |
| `app/documents/[id]/page.tsx` | `/documents/abc-123` | একটা ডকুমেন্টের বিস্তারিত |
| `app/invoices/page.tsx` | `/invoices` | Review queue আর filter |
| `app/invoices/[id]/page.tsx` | `/invoices/xyz-789` | Invoice দেখা, সংশোধন আর approve |
| `app/search/page.tsx` | `/search` | খোঁজা |

`[id]` মানে URL-এর ওই অংশটা পরিবর্তনশীল। পেজের ভেতরে `useParams()` দিয়ে সেই মানটা পড়া হয়।

**খ) `layout.tsx` সব পেজের ফ্রেম।** বাঁ দিকের sidebar আর ডান দিকের কন্টেন্ট এলাকা এখানে একবারই লেখা আছে। পেজ বদলালে শুধু ডান দিকটা বদলায়।

**গ) `"use client"`।** ফাইলের শুরুতে এটা থাকলে কোডটা ব্রাউজারে চলে। আমাদের প্রায় সব পেজ এমন, কারণ সেগুলো বাটন, ফর্ম আর live update ব্যবহার করে।

## ৩. কোন ফাইল কী করে

```
src/lib/api.ts          ← backend-এর সাথে সব যোগাযোগ এখানে
src/lib/usePolling.ts   ← live progress-এর জন্য বারবার ডেটা আনা
src/lib/format.ts       ← টাকা, তারিখ, ফাইলের সাইজ সুন্দর করে দেখানো
src/components/         ← বারবার ব্যবহৃত অংশ (টেবিল, ব্যাজ, আপলোড বক্স ...)
```

**`api.ts` সবচেয়ে গুরুত্বপূর্ণ।** backend-এর প্রতিটা endpoint এখানে একটা function:

```ts
api.upload(files)              // POST /api/documents
api.getDocument(id)            // GET  /api/documents/{id}
api.correctInvoice(id, ...)    // PATCH /api/invoices/{id}
api.search(q, "hybrid")        // GET  /api/search?q=...&mode=hybrid
```

উপরে TypeScript-এর `interface`-গুলো (যেমন `DocumentDto`, `InvoiceDetail`) backend-এর `Dtos.java`-র হুবহু প্রতিচ্ছবি। backend-এ কোনো ফিল্ড বদলালে এখানেও বদলাতে হবে।

### ডিজাইন কোথা থেকে আসে

পুরো অ্যাপের চেহারা তিনটা ফাইলে ঠিক হয়। কোনো পেজে আলাদা করে রং বসানো নেই:

```
src/app/globals.css        ← রং (একটাই নীল accent), ছায়া, .input আর টেবিলের স্টাইল
src/components/ui.tsx      ← Card, Button, Badge, ProgressBar, StatCard, Segmented (ট্যাব), Pagination, FileIcon ...
src/components/Icon.tsx    ← সব আইকন এক জায়গায়, যেমন <Icon name="upload" />
```

**ডিজাইনের নিয়ম:** রংগুলো হাতে বাছাই করা, কোনো তৈরি টেমপ্লেটের রং নয়।
- **রঙের প্যালেট:** গাঢ় teal (মূল বাটন আর সক্রিয় জিনিস), উষ্ণ amber (লোগোর বিন্দু, ব্যানারের রেখা, review বাটন), গাঢ় pine সবুজ (মেনু আর ব্যানার), আর হালকা বালু রঙের পেজ ব্যাকগ্রাউন্ড।
- বেগুনি gradient, glow, ঝাপসা রঙিন বৃত্ত আর ✨ আইকন রাখা হয়নি, কারণ এগুলো দেখলে "AI টেমপ্লেট" মনে হয়।
- কিছু ছোট মানবিক ছোঁয়া আছে:
  - ব্যানারে সময় অনুযায়ী "Good morning / afternoon / evening" আর আজকের তারিখ দেখায়।
  - review-এর জন্য কয়টা invoice অপেক্ষায় আছে তা সাধারণ ভাষায় লেখা থাকে।
  - সংশোধন করা ঘরে amber রঙের "edited" চিহ্ন বসে।
- রং বদলাতে চাইলে `globals.css`-এর `--color-brand-*` লাইনগুলো বদলান। Tailwind 4 এগুলো থেকে নিজেই `bg-brand-600`, `text-brand-600` ধরনের class বানিয়ে নেয়।
- `Sidebar.tsx` হলো বাঁ দিকের মেনু। `usePathname()` দিয়ে বোঝে এখন কোন পেজ খোলা, আর সেই লিংকটা হাইলাইট করে।

## ৪. কখন কী ঘটে: তিনটা উদাহরণ

### উদাহরণ ১: আপনি একটা PDF আপলোড করলেন

1. `UploadZone.tsx`: ফাইল ড্র্যাগ করলে বা ক্লিক করে বাছলে `api.upload()` চলে।
2. backend সাথে সাথে উত্তর দেয় "QUEUED"। আসল প্রসেস তখন backend-এর ব্যাকগ্রাউন্ডে চলে।
3. `onUploaded` → Dashboard `docs.restart()` ডাকে। এতে polling দ্রুত গতিতে আবার শুরু হয়।
4. `usePolling`: কোনো ডকুমেন্ট `QUEUED` বা `PROCESSING` থাকা পর্যন্ত **প্রতি ২ সেকেন্ডে** তালিকা আবার আনে। তাই progress bar নিজে থেকেই এগোয় (Reading file → AI extraction → Validating → Done)।
5. সব শেষ হলে polling ধীর হয়ে যায় (প্রতি ১৫ সেকেন্ডে একবার)।

### উদাহরণ ২: আপনি একটা invoice সংশোধন করলেন

1. `invoices/[id]/page.tsx`: বাঁ দিকে আসল PDF বা ছবি, ডান দিকে AI-এর বের করা মান।
2. প্রতিটা ফিল্ডের পাশে confidence দেখায়: সবুজ ≥ 85%, হলুদ ≥ 70%, লাল তার নিচে। নিচে "Evidence" লেখা থাকে, মানে ডকুমেন্টের কোন লেখা থেকে মানটা নেওয়া হয়েছে।
3. ভুল ঠিক করলে ঘরটা নীল হয়ে যায় আর **Save corrections** চালু হয়।
4. Save চাপলে শুধু বদলানো ফিল্ডগুলো `PATCH /api/invoices/{id}`-এ যায়। backend তখন সংশোধনটা audit log-এ রাখে, আবার validation চালায়, আর নতুন status ফেরত দেয়।
5. পেজ নতুন ডেটা দিয়ে নিজে থেকে রিফ্রেশ হয়। নিচে "Correction history"-তে কে কী বদলেছে দেখা যায়।
6. সব ঠিক থাকলে **Approve** চাপুন। Status হবে `APPROVED`।

### উদাহরণ ৩: আপনি search করলেন

`search/page.tsx`-এ মোড বাছাই করা যায়:
- **Hybrid**: keyword আর অর্থ মিলিয়ে খোঁজে, সাধারণত সবচেয়ে ভালো।
- **Keyword**: হুবহু শব্দ বা নম্বর খোঁজে।
- **Semantic**: অর্থ দিয়ে খোঁজে। এর জন্য OpenAI key লাগে।
- **Full text**: সব পেজের কাঁচা লেখার ভেতরে খোঁজে। মিলে যাওয়া শব্দ হলুদ করে দেখায়।

## ৫. চালানোর নিয়ম (Windows)

**প্রথমবার একবারই করতে হবে:**

```powershell
winget install OpenJS.NodeJS.LTS      # Node.js ইনস্টল। শেষে PowerShell বন্ধ করে আবার খুলুন
node --version                        # v20.9 বা তার বেশি দেখাতে হবে
cd C:\Users\ASUS\OneDrive\Desktop\AI_Engineer\front-end
npm install                           # প্রয়োজনীয় লাইব্রেরি নামাবে (১-৩ মিনিট)
```

**প্রতিবার চালানোর সময়:**

1. IntelliJ-এ backend চালু করুন।
2. PowerShell-এ চালান:
   ```powershell
   cd C:\Users\ASUS\OneDrive\Desktop\AI_Engineer\front-end
   npm run dev
   ```
3. ব্রাউজারে খুলুন: **http://localhost:3000**

`npm run dev` চলাকালীন কোনো ফাইল সেভ করলে ব্রাউজারে সাথে সাথে পরিবর্তন দেখা যায় (hot reload)। বন্ধ করতে PowerShell-এ `Ctrl + C` চাপুন।

## ৬. সমস্যা হলে

| দেখছেন | কারণ ও সমাধান |
|---|---|
| Sidebar-এ লাল বিন্দু "Backend not reachable" | backend চলছে না। IntelliJ-এ চালু করুন |
| "Cannot reach the backend at http://localhost:8080" | একই কারণ, অথবা backend অন্য port-এ চলছে। তাহলে `.env.local`-এ `NEXT_PUBLIC_API_URL` ঠিক করুন |
| ব্রাউজারের console-এ CORS error | backend-এর `application.yml`-এ `allowed-origins`-এ `http://localhost:3000` আছে কিনা দেখুন |
| `npm` চিনছে না | Node.js ইনস্টলের পর PowerShell নতুন করে খোলা হয়নি |
| "401 Unauthorized" | backend-এ `APP_API_KEY` চালু আছে। একই key `.env.local`-এর `NEXT_PUBLIC_API_KEY`-এ দিন |
| `.env.local` বদলানোর পরও কিছু বদলায়নি | `npm run dev` বন্ধ করে আবার চালান। এই ফাইল শুধু শুরুতে একবার পড়া হয় |
