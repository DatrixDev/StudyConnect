// Tệp đã tải từ Server: đặt lại tên gốc (extractor xác định định dạng theo phần mở rộng) và chọn Vision/OCR.
const request = $('Validate Request').first().json;
const item = $input.first();
if (item.json?.error || !item.binary?.data) {
  return [{ json: fail(503, 'FILE_UNAVAILABLE', 'Không tải được tệp từ Server StudyConnect') }];
}
// Extractor nhận dạng định dạng theo phần mở rộng; tên tài liệu thư viện là tiêu đề nên thêm đuôi theo MIME.
const EXTENSIONS = { 'application/pdf': 'pdf', 'application/msword': 'doc', 'application/vnd.ms-excel': 'xls',
  'application/vnd.ms-powerpoint': 'ppt', 'text/plain': 'txt', 'text/markdown': 'md', 'text/csv': 'csv',
  'application/json': 'json', 'application/xml': 'xml', 'text/xml': 'xml', 'text/html': 'html', 'application/yaml': 'yaml',
  'application/x-tex': 'tex', 'image/jpeg': 'jpg', 'image/png': 'png', 'image/webp': 'webp', 'image/bmp': 'bmp',
  'image/tiff': 'tiff',
  'application/vnd.openxmlformats-officedocument.wordprocessingml.document': 'docx',
  'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet': 'xlsx',
  'application/vnd.openxmlformats-officedocument.presentationml.presentation': 'pptx' };
// Mọi đuôi Nexora nhận (khớp AiFormats.java / formats.py): đã có đuôi hợp lệ thì giữ nguyên.
const SUPPORTED = new Set(['pdf', 'docx', 'xlsx', 'pptx', 'doc', 'xls', 'ppt', 'txt', 'md', 'csv', 'json', 'xml', 'html',
  'yaml', 'yml', 'tex', 'jpg', 'jpeg', 'png', 'webp', 'bmp', 'tiff', 'tif', 'java', 'py', 'c', 'cpp', 'h', 'hpp', 'js',
  'ts', 'sql', 'css', 'sh', 'ps1', 'php', 'go', 'rs', 'kt']);
const mime = String(request.source.mimeType || item.binary.data.mimeType || '').split(';')[0].trim().toLowerCase();
const extension = EXTENSIONS[mime];
let fileName = request.source.name;
const current = ((fileName.match(/\.([a-z0-9]{1,5})$/i) || [])[1] || '').toLowerCase();
if (extension && !SUPPORTED.has(current)) fileName = `${fileName}.${extension}`;
item.binary.data.fileName = fileName;
const useVision = request.source.image && request.vision;
if (useVision) {
  const buffer = await this.helpers.getBinaryDataBuffer(0, 'data');
  if (buffer.length > 20 * 1024 * 1024) {
    return [{ json: fail(422, 'IMAGE_TOO_LARGE', 'Ảnh quá lớn để model đọc trực tiếp') }];
  }
  return [{ json: { ok: true, vision: true, image: buffer.toString('base64') } }];
}
return [{ json: { ok: true, vision: false }, binary: item.binary }];
