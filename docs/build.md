# 從原始碼建置天台

使用 Linux、JDK 17 或 25、Android SDK 36、Build Tools 36.0.0、NDK 28.0.13004108、Rust 1.93 和 Cargo。安裝 aarch64-linux-android、x86_64-linux-android 標準庫，或使用具備相同版本 rust-src 的系統工具鏈。Gradle wrapper 固定在 9.3.1。

```sh
export ANDROID_HOME="$HOME/Android/Sdk"
cargo test --manifest-path core/Cargo.toml --locked
./gradlew :app:test :app:lintRelease :app:assembleDebug
```

正式簽章保存在專案外。新安裝者可用 `./tools/release.sh init` 建立獨立金鑰，再用 `./tools/release.sh :app:lintRelease` 產生正式版及 SHA-256。既有版本升級要使用原金鑰。請妥善保管簽章資料，切勿放到公開伺服器。

正式版檔名為 `天台-版本號.apk`，輸出存於忽略追蹤的 `dist/`。執行 `./tools/verify.sh` 可檢查應用程式與桌面名稱、簽章、權限、分享宣告及兩種 ABI 的 ELF 對齊。可用 `ROOFTOP_KEYS` 指向專案外的簽章目錄。請勿提交任何金鑰或密碼。

## 發布可在應用程式內檢查的更新

沿用正式簽章與套件名稱，遞增 `versionCode` 和三段數字的 `versionName`。例如 1.4.0 對應標籤 `v1.4.0`，將驗證過的 APK 以 `TianTai-1.4.0.apk` 上傳至 GitHub Release。可使用中文顯示標籤。發布為最新正式版，並確認 [GitHub 最新正式版 API](https://docs.github.com/en/rest/releases/releases#get-the-latest-release) 有提供該檔案的大小和 `sha256:` 摘要。發布說明會以純文字呈現。

[版本與檔案核對](../app/src/main/java/tw/chris/duobox/GitHubRelease.kt) 和 [下載及簽章驗證](../app/src/main/java/tw/chris/duobox/UpdateClient.kt) 只使用官方公開倉庫，不需要 GitHub 憑證。自行簽署的版本無法套用官方簽章的更新。

## 程式結構

- [Android 應用程式](../app/src/main/java/tw/chris/duobox) 使用 Kotlin 和 Jetpack Compose。Sharing.kt 處理系統分享與跨設定檔啟動。Move.kt 處理交接，MoveChecks.kt 負責核對來源與刪除條件。
- [天台資料夾](../app/src/main/java/tw/chris/duobox/Hub.kt) 使用 AIDL，只允許另一個已授權設定檔的同一套件呼叫。檔案以隨機 ID 連結，列出清單時不傳送內容。[匯出到下載](../app/src/main/java/tw/chris/duobox/Downloads.kt) 先寫入 MediaStore 的待發佈項目，核對後才發佈並移除來源。
- [Rust 核心](../core/src) 透過 JNI 處理 ZIP 與檔案複製。[Android 單元測試](../app/src/test/java/tw/chris/duobox) 涵蓋取消、授權撤銷、同大小內容變更與部分刪除失敗。
- 保留前身雙匣的套件識別碼 `tw.chris.duobox` 和原生庫名稱，維持既有安裝的升級路徑。自行簽署的套件無法直接覆蓋其他簽章的安裝，移除前請先匯出重要資料。

## 第三方元件

- Gradle Wrapper 由 Gradle 提供，保留原始著作權聲明及 [Apache License 2.0](licenses/Apache-2.0.txt)。
- AndroidX Compose、Activity、Lifecycle 及 Media3 的版本見 [app/build.gradle](../app/build.gradle)。
- Rust 使用 zip 與 jni。直接依賴見 [Cargo.toml](../core/Cargo.toml)，完整版本見 [Cargo.lock](../core/Cargo.lock)。
- Shelter 為可搭配使用的獨立應用程式。專案未包含 Shelter 安裝檔、電影劇照、影片或配樂。
