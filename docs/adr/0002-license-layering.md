# ADR-0002: 双许可分层（PolyForm Shield + Apache-2.0）

- 状态：已接受（2026-12-26）
- 决策人：wbw121124

## 背景

- 本项目希望与 Sable 生态一致，采用 **PolyForm Shield License 1.0.0**
  （Sable 本体即此协议）。
- 基线代码来自 ImmPtl Neo（Apache-2.0）。Apache-2.0 是宽松协议：衍生品可以按
  其他条款分发，但**原始文件必须保留其 Apache-2.0 许可与版权声明**。

## 决策

| 内容 | 许可 |
|---|---|
| 本项目新增文件（`org.wbwdxh.**`、docs、构建脚本改动等） | PolyForm Shield 1.0.0，`Required Notice: Copyright wbw121124 & wbwdxh` |
| 上游派生文件（`qouteall.**`、mixin JSON、未改动的资源） | 保留 Apache-2.0（`LICENSE-APACHE-2.0`） |

- 仓库根目录：`LICENSE`（PolyForm Shield 全文 + Required Notice）、
  `LICENSE-APACHE-2.0`（上游原文）、`THIRD_PARTY_NOTICES.md`（溯源）。
- `neoforge.mods.toml` 的 `license` 字段写明双协议结构。
- 修改上游文件时**不删除**其 Apache-2.0 头（如无头则在修改处注明衍生自上游）。

## 后果

- 下游使用者同时受两组条款约束：PolyForm Shield 的竞业限制（Noncompete）只约束
  本项目新增部分；Apache-2.0 部分仍可自由使用。
- 分发整包时必须随附 `LICENSE`、`LICENSE-APACHE-2.0`、`THIRD_PARTY_NOTICES.md`。
