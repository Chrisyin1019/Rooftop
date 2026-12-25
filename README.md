![天台 Rooftop，兩個人在維港暮色中交接一只公文袋](docs/rooftop.svg)

# 天台 Rooftop

把個人相簿裡的照片交給工作空間，或把工作文件帶回個人空間。**天台**讓兩邊各自保管檔案，只有你選中的項目會送出，另一邊確認後才接收。

**[下載 Android 正式版](https://github.com/Chrisyin1019/Rooftop/releases/latest)**　·　[使用與權限](docs/guide.md)　·　[從原始碼建置](docs/build.md)

適用於 Android 11 以上的 ARM64 和 x86-64 裝置。支援 Android 16 全螢幕、橫向雙欄與自適應圖示。天台不要求網路或所有檔案存取權限。

## 為什麼叫天台？

港片裡有一種見面，得等兩個人都走到樓頂，才知道他們能不能說真話。

《無間道》裡，陳永仁在天台見自己的警隊上司。到了電影尾聲，站在他面前的換成了劉建明。一個是打進黑幫的警察，一個是混進警隊的黑幫臥底。**同一座天台，先是接頭的地方，後來成了黑白兩道攤牌的地方。** 兩場戲都在香港北角政府合署天台取景。[國泰外景紀錄](https://www.cathaypacific.com/cx/zh_HK/inspiration/hong-kong/infernal-affairs-filmed-hong-kong.html) · [香港電影資料館](https://www.filmarchive.gov.hk/tc/web/hkfa/pe-event-2020-7-1-3.html)

我們借用的是這個「碰頭」的畫面。個人和工作空間平常各有一道門。要交接時，兩邊上天台，一方選檔，一方點頭。封面上那只公文袋，是我們為這個工具畫的。

### 從臥底片到天台戲

| 作品 | 黑白之間的故事 |
| --- | --- |
| **[《邊緣人》](https://www.filmarchive.gov.hk/tc/web/hkfa/pe-event-2018-1-1-1.html)**（1981） | 章國明讓軍裝警察阿潮走進黑社會。他得讓身邊的人相信自己的新身分，代價卻是逐漸失去原來的人際關係。 |
| **[《龍虎風雲》](https://www.filmarchive.gov.hk/tc/web/hkfa/2026/andrew-lau-wai-keung/pe-event-2026-andrew-lau-wai-keung-fs-film03.html)**（1987） | 林嶺東把難題放在兩個人之間。臥底高秋與劫匪阿虎有了交情，警察的職責和朋友的信任開始互相衝突。 |
| **[《無間道》](https://www.mplus.org.hk/tc/cinema/anatomy-of-a-classic-infernal-affairs/infernal-affairs/)**（2002） | 劉偉強、麥兆輝把臥底安排在雙方陣營。兩邊都有人送出消息，也都在找出消息從哪裡走漏。天台上的兩次會面，正是這個名字的直接靈感。 |

## 手機畫面

| 我的檔案 | 複製、轉移與壓縮 | 連接與權限指引 |
| :---: | :---: | :---: |
| [![個人空間的三個範例檔案](docs/home.png)](docs/home.png) | [![檔案操作選單](docs/actions.png)](docs/actions.png) | [![兩個空間的連接步驟](docs/guide.png)](docs/guide.png) |

## 第一次傳檔

1. 在個人和工作空間各安裝一次天台。使用 [Shelter](https://f-droid.org/packages/net.typeblog.shelter/) 時，可從個人分頁把天台複製到工作分頁，並解除凍結。
2. 在 Shelter 的工作分頁選取天台，勾選 **Allow Cross-Profile Interaction**。回到天台，按「連接工作空間」，在 Android 設定同意連接。
3. 在檔案所在的空間按「複製或轉移」，選檔後到另一邊確認接收。要反向傳送，從另一邊開始即可。

若只想傳一份副本，也可以從相簿或檔案管理器按「分享」，切到另一個空間並選天台。可用的分享目標取決於裝置管理政策。

## 哪些操作會刪除原檔？

| 入口 | 接收成功後 |
| --- | --- |
| 系統分享或「選檔複製」 | 保留來源原檔。 |
| 天台清單中的「轉移」 | 只刪除來源天台內的選取檔案。先前匯入的相簿或下載原檔仍在。 |
| 首頁的「選檔轉移」 | **刪除系統選檔器選取的外部原檔。** 同步資料夾可能影響其他裝置。 |

轉移前會列出檔名與方向。接收端逐檔比對 SHA-256 並儲存整批檔案，來源端再次核對後才逐一刪除。若途中被拒，會停止並列出未完成的項目。**已刪除的原檔無法在天台內復原。**

## 整理與壓縮

- 長按多選，按類型篩選、搜尋、重新命名、移動或匯出至「下載／天台」。
- 想保留原始內容或傳整個資料夾，選「打包 ZIP」。Rust 核心處理封存、解壓和遞迴複製。
- 想縮小照片或影片，選「壓縮照片與影片」。輸出為 WebP 或 MP4，只保留比原檔小的副本。

## 授權

天台的原創程式碼與插畫採用 [GNU GPL 第 3 版](LICENSE)（`GPL-3.0-only`）。Gradle Wrapper 和第三方套件保留各自授權，詳見[建置及第三方元件](docs/build.md)。
