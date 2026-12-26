# ADR-0001: 以 ImmPtl Neo 6.0.7 快照为基线 fork

- 状态：已接受（2026-12-26）
- 决策人：wbw121124

## 背景

需要一个 NeoForge 1.21.1 的视穿传送门实现作为起点。`iPortalTeam/ImmersivePortalsModForNeo`
（Apache-2.0）是 Immersive Portals 的官方 NeoForge 移植，但上游已停止维护；
其分支 `1.21` 的 tip `aede93a` 报告版本 6.0.7。

## 决策

1. 以 **branch `1.21` @ `aede93a4865fe4aab5dd2781fb38ab3e5cecd63b`** 的源码快照
   作为本仓库的根提交（`8c8a70a`），保留 Apache-2.0 许可见 `LICENSE-APACHE-2.0`。
2. 本仓库独立维护；后续如需上游修复（例如未合并的 PR #71：Sodium 0.8.x /
   Iris depth-buffer / Distant Horizons 兼容），以 cherry-pick 或手工移植方式引入，
   在提交信息中标注来源。
3. 上游 remote 保留在 git 配置中（`upstream`），便于拉取 PR ref 与对照 diff。

## 后果

- 因本机网络无法完成完整 git 历史拉取（gh-proxy 在 72% 处断连），采用 tarball
  快照导入：**不共享上游提交历史**，溯源信息记录在 `THIRD_PARTY_NOTICES.md`。
- 需要自行承担上游 bug 修复；定期检查上游仓库动态。
