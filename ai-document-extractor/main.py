
from fastapi import FastAPI, UploadFile, File, HTTPException
from io import BytesIO
from pathlib import Path
import fitz
from docx import Document
from pptx import Presentation
from openpyxl import load_workbook

app = FastAPI(title="StudyConnect Document Extractor")

@app.get("/health")
def health():
    return {"status": "healthy"}

@app.post("/extract")
async def extract(file: UploadFile = File(...)):
    name = file.filename or ""
    ext = Path(name).suffix.lower()
    data = await file.read()

    if not data or len(data) > 20 * 1024 * 1024:
        raise HTTPException(400, "Tệp rỗng hoặc vượt quá 20 MB")

    try:
        if ext == ".pdf":
            with fitz.open(stream=data, filetype="pdf") as pdf:
                text = "\n".join(page.get_text() for page in pdf)

        elif ext == ".docx":
            doc = Document(BytesIO(data))
            text = "\n".join(
                p.text for p in doc.paragraphs
            )

        elif ext == ".pptx":
            ppt = Presentation(BytesIO(data))
            text = "\n".join(
                shape.text
                for slide in ppt.slides
                for shape in slide.shapes
                if shape.has_text_frame
            )

        elif ext == ".xlsx":
            wb = load_workbook(BytesIO(data), read_only=True, data_only=True)
            try:
                text = "\n".join(
                    " | ".join(str(v) if v is not None else "" for v in row)
                    for sheet in wb.worksheets
                    for row in sheet.iter_rows(values_only=True)
                )
            finally:
                wb.close()

        elif ext in {".txt", ".md", ".csv", ".json", ".xml", ".html"}:
            text = data.decode("utf-8-sig")

        else:
            raise HTTPException(415, f"Chưa hỗ trợ: {ext}")

        return {
            "success": True,
            "fileName": name,
            "extension": ext,
            "text": text,
            "characters": len(text)
        }

    except HTTPException:
        raise
    except Exception:
        raise HTTPException(422, "Không thể trích xuất nội dung tệp")
