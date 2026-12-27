# kids-tv-timer
Screen time limits for kids on Android TV / Google TV: a daily allowance per child, controlled by parents from a phone on the same Wi-Fi. Kotlin.

## Khóa ký APK

CI ký APK bằng khóa lấy từ secret `DEBUG_KEYSTORE_BASE64`, để bản mới cài đè được lên bản cũ mà không mất dữ liệu trên TV. Chỉ cần tạo một lần (macOS, Linux):

```sh
openssl req -x509 -newkey rsa:2048 -nodes -days 10000 -subj "/CN=Kids TV Timer" -keyout key.pem -out cert.pem
openssl pkcs12 -export -inkey key.pem -in cert.pem -name androiddebugkey -passout pass:android -out ~/kids-tv-timer.keystore
rm key.pem cert.pem
base64 < ~/kids-tv-timer.keystore | tr -d '\n' | pbcopy   # Linux: thay pbcopy bằng xclip
```

Dán vào [Settings > Secrets > Actions](https://github.com/Orbytedev/kids-tv-timer/settings/secrets/actions/new) với tên `DEBUG_KEYSTORE_BASE64`. Giữ file `~/kids-tv-timer.keystore` và đừng commit nó: mất khóa thì phải gỡ app trên TV rồi cài lại.
