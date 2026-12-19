const fail = (statusCode, code, message) => ({ ok: false, statusCode, error: { code, message } });
