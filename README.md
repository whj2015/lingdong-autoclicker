# 灵动连点（Lingdong Clicker）

免 Root 的 Android 全局自动连点工具，基于 **Kotlin + Jetpack Compose + Material 3** 构建，通过系统悬浮窗（`WindowManager`）与无障碍服务（`AccessibilityService`）实现跨应用的单点连击、多点循环与防检测随机点击。

---

## 核心功能

- **免 Root 全局点击**：借助 `AutoClickAccessibilityService` 派发触控手势，无需 Root 即可在桌面或其他应用中运行。
- **可拖拽桌面悬浮窗**：
  - 悬浮控制栏支持启停连点、实时计数、快速增删靶点、切换方案、隐身隐藏与退出。
  - 支持拖动多个数字靶点到任意屏幕位置；点击运行期间靶点自动穿透（`FLAG_NOT_TOUCHABLE`），避免遮挡目标区域。
  - 双击悬浮栏顶部 `≡ 灵动` 可快速切回主应用界面。
- **高频与防检测引擎**：
  - 支持 **5ms ~ 60000ms** 点击间隔调节，与 **0.5 ~ 200.0 CPS** 频率滑块实时双向联动（实际生效上限受设备屏幕刷新率及系统无障碍通道调度限制）。
  - 支持 **5ms ~ 2000ms** 按压时长调节。
  - 支持圆形随机落点偏移（`±px`）与随机时间抖动（`±ms`），模拟自然人工点击节奏。
  - 支持手动停止、定时倒计时停止、定次停止三种结束策略。
- **配置方案管理与分享**：
  - 本地免登录即可创建、收藏、复制与切换多套配置方案（`DataStore` 持久化）。
  - 支持标准 JSON 配置文件导入/导出，方便多设备分享迁移。
  - 可选登录 Google 账号后，支持通过 Firebase Firestore 自动备份个人方案与偏好设置。
- **应用内检查更新**：
  - 设置页内置 Git Release 更新检测（默认源：`whj2015/lingdong-autoclicker`，支持 GitHub / Gitee 公开仓库）。

---

## 技术栈与目录结构

- **UI 与架构**：Jetpack Compose、Material 3、MVVM（`ClickerViewModel` + `StateFlow`）
- **核心引擎与系统服务**：
  - `app/src/main/java/com/example/engine/ClickEngine.kt`：高精度协程连点调度引擎
  - `app/src/main/java/com/example/service/FloatingOverlayService.kt`：桌面悬浮窗与隐身控制服务
  - `app/src/main/java/com/example/service/AutoClickAccessibilityService.kt`：无障碍手势点击派发服务
  - `app/src/main/java/com/example/service/SystemClickBridge.kt`：进程内状态与权限协调桥接
- **数据与更新**：
  - `app/src/main/java/com/example/data/local/LocalThemeStore.kt`：本地 DataStore 存储
  - `app/src/main/java/com/example/data/firebase/ClickPresetRepository.kt`：可选云端方案同步
  - `app/src/main/java/com/example/data/update/GitReleaseUpdater.kt`：GitHub / Gitee Release 更新检查
- **构建与发布**：
  - `.github/workflows/release.yml`：GitHub Actions 自动构建 APK 并发布 Release
  - `CHANGELOG.md`：版本变更记录（自动注入每次 GitHub Release 说明）

---

## 本地构建

```bash
# 编译调试版 APK
./gradlew assembleDebug

# 仅验证 Kotlin 编译
./gradlew :app:compileDebugKotlin
```

> 若在未包含 `app/google-services.json` 的环境下构建，项目会自动降级为免登录本地模式，不影响核心连点与本地配置功能正常编译和运行。

---

## GitHub Actions 自动发布流程

仓库已配置 `.github/workflows/release.yml`（工作流名称：`Auto Build & Publish Android Release`）：

1. **触发条件**：
   - 推送代码到 `main` / `master` 分支（当 `app/build.gradle.kts` 中的 `versionName` 对应 Tag 尚未发布时自动构建发布）；
   - 推送 `v*` 标签；
   - 在 GitHub Actions 页面手动点击 `Run workflow`。
2. **自动生成 Release 更新说明**：
   - 优先读取 `CHANGELOG.md` 中对应版本（如 `## v3.3`）的更新日志；
   - 自动汇总自上一版本以来的 Git 提交记录，一并写入 GitHub Release 描述页。
3. **可选仓库 Secrets**：
   - `KEYSTORE_BASE64`、`STORE_PASSWORD`、`KEY_PASSWORD`：配置后自动构建正式签名版 `assembleRelease`（否则自动生成标准调试签名构建 `assembleDebug`）。
   - `GOOGLE_SERVICES_JSON_BASE64`：可选配置以在 CI 构建的 APK 中启用 Google 登录与云端备份。
