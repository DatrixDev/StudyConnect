// Đặt lại tên gốc cho tệp tải về: extractor nhận dạng định dạng theo phần mở rộng.
const request = $('Validate Ingest').first().json;
const item = $input.first();
if (item.json?.error || !item.binary?.data) {
  return [{ json: { ok: false, statusCode: 503, error: { code: 'FILE_UNAVAILABLE',
    message: 'Không tải được tài liệu từ Server StudyConnect' } } }];
}
item.binary.data.fileName = request.fileName;
return [{ json: { ok: true }, binary: item.binary }];
