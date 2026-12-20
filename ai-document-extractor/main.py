"""Dịch vụ trích xuất nội dung tài liệu cho Nexora AI (chỉ dùng trong mạng nội bộ, n8n gọi tới).

GET  /health        -> {"status": "healthy"}
GET  /capabilities  -> OCR, ngôn ngữ OCR, LibreOffice, định dạng đọc được
POST /extract       -> multipart "file"; trả về text, pages[{page, text, ocr}], ocrPages, analysis

Nếu đặt EXTRACTOR_API_KEY thì /extract phải có header X-Extractor-Key đúng. /health và /capabilities không
chứa dữ liệu người dùng nên không cần khóa (Server StudyConnect dò hai địa chỉ này để hiện trạng thái).
"""

import hmac
import os

from fastapi import FastAPI, File, Header, HTTPException, UploadFile
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import JSONResponse

import extractor_core

MAX_BYTES = int(os.environ.get("EXTRACTOR_MAX_MB", "25")) * 1024 * 1024
API_KEY = os.environ.get("EXTRACTOR_API_KEY", "")
LIMITS = extractor_core.Limits.from_env()
OCR = extractor_core.Ocr()

app = FastAPI(title="StudyConnect Document Extractor", docs_url=None, redoc_url=None, openapi_url=None)


def _check_key(key):
    if API_KEY and not hmac.compare_digest(key or "", API_KEY):
        raise HTTPException(status_code=403, detail="Sai khóa truy cập")


@app.get("/health")
def health():
    return {"status": "healthy"}


@app.get("/capabilities")
def capabilities():
    result = extractor_core.capabilities(OCR)
    result["maxBytes"] = MAX_BYTES
    return result


@app.post("/extract")
async def extract(file: UploadFile = File(...), x_extractor_key: str = Header(default="")):
    _check_key(x_extractor_key)
    data = await file.read(MAX_BYTES + 1)
    if len(data) > MAX_BYTES:
        return _error(413, "FILE_TOO_LARGE", "Tệp vượt quá %d MB" % (MAX_BYTES // (1024 * 1024)))
    try:
        result = await run_in_threadpool(extractor_core.extract, file.filename or "", data, LIMITS, OCR)
        return result
    except extractor_core.ExtractionError as error:
        return _error(error.status, error.code, str(error))
    except Exception:  # không trả chi tiết nội bộ cho client
        return _error(500, "EXTRACT_FAILED", "Không trích xuất được nội dung tệp")


def _error(status, code, message):
    return JSONResponse(status_code=status, content={"success": False, "error": {"code": code, "message": message}})
