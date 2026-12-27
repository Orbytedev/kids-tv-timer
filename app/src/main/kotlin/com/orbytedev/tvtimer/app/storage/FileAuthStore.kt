package com.orbytedev.tvtimer.app.storage

import com.orbytedev.tvtimer.core.AuthData
import com.orbytedev.tvtimer.core.AuthStore
import java.io.File

/**
 * Lưu PIN đã băm, token và secret TOTP ở `auth.json` trong [dir] (`filesDir`).
 *
 * Khi `auth.json` và `auth.json.bak` đều hỏng, [load] trả `null` và app trở về bước cài đặt
 * lần đầu: bố mẹ phải tạo lại PIN và thêm lại mã vào ứng dụng xác thực. Lỗi đọc file thì [load]
 * ném `IOException` chứ không trả `null`.
 *
 * Cả app chỉ dùng một đối tượng: `DefaultPinAuth` và `TotpCodeAuth` khoá trên nó để không ghi đè nhau.
 */
class FileAuthStore(dir: File) : AuthStore {
    private val file = AtomicJsonFile(dir, "auth.json", AuthData.serializer())

    override fun load(): AuthData? = file.read()

    override fun save(data: AuthData) = file.write(data)
}
