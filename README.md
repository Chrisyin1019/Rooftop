![天台，兩個人在維港暮色中交接一只公文袋](docs/rooftop.svg)

# 天台

**Android 跨 Work Profile 分享，無需 ADB 授權、免 Root。** 天台可接收跨 Profile 分享的照片、影片、文件和文字。從個人相簿傳照片到工作設定檔，或把工作空間的 PDF 帶回個人空間，都能在同一支手機上完成。

[天台介紹與操作教學](https://chrisyin1019.github.io/Rooftop/)　·　**[下載天台 APK](https://github.com/Chrisyin1019/Rooftop/releases/download/v1.4.0/TianTai-1.4.0.apk)**　·　[最新版本與校驗碼](https://github.com/Chrisyin1019/Rooftop/releases/latest)　·　[使用與權限](docs/guide.md)　·　[建置](docs/build.md)

Android 11 以上，支援 ARM64、x86-64、Android 16 全螢幕與橫向雙欄。傳檔和壓縮在本機完成，無需「所有檔案存取權」。

**已安裝天台？** 從 1.4.0 起，在首頁按「[檢查更新](docs/guide.md#檢查更新)」就能查看 GitHub 正式版的更新內容，再決定是否下載。使用舊版請先用上方 APK 覆蓋安裝一次，保留原有資料。

[English](https://chrisyin1019.github.io/Rooftop/en/) · **TianTai** (天台) supports Android work profile file sharing with Shelter. Send files between personal and work profiles in either direction. No ADB or root required. Cross-profile sharing depends on your device policy.

[简体中文](https://chrisyin1019.github.io/Rooftop/zh-hans/) · 天台支持安卓个人空间和工作资料之间的文件传输，可接收跨配置文件分享，无需 ADB 授权或 Root。

## 如何接收跨工作設定檔分享？

| 想做的事 | 手機上怎麼操作 |
| --- | --- |
| 從個人空間分享照片到工作空間 | 在**工作空間**安裝天台。回到個人相簿，選一張或多張照片，按「分享」→「工作」→「天台」→「接收」。原照片保留。 |
| 把工作文件傳回個人空間 | 在**個人空間**安裝天台。在工作 App 選取文件，按「分享」→「個人」→「天台」。 |
| 兩邊常用同一份檔案 | 兩邊都安裝天台並連接，啟用「天台資料夾」。移入的檔案只存於來源空間，兩邊都能開啟。 |

一般系統分享只需在接收端安裝天台。[查看兩個方向的分享畫面](docs/guide.md#從系統分享選單接收)。**可用方向由工作設定檔的管理政策決定**，兩個方向可能不同。看不到「工作」或「個人」分頁時，請先[檢查分享與連接權限](docs/guide.md#跨空間分享疑難排解)。

## 手機畫面

| 個人空間 | 移入或匯出 | 工作空間看見兩邊的檔案 |
| :---: | :---: | :---: |
| [![個人空間首頁與天台資料夾入口](docs/home.png)](docs/home.png) | [![檔案操作選單](docs/actions.png)](docs/actions.png) | [![兩個空間各放入一份檔案](docs/folder.png)](docs/folder.png) |

## 用 Shelter 連接個人與工作空間

需要雙向直傳、轉移或共用資料夾時，請在手機上完成以下設定。全程無須連接電腦或開啟 USB 偵錯。

1. 在 [Shelter](https://f-droid.org/packages/net.typeblog.shelter/) 將天台複製到工作空間，解除凍結，確認兩邊版本一致。
2. 在 Shelter 的工作分頁選天台，勾選 **Allow Cross-Profile Interaction**。回到天台按「連接工作空間」→「前往連接」，在 Android 設定同意連接。[查看操作畫面](docs/guide.png)
3. 要逐次傳檔，按「複製或轉移」。想直接打開同一份檔案，按 **天台資料夾 → 啟用互通**，再從「我的檔案」選「移入天台資料夾」。

假設報表由個人空間移入天台資料夾，在工作空間輕觸就能閱讀。要把它帶走，按「匯出到下載」。核對成功後，報表會移到工作空間的「下載／天台」，兩邊的天台清單都會移除這份報表。[了解收回、停用與同名檔處理](docs/guide.md#天台資料夾)

## 哪些操作會刪除原檔？

| 入口 | 接收成功後 |
| --- | --- |
| 系統分享或「選檔複製」 | 保留來源原檔。 |
| 移入天台資料夾 | 檔案移出「我的檔案」，只在來源空間保存一份。 |
| 匯出到下載 | 核對後移除天台內的檔案。若來自天台資料夾，兩邊都會看見它移出。 |
| 天台清單中的「轉移」 | 只刪除來源天台內的選取檔案。先前匯入的相簿或下載原檔仍在。 |
| 首頁的「選檔轉移」 | **刪除系統選檔器選取的外部原檔。** 同步資料夾可能影響其他裝置。 |

轉移前會列出檔名與方向。接收端逐檔比對 SHA-256 並儲存整批檔案，來源端再次核對後才逐一刪除。若途中被拒，會停止並列出未完成的項目。**已刪除的原檔無法在天台內復原。**

## 整理與壓縮

- 長按多選，按類型篩選、搜尋、重新命名、移動或匯出至「下載／天台」。
- 想保留原始內容或傳整個資料夾，選「打包 ZIP」。Rust 核心處理封存、解壓和遞迴複製。
- 想縮小照片或影片，選「壓縮照片與影片」。輸出為 WebP 或 MP4，只保留比原檔小的副本。

## 為什麼叫天台？

港片裡有一種見面，得等兩個人都走到樓頂，才知道他們能不能說真話。

《無間道》裡，陳永仁在天台見自己的警隊上司。到了電影尾聲，站在他面前的換成了劉建明。一個是打進黑幫的警察，一個是混進警隊的黑幫臥底。**同一座天台，先是接頭的地方，後來成了黑白兩道攤牌的地方。** 兩場戲都在香港北角政府合署天台取景。[國泰外景紀錄](https://www.cathaypacific.com/cx/zh_HK/inspiration/hong-kong/infernal-affairs-filmed-hong-kong.html) · [香港電影資料館](https://www.filmarchive.gov.hk/tc/web/hkfa/pe-event-2020-7-1-3.html)

我們借用的是這個「碰頭」的畫面。個人和工作空間平常各有一道門。要交接時，雙方都能看到放上天台的那只公文袋。封面上那只公文袋，是我們為這個工具畫的。

### 從臥底片到天台戲

| 作品 | 黑白之間的故事 |
| --- | --- |
| **[《邊緣人》](https://www.filmarchive.gov.hk/tc/web/hkfa/pe-event-2018-1-1-1.html)**（1981） | 章國明讓軍裝警察阿潮走進黑社會。他得讓身邊的人相信自己的新身分，代價卻是逐漸失去原來的人際關係。 |
| **[《龍虎風雲》](https://www.filmarchive.gov.hk/tc/web/hkfa/2026/andrew-lau-wai-keung/pe-event-2026-andrew-lau-wai-keung-fs-film03.html)**（1987） | 林嶺東把難題放在兩個人之間。臥底高秋與劫匪阿虎有了交情，警察的職責和朋友的信任開始互相衝突。 |
| **[《無間道》](https://www.mplus.org.hk/tc/cinema/anatomy-of-a-classic-infernal-affairs/infernal-affairs/)**（2002） | 劉偉強、麥兆輝把臥底安排在雙方陣營。兩邊都有人送出消息，也都在找出消息從哪裡走漏。天台上的兩次會面，正是這個名字的直接靈感。 |

## 授權

天台的原創程式碼與插畫採用 [GNU GPL 第 3 版](LICENSE)（`GPL-3.0-only`）。Gradle Wrapper 和第三方套件保留各自授權，詳見[建置及第三方元件](docs/build.md)。
