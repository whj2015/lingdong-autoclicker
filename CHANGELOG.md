# 更新日志 (Changelog)

## v3.3
- 将最高点击频率上限从 50 CPS（20ms）放宽至 **200 CPS（最小间隔 5ms）**，并同步将单次按压时长下限调整为 5ms。
- 在「连点工坊」新增 `5ms (200 CPS)`、`10ms (100 CPS)`、`20ms (50 CPS)` 快捷频率预设，以及超高速模式提示。
- 同步更新云端 Firestore 安全规则与参数校验边界，支持保存 5ms 起的高频配置方案。
- 新增项目 `README.md` 与 `CHANGELOG.md`，并升级 GitHub Actions 发布流，每次发版自动生成变更说明与提交记录。

## v3.2
- 修复桌面悬浮窗顶部 `≡ 灵动` 标签在部分屏幕与字体缩放下被截断显示的问题，强制单行完整展示并优化贴边拖拽边界。

## v3.1
- 修复缺少 `app/google-services.json` 或 `debug.keystore.base64` 时 GitHub Actions CI 构建失败（`default_web_client_id` 与 `:app:validateSigningDebug`）的问题，无配置环境下自动安全运行在本地模式。

## v3.0
- 移除应用内示范点击面板，专注桌面悬浮窗与跨应用无障碍全局连点体验。
- 新增应用内 GitHub / Gitee Release 检查更新功能，默认拉取 `whj2015/lingdong-autoclicker` 仓库。
- 新增 GitHub Actions 自动构建与发布工作流。
