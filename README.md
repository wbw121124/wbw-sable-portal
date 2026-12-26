# wbw's sable portals

> Sable 的传送门附属模组 —— 基于 *Immersive Portals for NeoForge* 的视穿传送门，
> 面向 **Sable 子维度（移动物理结构）** 深度集成，支持传送门套传送门，
> 并在两侧气压不同时按伯努利原理产生风。

**状态：开发中（M0 工程奠基）** · Minecraft 1.21.1 · NeoForge 21.1.x · Java 21

## 功能目标

- **视穿渲染 + 无缝传送**：stencil 分层 + 遮挡查询 + 时序相干可见性预测，
  支持传送门套传送门（默认递归深度可配）
- **完整跨门机制**：跨门碰撞、跨门声音、跨门破坏/放置、缩放/重力变换
- **远距离目的地**：客户端区块流式加载，远处的门同样可见
- **Sable 全面兼容**：门可附着于子维度移动结构并随动/旋转；
  主世界 ↔ 子维度 ↔ 子维度 ↔ 维度互通；实体/方块实体位姿投影正确
- **气压风（本模组独创）**：两侧气压（Sable `DimensionPhysics`，
  即 Create: Aeronautics 使用的数据包气压曲线）不同时，
  `v = √(2ΔP/ρ) × k`（伯努利，k 为可配置游戏化系数）产生风：
  - 少量气流粒子 + 低音量风声（音量 ∝ 风速）
  - 对实体施加阻力形式的推力，**够强时可把实体吹过传送门**
  - 经 `ForceTotal.applyImpulseAtPoint` 对 Sable 物理结构施加力与力矩
- **兼容矩阵**：Sodium 0.6.x / 0.8.x、Iris 1.8.x（光影下传送门两侧泛光正确）、
  Distant Horizons、Embeddium

## 构建

```powershell
# 需要 JDK 21
./gradlew.bat build        # Windows
./gradlew build            # Linux/macOS
```

- 产物在 `build/libs/`。
- 网络受限环境（GFW 等）的仓库镜像、证书信任等配置见
  [`docs/adr/0004-build-network-mirrors.md`](docs/adr/0004-build-network-mirrors.md)。
  CI 使用官方仓库，不受影响。

## 运行依赖

| 模组 | 版本 | 必须/可选 |
|---|---|---|
| [Sable](https://github.com/ryanhcode/sable) | ≥ 2.0.3（建议 2.0.7） | 必须 |
| NeoForge | [21.1,) | 必须 |
| Sodium / Iris | 0.6.x·0.8.x / 1.8.x | 可选（性能/光影） |
| Create / Create: Aeronautics | 6.0.x / 1.3.x | 可选（风的气压来源） |

## 许可

- 本模组新增代码：**PolyForm Shield License 1.0.0**
  （`Required Notice: Copyright wbw121124 & wbwdxh`）— 见 [`LICENSE`](LICENSE)
- 基线代码 *Immersive Portals for NeoForge*：**Apache-2.0**
  — 见 [`LICENSE-APACHE-2.0`](LICENSE-APACHE-2.0) 与
  [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)

## 致谢

- **qouteall、Nick1st 与 iPortalTeam** — [Immersive Portals](https://github.com/iPortalTeam/ImmersivePortalsModForNeo)
- **Ryan H. Code 及 Sable 贡献者** — [Sable](https://github.com/ryanhcode/sable)
- 设计文档与决策记录见 [`docs/adr/`](docs/adr/)
