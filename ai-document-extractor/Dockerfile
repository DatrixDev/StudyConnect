# Dịch vụ trích xuất nội dung cho Nexora AI. Chỉ chạy trong mạng nội bộ (n8n gọi tới), không mở ra Internet.
FROM python:3.12-slim

# LibreOffice (đọc DOC/XLS/PPT) nặng khoảng 500 MB: tắt bằng --build-arg INSTALL_LIBREOFFICE=false.
ARG INSTALL_LIBREOFFICE=true
# Ngôn ngữ OCR: tiếng Việt, tiếng Anh, tiếng Nhật.
ARG OCR_LANGUAGES="tesseract-ocr-vie tesseract-ocr-eng tesseract-ocr-jpn"

RUN apt-get update \
    && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-osd ${OCR_LANGUAGES} \
    && if [ "$INSTALL_LIBREOFFICE" = "true" ]; then \
         apt-get install -y --no-install-recommends libreoffice-writer-nogui libreoffice-calc-nogui \
           libreoffice-impress-nogui; \
       fi \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY formats.py extractor_core.py main.py ./

RUN useradd --system --create-home --uid 10001 extractor
USER extractor

ENV EXTRACTOR_MAX_MB=25 \
    EXTRACTOR_OCR_LANGUAGES=vie+eng \
    PYTHONUNBUFFERED=1
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=5s --retries=3 \
    CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=4)"
CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000", "--workers", "2"]
