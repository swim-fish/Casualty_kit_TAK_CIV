# CasualtyKit Android 測試架構與建置計畫

- **適用版本**：`v0.7.2` 以上（ATAK-CIV `5.5+`／`5.8` SDK）
- **撰寫日期**：2026-12-22
- **狀態**：Phase 1–4 已完成（2026-12-22），結果與差異見[第五節](#五執行結果2026-12-22)
- **關聯文件**：
  - [comm-test-plan.md](comm-test-plan.md)（多裝置同步與離線補齊測試計畫）
  - [large-data-test-plan.md](large-data-test-plan.md)（大量卡片效能與記憶體測試計畫）
  - [0.7.2-memory-stability-review.md](../plans/0.7.2-memory-stability-review.md)（記憶體與穩定性複檢紀錄）

---

## 一、現況與目標

目前專案已有完整的 `core` 純 JVM 單元測試（24 個測試檔、JUnit 5，並由 `.github/workflows/core-tests.yml` 自動執行），以及數支以 ADB 驅動的專項測試腳本（`scripts/e2e_dd1380_notes.py`、`scripts/ui_screenshots.py`、`tools/sync-e2e/SyncE2E.java`）。

但在 `app`（Android／ATAK 外掛套件層）目前尚無 `app/src/test/` 與 `app/src/androidTest/`，導致以下風險需靠人工逐次確認：

1. 多語系字串資源（`values/strings.xml` 與 `values-zh-rTW/strings.xml`）的格式佔位符（`%1$s`、`%2$d`）、`string-array` 長度與 `plurals` 鍵值若不慎改錯，只能在執行期才發現。
2. Android 原生元件（`SqliteCardStorage` 搭配 `IOProviderFactory`、`Dd1380Export` 搭配 `PdfDocument` 與 `Bitmap` 回收）缺乏可重複執行的自動驗證。
3. 每次發版前的模擬器基本煙霧測試（安裝、啟動、設定版號顯示、DD1380 記憶體回落、無閃退）尚未整合成單一可重複腳本。

本計畫將測試分為三層，依投入成本與效益分階段建置。

---

## 二、分層測試架構

| 層級 | 位置／工具 | 執行環境 | 執行時間 | 負責驗證項目 |
| --- | --- | --- | --- | --- |
| **Layer 1：純邏輯測試** | `core/src/test/`（JUnit 5） | 本機 JVM／GitHub Actions | < 10 秒 | CRDT 合併、草稿、Rebase、CardCache、Summary、Migration、DD1380 排版與 PdfText、SettingsFile、SendLog、臨床判定基準表（`ClinicalRulesTest`）。 |
| **Layer 2a：App 本機單元測試** | `app/src/test/`（JUnit 4） | 本機 JVM（無須模擬器） | < 10 秒 | 多語系資源一致性（key／佔位符／陣列長度／plurals）、不依賴 `MapView` 的輔助方法（檔名產生、鍵值計算、邊界值）。 |
| **Layer 2b：Android 儀器測試** | `app/src/androidTest/`（`gradle/instrumented-tests.gradle`） | 本機模擬器（`typesafe-atak-api36`、`supply-tablet`） | 10–12 分鐘 | `SqliteCardStorage`（建表、v1→v3 升級、`auto_vacuum = INCREMENTAL` + `VACUUM`）、`Dd1380Export`（`PdfDocument`／`Bitmap` 輸出與 `hold()`／`release()` 回收）、外掛套件 `onStart`／`onStop` 煙霧測試；暫存、衝突合併、DD1380 匯出與 9-Line 的完整流程；所有表單欄位、燒燙傷、臨床判定、訊息與分享（Phase 4）。 |
| **Layer 3：ADB／E2E 回歸** | `scripts/`、`tools/sync-e2e/` | 模擬器／實體機／本機 TAK Server | 1–10 分鐘 | 發版前單機煙霧測試（`scripts/smoke_test.py`）、DD1380 PDF 斷行檢查（`e2e_dd1380_notes.py`）、手冊截圖回歸（`ui_screenshots.py`）、雙機同步（`comm-test-plan.md`）、萬筆卡片壓測（`large-data-test-plan.md`）。 |

---

## 三、分階段建置計畫

### Phase 1：`app/src/test` 本機單元測試（優先度：高，無須模擬器）

**目標**：在不動到 ATAK 執行期的前提下，立即建立資源防呆與純工具測試。

1. **新增 `StringsResourceTest.java`**
   - 解析 `app/src/main/res/values/strings.xml` 與 `app/src/main/res/values-zh-rTW/strings.xml`。
   - 驗證項目：
     - 所有 `translatable != "false"` 的 `<string>`、`<plurals>`、`<string-array>` 在 `values-zh-rTW` 皆存在且無多餘孤兒鍵。
     - 每個 `<string-array>` 項目數量一致。
     - 每個格式字串的佔位符集合與型別（`%1$s`、`%2$d`、`%%` 等）於英文與繁體中文完全相符。
     - 以 `String.format(...)` 帶入假資料試跑每個含佔位符的字串，確保不會在執行期拋出 `IllegalFormatException`。
2. **新增純工具測試**
   - `Dd1380Export` 的 `baseName()`、`freeName()` 與 UID 遮罩規則（確保檔名不含姓名或戰鬥名冊編號）。
   - `MarkerIcons.key()` 的快取鍵值唯一性與狀態覆蓋。
3. **驗證指令**
   ```powershell
   .\gradlew.bat :app:testCivDebugUnitTest --no-daemon
   ```

---

### Phase 2：發版前單機煙霧測試腳本 `scripts/smoke_test.py`（優先度：高，模擬器一鍵驗證）

**目標**：把每次建置後常做的手動確認整理成單一腳本，限定預設僅對 `emulator-*` 自動執行（對實體機需明確指定 `--serial` 並由使用者確認）。

1. **腳本步驟**
   1. 確認目標裝置為已連線的模擬器，且已安裝對應版本的 SDK `atak.apk`。
   2. 記下開始時間，只看這之後的 crash log（不清空，見第五節差異 1）。
   3. 安裝最新編譯的 Debug APK：`adb -s <serial> install -r <apk>`。
   4. 啟動 ATAK，等待主畫面載入完成，確認 `logcat` 載入 CasualtyKit 外掛套件無錯誤。
   5. 開啟 CasualtyKit 面板 → 驗證清單與「設定」畫面頂端顯示 `BuildConfig.VERSION_NAME` 與 `BuildConfig.VERSION_CODE`。
   6. 透過 `DebugCommands` 建立一張臨時測試卡（`CASKIT-SMOKE-*`）→ 開啟 DD1380 對話框 → 記錄前後 `dumpsys meminfo com.atakmap.app.civ` 的 Bitmap 記憶體 → 切換中／英文預覽 → 關閉對話框 → 驗證 Bitmap 記憶體回落至基線容許範圍內。接著放入 10 張測試照片，開啟其中一張再離開傷患卡，同樣檢查 Bitmap 記憶體。
   7. 移除臨時測試卡（`forgetprefix`），確認不殘留測試資料。
   8. 檢查開始之後 ATAK 沒有閃退或重新啟動，回傳成功退出碼 `0`。
2. **雙裝置尺寸覆蓋**
   - 手機版面：`typesafe-atak-api36`（1080×2340）
   - 平板雙欄／全畫面：`supply-tablet`（2560×1600）

---

### Phase 3：`app/src/androidTest` 儀器測試（優先度：中，接軌 ATAK SDK Espresso）

**目標**：針對必須在真實 Android Runtime 與 ATAK `IOProviderFactory` 上運作的底層模組，以及暫存、衝突合併、DD1380 匯出與 9-Line 的完整流程，建立自動化測試。流程測試依字串資源尋找按鈕，文案調整後不需修改測試。

1. **環境接線**
   - 由 `gradle/instrumented-tests.gradle` 接線；不使用 SDK 的 `espresso/testSetup.gradle`（見第五節差異 3）。
   - 僅在偵測到本機 SDK 存在時啟用，不影響無 SDK 環境的 `core` CI。
2. **底層模組（3 支，8 項）**
   - **`SqliteCardStorageTest.java`**
     - 建置空白資料庫，驗證 `auto_vacuum = INCREMENTAL`（mode 2）與 `cards`／`meta`／`drafts` 表建立。
     - 匯入模擬 `v1` 舊資料庫（無 `summary` 欄、無 `drafts` 表、`auto_vacuum = NONE`），驗證開啟後自動升級至 `v3`，且執行 `compactIfWorth()` 後檔案縮小並切換為 `INCREMENTAL`、既有卡片內容不變。
     - 驗證 `putAll()`、`setSummaries()`、`putDraft()`、`removeAll()` 在並行讀寫下無死結或 Cursor 洩漏。
   - **`Dd1380ExportAndroidTest.java`**
     - 以測試傷患資料實測 `PDF`（Letter／A4、en／zh-TW）、`PNG`、`JPEG` 匯出，確認檔案非空且副檔名與頁數正確。
     - 驗證 `Dd1380Export.hold()` → `bitmap()` → `release()` 後，背景圖快取已全數 `recycle()` 且清空。
   - **`PluginLifecycleSmokeTest.java`**
     - 驗證外掛套件正常載入、開啟面板、切換至設定頁面、關閉面板與 `onStop()` 執行後無未攔截例外。
3. **完整流程（5 支，31 項）**

   直接操作 ATAK 已載入的外掛套件：依畫面文字按按鈕、填欄位，再檢查卡片、暫存與資料庫。其他人的修改以收到的 CoT 事件交給 ATAK，與真實接收走同一條路（見 `Live`）。

   - **`DraftFlowTest.java`（暫存，5 項）**
     - 輸入文字後不按任何按鈕也會寫入資料庫；返回再開啟仍在；儲存後暫存消失。
     - 改選項後放棄編輯，卡片維持原樣。
     - 剛輸入就停止外掛套件，重新載入後最後的文字仍在。
     - 新卡儲存前只有暫存，沒有卡片。
     - 卡片被其他人撤回後，暫存仍可閱讀，但不能儲存。
   - **`ConflictFlowTest.java`（衝突編輯與合併，8 項）**
     - 雙方改不同欄位：直接合併，不詢問。
     - 雙方改同一欄位：選對方的值、選自己的值、不選直接儲存（兩個值都保留並標為待確認，之後再選定）。
     - 沒有重新載入就儲存，不會蓋掉對方的修改。
     - 備註可保留兩邊文字；暫存會移到卡片目前的內容上，並詢問相同的項目。
     - 另外兩台裝置互相衝突時，在本機選定；到達順序不影響結果。
     - 每項都確認：資料庫內容相同，且對方收到後得到相同的卡片。
   - **`Dd1380DialogTest.java`（DD1380 匯出，4 項）**
     - 從卡片的匯出對話框產生 PDF（Letter 英文、A4 中文）、PNG（中文）、JPEG（英文），只選「儲存」，不分享、不送出。
     - 檢查檔案數量、類型與頁面大小，並逐像素確認內容是畫面上的卡片（包含尚未儲存的修改）。
   - **`NineLineFlowTest.java`（9-Line，4 項）**
     - 由兩張卡建立請求，從地圖標記讀回後逐行比對，並檢查「9-Line」與「詳細」兩種顯示。
     - 修改後仍是同一個請求；移出的傷患回到現場。
     - 修改期間被其他人改過時會先詢問；「重新載入」與「仍要送出」都確認。
     - ATAK 內建工具建立的請求可正常顯示。
   - **`PhotoFlowTest.java`（照片，11 項）**
     - 相機與選圖由測試代替，結果以 ATAK 的廣播送回，不會開啟真正的相機。
     - 新卡第一次儲存前拍照、拍照時回到清單或開啟另一張卡：照片都留在原本那張卡的暫存，按下儲存後才寫入卡片。
     - 拍照時卡片被其他人修改或撤回；已關閉且被撤回的卡片不會收到照片，並顯示訊息。
     - 取消、不是圖片的檔案、遲來的結果、沒有相機權限、找不到相機或選圖程式：不新增照片，並顯示訊息。
     - 照片說明與移除也是編輯；滿 10 張後不能再新增；此裝置沒有的照片會標示。
     - 照片空間已滿時，相機不會開啟並顯示訊息；提高上限後立即可用。
   - **`PhotoTransferTest.java`（傳送與接收照片，11 項）**
     - 以傳送時的方式打包，交給 ATAK 自己的程式解開，再用下載完成的廣播交給外掛；兩台裝置之間的傳輸不在此測試。
     - 收到的照片顯示在卡片上，ATAK 解開的副本會刪除；照片比卡片先到時先保留，卡片到了再歸位。
     - 卡片已撤回或照片已移除時，遲到的檔案不會讓照片恢復；不是照片、過大、不在 ATAK 解壓縮資料夾內的檔案不收。
     - 逐一記錄每個對象是否收到；對象已離線時顯示訊息，不留下打包檔；尚未儲存或不在此裝置的照片不傳送。
     - 照片空間已滿時不保留收到的照片，但卡片照常更新；記憶體不足時略過該張照片，外掛繼續運作；等待超過 24 小時的照片在收到下一批時刪除。
   - **`PhotoRemovalTest.java`（移除照片，3 項）**
     - 不需要、超過指定天數、全部三種移除各自只刪除該刪的檔案；傷患卡與暫存的內容不變，也不送出任何資料。
     - 有暫存的傷患卡，照片不算舊照片；詢問期間才加入暫存的照片會保留。
     - 裝置上有其他照片時略過，不會刪到使用者的照片。
   - **`SettingsTest.java`（設定畫面，2 項）**
     - 兩種語言下，每個設定都在所屬的類別裡，類別順序固定。
     - 變更設定後，畫面停在原本捲動的位置。

   這些測試會送出卡片與請求，因此只接受模擬器，且飛航模式未開啟時會直接失敗。測試卡以 `CASKIT-TEST-` 開頭、請求以 `TEST-9L-` 開頭，前後都會清除；裝置上的其他卡片不變。
4. **驗證指令**
   ```powershell
   $env:ANDROID_SERIAL = 'emulator-5554'
   .\gradlew.bat :app:connectedCivDebugAndroidTest '-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true' --no-daemon
   ```
   未指定模擬器或缺少該參數時，工作會拒絕執行。執行前先開啟模擬器的飛航模式，以免既有卡片經 mesh 傳出。

---

### Phase 4：所有欄位、臨床判定、訊息與分享

**目標**：表單上的每個欄位都經過輸入、儲存、讀回與輸出；臨床判定有一份可供改版比對的基準。

1. **臨床判定基準（`core`，`ClinicalRulesTest.java`）**

   規則寫成檔案開頭的表格。**修改臨床判定時，先改表格，再改程式**；沒有改表格卻測試失敗，代表有判定被意外改變。

   | 項目 | 目前的判定 | 邊界與異常值 |
   | --- | --- | --- |
   | 心率 | 低於 50 或高於 120 警示 | 0–300 每個值；49／50、120／121 |
   | 收縮壓 | 低於 90 警示 | 0–300 每個值；89／90 |
   | 舒張壓、疼痛 | 不警示 | 0–250、0–10 每個值 |
   | 呼吸 | 低於 10 或高於 30 警示 | 0–99 每個值；9／10、30／31 |
   | SpO2 | 低於 90 警示 | 0–100 每個值；89／90 |
   | AVPU | P、U 警示 | 四級與未評估 |
   | 重複警示 | 恢復後再次異常才再警示 | 剛跨過門檻、回到門檻、該次未量測 |
   | 後送優先順序 | A–E 的代號、DD1380 後送勾選、清單順序 | 五級全部 |
   | 狀態 | 在現場、已離開、死亡 | 六種狀態 × 五級 × 傷患類型 × 國籍的 9-Line 計數 |
   | 燒燙傷面積 | 淺層不計入；直接輸入值優先；上限 100% | 各部位上限 ±0.01、合計 100%；−0.01、0、99.99、100、100.01、150 |
   | 燒燙傷深度 | 筆刷只會加深，不會變淺 | 四種深度 × 四種筆刷 |

   異常值另外包含：未量測、負數、超出整數範圍、小數與非數字的文字。這些門檻是程式的現值，`VitalsAlerts` 註明使用前須由單位醫療主管確認；測試只確認判定沒有意外改變，不代表門檻在醫學上正確。
2. **DD1380 所有欄位（`core`，`Dd1380EveryFieldTest.java`）**
   - `FullCard` 是每個欄位都有值的卡片；新增欄位或處置代碼而沒有補上時，測試會失敗。
   - 每個勾選都落在自己的格子內（英文、中文）。
3. **畫面操作（`app/src/androidTest`，6 支）**
   - **`CardFieldsTest`**：新卡填入所有欄位後儲存、比對資料庫、重新開啟比對畫面；所有處置；收到的完整卡片直接儲存不會改變內容；所有欄位可清空。
   - **`BurnFlowTest`**：四種深度、1/2、移除、加深、整肢、選單、長按、直接輸入面積；系統視窗佔用焦點時，選單儲存的內容仍寫入暫存。
   - **`ClinicalFlowTest`**：優先順序、狀態、AVPU、門檻上與超過一格的生命徵象、其他裝置傳來的警示、時間不可晚於現在、時間更正、交接。
   - **`MessagesTest`**：欄位範圍外的值、LAST 4、未選傷患、未儲存的新卡、仍列在申請中、申請已不存在、未選定衝突、重複名稱、無效的設定檔。
   - **`NineLineFieldsTest`**：所有欄位送出、讀回、再編輯、清空；所有第 6、7 行選項。
   - **`Dd1380ShareTest`**：分享、送出、開啟與設定頁的預設值。攔截送往其他 App 的要求，不會真的送出。
4. **DD1380 檔案內容**：`Dd1380ExportAndroidTest` 以完整卡片產生 Letter／A4 × 英文／中文的 PDF，讀回文字並檢查每個值與每個勾選；PNG、JPEG 檢查兩面的每個勾選。

---

## 四、發版前檢查清單（Release Gate）

每次準備發布新版本或 TPP source zip 前，依序執行以下檢查：

| 步驟 | 指令／工具 | 通過標準 |
| --- | --- | --- |
| 1. Core 單元測試 | `.\gradlew.bat -p core test --no-daemon` | 全部通過 |
| 2. App 本機單元測試 | `.\gradlew.bat :app:testCivDebugUnitTest --no-daemon` | 全部通過 |
| 3. Android Lint | `.\gradlew.bat :app:lintCivDebug --no-daemon` | **0 Errors** |
| 4. TPP 排除檢查 | `python scripts/check-tpp-exclusions.py` | 通過 |
| 5. 中文用語檢查 | `zhtw-mcp lint`（`usermanual-zh.typ`、`values-zh-rTW/strings.xml`） | 無實質錯譯或簡中用語 |
| 6. 模擬器煙霧測試 | `python scripts/smoke_test.py` | 兩種尺寸皆通過（退出碼 `0`） |
| 7. 儀器測試 | `:app:connectedCivDebugAndroidTest`（調整儲存、暫存、合併、表單欄位、臨床判定、匯出、9-Line 或啟停流程時，見 Phase 3、4） | 兩種尺寸皆通過 |
| 8. DD1380 PDF 斷行 | `python scripts/e2e_dd1380_notes.py`（調整排版或字型時） | 全部案例通過 |
| 9. 雙機同步回歸 | 依 [comm-test-plan.md](comm-test-plan.md)（調整 CRDT／同步時） | `__casualtykit_crdt` 位元組一致 |

---

## 五、執行結果（2026-12-23）

Phase 1–3 以 `6d4c288`、Phase 4 以 `3d9dba2` 加上各次修改的 Debug 版執行；下表是在 `e978422` 上修正生命徵象與燒燙傷面積三項問題後，重新執行的結果。兩台模擬器皆為 Android 16、ATAK 5.8.0.12。未在實體手機或平板執行。

| 項目 | 結果 |
| --- | --- |
| Core 單元測試 | 257 項通過 |
| App 本機單元測試 | 15 項通過 |
| 儀器測試，手機模擬器 | 73 項通過（一次執行） |
| 儀器測試，平板模擬器 | 73 項通過（一次執行；之後只改了測試的收尾與 `aNewCardIsADraftUntilSaved`，平板未再重跑） |
| 煙霧測試，手機模擬器 | 通過；Bitmap 18.9 → 50.1（對話框開啟時）→ 19.3 MB；既有的卡不變 |
| 煙霧測試，平板模擬器 | 通過；無殘留測試卡 |
| Android Lint | 0 Errors |
| TPP 排除檢查 | 通過 |
| 中文用語檢查 | 無實質錯誤；警告為斷詞誤判（例如「地**圖標**籤」）或正確用法 |
| DD1380 PDF 斷行、雙機同步 | 未執行；本次未改排版、字型或同步 |

**測試是否真的會失敗**也確認過：暫時改壞翻譯檔 4 處、正式程式 4 處（不設定 `auto_vacuum`、不關閉 Cursor、不回收背景圖、`onStop()` 丟出例外），各測試與煙霧測試均如預期失敗，之後已還原。

完整流程的 4 支測試同樣確認過，暫時改壞 9 處後，對應的測試都失敗：

| 改壞的地方 | 抓到的測試 |
| --- | --- |
| 儲存時忽略「開啟卡片時的內容」 | 沒有重新載入就儲存、不選直接儲存 |
| 選了衝突值卻沒有記錄 | 選對方的值 |
| 輸入文字後不排入暫存、停止時不保留 | 文字暫存、新卡、停止後仍在 |
| 卡片撤回時刪除暫存 | 撤回後仍可閱讀 |
| 匯出已儲存的卡片，而不是畫面上的內容 | PDF（2 項）、PNG、JPEG |
| 不檢查請求是否被改過 | 修改期間被其他人改過 |
| 遺漏第 4 行的吊掛 | 建立請求並讀回 |
| 移出的傷患不改回現場 | 修改請求 |

其餘 7 項流程測試未逐一以改壞程式的方式確認。

Phase 4 改壞 26 處，25 處被抓到：

- **臨床判定 10 處全部抓到**：心率上下限、收縮壓、呼吸、SpO2 的門檻各差 1；AVPU 的 P；淺層燒燙傷計入面積；大腿的面積；後送勾選；9-Line 計入已離開現場的傷患。
- **畫面與輸出 16 處抓到 15 處**：過敏、AVPU、處置細節、第 9 行 NBC 沒有記錄；警示、交接單位、LAST 4、重複名稱、無效生命徵象、待確認衝突沒有提示；可選未來時間；筆刷使深度變淺；A4 未置中；分享的檔案類型；送出時漏掉背面。
- **沒有抓到的 1 處**：拿掉輸入畫面的 100% 面積上限。儲存與計算時還有同樣的上限，結果不變。

Phase 4 其餘測試未逐一以改壞程式的方式確認。

### 測試找到的問題（已修正）

**超出範圍的生命徵象沒有提示。** 例如心率輸入 400、其他數值正常時，心率會直接被略過，其他數值照常新增。現在會標示該欄位與可接受的範圍，更正後才能新增（`MessagesTest`）。

**只輸入舒張壓時無法新增。** 會被當成沒有有效值；與其他數值一起輸入時，畫面上也不顯示。現在可單獨新增，顯示為 `BP -/60`（`ClinicalRulesTest`、`MessagesTest`）。

**收到的燒燙傷面積不是數字時，整張卡片無法讀取。** `NaN` 或無限大會使計算失敗。現在視為未填，卡片其他內容照常接收，原始紀錄不變（`ClinicalRulesTest`、`MessagesTest`）。CasualtyKit 自己不會寫出這種值。

**資料庫空間回收過慢。** `SqliteCardStorage.compactIfWorth()` 分段收回空間時，每次只收回 1 頁而不是 256 頁：`PRAGMA incremental_vacuum(N)` 每走一步只放一頁，而 `execute()` 只走一步。收回 12 MB 在模擬器上要 53 秒的背景寫入；改為查詢並讀到底後，整項測試不到 1 秒。0.7.2 與 0.7.3 都有這個問題；資料不受影響，只有大量刪除卡片後才會發生。

**新卡沿用預設國籍時，國籍沒有寫入卡片。** `CardBridge.applyEdit()` 只記錄與畫面初始值不同的欄位，而沒有國籍的卡片會以各裝置自己的預設值顯示。因此預設為「台灣平民」的裝置建立的卡片，在預設為「美軍」的裝置上會顯示成美軍，9-Line 第 8 行也會跟著不同。現在新卡一律寫入國籍，由 `CardBridgeTest` 與 `DraftFlowTest` 檢查。先前已存成沒有國籍的卡片不會自動補上，因為無法得知建立者當時看到的預設值。

### 與原計畫的差異

1. **不清空 crash log**：僅讀取開始時間之後的紀錄，且只有 ATAK 閃退才算失敗。模擬器的 Gboard 常因記憶體不足閃退，要求整份紀錄為空會誤判；其他 App 的閃退會列出。
2. **測試卡不送出**：`DebugCommands` 的 `new`、`save` 新增 `--ez send false`，並新增 `showpane` 直接開啟面板。模擬器在測試期間會開啟飛航模式，結束後還原。
3. **不使用 SDK 的 `espresso/testSetup.gradle`**：其 `ATAKStarter` 會更換裝置的 ATAK UID 並修改設定，相關工作還會刪除 `/sdcard/screenshots`。
4. **測試在 ATAK 的處理程序內執行，類別取自已安裝的外掛套件**：測試 APK 若自帶一份類別，ATAK 會先載入那一份，測到的就不是安裝的版本（見 `InPlugin`）。
5. **只能在模擬器執行儀器測試**：`connectedAndroidTest` 預設會在所有已連線的裝置執行，包含使用者的手機，因此必須設定 `ANDROID_SERIAL=emulator-…`。

### 執行時的注意事項

- 一次只跑一台模擬器。兩台同時執行又跑核心測試時，ATAK 曾因等待軟體繪圖而出現「沒有回應」，單獨重跑即通過。
- 手機模擬器曾因 Android 的定位元件停止回應而重新啟動，與外掛套件無關；重跑即可。
- 模擬器的 Gboard 記憶體不足時會反覆閃退。可在測試期間停用，但結束後除了重新啟用，還要用 `ime set` 選回，否則預設鍵盤會變成語音輸入。
- 測試被中斷時，以畫面建立的新卡（`TSTNEW1`）會留在裝置上；下次執行任何流程測試時會自動移除。
- ATAK 執行中更換或移除外掛套件，會把它記為停用。煙霧測試與儀器測試都會先停止 ATAK 再安裝。
