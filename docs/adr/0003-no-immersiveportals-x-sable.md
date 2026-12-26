# ADR-0003: 不使用 immersiveportals-x-sable 的任何代码

- 状态：已接受（2026-12-26）
- 决策人：wbw121124

## 背景

`GaMiR9195/immersiveportals-x-sable` 是一个已解决"ImmPtl × Sable"集成的现成 Fork
（含骑墙物理、Atlas 单一 Rapier 世界、Iris 逐门修复等），复用价值很高。
但其 `LICENSE` 为自定义的 **"Conditional License (No Sable Allowed)"**，明确禁止：

> 以本软件代码为基底，开发"以传送门为主题/主要功能"**且**"集成或依赖 Sable"的模组，
> 即使大幅修改、改名、换皮也不行；需要授权须联系作者本人。

本项目恰好同时满足两个条件，**协议不兼容**。项目所有者决定不走授权路线。

## 决策

1. **不读取、不引用、不移植** `immersiveportals-x-sable` 的源码与 `docs/` 设计文档。
2. 该仓库公开 README 中对*行为效果*的描述（如"支持传送门套传送门"）可作为
   黑盒功能参照；实现思路一律基于：
   - Apache-2.0 的上游 ImmPtl 源码与官方 wiki（qouteall.fun/immptl/wiki）；
   - Sable 公开 API（maven 依赖 + wiki）。
3. 自研 Sable 集成层（渲染协作、坐标投影、受力接口等）。

## 后果

- 骑墙物理（结构半穿门）等难点需自行设计，已排入二期（见实施计划 M6）。
- 代码评审时注意：不得出现与该仓库风格特征一致的成段复制。
