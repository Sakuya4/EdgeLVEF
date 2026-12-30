# EchoPLAX Guidance 研究版

Android 11 以上，ARM64，套件 com.example.echoflow.research。使用獨立授權碼儲存區，第一次配對須輸入探頭授權碼。保留 B7_Guide_LVEF 舊版供比對。

## 建置與預覽

在本目錄以 PowerShell 執行。local.properties 指向 Android SDK 36。為避免占滿 E 槽，Gradle 模組輸出固定在使用者家目錄的 EchoFlowBuild/app，請避免同時建置不同副本。

~~~powershell
$env:JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
node server.mjs
~~~

開啟 http://127.0.0.1:4173 查看教學及切換引導指令。Node.js 僅提供本機預覽、靜態檔和 GET /api/protocol。APK 直接載入同一份 Vue 與 protocol.js，無需連到電腦，不傳送影像給 Node。Gradle stageModels 從相鄰的 ../B7_Guide_LVEF/app/src/main/assets 複製模型，移動專案時要保留該相對路徑。APK 位於 %USERPROFILE%/EchoFlowBuild/app/outputs/apk/debug/app-debug.apk。

## 分層

- domain 的 Guidance.kt 負責方向可信度與連續 HOLD。
- application 的 Session.kt 管理滑動視窗、量測及取消，僅依賴領域規則與 Models 介面。
- LocalModels.kt 用 CurrentAnalyzer、RecentMotion 與 M5gLvefAnalyzer 實作 Models。沿用舊版模型前處理與權重，未重新訓練。
- MainActivity、AcoScanActivity、ScanActivity 為 Android 入口與硬體介接。ACO Wi-Fi Direct 串流直接給原生 ImageView，Vue 僅收狀態及發送操作。Xsens DOT 選配，資料不足退回純影像。

## 實機驗收（尚未完成）

1. 連接探頭，授權及選擇裝置後確認會自動進入引導。無探頭不得進入量測。確認方向與探頭標記、左／右定義一致。
2. 測試無 IMU、藍牙拒絕、選擇 DOT、斷線。檢查每次結果的實際來源。用實機記錄首次推論與後續更新延遲，分析期間可能跳幀。
3. 檢查增益、深度、預設模式的原始值與探頭一致。未校驗不同設定對模型的影響。凍結、串流中斷、離開頁面應清空判定。
4. 每 16 幀組成一段，取得四段後推論。沿用舊程式中的 0.50 分數和 0.15 分差作為新流程試用門檻，連續兩次 HOLD 才提示確認。重疊視窗不代表獨立證據。若推論常超過 3 秒，需檢查提示過期與效能。HOLD 不代表已驗證 PLAX。
5. 由受訓操作者確認 PLAX 後按鍵。收集 5.5 秒，M5-G 抽樣 32 幀。測試取消、斷流、重測及與舊版同片段結果的一致性。結果僅供研究，不可用於診斷。

## 圖解來源

web/plax.png 為AI 生成的前視定位圖。參考 [University of Cape Town，Perioperative Echocardiography](https://health.uct.ac.za/sites/default/files/media/documents/2024-notes-book.pdf#page=175)。位置為起始示意，實際聲窗與方向須由受訓人員確認。
 
## Aco 探頭設定

使用 [Aco Android SDK 1.0.6](https://github.com/AcoUltrasoundDeveloper/Aco-Ultrasound-Android/tree/0df40c2a3dac3821b0fba8c3e7731a0a15a11199)，保留原 1.0.3 AAR。1.0.6 原始檔 SHA-256 為 428C22991C3E99727CEC6ED6EE2FC3BD81F49C1E4BF57B344FD19B7077EDC201。

掃描頁展開「超音波設定」。以探頭回報的模式、範圍及步進為準。只在確認 B 模式後啟動模型。Color、Power 可調整血流參數與 ROI，ROI 使用未鏡像的探頭座標。調整參數會清除舊引導和結果。瀏覽器參數為模擬值，無法控制探頭。

實機待驗證項目包含 B 模式重連、彩色與能量血流切換、硬體支援範圍、取樣框與鏡像方向、增益與深度回讀、凍結恢復及回到 B 模式後重新引導。
## 連續回饋與提示規則

預設用影像引導，語音預設關閉。連接 DOT 後以首筆有效四元數作為姿態零點，按歸零可重設。顯示的是兩姿態的最短三維夾角，不是沿探頭軸的帶正負號旋轉角度，也不是尚需旋轉的角度。資料超過 200 ms 失效，恢復後重設零點。影像變化為相鄰抽樣影像 24×24 亮度差的平均絕對值除以 255，非平移距離。心跳、增益與失去接觸也能改變數值。

試用參數：連續兩次影像變化超過 8.5% 或姿態變化超過 0.85°，或一次角度超過 3°，暫緩指令。停穩 450 ms 後收集 16 張新影格。最近一段超過三秒則清除上下文。一般方向兩票，相反方向三票，HOLD 連續兩次才可確認。影格至提示延遲從最後一幀進入 App 起算，未含歷史收集及投票等待。超過三秒清除指令。實機需檢查弱訊號、心跳與呼吸下的觸發率、初始等待時間、反向提示等待時間及模型快取前後一致性。

參考區使用 06_Deliverables/20261130_PLAX_HOLD_12s_StudentValidation/PLAX_HOLD_01_12s_looped.mp4 的首個完整 49 幀序列（原速約 2.97 秒，480×480，靜音 H.264，內嵌 web/index.html）及既有 plax_long_axis_reference.png 解剖示意。展開原速循環，可暫停或半速播放。HOLD 範例待專家覆核，不當作標準答案或訓練標籤。Android 語音需安裝離線中文語音，瀏覽器示範使用瀏覽器語音服務。
