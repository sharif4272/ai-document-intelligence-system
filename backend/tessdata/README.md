# OCR language data

`eng.traineddata` (fast English model) is already included. To use another model, put it in this folder:

- Fast (recommended, ~4 MB): https://github.com/tesseract-ocr/tessdata_fast/raw/main/eng.traineddata
- Best accuracy (~15 MB, slower): https://github.com/tesseract-ocr/tessdata_best/raw/main/eng.traineddata

Without a model, digital PDFs, Excel and CSV still work;
scanned PDFs and images fail with a clear "OCR is not configured" message.
