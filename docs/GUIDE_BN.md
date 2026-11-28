# বাংলা গাইড: প্রজেক্টটা কীভাবে সাজানো, কোন ক্রমে বুঝবেন, কীভাবে চালাবেন

## ১. একটা ফাইল আপলোড হলে কী কী ঘটে (পুরো যাত্রা)

```
ব্রাউজার ─► ① API ─► ② ফাইল সেভ + Job ─► ③ Worker ─► ④ টেক্সট বের করা ─► ⑤ AI দিয়ে তথ্য বের করা
                                                       ─► ⑥ যাচাই (Validation) ─► ⑦ ডেটাবেসে সেভ ─► ⑧ Search index
```

| ধাপ | কী হয় | কোন ফাইলে |
|---|---|---|
| ① | ইউজার ফাইল পাঠায়, API সাথে সাথে "202 Accepted" ফেরত দেয় | `api/DocumentController.java` |
| ② | ফাইলের আসল ধরন যাচাই (শুধু নাম না, ভেতরের bytes দেখে), ডিস্কে সেভ, ডেটাবেসে একটা job তৈরি | `document/StorageService.java`, `document/DocumentService.java`, `ingestion/FileTypeDetector.java` |
| ③ | ব্যাকগ্রাউন্ড worker প্রতি সেকেন্ডে queue দেখে, job নিয়ে কাজ শুরু করে | `jobs/JobWorker.java`, `jobs/JobQueue.java` |
| ④ | PDF হলে প্রতি পেজের টেক্সট নেয়; স্ক্যান করা পেজ হলে ছবি বানিয়ে OCR করে। Excel/CSV হলে টেবিল পড়ে | `ingestion/PdfParser.java`, `OcrService.java`, `ImagePreprocessor.java`, `SpreadsheetParser.java`, `CsvParser.java` |
| ⑤ | বড় PDF-কে আলাদা আলাদা invoice-এ ভাগ করে, প্রতিটা OpenAI-কে পাঠায়। Excel-এর কলাম চেনা গেলে AI ছাড়াই সরাসরি পড়ে | `ingestion/InvoiceSegmenter.java`, `extraction/LlmInvoiceExtractor.java`, `extraction/SpreadsheetInvoiceMapper.java` |
| ⑤-ক | **AI যা বলল সেটা আসলে ডকুমেন্টে আছে কিনা মিলিয়ে দেখে।** না থাকলে মানটা বাদ দেয় আর review-এর জন্য চিহ্নিত করে | `extraction/GroundingVerifier.java` |
| ⑥ | যোগফল মেলে কিনা, ফিল্ড বাদ আছে কিনা, duplicate কিনা, PDF আর Excel-এ একই invoice-এর মান এক কিনা | `validation/InvoiceValidator.java`, `validation/DuplicateChecker.java` |
| ⑦ | invoice, line items, সমস্যার তালিকা ডেটাবেসে যায় | `jobs/DocumentPipeline.java` |
| ⑧ | invoice-এর একটা embedding (vector) বানিয়ে রাখে, যাতে অর্থ দিয়ে খোঁজা যায় | `search/EmbeddingService.java`, `search/SearchService.java` |

**পুরো ক্রমটা এক জায়গায় দেখতে:** `jobs/DocumentPipeline.java` খুলুন। `process()` মেথডে ①→⑧ ধাপগুলো কমেন্টসহ ক্রমানুসারে লেখা আছে।

## ২. কোড কোন ক্রমে পড়বেন

1. `config/AppProperties.java` + `resources/application.yml` → সব সেটিং
2. `resources/db/migration/V1__initial_schema.sql` → ডেটাবেসের ৮টা টেবিল
3. `document/` → আপলোড
4. `jobs/JobQueue.java` → `JobWorker.java` → `DocumentPipeline.java` → পুরো প্রসেস
5. `ingestion/` → ফাইল পড়া
6. `extraction/` → AI extraction (`ExtractionPrompts.java`-এ prompt)
7. `validation/` → নিয়মগুলো
8. `invoice/InvoiceService.java` → হাতে সংশোধন আর approve
9. `search/` → খোঁজা
10. `api/` → সব endpoint

## ৩. Windows-এ প্রথমবার চালানো (ক্রম মেনে)

1. **PostgreSQL 17** ইনস্টল করুন। **pgvector ঐচ্ছিক।** না থাকলে অ্যাপ নিজেই বিকল্প পদ্ধতিতে (Java-তে similarity হিসাব করে) semantic search চালাবে।
2. pgAdmin-এ `CREATE DATABASE docintel;` চালান। টেবিলগুলো অ্যাপ নিজেই বানাবে (Flyway)।
3. `backend/tessdata/` ফোল্ডারে `eng.traineddata` রাখুন (লিংক ওই ফোল্ডারের README-তে)।
4. `backend/src/main/resources/application-local.example.yml` কপি করে নাম দিন `application-local.yml`। এতে PostgreSQL পাসওয়ার্ড আর OpenAI key দিন।
5. IntelliJ-এ `backend` ফোল্ডার খুলুন। Maven নিজে থেকে লাইব্রেরি নামাবে (প্রথমবার কয়েক মিনিট লাগে)।
6. `DocIntelApplication` রান করুন। Run Configuration-এ **Active profiles: `local`** দিন।
7. ব্রাউজারে http://localhost:8080/swagger-ui.html খুলুন → `POST /api/documents` দিয়ে একটা PDF আপলোড করুন → `GET /api/documents/{id}/status` দিয়ে progress দেখুন → `GET /api/documents/{id}/invoices` দিয়ে ফলাফল দেখুন।

## ৪. টেস্ট চালানো

IntelliJ-এ `src/test/java` ফোল্ডারে রাইট-ক্লিক → **Run 'All Tests'**। অথবা টার্মিনালে `mvn test`।
টেস্টে ডেটাবেস বা OpenAI key লাগে না, কারণ AI-এর জায়গায় mock ব্যবহার করা হয়েছে।

## ৫. Evaluation চালানো (Task 7)

`eval/dataset`-এ ২৯টা ফাইল আর ৪২টা invoice আছে, যেগুলোর সঠিক উত্তর আগে থেকেই জানা।
1. Backend চালু রাখুন (OpenAI key সহ)।
2. IntelliJ-এ `backend/src/test/java/com/docintel/eval/EvaluationRunner.java` খুলুন → ক্লাসের নামের পাশে সবুজ ▶ → **Run 'EvaluationRunner.main()'**।
3. শেষ হলে `docs/EVALUATION.md`-এ আসল মাপা ফলাফল লেখা হবে: accuracy, F1, সময়, token খরচ।
শুধু Java লাগে, অন্য কিছু ইনস্টল করতে হবে না। `mvn test` এটা চালায় না, কারণ এটা unit test নয়।

## ৬. কোনো error এলে

Build বা run-এ error এলে পুরো error message কপি করে আমাকে পাঠান। সবচেয়ে সাধারণ কারণগুলো:

| সমস্যা | সমাধান |
|---|---|
| log-এ `Semantic search mode: ARRAY` | স্বাভাবিক: pgvector নেই, তাই Java-তে similarity হিসাব হচ্ছে। কোনো সমস্যা নেই |
| `password authentication failed` | `application-local.yml`-এ পাসওয়ার্ড ভুল |
| `OCR is not configured` | `tessdata/eng.traineddata` নেই |
| `LLM API rejected the API key` | OpenAI key ভুল বা balance নেই |
